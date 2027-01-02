package com.usbanywhere.client

import com.usbanywhere.BuildConfig
import com.usbanywhere.data.TunnelState
import com.usbanywhere.protocol.UsbIpConstants
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.Collections
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

class UsbIpClientPresenceTest {

    private class FakeControlServer(
        private val reply: String? = "{\"status\":\"OK\",\"requests\":[]}\n",
        private val hangWithoutReply: Boolean = false
    ) : AutoCloseable {
        val server = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
        val port: Int get() = server.localPort
        val commands: MutableList<String> = Collections.synchronizedList(mutableListOf())
        private val running = AtomicBoolean(true)
        private val acceptThread = thread(isDaemon = true, name = "fake-ctrl-$port") {
            while (running.get()) {
                try {
                    val sock = server.accept()
                    thread(isDaemon = true) {
                        sock.use {
                            try {
                                it.soTimeout = 1500
                                val line = it.getInputStream().bufferedReader(Charsets.UTF_8).readLine()
                                if (line != null) commands.add(line)
                                if (hangWithoutReply) {
                                    Thread.sleep(2000)
                                } else if (reply != null) {
                                    it.getOutputStream().write(reply.toByteArray(Charsets.UTF_8))
                                    it.getOutputStream().flush()
                                }
                            } catch (_: Exception) {
                            }
                        }
                    }
                } catch (_: SocketException) {
                    break
                }
            }
        }

        override fun close() {
            running.set(false)
            try { server.close() } catch (_: Exception) {}
            acceptThread.join(1000)
        }
    }

    private class FakeUsbIpServer : AutoCloseable {
        val server = ServerSocket(0, 10, InetAddress.getLoopbackAddress())
        val port: Int get() = server.localPort
        private val running = AtomicBoolean(true)
        private val clientSockets = CopyOnWriteArrayList<Socket>()
        private val acceptThread = thread(isDaemon = true, name = "fake-usbip-$port") {
            while (running.get()) {
                try {
                    val sock = server.accept()
                    clientSockets.add(sock)
                    thread(isDaemon = true) {
                        try {
                            val input = DataInputStream(sock.getInputStream())
                            val output = DataOutputStream(sock.getOutputStream())
                            input.readShort() // version
                            val opcode = input.readShort()
                            input.readInt() // status
                            if (opcode == UsbIpConstants.OP_REQ_IMPORT) {
                                val busIdBytes = ByteArray(UsbIpConstants.SYSFS_BUSID_SIZE)
                                input.readFully(busIdBytes)
                                val busId = String(busIdBytes, Charsets.US_ASCII).trimEnd('\u0000')
                                output.writeShort(UsbIpConstants.USBIP_VERSION)
                                output.writeShort(UsbIpConstants.OP_REP_IMPORT.toInt())
                                output.writeInt(UsbIpConstants.USBIP_STATUS_OK)
                                val path = ByteArray(UsbIpConstants.SYSFS_PATH_MAX)
                                val pathSrc = "/sys/devices/fake/$busId".toByteArray(Charsets.US_ASCII)
                                System.arraycopy(pathSrc, 0, path, 0, pathSrc.size)
                                output.write(path)
                                val retBus = ByteArray(UsbIpConstants.SYSFS_BUSID_SIZE)
                                val retBusSrc = busId.toByteArray(Charsets.US_ASCII)
                                System.arraycopy(retBusSrc, 0, retBus, 0, retBusSrc.size)
                                output.write(retBus)
                                output.writeInt(1) // busNum
                                output.writeInt(2) // devNum
                                output.writeInt(3) // speed
                                output.writeShort(0x1234) // vid
                                output.writeShort(0x5678) // pid
                                output.writeShort(0x0100) // bcdDevice
                                output.writeByte(0) // class
                                output.writeByte(0) // subclass
                                output.writeByte(0) // protocol
                                output.writeByte(1) // configValue
                                output.writeByte(1) // numConfigs
                                output.writeByte(1) // numInterfaces
                                output.flush()
                                // Keep socket open until test closes it or client disconnects.
                                while (running.get() && !sock.isClosed) {
                                    if (sock.getInputStream().read() < 0) break
                                }
                            }
                        } catch (_: Exception) {
                        } finally {
                            try { sock.close() } catch (_: Exception) {}
                        }
                    }
                } catch (_: SocketException) {
                    break
                }
            }
        }

        fun dropClients() {
            for (sock in clientSockets) {
                try { sock.close() } catch (_: Exception) {}
            }
        }

        override fun close() {
            running.set(false)
            dropClients()
            try { server.close() } catch (_: Exception) {}
            acceptThread.join(1000)
        }
    }

    private fun awaitCondition(timeoutMs: Long = 3000L, predicate: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (predicate()) return true
            Thread.sleep(20)
        }
        return predicate()
    }

    @Test
    fun isLocalTunnel_onlyTrueForLoopbackWithNonDefaultPort() {
        assertTrue(UsbIpClient.isLocalTunnel("127.0.0.1", 13240))
        assertTrue(UsbIpClient.isLocalTunnel("localhost", 13240))
        assertTrue(UsbIpClient.isLocalTunnel("[::1]", 13240))
        assertTrue(UsbIpClient.isLocalTunnel("::1", 13240))
        assertFalse(UsbIpClient.isLocalTunnel("127.0.0.1", UsbIpConstants.DEFAULT_PORT))
        assertFalse(UsbIpClient.isLocalTunnel("localhost", UsbIpConstants.DEFAULT_PORT))
        assertFalse(UsbIpClient.isLocalTunnel("198.51.100.10", 13240))
        assertFalse(UsbIpClient.isLocalTunnel("", 13240))
    }

    @Test
    fun sanitizeClientName_stripsNewlinesCapsLengthAndFallsBack() {
        assertEquals("SM-N986B", UsbIpClient.sanitizeClientName(" SM-N986B "))
        assertEquals("SM N986B test", UsbIpClient.sanitizeClientName("SM\r\nN986B\ntest"))
        assertEquals("Android", UsbIpClient.sanitizeClientName(null))
        assertEquals("Android", UsbIpClient.sanitizeClientName("  \r\n "))
        val capped = UsbIpClient.sanitizeClientName("A".repeat(80))
        assertEquals(64, capped.length)
    }

    @Test
    fun attachRemoteDevice_sendsPeriodicPollRequestsAndStopsOnDisconnect() {
        FakeControlServer().use { ctrl ->
            FakeUsbIpServer().use { usbip ->
                val client = UsbIpClient(
                    controlPort = ctrl.port,
                    presenceIntervalMs = 80L,
                    clientNameProvider = { "SM-N986B" },
                    controlTimeoutMs = 500,
                    localTunnelDetector = { _, _ -> false }
                )
                try {
                    val ok = runBlocking {
                        client.attachRemoteDevice(
                            host = "127.0.0.1",
                            port = usbip.port,
                            busId = "1-9",
                            onAttached = {},
                            onUnexpectedDisconnect = {}
                        )
                    }
                    assertTrue(ok)
                    assertTrue(awaitCondition(2000L) {
                        ctrl.commands.count { it == "POLL_REQUESTS SM-N986B" } >= 2
                    })
                    assertTrue(ctrl.commands.contains("BIND 1-9"))

                    client.disconnect()
                    assertTrue(awaitCondition(2000L) { ctrl.commands.contains("UNBIND 1-9") })
                    val countAfterDisconnect = ctrl.commands.count { it.startsWith("POLL_REQUESTS") }
                    Thread.sleep(300)
                    assertEquals(countAfterDisconnect, ctrl.commands.count { it.startsWith("POLL_REQUESTS") })
                } finally {
                    client.disconnect()
                }
            }
        }
    }

    @Test
    fun attachRemoteDevice_onLocalTunnelNeverSendsControlCommands() {
        FakeControlServer().use { ctrl ->
            FakeUsbIpServer().use { usbip ->
                val client = UsbIpClient(
                    controlPort = ctrl.port,
                    presenceIntervalMs = 60L,
                    clientNameProvider = { "SM-N986B" },
                    controlTimeoutMs = 500
                )
                try {
                    val ok = runBlocking {
                        client.attachRemoteDevice(
                            host = "127.0.0.1",
                            port = usbip.port,
                            busId = "1-9",
                            onAttached = {},
                            onUnexpectedDisconnect = {}
                        )
                    }
                    assertTrue(ok)
                    Thread.sleep(250)
                    client.disconnect()
                    Thread.sleep(150)
                    assertTrue("Expected no control commands on local tunnel, got ${ctrl.commands}", ctrl.commands.isEmpty())
                } finally {
                    client.disconnect()
                }
            }
        }
    }

    @Test
    fun attachRemoteDevice_unresponsiveControlServerDoesNotBreakTunnel() {
        FakeControlServer(hangWithoutReply = true).use { ctrl ->
            FakeUsbIpServer().use { usbip ->
                val client = UsbIpClient(
                    controlPort = ctrl.port,
                    presenceIntervalMs = 60L,
                    clientNameProvider = { "SM-N986B" },
                    controlTimeoutMs = 150,
                    localTunnelDetector = { _, _ -> false }
                )
                try {
                    val ok = runBlocking {
                        client.attachRemoteDevice(
                            host = "127.0.0.1",
                            port = usbip.port,
                            busId = "1-9",
                            onAttached = {},
                            onUnexpectedDisconnect = {}
                        )
                    }
                    assertTrue(ok)
                    Thread.sleep(320)
                    assertTrue(client.isConnected())
                    assertEquals(TunnelState.ACTIVE, client.tunnelState.value)
                    client.disconnect()
                    assertEquals(TunnelState.DISCONNECTED, client.tunnelState.value)
                } finally {
                    client.disconnect()
                }
            }
        }
    }

    @Test
    fun unexpectedRemoteDisconnect_stopsPresenceHeartbeat() {
        FakeControlServer().use { ctrl ->
            FakeUsbIpServer().use { usbip ->
                val unexpected = AtomicBoolean(false)
                val lastError = AtomicReference<String?>(null)
                val client = UsbIpClient(
                    controlPort = ctrl.port,
                    presenceIntervalMs = 70L,
                    clientNameProvider = { "SM-N986B" },
                    controlTimeoutMs = 500,
                    localTunnelDetector = { _, _ -> false }
                )
                try {
                    val ok = runBlocking {
                        client.attachRemoteDevice(
                            host = "127.0.0.1",
                            port = usbip.port,
                            busId = "1-9",
                            onAttached = {},
                            onUnexpectedDisconnect = {
                                unexpected.set(true)
                                lastError.set(client.lastError)
                            }
                        )
                    }
                    assertTrue(ok)
                    assertTrue(awaitCondition(2000L) {
                        ctrl.commands.count { it == "POLL_REQUESTS SM-N986B" } >= 2
                    })
                    usbip.dropClients()
                    assertTrue(awaitCondition(2000L) { unexpected.get() })
                    val countAfterDrop = ctrl.commands.count { it.startsWith("POLL_REQUESTS") }
                    Thread.sleep(300)
                    assertEquals(countAfterDrop, ctrl.commands.count { it.startsWith("POLL_REQUESTS") })
                } finally {
                    client.disconnect()
                }
            }
        }
    }

    @Test
    fun reconnectToAnotherDevice_keepsPresenceHeartbeatRunning() {
        FakeControlServer().use { ctrl ->
            FakeUsbIpServer().use { usbip ->
                val client = UsbIpClient(
                    controlPort = ctrl.port,
                    presenceIntervalMs = 70L,
                    clientNameProvider = { "SM-N986B" },
                    controlTimeoutMs = 500,
                    localTunnelDetector = { _, _ -> false }
                )
                try {
                    val firstOk = runBlocking {
                        client.attachRemoteDevice(
                            host = "127.0.0.1",
                            port = usbip.port,
                            busId = "1-9",
                            onAttached = {},
                            onUnexpectedDisconnect = {}
                        )
                    }
                    assertTrue(firstOk)
                    assertTrue(awaitCondition(2000L) {
                        ctrl.commands.count { it == "POLL_REQUESTS SM-N986B" } >= 1
                    })

                    // Reattach immediately to another busId: the old monitor's finally must NOT kill the new heartbeat.
                    val secondOk = runBlocking {
                        client.attachRemoteDevice(
                            host = "127.0.0.1",
                            port = usbip.port,
                            busId = "1-10",
                            onAttached = {},
                            onUnexpectedDisconnect = {}
                        )
                    }
                    assertTrue(secondOk)
                    assertTrue(awaitCondition(2000L) { ctrl.commands.contains("BIND 1-10") })
                    val countRightAfterReconnect = ctrl.commands.count { it == "POLL_REQUESTS SM-N986B" }
                    assertTrue(awaitCondition(2000L) {
                        ctrl.commands.count { it == "POLL_REQUESTS SM-N986B" } >= countRightAfterReconnect + 3
                    })

                    client.disconnect()
                    assertTrue(awaitCondition(2000L) { ctrl.commands.contains("UNBIND 1-10") })
                    val countAfterDisconnect = ctrl.commands.count { it.startsWith("POLL_REQUESTS") }
                    Thread.sleep(300)
                    assertEquals(countAfterDisconnect, ctrl.commands.count { it.startsWith("POLL_REQUESTS") })
                } finally {
                    client.disconnect()
                }
            }
        }
    }

    @Test
    fun buildConfigVersionName_isNonBlank() {
        assertTrue(BuildConfig.VERSION_NAME.isNotBlank())
    }
}
