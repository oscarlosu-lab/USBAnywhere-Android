package com.usbanywhere.gaming.dualsense

import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicLong

/**
 * Low-latency sliding jitter buffer for isochronous USB audio and DualSense haptic rumble streams.
 * Prevents audio buffer underflows (the primary cause of DualSense haptic crackles over Wi-Fi)
 * while maintaining a tight, esports-grade sub-5ms delay window.
 */
class IsochronousJitterBuffer(
    val targetQueueDepth: Int = 4,
    val maxQueueDepth: Int = 16,
    val primeDepth: Int = 0
) {
    private var primed = primeDepth <= 0

    companion object {
        /** Apply a linear PCM 16-bit LE fade-in ramp to suppress clicks/static on stream start. */
        fun applyFadeInPcm16(pcmBytes: ByteArray, fadeFrames: Int = 64, channels: Int = 2): ByteArray {
            if (pcmBytes.size < 2 || fadeFrames <= 0 || channels <= 0) return pcmBytes
            val out = pcmBytes.copyOf()
            val frameBytes = channels * 2
            val totalFrames = minOf(fadeFrames, out.size / frameBytes)
            for (frame in 0 until totalFrames) {
                val gain = frame.toFloat() / fadeFrames.toFloat()
                for (ch in 0 until channels) {
                    val idx = frame * frameBytes + ch * 2
                    val lo = out[idx].toInt() and 0xFF
                    val hi = out[idx + 1].toInt()
                    val sample = ((hi shl 8) or lo).toShort().toInt()
                    val scaled = (sample * gain).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    out[idx] = (scaled and 0xFF).toByte()
                    out[idx + 1] = ((scaled ushr 8) and 0xFF).toByte()
                }
            }
            return out
        }
    }

    data class IsoPacket(
        val sequenceNumber: Long,
        val timestampNs: Long,
        val payload: ByteArray
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is IsoPacket) return false
            return sequenceNumber == other.sequenceNumber && timestampNs == other.timestampNs
        }

        override fun hashCode(): Int {
            return sequenceNumber.hashCode()
        }
    }

    data class JitterStats(
        val totalEnqueued: Long = 0,
        val totalDispatched: Long = 0,
        val underflowCount: Long = 0,
        val droppedStaleCount: Long = 0,
        val currentQueueDepth: Int = 0
    )

    private val queue = ConcurrentLinkedQueue<IsoPacket>()
    private val totalEnqueued = AtomicLong(0)
    private val totalDispatched = AtomicLong(0)
    private val underflowCount = AtomicLong(0)
    private val droppedStaleCount = AtomicLong(0)

    fun push(payload: ByteArray, sequenceNumber: Long = totalEnqueued.get(), timestampNs: Long = System.nanoTime()) {
        if (queue.size >= maxQueueDepth) {
            // Drop oldest packet to prevent latency runaway
            queue.poll()
            droppedStaleCount.incrementAndGet()
        }
        queue.offer(IsoPacket(sequenceNumber, timestampNs, payload))
        totalEnqueued.incrementAndGet()
    }

    fun popNext(): IsoPacket? {
        if (primeDepth > 0 && !primed) {
            if (queue.size < primeDepth) {
                underflowCount.incrementAndGet()
                return null
            }
            primed = true
        }
        val packet = queue.poll()
        if (packet == null) {
            if (primeDepth > 0) primed = false
            underflowCount.incrementAndGet()
            return null
        }
        totalDispatched.incrementAndGet()
        return packet
    }

    fun clear() {
        queue.clear()
        primed = primeDepth <= 0
    }

    fun getStats(): JitterStats {
        return JitterStats(
            totalEnqueued = totalEnqueued.get(),
            totalDispatched = totalDispatched.get(),
            underflowCount = underflowCount.get(),
            droppedStaleCount = droppedStaleCount.get(),
            currentQueueDepth = queue.size
        )
    }
}
