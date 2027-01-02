package com.usbanywhere.client.urb

import android.util.Log
import com.usbanywhere.client.hid.HidReportParser
import com.usbanywhere.client.hid.UhidDevice
import com.usbanywhere.client.hid.UhidProtocol
import com.usbanywhere.client.hid.XboxPad
import com.usbanywhere.gamepad.GamepadInputManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.CopyOnWriteArrayList

enum class RemoteUse { GAMEPAD, MOUSE, KEYBOARD, OTHER_INPUT, SERIAL, PRINTER }

enum class RemoteUsbPhase { IDLE, STARTING, READY, UNSUPPORTED, FAILED }

data class RemoteUsbState(
    val phase: RemoteUsbPhase = RemoteUsbPhase.IDLE,
    val uses: Set<RemoteUse> = emptySet(),
    /** True when Android itself sees the mouse, keyboard or controller, so every app can use it. */
    val systemInputActive: Boolean = false,
    val reports: Long = 0,
    val lastInput: String = "",
    val serialPort: Int? = null,
    val serialBaud: Int = DEFAULT_BAUD,
    val printerPort: Int? = null,
    val bytesIn: Long = 0,
    val bytesOut: Long = 0,
    /** USB class of a device that cannot be used from Android. */
    val unsupportedClass: Int? = null
) {
    val hasInput get() = uses.any { it != RemoteUse.SERIAL && it != RemoteUse.PRINTER }

    companion object {
        const val DEFAULT_BAUD = 115200
    }
}

/** Puts an imported USB device to work, according to what it is. */
class RemoteUsbSession(
    private val usb: UrbClient,
    private val busId: String,
    private val vendorId: Int,
    private val productId: Int,
    private val bcdDevice: Int,
    private val name: String,
    private val scope: CoroutineScope,
    private val openSystemInput: () -> UhidDevice?
) : Closeable {
    private val _state = MutableStateFlow(RemoteUsbState(RemoteUsbPhase.STARTING))
    val state: StateFlow<RemoteUsbState> = _state.asStateFlow()

    private val resources = CopyOnWriteArrayList<Closeable>()
    @Volatile private var closed = false
    private val baudRequests = Channel<Int>(Channel.CONFLATED)
    @Volatile private var showsGamepad = false

    suspend fun start() {
        try {
            val head = usb.control(0x80, 6, 0x0200, 0, length = 9)
            if (head.size < 9) throw IOException("Short configuration descriptor")
            val total = (head[2].toInt() and 0xFF) or ((head[3].toInt() and 0xFF) shl 8)
            val config = UsbDescriptors.parseConfiguration(usb.control(0x80, 6, 0x0200, 0, length = total))
            val plan = plan(config)
            if (plan.isEmpty()) {
                _state.update {
                    it.copy(phase = RemoteUsbPhase.UNSUPPORTED, unsupportedClass = config.interfaces.firstOrNull()?.usbClass ?: 0)
                }
                return
            }
            usb.control(0x00, 9, config.value, 0)
            val uses = plan.flatMap { it.prepare() }.toSet()
            _state.update { it.copy(phase = RemoteUsbPhase.READY, uses = uses) }
            plan.forEach { launchPart(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            fail(e)
        }
    }

    fun setBaud(baud: Int) {
        baudRequests.trySend(baud)
    }

    override fun close() {
        closed = true
        resources.forEach { closeQuietly(it) }
        if (showsGamepad) GamepadInputManager.clearRemoteState()
        _state.update { RemoteUsbState() }
    }

    private fun fail(e: Exception) {
        Log.w(TAG, "Remote device $busId is not usable: ${e.message}")
        _state.update { it.copy(phase = RemoteUsbPhase.FAILED) }
    }

    private fun closeQuietly(c: Closeable) {
        try { c.close() } catch (_: Exception) {}
    }

    private fun <T : Closeable> own(c: T): T {
        resources += c
        if (closed) closeQuietly(c)
        return c
    }

    private interface Part {
        suspend fun prepare(): Set<RemoteUse>
        suspend fun run()
    }

    private fun launchPart(part: Part) = scope.launch(Dispatchers.IO) {
        try {
            part.run()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!closed) Log.w(TAG, "Remote device part stopped: ${e.message}")
        }
    }

    private fun plan(config: RemoteConfiguration): List<Part> {
        val parts = mutableListOf<Part>()
        var serial = false
        for (i in config.interfaces) {
            val chip = SerialPort.detect(vendorId, productId, i)
            when {
                i.usbClass == 3 && i.interrupt(true) != null -> parts += HidPart(i)
                i.usbClass == 0xFF && i.interrupt(true) != null && i.subclass == 0x5D && i.protocol == 1 -> parts += XboxPart(i, false)
                i.usbClass == 0xFF && i.interrupt(true) != null && i.subclass == 0x47 && i.protocol == 0xD0 && i.number == 0 ->
                    parts += XboxPart(i, true)
                chip != null && !serial -> {
                    serial = true
                    val control = if (chip == SerialChip.CDC_ACM) {
                        config.interfaces.lastOrNull { it.usbClass == 2 && it.number < i.number }?.number ?: i.number
                    } else {
                        i.number
                    }
                    parts += SerialPart(SerialPort(usb, chip, i, control, bcdDevice, config.interfaces.size))
                }
                i.usbClass == 7 && i.bulk(false) != null && parts.none { it is PrinterPart } -> parts += PrinterPart(i)
            }
        }
        return parts
    }

    private fun received(count: Int) = _state.update { it.copy(bytesIn = it.bytesIn + count) }
    private fun sent(count: Int) = _state.update { it.copy(bytesOut = it.bytesOut + count) }

    private fun inputSeen(text: String) = _state.update { it.copy(reports = it.reports + 1, lastInput = text) }

    /** Gives the device to Android through the helper, and keeps trying until the user starts the helper. */
    private inner class SystemInput(
        private val descriptor: ByteArray,
        private val vendor: Int,
        private val product: Int,
        private val onRequest: suspend (UhidProtocol.Request) -> ByteArray?
    ) {
        @Volatile private var device: UhidDevice? = null

        fun report(data: ByteArray) {
            val d = device ?: return
            try { d.send(UhidProtocol.input(data)) } catch (_: IOException) { d.close() }
        }

        suspend fun run() = withContext(Dispatchers.IO) {
            // Some brand drivers of the system, such as the Logitech one for joysticks and wheels, refuse devices
            // that are not physically plugged in and leave them unusable. Any accepted device gets a first message
            // at once; without it, the device is offered again so that the generic driver takes it.
            var bus = UhidProtocol.BUS_USB
            while (isActive && !closed) {
                val d = openSystemInput()?.let { own(it) }
                // Decided once, by whichever comes first: the first message or the timeout.
                val answer = AtomicInteger(WAITING)
                var watchdog: Job? = null
                if (d != null) try {
                    d.send(UhidProtocol.create(name, busId, vendor, product, bcdDevice, descriptor, bus))
                    if (bus == UhidProtocol.BUS_USB) watchdog = launch {
                        delay(DRIVER_TIMEOUT_MS)
                        if (answer.compareAndSet(WAITING, REFUSED)) d.close()
                    }
                    device = d
                    _state.update { it.copy(systemInputActive = true) }
                    while (true) {
                        val r = d.nextRequest()
                        if (answer.compareAndSet(WAITING, ACCEPTED)) watchdog?.cancel()
                        if (r == null) continue
                        val data = try { onRequest(r) } catch (_: UsbTransferException) { null }
                        when (r.kind) {
                            UhidProtocol.GET_REPORT -> d.send(UhidProtocol.getReportReply(r.id, if (data == null) EIO else 0, data ?: ByteArray(0)))
                            UhidProtocol.SET_REPORT -> d.send(UhidProtocol.setReportReply(r.id, if (data == null) EIO else 0))
                        }
                    }
                } catch (_: IOException) {
                    // The helper stopped.
                } finally {
                    watchdog?.cancel()
                    device = null
                    resources -= d
                    d.close()
                    _state.update { it.copy(systemInputActive = false) }
                }
                if (answer.get() == REFUSED) bus = UhidProtocol.BUS_VIRTUAL else delay(HELPER_RETRY_MS)
            }
        }
    }

    private inner class HidPart(private val iface: RemoteInterface) : Part {
        private val endpoint = requireNotNull(iface.interrupt(true))
        private lateinit var descriptor: ByteArray
        private lateinit var parser: HidReportParser

        override suspend fun prepare(): Set<RemoteUse> {
            descriptor = usb.control(0x81, 6, 0x2200, iface.number, length = iface.hidReportLength.coerceIn(1, UhidProtocol.DATA_MAX))
            parser = HidReportParser(descriptor)
            try {
                usb.control(0x21, 0x0A, 0, iface.number) // report only changes
            } catch (_: UsbTransferException) {
                // Optional for everything but keyboards.
            }
            return buildSet {
                if (parser.isGamepad) add(RemoteUse.GAMEPAD)
                if (parser.isMouse) add(RemoteUse.MOUSE)
                if (parser.isKeyboard) add(RemoteUse.KEYBOARD)
                if (isEmpty()) add(RemoteUse.OTHER_INPUT)
            }
        }

        override suspend fun run() = coroutineScope {
            val system = SystemInput(descriptor, vendorId, productId, ::answer)
            launch { system.run() }
            val packet = endpoint.maxPacket.coerceAtLeast(1)
            val length = ((maxOf(parser.maxInputReport, 1) + packet - 1) / packet * packet).coerceAtMost(UhidProtocol.DATA_MAX)
            usb.readStream(endpoint.address, length, INPUT_DEPTH, endpoint.interval) { report ->
                system.report(report)
                received(report.size)
                inputSeen(describe(report))
            }
        }

        private fun describe(report: ByteArray): String {
            if (parser.isGamepad) parser.gamepad(report, name)?.let { showGamepad(it); return "" }
            if (parser.isMouse) parser.mouse(report)?.let { return "X ${it.dx}  Y ${it.dy}  ${buttons(it.buttons)}".trim() }
            return "" // What is typed is never kept.
        }

        private fun buttons(mask: Int) = (0 until 8).filter { mask shr it and 1 != 0 }.joinToString(" ") { "B${it + 1}" }

        private suspend fun answer(r: UhidProtocol.Request): ByteArray? = when (r.kind) {
            UhidProtocol.GET_REPORT ->
                usb.control(0xA1, 0x01, (r.type shl 8) or r.reportId, iface.number, length = 1024)
            UhidProtocol.SET_REPORT -> usb.control(
                0x21, 0x09, (r.type shl 8) or r.reportId, iface.number, parser.deviceData(r.type, r.data)
            )
            else -> {
                val out = iface.interrupt(false)
                val data = parser.deviceData(r.type, r.data)
                if (out != null && r.type == 2) {
                    usb.bulkOut(out.address, data, out.interval)
                } else if (data.isNotEmpty()) {
                    val id = if (parser.hasReportIds) r.reportId else 0
                    usb.control(0x21, 0x09, (r.type shl 8) or id, iface.number, data)
                }
                ByteArray(0)
            }
        }
    }

    private inner class XboxPart(private val iface: RemoteInterface, isGip: Boolean) : Part {
        private val endpoint = requireNotNull(iface.interrupt(true))
        private val pad = XboxPad(isGip)

        override suspend fun prepare() = setOf(RemoteUse.GAMEPAD)

        override suspend fun run() = coroutineScope {
            val system = SystemInput(XboxPad.REPORT_DESCRIPTOR, 0, 0) { ByteArray(0) }
            launch { system.run() }
            val out = iface.interrupt(false)
            if (out != null) launch { pad.startPackets.forEach { usb.bulkOut(out.address, it, out.interval) } }
            usb.readStream(endpoint.address, endpoint.maxPacket, INPUT_DEPTH, endpoint.interval) { raw ->
                received(raw.size)
                val t = pad.translate(raw)
                if (t.reply != null && out != null) usb.bulkOut(out.address, t.reply, out.interval)
                if (t.hidReport != null) {
                    system.report(t.hidReport)
                    showGamepad(pad.state(t.hidReport, name))
                    inputSeen("")
                }
            }
        }
    }

    private fun showGamepad(s: com.usbanywhere.gamepad.GamepadState) {
        showsGamepad = true
        if (!closed) GamepadInputManager.updateRemoteState(s)
    }

    private inner class SerialPart(private val port: SerialPort) : Part {
        private val bridge = own(LocalPortBridge(SERIAL_PORT))

        override suspend fun prepare(): Set<RemoteUse> {
            _state.update { it.copy(serialPort = bridge.port) }
            return setOf(RemoteUse.SERIAL)
        }

        override suspend fun run() = coroutineScope {
            var isOpen = false
            launch {
                for (baud in baudRequests) {
                    try {
                        if (isOpen) port.setBaud(baud)
                        _state.update { it.copy(serialBaud = baud) }
                    } catch (e: UsbTransferException) {
                        Log.w(TAG, "Speed $baud rejected: ${e.message}")
                    }
                }
            }
            bridge.run(
                onOpen = { port.open(_state.value.serialBaud); isOpen = true },
                onClose = {
                    isOpen = false
                    withContext(NonCancellable) { port.setLines(false) }
                },
                toDevice = { port.write(it); sent(it.size) },
                fromDevice = { sink -> port.read { sink(it); received(it.size) } }
            )
        }
    }

    private inner class PrinterPart(private val iface: RemoteInterface) : Part {
        private val bridge = own(LocalPortBridge(PRINTER_PORT))
        private val out = requireNotNull(iface.bulk(false))

        override suspend fun prepare(): Set<RemoteUse> {
            _state.update { it.copy(printerPort = bridge.port) }
            return setOf(RemoteUse.PRINTER)
        }

        override suspend fun run() = bridge.run(
            onOpen = {},
            onClose = {},
            toDevice = { usb.bulkOut(out.address, it); sent(it.size) },
            fromDevice = null
        )
    }

    private companion object {
        const val TAG = "RemoteUsbSession"
        const val INPUT_DEPTH = 2
        const val SERIAL_PORT = 3245
        const val PRINTER_PORT = 9100
        const val HELPER_RETRY_MS = 2000L
        const val DRIVER_TIMEOUT_MS = 2_000L
        const val WAITING = 0
        const val ACCEPTED = 1
        const val REFUSED = 2
        const val EIO = 5
    }
}
