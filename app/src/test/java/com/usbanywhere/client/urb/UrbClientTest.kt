package com.usbanywhere.client.urb

import com.usbanywhere.protocol.UsbIpConstants
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import kotlin.concurrent.thread

class UrbClientTest {
    private fun reply(command: Int, seq: Int, actual: Int = 0, data: ByteArray = ByteArray(0)) =
        ByteBuffer.allocate(48 + data.size).putInt(command).putInt(seq).putInt(24, actual).apply {
            position(48)
            put(data)
        }.array()

    private fun withServer(block: suspend (UrbClient, DataInputStream, DataOutputStream, () -> Throwable?) -> Unit) {
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            Socket(server.inetAddress, server.localPort).use { c ->
                server.accept().use { s ->
                    val scope = CoroutineScope(Dispatchers.IO)
                    val urbs = UrbClient(DataInputStream(c.getInputStream()), DataOutputStream(c.getOutputStream()), 1, scope)
                    var failure: Throwable? = null
                    val reader = thread(isDaemon = true) { try { urbs.readLoop() } catch (e: IOException) { failure = e } }
                    runBlocking {
                        withTimeout(10_000) {
                            block(urbs, DataInputStream(s.getInputStream()), DataOutputStream(s.getOutputStream())) {
                                reader.join(3000)
                                failure
                            }
                        }
                    }
                    scope.cancel()
                }
            }
        }
    }

    private fun DataInputStream.command() = ByteArray(48).also { readFully(it) }.let(ByteBuffer::wrap)

    @Test
    fun dataOfACancelledTransferIsSkipped() = withServer { urbs, input, output, _ ->
        assertNull(withTimeoutOrNull(100) { urbs.submit(1, true, 8) })
        val submit = input.command()
        val unlink = input.command()
        assertTrue(unlink.getInt(0) == UsbIpConstants.USBIP_CMD_UNLINK && unlink.getInt(20) == submit.getInt(4))
        output.write(reply(UsbIpConstants.USBIP_RET_UNLINK, unlink.getInt(4)))
        output.write(reply(UsbIpConstants.USBIP_RET_SUBMIT, submit.getInt(4), 4, ByteArray(4) { 9 }))
        val answer = thread(isDaemon = true) {
            output.write(reply(UsbIpConstants.USBIP_RET_SUBMIT, input.command().getInt(4), 2, byteArrayOf(1, 2)))
        }
        assertArrayEquals(byteArrayOf(1, 2), urbs.submit(1, true, 8).data)
        answer.join()
    }

    @Test
    fun dataNobodyAskedForEndsTheSession() = withServer { _, _, output, failure ->
        output.write(reply(UsbIpConstants.USBIP_RET_SUBMIT, 77, 4, ByteArray(4)))
        assertTrue(failure() is IOException)
    }
}
