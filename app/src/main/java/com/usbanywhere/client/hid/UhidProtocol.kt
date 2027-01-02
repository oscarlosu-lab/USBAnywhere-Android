package com.usbanywhere.client.hid

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Events of the Linux /dev/uhid interface (linux/uhid.h, packed, native byte order). */
object UhidProtocol {
    const val DESTROY = 1
    const val OUTPUT = 6
    const val GET_REPORT = 9
    const val GET_REPORT_REPLY = 10
    const val CREATE2 = 11
    const val INPUT2 = 12
    const val SET_REPORT = 13
    const val SET_REPORT_REPLY = 14

    const val BUS_USB = 3
    const val BUS_VIRTUAL = 6

    const val DATA_MAX = 4096
    const val EVENT_MAX = 4 + 128 + 64 + 64 + 2 + 2 + 16 + DATA_MAX
    val FROM_APP = setOf(DESTROY, CREATE2, INPUT2, GET_REPORT_REPLY, SET_REPORT_REPLY)

    const val VERSION = 1
    const val NONCE_SIZE = 32
    /** Written by the helper in a folder where only the shell and root can write; any app can read it. */
    fun infoFile(uid: Int) = "/data/local/tmp/usbanywhere-input-$uid"

    /** User ID that owns the client end of a loopback connection according to /proc/net/tcp, or null. */
    fun ownerUid(table: Sequence<String>, clientPort: Int, serverPort: Int): Int? = table.mapNotNull { line ->
        val f = line.trim().split(Regex("\\s+"))
        fun port(column: Int) = f.getOrNull(column)?.substringAfterLast(':', "")?.toIntOrNull(16)
        if (port(1) == clientPort && port(2) == serverPort) f.getOrNull(7)?.toIntOrNull() else null
    }.distinct().singleOrNull()

    private fun event(type: Int, size: Int) = ByteBuffer.allocate(4 + size).order(ByteOrder.LITTLE_ENDIAN).putInt(type)

    fun create(
        name: String, busId: String, vendor: Int, product: Int, version: Int, descriptor: ByteArray, bus: Int = BUS_USB
    ): ByteArray {
        require(descriptor.size in 1..DATA_MAX) { "Invalid report descriptor" }
        fun text(s: String, size: Int) = s.toByteArray(Charsets.UTF_8).let { it.copyOf(minOf(it.size, size - 1)).copyOf(size) }
        return event(CREATE2, EVENT_MAX - 4)
            .put(text(name, 128)).put(text("usbanywhere/$busId", 64)).put(ByteArray(64))
            .putShort(descriptor.size.toShort()).putShort(bus.toShort())
            .putInt(vendor).putInt(product).putInt(version).putInt(0)
            .put(descriptor).array()
    }

    fun input(report: ByteArray): ByteArray =
        event(INPUT2, 2 + report.size).putShort(report.size.toShort()).put(report).array()

    fun getReportReply(id: Int, error: Int, data: ByteArray): ByteArray =
        event(GET_REPORT_REPLY, 8 + data.size).putInt(id).putShort(error.toShort()).putShort(data.size.toShort()).put(data).array()

    fun setReportReply(id: Int, error: Int): ByteArray =
        event(SET_REPORT_REPLY, 6).putInt(id).putShort(error.toShort()).array()

    /** What the system asks of the device. [type] uses the USB numbering: 1 input, 2 output, 3 feature. */
    class Request(val kind: Int, val id: Int, val reportId: Int, val type: Int, val data: ByteArray)

    fun parseRequest(raw: ByteArray): Request? {
        if (raw.size < 4) return null
        val b = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        fun usbType(t: Int) = when (t) { 0 -> 3; 1 -> 2; else -> 1 }
        return when (b.int) {
            OUTPUT -> {
                if (raw.size < 4 + DATA_MAX + 3) return null
                val size = (b.getShort(4 + DATA_MAX).toInt() and 0xFFFF).coerceAtMost(DATA_MAX)
                val data = raw.copyOfRange(4, 4 + size)
                Request(OUTPUT, 0, data.firstOrNull()?.toInt()?.and(0xFF) ?: 0, usbType(raw[4 + DATA_MAX + 2].toInt()), data)
            }
            GET_REPORT -> {
                if (raw.size < 10) return null
                Request(GET_REPORT, b.int, raw[8].toInt() and 0xFF, usbType(raw[9].toInt()), ByteArray(0))
            }
            SET_REPORT -> {
                if (raw.size < 12) return null
                val size = (b.getShort(10).toInt() and 0xFFFF).coerceAtMost(raw.size - 12)
                Request(SET_REPORT, b.int, raw[8].toInt() and 0xFF, usbType(raw[9].toInt()), raw.copyOfRange(12, 12 + size))
            }
            else -> null
        }
    }
}
