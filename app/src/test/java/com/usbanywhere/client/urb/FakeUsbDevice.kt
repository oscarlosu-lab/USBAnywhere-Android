package com.usbanywhere.client.urb

import com.usbanywhere.protocol.UsbIpConstants
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

internal fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

/** USB/IP server with one simulated device. Replies like the Linux kernel: devid, direction and endpoint are zero. */
internal class FakeUsbDevice(
    private val vendorId: Int,
    private val productId: Int,
    private val config: ByteArray,
    private val bcdDevice: Int = 0x0100,
    private val reportDescriptor: ByteArray = ByteArray(0),
    private val onOut: FakeUsbDevice.(endpoint: Int, data: ByteArray) -> Unit = { _, _ -> }
) : AutoCloseable {
    private class Waiting(val seq: Int, val endpoint: Int, val length: Int)

    private val server = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
    val port: Int get() = server.localPort
    val controls = CopyOnWriteArrayList<Triple<Int, Int, ByteArray>>() // type<<8|request, value<<16|index, data
    val unlinked = CopyOnWriteArrayList<Int>()
    val devIds = CopyOnWriteArrayList<Int>()
    private val waiting = ArrayList<Waiting>()
    private val queued = ArrayDeque<Pair<Int, ByteArray>>()
    private var output: DataOutputStream? = null
    @Volatile private var socket: Socket? = null

    init {
        thread(isDaemon = true) {
            try {
                while (true) serve(server.accept().also { socket = it })
            } catch (_: Exception) {
            }
        }
    }

    fun send(endpoint: Int, data: ByteArray) = synchronized(waiting) {
        queued.addLast(endpoint to data)
        pump()
    }

    val waitingTransfers get() = synchronized(waiting) { waiting.size }

    fun drop() {
        socket?.close()
    }

    override fun close() {
        server.close()
        socket?.close()
    }

    private fun pump() {
        while (true) {
            val next = queued.firstOrNull() ?: return
            val w = waiting.firstOrNull { it.endpoint == next.first } ?: return
            waiting.remove(w)
            queued.removeFirst()
            retSubmit(w.seq, 0, next.second.size, next.second)
        }
    }

    private fun retSubmit(seq: Int, status: Int, actual: Int, data: ByteArray) = synchronized(waiting) {
        val b = ByteBuffer.allocate(48).putInt(UsbIpConstants.USBIP_RET_SUBMIT).putInt(seq)
        b.putInt(20, status).putInt(24, actual)
        output?.apply { write(b.array()); write(data); flush() }
    }

    private fun serve(sock: Socket) {
        val input = DataInputStream(sock.getInputStream().buffered())
        val out = DataOutputStream(sock.getOutputStream().buffered())
        input.readShort()
        val op = input.readShort()
        input.readInt()
        if (op != UsbIpConstants.OP_REQ_IMPORT) return sock.close()
        val bus = ByteArray(32).also { input.readFully(it) }
        val rep = ByteArrayOutputStream()
        DataOutputStream(rep).apply {
            writeShort(UsbIpConstants.USBIP_VERSION.toInt()); writeShort(UsbIpConstants.OP_REP_IMPORT.toInt()); writeInt(0)
            write(ByteArray(256)); write(bus)
            writeInt(3); writeInt(7); writeInt(3)
            writeShort(vendorId); writeShort(productId); writeShort(bcdDevice)
            write(byteArrayOf(0, 0, 0, 1, 1, 1))
        }
        out.write(rep.toByteArray())
        out.flush()
        output = out
        while (true) {
            val h = ByteArray(48)
            try { input.readFully(h) } catch (_: Exception) { return }
            val b = ByteBuffer.wrap(h)
            val seq = b.getInt(4)
            devIds.addIfAbsent(b.getInt(8))
            if (b.getInt(0) == UsbIpConstants.USBIP_CMD_UNLINK) {
                val victim = b.getInt(20)
                synchronized(waiting) {
                    unlinked += victim
                    val found = waiting.removeIf { it.seq == victim }
                    val r = ByteBuffer.allocate(48).putInt(UsbIpConstants.USBIP_RET_UNLINK).putInt(seq)
                    r.putInt(20, if (found) -104 else 0)
                    out.write(r.array()); out.flush()
                }
                continue
            }
            val isIn = b.getInt(12) == 1
            val ep = b.getInt(16)
            val length = b.getInt(24)
            val data = if (isIn) ByteArray(0) else ByteArray(length).also { input.readFully(it) }
            if (ep == 0) {
                val s = h.copyOfRange(40, 48)
                fun u(i: Int) = s[i].toInt() and 0xFF
                val typeRequest = (u(0) shl 8) or u(1)
                val value = u(2) or (u(3) shl 8)
                controls += Triple(typeRequest, (value shl 16) or u(4) or (u(5) shl 8), data)
                when {
                    typeRequest == 0x8006 && value == 0x0200 -> config.copyOf(minOf(length, config.size)).let { retSubmit(seq, 0, it.size, it) }
                    typeRequest == 0x8106 && value == 0x2200 -> retSubmit(seq, 0, reportDescriptor.size, reportDescriptor)
                    typeRequest == 0x210A -> retSubmit(seq, -32, 0, ByteArray(0)) // SET_IDLE is optional
                    isIn -> retSubmit(seq, 0, length, ByteArray(length))
                    else -> retSubmit(seq, 0, length, ByteArray(0))
                }
            } else if (isIn) {
                synchronized(waiting) { waiting += Waiting(seq, ep, length); pump() }
            } else {
                retSubmit(seq, 0, length, ByteArray(0))
                onOut(ep, data)
            }
        }
    }

    companion object {
        fun config(vararg parts: ByteArray): ByteArray {
            val body = parts.fold(ByteArray(0)) { a, p -> a + p }
            val total = 9 + body.size
            return bytes(9, 2, total and 0xFF, total shr 8, 1, 1, 0, 0x80, 50) + body
        }

        fun iface(number: Int, cls: Int, sub: Int, proto: Int, endpoints: Int) = bytes(9, 4, number, 0, endpoints, cls, sub, proto, 0)
        fun endpoint(address: Int, type: Int, size: Int) = bytes(7, 5, address, type, size and 0xFF, size shr 8, 4)
        fun hid(reportLength: Int) = bytes(9, 0x21, 0x11, 1, 0, 1, 0x22, reportLength and 0xFF, reportLength shr 8)
    }
}
