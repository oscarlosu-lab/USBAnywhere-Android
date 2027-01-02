package com.usbanywhere.client.urb

import com.usbanywhere.protocol.UsbIpConstants
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class UrbResult(val status: Int, val data: ByteArray)

class UsbTransferException(val status: Int, what: String) : IOException("$what failed with status $status")

/**
 * Client side of the USB/IP data plane: sends transfers to an imported device and matches the replies.
 * The owner runs [readLoop]; every other call may come from any background coroutine.
 */
class UrbClient(
    private val input: DataInputStream,
    private val output: DataOutputStream,
    private val devId: Int,
    private val scope: CoroutineScope
) {
    private class Pending(val isIn: Boolean, val length: Int, val cont: CancellableContinuation<UrbResult>)

    private val lock = Any()
    private val writeLock = Any() // never held while reading replies, so a slow server cannot block both directions
    private val pending = HashMap<Int, Pending>()
    private val unlinks = HashMap<Int, Int>()
    private val cancelled = object : LinkedHashMap<Int, Int>() { // most data each cancelled transfer may still bring
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, Int>) = size > MAX_CANCELLED
    }
    private var sequence = 0
    private var closed = false

    suspend fun submit(
        endpoint: Int,
        isIn: Boolean,
        length: Int,
        data: ByteArray? = null,
        setup: ByteArray? = null,
        interval: Int = 0
    ): UrbResult = suspendCancellableCoroutine { cont ->
        require(length in 0..UsbIpConstants.MAX_TRANSFER_BUFFER_LENGTH) { "Invalid transfer length $length" }
        require(isIn || length == (data?.size ?: 0)) { "OUT length does not match its data" }
        var seq = 0
        try {
            synchronized(writeLock) {
                synchronized(lock) {
                    if (closed) throw IOException("USB/IP connection closed")
                    seq = ++sequence
                    pending[seq] = Pending(isIn, length, cont)
                }
                writeHeader(UsbIpConstants.USBIP_CMD_SUBMIT, seq, if (isIn) 1 else 0, endpoint) {
                    putInt(0) // transfer flags
                    putInt(length)
                    putInt(0) // start frame
                    putInt(0) // packets: never isochronous
                    putInt(interval)
                    if (setup != null) put(setup, 0, 8)
                }
                if (!isIn && data != null) output.write(data)
                output.flush()
            }
        } catch (e: IOException) {
            synchronized(lock) { pending.remove(seq) }
            if (cont.isActive) cont.resumeWithException(e)
            return@suspendCancellableCoroutine
        }
        // Registered after the submit is on the wire, so the unlink can never overtake it.
        cont.invokeOnCancellation { scope.launch { unlink(seq) } }
    }

    suspend fun control(
        requestType: Int,
        request: Int,
        value: Int,
        index: Int,
        data: ByteArray? = null,
        length: Int = data?.size ?: 0,
        timeoutMs: Long = CONTROL_TIMEOUT_MS
    ): ByteArray {
        val setup = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
            .put(requestType.toByte()).put(request.toByte())
            .putShort(value.toShort()).putShort(index.toShort()).putShort(length.toShort()).array()
        val isIn = requestType and 0x80 != 0
        val res = withTimeoutOrNull(timeoutMs) { submit(0, isIn, length, if (isIn) null else data, setup) }
            ?: throw UsbTransferException(ETIMEDOUT, "Control request 0x${request.toString(16)}")
        if (res.status != 0) throw UsbTransferException(res.status, "Control request 0x${request.toString(16)}")
        return res.data
    }

    suspend fun bulkOut(endpoint: Int, data: ByteArray, interval: Int = 0) {
        val res = submit(endpoint and 0x0F, false, data.size, data, interval = interval)
        if (res.status == UsbIpConstants.EPIPE) clearHalt(endpoint)
        if (res.status != 0) throw UsbTransferException(res.status, "OUT transfer")
    }

    suspend fun clearHalt(endpointAddress: Int) {
        try {
            control(0x02, 0x01, 0, endpointAddress)
        } catch (_: UsbTransferException) {
        }
    }

    /** Keeps [depth] IN transfers queued and delivers the data in order, until the device goes away. */
    suspend fun readStream(
        endpointAddress: Int,
        length: Int,
        depth: Int,
        interval: Int = 0,
        onData: suspend (ByteArray) -> Unit
    ): Unit = coroutineScope {
        val queue = ArrayDeque<Deferred<UrbResult>>()
        var errors = 0
        while (true) {
            // UNDISPATCHED keeps the submission order equal to the queue order.
            while (queue.size < depth) queue.addLast(
                async(start = CoroutineStart.UNDISPATCHED) {
                    submit(endpointAddress and 0x0F, true, length, interval = interval)
                }
            )
            val res = queue.removeFirst().await()
            if (res.data.isNotEmpty()) onData(res.data)
            when (res.status) {
                0 -> errors = 0
                UsbIpConstants.ENODEV, UsbIpConstants.ESHUTDOWN -> throw UsbTransferException(res.status, "IN transfer")
                else -> {
                    if (++errors > MAX_CONSECUTIVE_ERRORS) throw UsbTransferException(res.status, "IN transfer")
                    if (res.status == UsbIpConstants.EPIPE) clearHalt(endpointAddress) else delay(20L * errors)
                }
            }
        }
    }

    /** Blocks reading replies. Returns when the server closes the connection; throws if the stream is corrupt. */
    fun readLoop() {
        try {
            val rest = ByteArray(HEADER_SIZE - 4)
            while (true) {
                val command = try { input.readInt() } catch (_: EOFException) { return }
                input.readFully(rest)
                val h = ByteBuffer.wrap(rest)
                val seq = h.getInt(0)
                val status = h.getInt(16)
                when (command) {
                    UsbIpConstants.USBIP_RET_SUBMIT -> {
                        val actual = h.getInt(20)
                        val p = synchronized(lock) { pending[seq] }
                        if (p == null) {
                            // Some servers still answer a cancelled transfer after confirming the cancellation.
                            val most = synchronized(lock) { cancelled.remove(seq) }
                            if (actual == 0 || most == 0) continue
                            if (most == null || actual !in 0..most) throw IOException("Reply to unknown transfer $seq")
                            input.readFully(ByteArray(actual))
                            continue
                        }
                        if (actual !in 0..p.length) throw IOException("Invalid reply length $actual of ${p.length}")
                        val data = if (p.isIn && actual > 0) ByteArray(actual).also { input.readFully(it) } else EMPTY
                        synchronized(lock) { pending.remove(seq) }
                        p.cont.resume(UrbResult(status, data))
                    }
                    UsbIpConstants.USBIP_RET_UNLINK -> synchronized(lock) {
                        unlinks.remove(seq)?.let { victim ->
                            pending.remove(victim)?.let { cancelled[victim] = if (it.isIn) it.length else 0 }
                        }
                    }
                    else -> throw IOException("Unexpected USB/IP reply 0x${command.toString(16)}")
                }
            }
        } finally {
            close()
        }
    }

    /** Fails everything in flight. The socket belongs to the caller. */
    fun close() {
        val orphans = synchronized(lock) {
            closed = true
            unlinks.clear()
            cancelled.clear()
            pending.values.toList().also { pending.clear() }
        }
        orphans.forEach { if (it.cont.isActive) it.cont.resumeWithException(IOException("USB/IP connection closed")) }
    }

    private fun unlink(victim: Int) {
        synchronized(writeLock) {
            val seq = synchronized(lock) {
                if (closed || victim !in pending) return
                (++sequence).also { unlinks[it] = victim }
            }
            try {
                writeHeader(UsbIpConstants.USBIP_CMD_UNLINK, seq, 0, 0) { putInt(victim) }
                output.flush()
            } catch (_: IOException) {
            }
        }
    }

    private inline fun writeHeader(command: Int, seq: Int, direction: Int, endpoint: Int, fill: ByteBuffer.() -> Unit) {
        val b = ByteBuffer.allocate(HEADER_SIZE)
        b.putInt(command).putInt(seq).putInt(devId).putInt(direction).putInt(endpoint)
        b.fill()
        output.write(b.array())
    }

    companion object {
        private const val HEADER_SIZE = 48
        private const val ETIMEDOUT = -110
        private const val CONTROL_TIMEOUT_MS = 5000L
        private const val MAX_CONSECUTIVE_ERRORS = 10
        private const val MAX_CANCELLED = 64
        private val EMPTY = ByteArray(0)
    }
}
