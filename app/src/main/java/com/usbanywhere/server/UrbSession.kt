package com.usbanywhere.server

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbRequest
import android.util.Log
import com.usbanywhere.protocol.UsbIpCmdSubmit
import com.usbanywhere.protocol.UsbIpConstants
import com.usbanywhere.protocol.UsbIpUrb
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Enforces bounded global, per-endpoint, and total-byte quotas for in-flight URBs
 * so a burst of OUT/feedback traffic cannot starve other endpoints (such as IN reports).
 */
class EndpointBackpressureTracker(
    val maxGlobal: Int = UrbSession.MAX_PENDING_URBS,
    val maxPerEndpoint: Int = UrbSession.MAX_PENDING_PER_ENDPOINT,
    val maxBytes: Int = UrbSession.MAX_PENDING_BYTES
) {
    private data class Reservation(val pipeKey: Int, val byteCost: Int)

    private val entries = HashMap<Int, Reservation>()
    private val pipeCounts = HashMap<Int, Int>()
    private var totalBytesInFlight: Long = 0L

    companion object {
        fun pipeKey(endpoint: Int, direction: Int): Int =
            if (endpoint == 0) 0 else ((endpoint and 0x0F) shl 1) or (if (direction == UsbIpConstants.USBIP_DIR_IN) 1 else 0)
    }

    @Synchronized
    fun tryAcquire(seqNum: Int, endpoint: Int, direction: Int, byteCost: Int): Boolean {
        if (entries.containsKey(seqNum)) return false
        val safeCost = byteCost.coerceAtLeast(0)
        val key = pipeKey(endpoint, direction)
        val currentPipeCount = pipeCounts[key] ?: 0
        if (entries.size >= maxGlobal) return false
        if (currentPipeCount >= maxPerEndpoint) return false
        if (totalBytesInFlight + safeCost.toLong() > maxBytes.toLong()) return false
        entries[seqNum] = Reservation(key, safeCost)
        pipeCounts[key] = currentPipeCount + 1
        totalBytesInFlight += safeCost.toLong()
        return true
    }

    @Synchronized
    fun release(seqNum: Int) {
        val removed = entries.remove(seqNum) ?: return
        val nextPipeCount = (pipeCounts[removed.pipeKey] ?: 1) - 1
        if (nextPipeCount <= 0) {
            pipeCounts.remove(removed.pipeKey)
        } else {
            pipeCounts[removed.pipeKey] = nextPipeCount
        }
        totalBytesInFlight = (totalBytesInFlight - removed.byteCost.toLong()).coerceAtLeast(0L)
    }

    @Synchronized
    fun clear() {
        entries.clear()
        pipeCounts.clear()
        totalBytesInFlight = 0L
    }

    @Synchronized
    fun globalCount(): Int = entries.size

    @Synchronized
    fun endpointCount(endpoint: Int, direction: Int): Int = pipeCounts[pipeKey(endpoint, direction)] ?: 0

    @Synchronized
    fun totalBytes(): Int = totalBytesInFlight.toInt()
}

/**
 * Bounded FIFO writer queue that decouples socket writes from the USB reaper and control threads,
 * triggering [onFailure] outside internal locks when enqueue times out or the writer throws.
 */
class ReplyWriteQueue<T>(
    capacity: Int = UrbSession.REPLY_QUEUE_CAPACITY,
    private val enqueueTimeoutMs: Long = UrbSession.REPLY_ENQUEUE_TIMEOUT_MS,
    threadName: String,
    private val writer: (T) -> Unit,
    private val onFailure: () -> Unit
) {
    private val queue = LinkedBlockingQueue<Any>(capacity.coerceAtLeast(1))
    private val poison = Any()
    private val closed = AtomicBoolean(false)
    private val failed = AtomicBoolean(false)
    private val worker = Thread({ drainLoop() }, threadName).apply {
        isDaemon = true
        start()
    }

    fun enqueue(item: T): Boolean {
        if (closed.get() || failed.get()) return false
        val offered = try {
            queue.offer(item as Any, enqueueTimeoutMs.coerceAtLeast(1L), TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
        if (!offered) {
            val notify = failed.compareAndSet(false, true)
            closed.set(true)
            queue.clear()
            if (notify) onFailure()
            return false
        }
        return true
    }

    @Suppress("UNCHECKED_CAST")
    private fun drainLoop() {
        while (true) {
            val next = try {
                queue.take()
            } catch (_: InterruptedException) {
                break
            }
            if (next === poison) break
            if (failed.get()) break
            try {
                writer(next as T)
            } catch (_: Throwable) {
                val notify = failed.compareAndSet(false, true)
                closed.set(true)
                queue.clear()
                if (notify) onFailure()
                break
            }
        }
    }

    fun close(joinTimeoutMs: Long = 1000L) {
        if (closed.compareAndSet(false, true)) {
            if (failed.get()) {
                worker.interrupt()
            } else {
                val sent = try {
                    queue.offer(poison, joinTimeoutMs.coerceAtLeast(1L).coerceAtMost(500L), TimeUnit.MILLISECONDS)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    false
                }
                if (!sent) {
                    worker.interrupt()
                }
            }
        }
        try {
            worker.join(joinTimeoutMs.coerceAtLeast(1L))
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }
}

/**
 * Executes the URBs of one attached device, the way the Linux usbip stub does:
 *  - bulk/interrupt URBs are queued asynchronously with [UsbRequest] and completed by a
 *    reaper thread, so an interrupt IN that waits for input (gamepad idle) never times
 *    out and never blocks other traffic;
 *  - control URBs run in order on their own thread;
 *  - UNLINK really cancels the URB and suppresses its RET_SUBMIT;
 *  - errors are reported as negative errno values;
 *  - SET_CONFIGURATION / SET_INTERFACE are handled through the Android API.
 */
class UrbSession(
    private val busId: String,
    private val connection: UsbDeviceConnection,
    private val hostManager: UsbHostManager,
    private val output: DataOutputStream,
    private val onPacketTransferred: (packets: Long, bytes: Long) -> Unit,
    private val onFatal: () -> Unit
) {
    companion object {
        private const val TAG = "UrbSession"
        private const val CONTROL_TIMEOUT_MS = 5000
        private const val REAP_POLL_MS = 250L
        const val SLOW_OUT_DRAIN_TIMEOUT_MS = 30_000L
        const val CLEAN_CLOSE_OUT_DRAIN_MS = 500L
        const val MAX_PENDING_URBS = 128
        const val MAX_PENDING_PER_ENDPOINT = 32
        const val MAX_PENDING_BYTES = 8 * 1024 * 1024
        const val REPLY_QUEUE_CAPACITY = 256
        const val REPLY_ENQUEUE_TIMEOUT_MS = 5_000L

        fun isTimedOutOutTransfer(direction: Int, elapsedMs: Long): Boolean =
            direction == UsbIpConstants.USBIP_DIR_OUT && elapsedMs >= SLOW_OUT_DRAIN_TIMEOUT_MS

        const val ACTION_PASSTHROUGH = 0
        const val ACTION_SET_CONFIGURATION = 1
        const val ACTION_SET_INTERFACE = 2
        const val ACTION_CLEAR_HALT = 3

        /** Requests the stub must not forward to the device as a raw control transfer. */
        fun classifyControl(setup: ByteArray): Int {
            val bmRequestType = setup[0].toInt() and 0xFF
            val bRequest = setup[1].toInt() and 0xFF
            val wValue = (setup[2].toInt() and 0xFF) or ((setup[3].toInt() and 0xFF) shl 8)
            return when {
                bmRequestType == 0x00 && bRequest == 0x09 -> ACTION_SET_CONFIGURATION
                bmRequestType == 0x01 && bRequest == 0x0B -> ACTION_SET_INTERFACE
                bmRequestType == 0x02 && bRequest == 0x01 && wValue == 0x0000 -> ACTION_CLEAR_HALT
                else -> ACTION_PASSTHROUGH
            }
        }

        /** Returns true when CLEAR_HALT targets default control endpoint EP0 (must be skipped). */
        fun isEp0ClearHalt(endpointAddress: Int): Boolean = (endpointAddress and 0x0F) == 0

        /** Maps a native transfer error, guaranteeing cancellations never turn into EPIPE stalls. */
        fun mapTransferErrorStatus(errno: Int, wasCanceled: Boolean): Int =
            if (wasCanceled || errno == -125 || errno == UsbIpConstants.ECONNRESET) {
                UsbIpConstants.ECONNRESET
            } else if (errno == 0) {
                UsbIpConstants.USBIP_STATUS_OK
            } else {
                errno
            }

        /** Returns true when a native submit error indicates device removal or revoked USB permission. */
        fun isFatalDeviceGoneError(rc: Int): Boolean =
            rc == UsbIpConstants.ENODEV || rc == UsbIpConstants.ESHUTDOWN || rc == -13

        /** USB 2.0 §9.4.7 / §9.4.10: standard SET_CONFIGURATION / SET_INTERFACE require high byte of wValue == 0. */
        fun isValidStandardWValue(wValue: Int): Boolean = (wValue ushr 8) == 0

        fun validateIsoDescriptors(cmdDescriptors: ByteArray?, numPackets: Int, bufferLength: Int): Boolean {
            if (numPackets !in 1..1024 || bufferLength < 0 || bufferLength > 1024 * 1024) return false
            if (cmdDescriptors == null || cmdDescriptors.size < numPackets * 16) return false
            val bb = ByteBuffer.wrap(cmdDescriptors).order(ByteOrder.BIG_ENDIAN)
            var totalLen = 0L
            for (i in 0 until numPackets) {
                val offset = bb.int
                val length = bb.int
                bb.int // actual_length (unused in CMD_SUBMIT)
                bb.int // status (unused in CMD_SUBMIT)
                if (offset < 0 || length < 0) return false
                if (offset.toLong() + length.toLong() > bufferLength.toLong()) return false
                totalLen += length.toLong()
                if (totalLen > 1024L * 1024L) return false
            }
            return true
        }

        fun packIsoInCompact(
            rawBuffer: ByteArray,
            packetLengths: IntArray,
            packetActualLengths: IntArray
        ): ByteArray {
            val n = minOf(packetLengths.size, packetActualLengths.size)
            var totalActual = 0
            for (i in 0 until n) {
                val len = packetLengths[i].coerceAtLeast(0)
                val act = packetActualLengths[i].coerceIn(0, len)
                totalActual += act
            }
            if (totalActual == 0) return ByteArray(0)
            val out = ByteArray(totalActual)
            var srcCursor = 0
            var dstCursor = 0
            for (i in 0 until n) {
                val len = packetLengths[i].coerceAtLeast(0)
                val act = packetActualLengths[i].coerceIn(0, len)
                if (act > 0 && srcCursor + act <= rawBuffer.size && dstCursor + act <= out.size) {
                    System.arraycopy(rawBuffer, srcCursor, out, dstCursor, act)
                    dstCursor += act
                }
                srcCursor += len
            }
            return if (dstCursor == out.size) out else out.copyOf(dstCursor)
        }

        /** Builds the RET_SUBMIT iso descriptors for an ISO URB we cannot execute. */
        fun failedIsoDescriptors(cmdDescriptors: ByteArray, count: Int): ByteArray {
            val src = ByteBuffer.wrap(cmdDescriptors).order(ByteOrder.BIG_ENDIAN)
            val dst = ByteBuffer.allocate(count * 16).order(ByteOrder.BIG_ENDIAN)
            for (i in 0 until count) {
                var offset = 0
                var length = 0
                if (src.remaining() >= 16) {
                    offset = src.int; length = src.int; src.int; src.int
                }
                dst.putInt(offset).putInt(length).putInt(0).putInt(UsbIpConstants.EXDEV)
            }
            return dst.array()
        }

        private val BOOT_KEYBOARD_REPORT_DESC = intArrayOf(
            0x05, 0x01, 0x09, 0x06, 0xA1, 0x01, 0x05, 0x07,
            0x19, 0xE0, 0x29, 0xE7, 0x15, 0x00, 0x25, 0x01,
            0x75, 0x01, 0x95, 0x08, 0x81, 0x02, 0x95, 0x01,
            0x75, 0x08, 0x81, 0x01, 0x95, 0x05, 0x75, 0x01,
            0x05, 0x08, 0x19, 0x01, 0x29, 0x05, 0x91, 0x02,
            0x95, 0x01, 0x75, 0x03, 0x91, 0x01, 0x95, 0x06,
            0x75, 0x08, 0x15, 0x00, 0x25, 0x65, 0x05, 0x07,
            0x19, 0x00, 0x29, 0x65, 0x81, 0x00, 0xC0
        ).map { it.toByte() }.toByteArray()

        private val BOOT_MOUSE_REPORT_DESC = intArrayOf(
            0x05, 0x01, 0x09, 0x02, 0xA1, 0x01, 0x09, 0x01,
            0xA1, 0x00, 0x05, 0x09, 0x19, 0x01, 0x29, 0x03,
            0x15, 0x00, 0x25, 0x01, 0x95, 0x03, 0x75, 0x01,
            0x81, 0x02, 0x95, 0x01, 0x75, 0x05, 0x81, 0x01,
            0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x15, 0x81,
            0x25, 0x7F, 0x75, 0x08, 0x95, 0x02, 0x81, 0x06,
            0xC0, 0xC0
        ).map { it.toByte() }.toByteArray()

        private val GAMEPAD_REPORT_DESC = intArrayOf(
            0x05, 0x01, 0x09, 0x05, 0xA1, 0x01, 0x05, 0x09,
            0x19, 0x01, 0x29, 0x10, 0x15, 0x00, 0x25, 0x01,
            0x75, 0x01, 0x95, 0x10, 0x81, 0x02, 0x05, 0x01,
            0x09, 0x30, 0x09, 0x31, 0x09, 0x32, 0x09, 0x35,
            0x15, 0x00, 0x26, 0xFF, 0x00, 0x75, 0x08, 0x95,
            0x04, 0x81, 0x02, 0xC0
        ).map { it.toByte() }.toByteArray()

        /**
         * Converts endpoint bInterval into microseconds according to USB 2.0/3.x rules.
         * High-Speed Interrupt/Isochronous endpoints use 2^(bInterval - 1) * 125 us (1..16).
         */
        fun effectivePollIntervalUs(endpointType: Int, bInterval: Int, isHighSpeed: Boolean): Int {
            if (endpointType != 1 && endpointType != 3) return 0
            return if (isHighSpeed) {
                val clamped = bInterval.coerceIn(1, 16)
                (1 shl (clamped - 1)) * 125
            } else {
                bInterval.coerceAtLeast(1) * 1000
            }
        }

        /**
         * Clamps zero bInterval on Interrupt (0x03) and Isochronous (0x01) endpoints in a
         * Configuration descriptor bundle to 1 (and >16 to 16 on High-Speed) so Windows
         * USBHUB3 validation succeeds while preserving valid HS 1000 Hz / 8000 Hz intervals.
         */
        fun sanitizeConfigDescriptor(raw: ByteArray, isHighSpeed: Boolean = false): ByteArray {
            if (raw.size < 9 || (raw[1].toInt() and 0xFF) != 0x02) return raw
            var out: ByteArray? = null
            var pos = 0
            while (pos + 2 <= raw.size) {
                val bLen = raw[pos].toInt() and 0xFF
                val bType = raw[pos + 1].toInt() and 0xFF
                if (bLen < 2 || pos + bLen > raw.size) break
                if (bType == 0x05 && bLen >= 7) { // USB_DT_ENDPOINT
                    val xferType = raw[pos + 3].toInt() and 0x03
                    val bInterval = raw[pos + 6].toInt() and 0xFF
                    if (xferType == 1 || xferType == 3) {
                        val sanitized = when {
                            bInterval == 0 -> 1
                            isHighSpeed && bInterval > 16 -> 16
                            else -> bInterval
                        }
                        if (sanitized != bInterval) {
                            val copy = out ?: raw.copyOf().also { out = it }
                            copy[pos + 6] = sanitized.toByte()
                        }
                    }
                }
                pos += bLen
            }
            return out ?: raw
        }

        /**
         * Fallback descriptor extraction from Android's cached [UsbDeviceConnection.getRawDescriptors]
         * when a live EP0 GET_DESCRIPTOR controlTransfer fails or stalls on keyboards/mice/gamepads,
         * plus USB String Descriptor synthesis from [android.hardware.usb.UsbDevice] metadata.
         */
        fun extractDescriptorFallback(
            raw: ByteArray?,
            bmRequestType: Int,
            bRequest: Int,
            wValue: Int,
            wIndex: Int,
            wLength: Int,
            manufacturer: String? = null,
            product: String? = null,
            serialNumber: String? = null,
            isHighSpeed: Boolean = false
        ): ByteArray? {
            if (bRequest != 0x06 || wLength <= 0 || raw == null || raw.size < 18) return null
            val descType = (wValue ushr 8) and 0xFF
            val descIndex = wValue and 0xFF

            when (descType) {
                0x01 -> { // USB_DT_DEVICE
                    if ((raw[1].toInt() and 0xFF) == 0x01) {
                        val len = minOf(raw[0].toInt() and 0xFF, raw.size, wLength)
                        return raw.copyOfRange(0, len)
                    }
                }
                0x02 -> { // USB_DT_CONFIG
                    var pos = 0
                    var cfgIdx = 0
                    while (pos + 2 <= raw.size) {
                        val bLen = raw[pos].toInt() and 0xFF
                        val bType = raw[pos + 1].toInt() and 0xFF
                        if (bLen < 2 || pos + bLen > raw.size) break
                        if (bType == 0x02 && pos + 4 <= raw.size) {
                            if (cfgIdx == descIndex) {
                                val totalLen = (raw[pos + 2].toInt() and 0xFF) or ((raw[pos + 3].toInt() and 0xFF) shl 8)
                                val end = minOf(raw.size, pos + totalLen, pos + wLength)
                                return sanitizeConfigDescriptor(raw.copyOfRange(pos, end), isHighSpeed = isHighSpeed)
                            }
                            cfgIdx++
                        }
                        pos += bLen
                    }
                }
                0x03 -> { // USB_DT_STRING
                    if (descIndex == 0) {
                        val langId = byteArrayOf(4, 0x03, 0x09, 0x04) // en-US (0x0409)
                        return langId.copyOf(minOf(langId.size, wLength))
                    }
                    val iMfg = raw[14].toInt() and 0xFF
                    val iProd = raw[15].toInt() and 0xFF
                    val iSer = raw[16].toInt() and 0xFF
                    val text = when (descIndex) {
                        iSer -> serialNumber
                        iProd -> product
                        iMfg -> manufacturer
                        else -> null
                    }
                    if (!text.isNullOrEmpty()) {
                        val utf16 = text.toByteArray(Charsets.UTF_16LE)
                        val bodyLen = minOf(utf16.size, 252)
                        val bLen = 2 + bodyLen
                        val out = ByteArray(bLen)
                        out[0] = bLen.toByte()
                        out[1] = 0x03
                        System.arraycopy(utf16, 0, out, 2, bodyLen)
                        return out.copyOf(minOf(out.size, wLength))
                    }
                }
                0x21, 0x22 -> { // HID_DT_HID (0x21) or HID_DT_REPORT (0x22)
                    var pos = 0
                    var curIface = -1
                    var curProtocol = 0
                    var hidReportLen = -1
                    while (pos + 2 <= raw.size) {
                        val bLen = raw[pos].toInt() and 0xFF
                        val bType = raw[pos + 1].toInt() and 0xFF
                        if (bLen < 2 || pos + bLen > raw.size) break
                        if (bType == 0x04 && bLen >= 9) {
                            curIface = raw[pos + 2].toInt() and 0xFF
                            curProtocol = raw[pos + 7].toInt() and 0xFF
                        } else if (bType == 0x21 && curIface == (wIndex and 0xFF)) {
                            if (descType == 0x21) {
                                val end = minOf(raw.size, pos + bLen, pos + wLength)
                                return raw.copyOfRange(pos, end)
                            }
                            if (bLen >= 9) {
                                hidReportLen = (raw[pos + 7].toInt() and 0xFF) or ((raw[pos + 8].toInt() and 0xFF) shl 8)
                                break
                            }
                        }
                        pos += bLen
                    }
                    if (descType == 0x22) {
                        val template = when (curProtocol) {
                            1 -> BOOT_KEYBOARD_REPORT_DESC
                            2 -> BOOT_MOUSE_REPORT_DESC
                            else -> GAMEPAD_REPORT_DESC
                        }
                        val targetLen = if (hidReportLen > 0) minOf(hidReportLen, wLength) else minOf(template.size, wLength)
                        return if (targetLen <= template.size) {
                            template.copyOf(targetLen)
                        } else {
                            ByteArray(targetLen).also { out ->
                                System.arraycopy(template, 0, out, 0, template.size)
                            }
                        }
                    }
                }
            }
            return null
        }
    }

    private sealed class Pending(val cmd: UsbIpCmdSubmit) {
        class Async(
            cmd: UsbIpCmdSubmit,
            val request: UsbRequest,
            val buffer: ByteBuffer,
            val submittedAtMs: Long = System.currentTimeMillis()
        ) : Pending(cmd)
        class Native(cmd: UsbIpCmdSubmit) : Pending(cmd)
        /** Runs on the control thread. */
        class Sync(cmd: UsbIpCmdSubmit) : Pending(cmd) {
            @Volatile var future: Future<*>? = null
        }
    }

    private sealed class OutboundFrame {
        class RetSubmit(
            val cmd: UsbIpCmdSubmit,
            val status: Int,
            val actualLength: Int,
            val data: ByteArray?,
            val errorCount: Int,
            val isoDescriptors: ByteArray?,
            val startFrame: Int
        ) : OutboundFrame()

        class RetUnlink(val seqNum: Int, val status: Int) : OutboundFrame()
    }

    private val pending = ConcurrentHashMap<Int, Pending>()
    private val backpressure = EndpointBackpressureTracker()
    private val replyQueue = ReplyWriteQueue<OutboundFrame>(
        capacity = REPLY_QUEUE_CAPACITY,
        enqueueTimeoutMs = REPLY_ENQUEUE_TIMEOUT_MS,
        threadName = "UsbIpWriter-$busId",
        writer = { frame -> writeOutboundFrame(frame) },
        onFailure = { onFatal() }
    )
    private val controlExecutor: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "UsbIpControl-$busId")
    }
    private val fd: Int = if (NativeUsbfsBridge.isAvailable) {
        try { connection.fileDescriptor } catch (_: Exception) { -1 }
    } else {
        -1
    }
    @Volatile private var nativeHandle: Long = if (NativeUsbfsBridge.isAvailable && fd >= 0) {
        NativeUsbfsBridge.nativeCreateSession(fd)
    } else {
        0L
    }
    @Volatile private var running = true
    private val reaper = Thread({ reapLoop() }, "UsbIpReaper-$busId")

    init {
        reaper.isDaemon = true
        reaper.start()
    }

    // ---------------------------------------------------------------- submit

    fun submit(cmd: UsbIpCmdSubmit, outPayload: ByteArray?, isoDescriptors: ByteArray?) {
        if (!running) return
        if (!backpressure.tryAcquire(cmd.seqNum, cmd.endpoint, cmd.direction, cmd.transferBufferLength)) {
            Log.w(TAG, "seq=${cmd.seqNum}: backpressure limit reached on ep ${cmd.endpoint} dir=${cmd.direction}")
            reply(cmd, UsbIpConstants.EAGAIN, 0, null)
            return
        }
        if (cmd.endpoint == 0) {
            submitControl(cmd, outPayload)
            return
        }

        val ep = hostManager.findEndpoint(busId, cmd.endpoint, cmd.direction)
        if (ep == null) {
            backpressure.release(cmd.seqNum)
            Log.w(TAG, "seq=${cmd.seqNum}: endpoint ${cmd.endpoint} dir=${cmd.direction} not found on $busId")
            reply(cmd, UsbIpConstants.EPIPE, 0, null)
            return
        }

        val handle = nativeHandle
        if (handle != 0L) {
            submitNative(handle, cmd, ep.type, outPayload, isoDescriptors)
            return
        }

        if (ep.type == UsbConstants.USB_ENDPOINT_XFER_ISOC || isoDescriptors != null) {
            // Android's public API has no isochronous transfers.
            backpressure.release(cmd.seqNum)
            val n = cmd.numberOfPackets.coerceAtLeast(0)
            Log.w(TAG, "seq=${cmd.seqNum}: isochronous transfers require native usbfs bridge (ep ${cmd.endpoint})")
            reply(cmd, 0, 0, null, errorCount = n,
                isoDescriptors = failedIsoDescriptors(isoDescriptors ?: ByteArray(0), n))
            return
        }

        val len = cmd.transferBufferLength
        val buffer = ByteBuffer.allocateDirect(len)
        if (cmd.direction == UsbIpConstants.USBIP_DIR_OUT && outPayload != null) {
            buffer.put(outPayload, 0, minOf(len, outPayload.size))
            buffer.flip()
        }

        val request = UsbRequest()
        if (!request.initialize(connection, ep)) {
            Log.w(TAG, "seq=${cmd.seqNum}: UsbRequest.initialize failed for ep ${cmd.endpoint}")
            request.close()
            backpressure.release(cmd.seqNum)
            failSubmit(cmd)
            return
        }
        val p = Pending.Async(cmd, request, buffer)
        request.clientData = p
        if (pending.putIfAbsent(cmd.seqNum, p) != null) {
            request.close()
            backpressure.release(cmd.seqNum)
            Log.w(TAG, "seq=${cmd.seqNum}: duplicate seqNum rejected")
            reply(cmd, UsbIpConstants.EPIPE, 0, null)
            return
        }

        val queued = try {
            request.queue(buffer)
        } catch (e: Exception) {
            Log.w(TAG, "seq=${cmd.seqNum}: queue threw ${e.javaClass.simpleName}: ${e.message}")
            false
        }
        if (!queued) {
            if (pending.remove(cmd.seqNum, p)) {
                request.close()
                backpressure.release(cmd.seqNum)
                failSubmit(cmd)
            }
        }
    }

    private fun submitNative(
        handle: Long,
        cmd: UsbIpCmdSubmit,
        epType: Int,
        outPayload: ByteArray?,
        isoDescriptors: ByteArray?
    ) {
        val isIn = cmd.direction == UsbIpConstants.USBIP_DIR_IN
        val epAddr = (cmd.endpoint and 0x0F) or (if (isIn) 0x80 else 0x00)
        val p = Pending.Native(cmd)
        if (pending.putIfAbsent(cmd.seqNum, p) != null) {
            backpressure.release(cmd.seqNum)
            Log.w(TAG, "seq=${cmd.seqNum}: duplicate seqNum rejected")
            reply(cmd, UsbIpConstants.EPIPE, 0, null)
            return
        }

        val isIso = epType == UsbConstants.USB_ENDPOINT_XFER_ISOC || isoDescriptors != null
        val rc = if (isIso) {
            if (!validateIsoDescriptors(isoDescriptors, cmd.numberOfPackets, cmd.transferBufferLength)) {
                if (pending.remove(cmd.seqNum, p)) {
                    backpressure.release(cmd.seqNum)
                    val n = cmd.numberOfPackets.coerceAtLeast(0)
                    Log.w(TAG, "seq=${cmd.seqNum}: invalid ISO descriptors")
                    reply(
                        cmd,
                        UsbIpConstants.EPIPE,
                        0,
                        null,
                        errorCount = n,
                        isoDescriptors = if (n > 0) failedIsoDescriptors(isoDescriptors ?: ByteArray(0), n) else null
                    )
                }
                return
            }
            NativeUsbfsBridge.nativeSubmitIso(
                handle,
                cmd.seqNum,
                epAddr,
                isIn,
                cmd.transferBufferLength,
                cmd.numberOfPackets,
                outPayload,
                isoDescriptors!!
            )
        } else {
            NativeUsbfsBridge.nativeSubmitBulkOrInt(
                handle,
                cmd.seqNum,
                epAddr,
                epType == UsbConstants.USB_ENDPOINT_XFER_INT,
                isIn,
                cmd.transferFlags,
                cmd.transferBufferLength,
                outPayload
            )
        }

        if (rc != 0 && pending.remove(cmd.seqNum, p)) {
            backpressure.release(cmd.seqNum)
            if (isFatalDeviceGoneError(rc) || hostManager.findNativeDevice(busId) == null) {
                Log.w(TAG, "Device $busId disappeared during submit (rc=$rc), closing session")
                reply(cmd, UsbIpConstants.ENODEV, 0, null)
                onFatal()
            } else {
                Log.w(TAG, "seq=${cmd.seqNum}: native submit failed rc=$rc (DisconnectOnDeviceGone)")
                if (isIso) {
                    val n = cmd.numberOfPackets.coerceAtLeast(0)
                    reply(
                        cmd,
                        UsbIpConstants.EPIPE,
                        0,
                        null,
                        errorCount = n,
                        isoDescriptors = if (n > 0) failedIsoDescriptors(isoDescriptors ?: ByteArray(0), n) else null
                    )
                } else {
                    reply(cmd, UsbIpConstants.EPIPE, 0, null)
                }
            }
        }
    }

    /** Queueing failed: the device is probably gone. */
    private fun failSubmit(cmd: UsbIpCmdSubmit) {
        if (hostManager.findNativeDevice(busId) == null) {
            Log.w(TAG, "Device $busId disappeared, closing session")
            reply(cmd, UsbIpConstants.ENODEV, 0, null)
            onFatal()
        } else {
            reply(cmd, UsbIpConstants.EPIPE, 0, null)
        }
    }

    private fun submitControl(cmd: UsbIpCmdSubmit, outPayload: ByteArray?) {
        val p = Pending.Sync(cmd)
        if (pending.putIfAbsent(cmd.seqNum, p) != null) {
            backpressure.release(cmd.seqNum)
            Log.w(TAG, "seq=${cmd.seqNum}: duplicate control seqNum rejected")
            reply(cmd, UsbIpConstants.EPIPE, 0, null)
            return
        }
        try {
            p.future = controlExecutor.submit {
                try {
                    if (pending[cmd.seqNum] !== p) return@submit // unlinked before it started
                    val result = runControl(cmd, outPayload)
                    if (pending.remove(cmd.seqNum, p)) {
                        backpressure.release(cmd.seqNum)
                        if (result.first != UsbIpConstants.USBIP_STATUS_OK) {
                            reply(cmd, result.first, 0, null, actualOverride = 0)
                        } else {
                            reply(cmd, result.first, result.second?.size ?: 0, result.second, actualOverride = result.third)
                        }
                    }
                } finally {
                    backpressure.release(cmd.seqNum)
                }
            }
        } catch (e: Exception) {
            pending.remove(cmd.seqNum, p)
            backpressure.release(cmd.seqNum)
        }
    }

    /** Returns (status, IN data, actual length for OUT). */
    private fun runControl(cmd: UsbIpCmdSubmit, outPayload: ByteArray?): Triple<Int, ByteArray?, Int?> {
        val s = cmd.setup
        val bmRequestType = s[0].toInt() and 0xFF
        val bRequest = s[1].toInt() and 0xFF
        val wValue = (s[2].toInt() and 0xFF) or ((s[3].toInt() and 0xFF) shl 8)
        val wIndex = (s[4].toInt() and 0xFF) or ((s[5].toInt() and 0xFF) shl 8)
        val wLength = (s[6].toInt() and 0xFF) or ((s[7].toInt() and 0xFF) shl 8)

        when (classifyControl(s)) {
            ACTION_SET_CONFIGURATION -> {
                if (!isValidStandardWValue(wValue)) {
                    Log.w(TAG, "SET_CONFIGURATION(0x${wValue.toString(16)}) rejected on $busId: high byte non-zero")
                    return Triple(UsbIpConstants.EPIPE, null, 0)
                }
                // Android has already configured the device and we hold its interfaces;
                // re-selecting the active configuration must just succeed.
                if (!hostManager.isCurrentConfiguration(busId, wValue)) {
                    Log.w(TAG, "SET_CONFIGURATION($wValue) on $busId: only the default configuration is supported, faking success")
                }
                hostManager.resetAltSettings(busId)
                val resetRc = resetBulkEndpointToggles()
                if (resetRc == UsbIpConstants.ENODEV) {
                    onFatal()
                    return Triple(UsbIpConstants.ENODEV, null, 0)
                }
                return Triple(UsbIpConstants.USBIP_STATUS_OK, null, 0)
            }
            ACTION_SET_INTERFACE -> {
                if (!isValidStandardWValue(wValue)) {
                    Log.w(TAG, "SET_INTERFACE(if=$wIndex alt=0x${wValue.toString(16)}) rejected on $busId: high byte non-zero")
                    return Triple(UsbIpConstants.EPIPE, null, 0)
                }
                val ok = hostManager.setInterface(busId, connection, wIndex, wValue)
                if (!ok) Log.w(TAG, "SET_INTERFACE(if=$wIndex alt=$wValue) failed on $busId")
                return Triple(if (ok) UsbIpConstants.USBIP_STATUS_OK else UsbIpConstants.EPIPE, null, 0)
            }
            ACTION_CLEAR_HALT -> {
                if (isEp0ClearHalt(wIndex)) {
                    return Triple(UsbIpConstants.USBIP_STATUS_OK, null, 0)
                }
                if (NativeUsbfsBridge.isAvailable && fd >= 0) {
                    val rc = NativeUsbfsBridge.nativeClearHalt(fd, wIndex and 0xFF)
                    if (rc == 0) {
                        return Triple(UsbIpConstants.USBIP_STATUS_OK, null, 0)
                    }
                    if (rc == UsbIpConstants.ENODEV) {
                        onFatal()
                        return Triple(UsbIpConstants.ENODEV, null, 0)
                    }
                    Log.d(TAG, "nativeClearHalt(ep=0x${(wIndex and 0xFF).toString(16)}) returned $rc; falling back to controlTransfer")
                }
            }
        }

        val isIn = (bmRequestType and 0x80) != 0
        val isHighSpeed = (hostManager.connectedDevices.value.find { it.busId == busId }?.speed ?: 0) >= UsbIpConstants.USB_SPEED_HIGH
        return if (isIn) {
            val buffer = ByteArray(wLength)
            val n = connection.controlTransfer(bmRequestType, bRequest, wValue, wIndex, buffer, wLength, CONTROL_TIMEOUT_MS)
            if (n >= 0) {
                val actual = minOf(n, cmd.transferBufferLength.coerceAtLeast(0))
                val payload = buffer.copyOf(actual)
                val sanitized = if (bRequest == 0x06 && ((wValue ushr 8) and 0xFF) == 0x02) {
                    sanitizeConfigDescriptor(payload, isHighSpeed = isHighSpeed)
                } else {
                    payload
                }
                Triple(UsbIpConstants.USBIP_STATUS_OK, sanitized, null)
            } else {
                val nativeDev = hostManager.findNativeDevice(busId)
                val mfg = try { nativeDev?.manufacturerName } catch (_: Exception) { null }
                val prod = try { nativeDev?.productName } catch (_: Exception) { null }
                val ser = try { nativeDev?.serialNumber } catch (_: Exception) { null }
                val fallback = try {
                    extractDescriptorFallback(
                        connection.rawDescriptors,
                        bmRequestType,
                        bRequest,
                        wValue,
                        wIndex,
                        wLength,
                        manufacturer = mfg,
                        product = prod,
                        serialNumber = ser,
                        isHighSpeed = isHighSpeed
                    )
                } catch (_: Exception) {
                    null
                }
                if (fallback != null) {
                    val actual = minOf(fallback.size, cmd.transferBufferLength.coerceAtLeast(0))
                    Log.i(TAG, "Control IN served via rawDescriptors fallback: type=0x%02x req=0x%02x val=0x%04x idx=0x%04x (%d bytes)".format(bmRequestType, bRequest, wValue, wIndex, actual))
                    Triple(UsbIpConstants.USBIP_STATUS_OK, fallback.copyOf(actual), null)
                } else {
                    Log.w(TAG, "Control IN failed: type=0x%02x req=0x%02x val=0x%04x idx=0x%04x len=%d".format(bmRequestType, bRequest, wValue, wIndex, wLength))
                    Triple(UsbIpConstants.EPIPE, null, 0)
                }
            }
        } else {
            val payload = outPayload ?: ByteArray(0)
            val len = minOf(wLength, payload.size)
            val n = connection.controlTransfer(bmRequestType, bRequest, wValue, wIndex, payload, len, CONTROL_TIMEOUT_MS)
            if (n >= 0) {
                val actualOut = if (bmRequestType == 0x02 && bRequest == 0x01 && wValue == 0x0000) 0 else n
                Triple(UsbIpConstants.USBIP_STATUS_OK, null, actualOut)
            } else if (bmRequestType == 0x21 && (bRequest == 0x0A || bRequest == 0x0B)) {
                // USB HID SET_IDLE (0x0A) and SET_PROTOCOL (0x0B) are frequently stalled by USB keyboards;
                // treat as benign success so Windows hidusb.sys completes enumeration cleanly.
                Log.i(TAG, "HID control OUT (req=0x%02x) stalled on $busId; treating as benign OK".format(bRequest))
                Triple(UsbIpConstants.USBIP_STATUS_OK, null, len)
            } else {
                Log.w(TAG, "Control OUT failed: type=0x%02x req=0x%02x val=0x%04x idx=0x%04x len=%d".format(bmRequestType, bRequest, wValue, wIndex, wLength))
                Triple(UsbIpConstants.EPIPE, null, 0)
            }
        }
    }

    // ---------------------------------------------------------------- unlink

    fun unlink(seqNum: Int, unlinkSeqNum: Int) {
        val p = pending.remove(unlinkSeqNum)
        val status = if (p != null) {
            backpressure.release(unlinkSeqNum)
            when (p) {
                is Pending.Async -> try { p.request.cancel() } catch (_: Exception) {}
                is Pending.Native -> if (nativeHandle != 0L) NativeUsbfsBridge.nativeCancelUrb(nativeHandle, unlinkSeqNum)
                is Pending.Sync -> p.future?.cancel(false)
            }
            UsbIpConstants.ECONNRESET
        } else {
            0 // already completed: its RET_SUBMIT was (or is being) sent
        }
        replyQueue.enqueue(OutboundFrame.RetUnlink(seqNum, status))
    }

    // ---------------------------------------------------------------- completion

    private fun reapLoop() {
        val handle = nativeHandle
        if (handle != 0L) {
            reapNativeLoop(handle)
        } else {
            reapUsbRequestLoop()
        }
    }

    private fun reapNativeLoop(handle: Long) {
        val meta = IntArray(7)
        while (running) {
            val arrays = NativeUsbfsBridge.nativeReapUrb(handle, REAP_POLL_MS.toInt(), meta)
            when (meta[0]) {
                NativeUsbfsBridge.RESULT_TIMEOUT, NativeUsbfsBridge.RESULT_CANCELED -> continue
                NativeUsbfsBridge.RESULT_ENODEV -> {
                    if (running) {
                        Log.w(TAG, "Native usbfs reported device disconnected on $busId")
                        onFatal()
                    }
                    break
                }
                NativeUsbfsBridge.RESULT_COMPLETED -> {
                    val seqNum = meta[1]
                    val status = meta[2]
                    val actualLen = meta[3]
                    val startFrame = meta[4]
                    val numPkts = meta[5]
                    val errCount = meta[6]
                    val p = pending.remove(seqNum) as? Pending.Native ?: continue
                    backpressure.release(seqNum)
                    val inData = if (status == UsbIpConstants.USBIP_STATUS_OK || numPkts > 0) arrays?.getOrNull(0) else null
                    val isoDesc = arrays?.getOrNull(1)
                    reply(
                        p.cmd,
                        status,
                        actualLen,
                        inData,
                        errorCount = errCount,
                        isoDescriptors = isoDesc,
                        startFrame = startFrame
                    )
                }
            }
        }
    }

    private fun expireTimedOutAsyncOutTransfers(nowMs: Long) {
        val iterator = pending.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            val p = entry.value
            if (p is Pending.Async && isTimedOutOutTransfer(p.cmd.direction, nowMs - p.submittedAtMs)) {
                if (pending.remove(entry.key, p)) {
                    backpressure.release(entry.key)
                    try { p.request.cancel() } catch (_: Exception) {}
                    try { p.request.close() } catch (_: Exception) {}
                    Log.w(TAG, "seq=${entry.key}: async OUT transfer timed out on ep ${p.cmd.endpoint}")
                    reply(p.cmd, UsbIpConstants.ETIMEDOUT, 0, null)
                }
            }
        }
    }

    private fun reapUsbRequestLoop() {
        while (running) {
            val req = try {
                connection.requestWait(REAP_POLL_MS)
            } catch (_: TimeoutException) {
                expireTimedOutAsyncOutTransfers(System.currentTimeMillis())
                continue
            } catch (e: Exception) {
                if (running) Log.w(TAG, "requestWait failed: ${e.javaClass.simpleName}: ${e.message}")
                if (!running) break
                try { Thread.sleep(50) } catch (_: InterruptedException) { break }
                continue
            }
            if (req != null) {
                complete(req)
            }
            expireTimedOutAsyncOutTransfers(System.currentTimeMillis())
        }
    }

    private fun complete(req: UsbRequest) {
        val p = req.clientData as? Pending.Async
        if (p == null) {
            try { req.close() } catch (_: Exception) {}
            return
        }
        val cmd = p.cmd
        val transferred = p.buffer.position()
        val owned = pending.remove(cmd.seqNum, p)
        try { req.close() } catch (_: Exception) {}
        if (!owned) return // unlinked: the client already got RET_UNLINK
        backpressure.release(cmd.seqNum)

        if (cmd.direction == UsbIpConstants.USBIP_DIR_IN) {
            val data = ByteArray(transferred)
            p.buffer.flip()
            p.buffer.get(data)
            reply(cmd, UsbIpConstants.USBIP_STATUS_OK, transferred, data)
        } else if (cmd.transferBufferLength > 0 && transferred == 0) {
            // Android leaves the buffer untouched when the transfer fails
            Log.w(TAG, "seq=${cmd.seqNum}: OUT transfer on ep ${cmd.endpoint} failed")
            reply(cmd, UsbIpConstants.EPIPE, 0, null)
        } else {
            reply(cmd, UsbIpConstants.USBIP_STATUS_OK, transferred, null)
        }
    }

    private fun writeOutboundFrame(frame: OutboundFrame) {
        synchronized(output) {
            when (frame) {
                is OutboundFrame.RetSubmit -> {
                    UsbIpUrb.writeRetSubmit(
                        output = output,
                        seqNum = frame.cmd.seqNum,
                        devId = 0,
                        direction = frame.cmd.direction,
                        endpoint = 0,
                        status = frame.status,
                        actualLength = frame.actualLength,
                        startFrame = frame.startFrame,
                        numberOfPackets = frame.cmd.numberOfPackets,
                        errorCount = frame.errorCount,
                        setup = null,
                        data = frame.data,
                        isoDescriptors = frame.isoDescriptors
                    )
                    onPacketTransferred(
                        1,
                        if (frame.cmd.direction == UsbIpConstants.USBIP_DIR_IN) frame.actualLength.toLong() else frame.cmd.transferBufferLength.toLong()
                    )
                }
                is OutboundFrame.RetUnlink -> {
                    UsbIpUrb.writeRetUnlink(output, frame.seqNum, 0, 0, 0, frame.status)
                }
            }
        }
    }

    private fun reply(
        cmd: UsbIpCmdSubmit,
        status: Int,
        actualLength: Int,
        data: ByteArray?,
        errorCount: Int = 0,
        isoDescriptors: ByteArray? = null,
        actualOverride: Int? = null,
        startFrame: Int = 0
    ) {
        val actual = actualOverride ?: actualLength
        replyQueue.enqueue(
            OutboundFrame.RetSubmit(
                cmd = cmd,
                status = status,
                actualLength = actual,
                data = data,
                errorCount = errorCount,
                isoDescriptors = isoDescriptors,
                startFrame = startFrame
            )
        )
    }

    private fun resetBulkEndpointToggles(): Int {
        val bulkEndpoints = hostManager.getClaimedBulkEndpointAddresses(busId)
        if (bulkEndpoints.isEmpty()) return 0
        for (epAddr in bulkEndpoints) {
            if (NativeUsbfsBridge.isAvailable && fd >= 0) {
                val rc = NativeUsbfsBridge.nativeClearHalt(fd, epAddr)
                if (rc == UsbIpConstants.ENODEV) {
                    return UsbIpConstants.ENODEV
                }
                if (rc != 0) {
                    Log.d(TAG, "SET_CONFIGURATION clearHalt(ep=0x${epAddr.toString(16)}) returned $rc on $busId")
                }
            } else {
                connection.controlTransfer(0x02, 0x01, 0x0000, epAddr, null, 0, 500)
            }
        }
        return 0
    }

    // ---------------------------------------------------------------- shutdown

    fun close() {
        close(cleanShutdown = true)
    }

    fun close(cleanShutdown: Boolean) {
        if (!running) return
        if (cleanShutdown) {
            val deadline = System.currentTimeMillis() + CLEAN_CLOSE_OUT_DRAIN_MS
            while (System.currentTimeMillis() < deadline &&
                pending.values.any { it.cmd.endpoint != 0 && it.cmd.direction == UsbIpConstants.USBIP_DIR_OUT }
            ) {
                try { Thread.sleep(25) } catch (_: InterruptedException) { break }
            }
        }
        running = false
        controlExecutor.shutdownNow()
        val handle = nativeHandle
        if (handle != 0L) {
            NativeUsbfsBridge.nativeCancelAll(handle)
        }
        for (p in pending.values) {
            if (p is Pending.Async) try { p.request.cancel() } catch (_: Exception) {}
        }
        pending.clear()
        backpressure.clear()
        try { reaper.join(1000) } catch (_: InterruptedException) {}
        replyQueue.close()
        if (handle != 0L) {
            NativeUsbfsBridge.nativeDestroySession(handle)
            nativeHandle = 0L
        }
    }
}
