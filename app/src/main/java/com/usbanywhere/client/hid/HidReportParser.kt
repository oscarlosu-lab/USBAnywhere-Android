package com.usbanywhere.client.hid

import com.usbanywhere.gamepad.GamepadState

/** Understands HID report descriptors well enough to show mouse, keyboard and controller activity. */
class HidReportParser(descriptor: ByteArray) {
    private class Field(
        val reportId: Int,
        val bitOffset: Int,
        val bits: Int,
        val usage: Int, // page << 16 | id; for arrays, usage of the minimum value
        val isArray: Boolean,
        val min: Int,
        val max: Int,
        val application: Int
    )

    private val fields = mutableListOf<Field>()
    private val inputBits = HashMap<Int, Int>()
    private var outputBits = 0
    private var featureBits = 0
    private val applications = mutableSetOf<Int>()
    private var usesReportIds = false
    val hasReportIds get() = usesReportIds

    init {
        parse(descriptor)
    }

    val isMouse get() = applications.any { it == 0x10001 || it == 0x10002 }
    val isKeyboard get() = applications.any { it == 0x10006 || it == 0x10007 }
    val isGamepad get() = applications.any { it == 0x10004 || it == 0x10005 || it == 0x10008 }

    /** Longest input report in bytes, including the report ID. */
    val maxInputReport: Int
        get() = (inputBits.values.maxOrNull() ?: 0).let { (it + 7) / 8 + if (usesReportIds && it > 0) 1 else 0 }

    /**
     * What the device must receive of an output (2) or feature (3) report. Without report IDs some Android
     * versions put a zero in front of the data, which is not part of the report.
     */
    fun deviceData(type: Int, data: ByteArray): ByteArray {
        val size = ((if (type == 2) outputBits else featureBits) + 7) / 8
        val extra = !usesReportIds && size > 0 && data.size == size + 1 && data[0] == 0.toByte()
        return if (extra) data.copyOfRange(1, data.size) else data
    }

    private fun parse(d: ByteArray) {
        class Globals(
            var page: Int = 0, var min: Int = 0, var max: Int = 0,
            var size: Int = 0, var count: Int = 0, var id: Int = 0
        ) {
            fun copy() = Globals(page, min, max, size, count, id)
        }
        var g = Globals()
        val stack = ArrayDeque<Globals>()
        val usages = mutableListOf<Int>()
        var usageMin = -1
        var usageMax = -1
        val collections = ArrayDeque<Int>()
        var application = 0
        var pos = 0
        while (pos < d.size) {
            val prefix = d[pos].toInt() and 0xFF
            if (prefix == 0xFE) {
                pos += 3 + (d.getOrElse(pos + 1) { 0 }.toInt() and 0xFF)
                continue
            }
            val size = intArrayOf(0, 1, 2, 4)[prefix and 3]
            if (pos + 1 + size > d.size) break
            var raw = 0
            for (i in 0 until size) raw = raw or ((d[pos + 1 + i].toInt() and 0xFF) shl (8 * i))
            val signed = when (size) { 1 -> raw.toByte().toInt(); 2 -> raw.toShort().toInt(); else -> raw }
            pos += 1 + size
            when (prefix and 0xFC) {
                0x04 -> g.page = raw
                0x14 -> g.min = signed
                // Many descriptors write 255 as one byte, which would read as -1.
                0x24 -> g.max = if (signed < g.min) raw else signed
                0x74 -> g.size = raw.coerceIn(0, 32)
                0x84 -> { g.id = raw and 0xFF; usesReportIds = true }
                0x94 -> g.count = raw.coerceIn(0, MAX_FIELDS)
                0xA4 -> if (stack.size < 16) stack.addLast(g.copy())
                0xB4 -> stack.removeLastOrNull()?.let { g = it }
                0x08 -> if (usages.size < MAX_FIELDS) usages += if (size == 4) raw else (g.page shl 16) or raw
                0x18 -> usageMin = if (size == 4) raw else (g.page shl 16) or raw
                0x28 -> usageMax = if (size == 4) raw else (g.page shl 16) or raw
                0xA0 -> {
                    collections.addLast(raw)
                    if (raw == 1) {
                        application = usages.firstOrNull() ?: 0
                        applications += application
                    }
                }
                0xC0 -> collections.removeLastOrNull()
                0x90 -> outputBits = (outputBits + g.size * g.count).coerceAtMost(MAX_REPORT_BITS)
                0xB0 -> featureBits = (featureBits + g.size * g.count).coerceAtMost(MAX_REPORT_BITS)
                0x80 -> {
                    val base = inputBits[g.id] ?: 0
                    if (raw and 1 == 0) for (i in 0 until g.count) {
                        if (fields.size >= MAX_FIELDS) break
                        val isArray = raw and 2 == 0
                        val usage = when {
                            isArray -> if (usageMin >= 0) usageMin else usages.firstOrNull() ?: 0
                            usageMin >= 0 && usages.isEmpty() -> minOf(usageMin + i, maxOf(usageMin, usageMax))
                            else -> usages.getOrNull(i) ?: usages.lastOrNull() ?: 0
                        }
                        fields += Field(g.id, base + i * g.size, g.size, usage, isArray, g.min, g.max, application)
                    }
                    inputBits[g.id] = (base + g.size * g.count).coerceAtMost(MAX_REPORT_BITS)
                }
            }
            if (prefix and 0x0C == 0) {
                usages.clear(); usageMin = -1; usageMax = -1
            }
        }
    }

    private inline fun forEachValue(report: ByteArray, action: (Field, Int) -> Unit) {
        if (report.isEmpty()) return
        val id = if (usesReportIds) report[0].toInt() and 0xFF else 0
        val start = if (usesReportIds) 8 else 0
        for (f in fields) {
            if (f.reportId != id || f.bits == 0) continue
            val from = start + f.bitOffset
            if (from + f.bits > report.size * 8) continue
            var v = 0L
            for (b in 0 until f.bits) {
                val bit = from + b
                if (report[bit shr 3].toInt() shr (bit and 7) and 1 != 0) v = v or (1L shl b)
            }
            if (f.min < 0 && f.bits < 32 && v and (1L shl (f.bits - 1)) != 0L) v -= 1L shl f.bits
            action(f, v.toInt())
        }
    }

    class MouseMove(val dx: Int, val dy: Int, val wheel: Int, val buttons: Int)

    fun mouse(report: ByteArray): MouseMove? {
        var dx = 0; var dy = 0; var wheel = 0; var buttons = 0; var seen = false
        forEachValue(report) { f, v ->
            if (f.application == 0x10002 || f.application == 0x10001) when {
                f.usage == 0x10030 -> { dx = v; seen = true }
                f.usage == 0x10031 -> { dy = v; seen = true }
                f.usage == 0x10038 -> { wheel = v; seen = true }
                f.usage shr 16 == 9 -> { seen = true; if (v != 0) buttons = buttons or (1 shl ((f.usage and 0xFFFF) - 1).coerceIn(0, 31)) }
            }
        }
        return if (seen) MouseMove(dx, dy, wheel, buttons) else null
    }

    /** HID usages (page 7) of the keys held down, or null when the report carries no keys. */
    fun keys(report: ByteArray): Set<Int>? {
        val down = linkedSetOf<Int>()
        var seen = false
        forEachValue(report) { f, v ->
            if (f.usage shr 16 == 7) {
                seen = true
                if (f.isArray) {
                    val key = (f.usage and 0xFFFF) + v - f.min
                    if (key > 3) down += key
                } else if (v != 0) {
                    down += f.usage and 0xFFFF
                }
            }
        }
        return if (seen) down else null
    }

    fun gamepad(report: ByteArray, name: String): GamepadState? {
        val axes = HashMap<Int, Float>()
        val buttons = HashSet<Int>()
        var hat = -1
        var seen = false
        forEachValue(report) { f, v ->
            if (f.application == 0x10004 || f.application == 0x10005 || f.application == 0x10008) {
                val range = f.max.toLong() - f.min
                when {
                    f.usage == 0x10039 -> { seen = true; if (v in f.min..f.max && range > 0) hat = ((v - f.min) * 8 / (range + 1)).toInt() }
                    f.usage in 0x10030..0x10035 || f.usage == 0x200C4 || f.usage == 0x200C5 -> {
                        seen = true
                        if (range > 0) axes[f.usage] = ((v - f.min).toFloat() / range).coerceIn(0f, 1f)
                    }
                    f.usage shr 16 == 9 -> { seen = true; if (v != 0) buttons += f.usage and 0xFFFF }
                }
            }
        }
        if (!seen) return null
        fun stick(usage: Int) = axes[usage]?.let { it * 2 - 1 } ?: 0f
        return GamepadState(
            leftStickX = stick(0x10030), leftStickY = stick(0x10031),
            rightStickX = stick(0x10032), rightStickY = stick(0x10035),
            leftTrigger = axes[0x200C5] ?: axes[0x10033] ?: 0f,
            rightTrigger = axes[0x200C4] ?: axes[0x10034] ?: 0f,
            dpadUp = hat == 0 || hat == 1 || hat == 7, dpadRight = hat in 1..3,
            dpadDown = hat in 3..5, dpadLeft = hat in 5..7,
            btnA = 1 in buttons, btnB = 2 in buttons, btnX = 3 in buttons, btnY = 4 in buttons,
            btnL1 = 5 in buttons, btnR1 = 6 in buttons, btnSelect = 7 in buttons, btnStart = 8 in buttons,
            btnL3 = 9 in buttons, btnR3 = 10 in buttons, btnGuide = 11 in buttons,
            deviceName = name, isConnected = true, timestampNs = System.nanoTime()
        )
    }

    private companion object {
        const val MAX_FIELDS = 1024
        const val MAX_REPORT_BITS = 8 * 4096
    }
}
