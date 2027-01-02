package com.usbanywhere.client.urb

import com.usbanywhere.client.UsbIpClient
import com.usbanywhere.client.urb.FakeUsbDevice.Companion.config
import com.usbanywhere.client.urb.FakeUsbDevice.Companion.endpoint
import com.usbanywhere.client.urb.FakeUsbDevice.Companion.hid
import com.usbanywhere.client.urb.FakeUsbDevice.Companion.iface
import com.usbanywhere.data.TunnelState
import com.usbanywhere.gamepad.GamepadInputManager
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger

class RemoteUsbSessionTest {
    private val client = UsbIpClient()
    private val lost = AtomicInteger()

    @After
    fun tearDown() = client.disconnect()

    private fun attach(device: FakeUsbDevice) = runBlocking {
        assertTrue(client.attachRemoteDevice("127.0.0.1", device.port, "3-1", {}, { lost.incrementAndGet() }))
    }

    private fun await(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 5000
        while (!condition()) {
            assertTrue("Timed out: $what; ${client.remoteUsb.value}", System.currentTimeMillis() < end)
            Thread.sleep(10)
        }
    }

    private val mouseDescriptor = bytes(
        0x05, 1, 0x09, 2, 0xA1, 1, 0x09, 1, 0xA1, 0, 0x05, 9, 0x19, 1, 0x29, 3, 0x15, 0, 0x25, 1, 0x95, 3, 0x75, 1, 0x81, 2,
        0x95, 1, 0x75, 5, 0x81, 3, 0x05, 1, 0x09, 0x30, 0x09, 0x31, 0x09, 0x38, 0x15, 0x81, 0x25, 0x7F, 0x75, 8, 0x95, 3, 0x81, 6, 0xC0, 0xC0
    )

    private fun mouse() = FakeUsbDevice(
        0x258A, 0x0029,
        config(iface(0, 3, 1, 2, 1), hid(mouseDescriptor.size), endpoint(0x81, 3, 8)),
        reportDescriptor = mouseDescriptor
    )

    @Test
    fun mouseReportsArriveAndStopOnDisconnect() {
        mouse().use { dev ->
            attach(dev)
            await("ready") { client.remoteUsb.value.phase == RemoteUsbPhase.READY }
            assertEquals(setOf(RemoteUse.MOUSE), client.remoteUsb.value.uses)
            assertEquals(listOf((3 shl 16) or 7), dev.devIds.toList())
            assertTrue("SET_CONFIGURATION", dev.controls.any { it.first == 0x0009 && it.second == 1 shl 16 })
            await("transfers queued") { dev.waitingTransfers == 2 }
            repeat(50) { dev.send(1, bytes(1, it, -2, 0)) }
            await("reports") { client.remoteUsb.value.reports == 50L }
            assertEquals("X 49  Y -2  B1", client.remoteUsb.value.lastInput)
            client.disconnect()
            assertEquals(RemoteUsbPhase.IDLE, client.remoteUsb.value.phase)
            assertEquals(0, lost.get())
        }
    }

    @Test
    fun lostConnectionIsStillNoticed() {
        mouse().use { dev ->
            attach(dev)
            await("ready") { client.remoteUsb.value.phase == RemoteUsbPhase.READY }
            dev.drop()
            await("unexpected disconnect") { lost.get() == 1 }
            assertEquals(RemoteUsbPhase.IDLE, client.remoteUsb.value.phase)
        }
    }

    @Test
    fun unsupportedClassKeepsConnectionAndSaysSo() {
        FakeUsbDevice(0x0951, 0x1666, config(iface(0, 8, 6, 0x50, 2), endpoint(0x81, 2, 512), endpoint(2, 2, 512))).use { dev ->
            attach(dev)
            await("unsupported") { client.remoteUsb.value.phase == RemoteUsbPhase.UNSUPPORTED }
            assertEquals(8, client.remoteUsb.value.unsupportedClass)
            assertFalse("must not touch a disk", dev.controls.any { it.first == 0x0009 })
            assertEquals(TunnelState.ACTIVE, client.tunnelState.value)
        }
    }

    private fun checkEcho(text: ByteArray) {
        repeat(2) { // the port must be usable again after the first app leaves
            Socket("127.0.0.1", client.remoteUsb.value.serialPort!!).use { s ->
                s.soTimeout = 5000
                s.getOutputStream().write(text)
                val back = ByteArray(text.size)
                var n = 0
                while (n < back.size) n += s.getInputStream().read(back, n, back.size - n).also { assertTrue(it > 0) }
                assertArrayEquals(text, back)
            }
        }
    }

    @Test
    fun cdcSerialPortCarriesDataBothWays() {
        FakeUsbDevice(
            0x2341, 0x0043,
            config(iface(0, 2, 2, 1, 1), endpoint(0x82, 3, 8), iface(1, 10, 0, 0, 2), endpoint(0x83, 2, 64), endpoint(4, 2, 64)),
            onOut = { _, data -> data.toList().chunked(64).forEach { send(3, it.toByteArray()) } }
        ).use { dev ->
            attach(dev)
            await("ready") { client.remoteUsb.value.phase == RemoteUsbPhase.READY }
            client.setSerialBaud(250000)
            await("speed") { client.remoteUsb.value.serialBaud == 250000 }
            checkEcho(ByteArray(3000) { (it * 7).toByte() })
            val line = dev.controls.first { it.first == 0x2120 }
            assertArrayEquals(bytes(0x90, 0xD0, 3, 0, 0, 0, 8), line.third)
            await("cancelled transfers") { dev.unlinked.isNotEmpty() }
            assertEquals(0, lost.get())
        }
    }

    @Test
    fun ftdiStatusBytesAreRemoved() {
        FakeUsbDevice(
            0x0403, 0x6001, config(iface(0, 255, 255, 255, 2), endpoint(0x81, 2, 64), endpoint(2, 2, 64)), bcdDevice = 0x0600,
            onOut = { _, data -> send(1, bytes(1, 0x60)); data.toList().chunked(62).forEach { send(1, bytes(1, 0x60) + it.toByteArray()) } }
        ).use { dev ->
            attach(dev)
            await("ready") { client.remoteUsb.value.phase == RemoteUsbPhase.READY }
            checkEcho(ByteArray(1000) { it.toByte() })
            assertTrue("115200", dev.controls.any { it.first == 0x4003 && it.second == 0x001A shl 16 })
        }
    }

    @Test
    fun printerReceivesRawData() {
        val got = java.io.ByteArrayOutputStream()
        FakeUsbDevice(
            0x04B8, 0x0202, config(iface(0, 7, 1, 2, 2), endpoint(1, 2, 64), endpoint(0x82, 2, 64)),
            onOut = { _, data -> synchronized(got) { got.write(data) } }
        ).use { dev ->
            attach(dev)
            await("ready") { client.remoteUsb.value.phase == RemoteUsbPhase.READY }
            val job = ByteArray(20000) { it.toByte() }
            Socket("127.0.0.1", client.remoteUsb.value.printerPort!!).use { it.getOutputStream().write(job) }
            await("whole job") { synchronized(got) { got.size() } == job.size }
            assertArrayEquals(job, got.toByteArray())
        }
    }

    @Test
    fun xboxControllerIsStartedAndDecoded() {
        val started = AtomicInteger()
        FakeUsbDevice(
            0x045E, 0x0B12, config(iface(0, 255, 0x47, 0xD0, 2), endpoint(2, 3, 64), endpoint(0x82, 3, 64)),
            onOut = { _, data -> if (data[0].toInt() == 5) started.incrementAndGet() }
        ).use { dev ->
            attach(dev)
            await("start packets") { started.get() == 2 }
            val report = bytes(0x20, 0, 1, 14, 0x10, 1, 0xFF, 3, 0, 0, 0xFF, 0x7F, 0, 0, 0, 0, 0, 0)
            dev.send(2, report)
            await("report") { client.remoteUsb.value.reports == 1L }
            val s = GamepadInputManager.gamepadState.value
            assertTrue(s.btnA && s.dpadUp && !s.btnB && s.isConnected)
            assertEquals(1f, s.leftStickX, 0.001f)
            assertEquals(1f, s.leftTrigger, 0.001f)
            client.disconnect()
            assertFalse(GamepadInputManager.gamepadState.value.isConnected)
        }
    }

    @Test
    fun divisorsMatchTheChips() {
        assertEquals(0x4138, SerialPort.ftdiDivisor(9600, false))
        assertEquals(0x001A, SerialPort.ftdiDivisor(115200, false))
        assertEquals(0, SerialPort.ftdiDivisor(3_000_000, false))
        assertEquals(0xB282, SerialPort.ch340Divisor(9600) or 0x80)
        assertEquals(0xCC83, SerialPort.ch340Divisor(115200) or 0x80)
    }
}
