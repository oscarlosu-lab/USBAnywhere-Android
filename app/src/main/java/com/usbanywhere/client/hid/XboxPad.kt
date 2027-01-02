package com.usbanywhere.client.hid

import com.usbanywhere.gamepad.GamepadState

/** Translates Xbox 360 / Xbox One / Series reports, which are not HID, into a standard HID gamepad. */
class XboxPad(private val isGip: Boolean) {
    private var guide = false
    private var last = ByteArray(0)

    /** Sent once so that Xbox One / Series controllers start reporting. */
    val startPackets: List<ByteArray> = if (isGip) {
        listOf(bytes(0x05, 0x20, 0x00, 0x01, 0x00), bytes(0x05, 0x20, 0x00, 0x0F, 0x06))
    } else {
        emptyList()
    }

    class Output(val hidReport: ByteArray?, val reply: ByteArray?)

    fun translate(r: ByteArray): Output {
        fun u8(i: Int) = r[i].toInt() and 0xFF
        fun s16(i: Int) = (u8(i) or (u8(i + 1) shl 8)).toShort().toInt()
        if (!isGip) {
            if (r.size < 14 || u8(0) != 0) return Output(null, null)
            val lo = u8(2); val hi = u8(3)
            return Output(
                build(
                    a = hi and 0x10 != 0, b = hi and 0x20 != 0, x = hi and 0x40 != 0, y = hi and 0x80 != 0,
                    lb = hi and 1 != 0, rb = hi and 2 != 0, guide = hi and 4 != 0,
                    start = lo and 0x10 != 0, back = lo and 0x20 != 0, l3 = lo and 0x40 != 0, r3 = lo and 0x80 != 0,
                    up = lo and 1 != 0, down = lo and 2 != 0, left = lo and 4 != 0, right = lo and 8 != 0,
                    lt = u8(4), rt = u8(5), lx = s16(6), ly = s16(8), rx = s16(10), ry = s16(12)
                ), null
            )
        }
        if (r.size >= 5 && u8(0) == 0x07) {
            guide = u8(4) and 3 != 0
            val ack = if (u8(1) and 0x10 != 0) {
                bytes(0x01, 0x20, u8(2), 0x09, 0x00, 0x07, 0x20, 0x02, 0, 0, 0, 0, 0)
            } else {
                null
            }
            if (last.isEmpty()) return Output(null, ack)
            val updated = last.copyOf()
            val bit = 1 shl ((13 - 1) and 7)
            updated[11] = if (guide) (updated[11].toInt() or bit).toByte() else (updated[11].toInt() and bit.inv()).toByte()
            last = updated
            return Output(updated, ack)
        }
        if (r.size < 18 || u8(0) != 0x20) return Output(null, null)
        val f = u8(4); val s = u8(5)
        return Output(
            build(
                a = f and 0x10 != 0, b = f and 0x20 != 0, x = f and 0x40 != 0, y = f and 0x80 != 0,
                lb = s and 0x10 != 0, rb = s and 0x20 != 0, guide = guide,
                start = f and 4 != 0, back = f and 8 != 0, l3 = s and 0x40 != 0, r3 = s and 0x80 != 0,
                up = s and 1 != 0, down = s and 2 != 0, left = s and 4 != 0, right = s and 8 != 0,
                lt = (u8(6) or (u8(7) shl 8)).coerceAtMost(1023) shr 2, rt = (u8(8) or (u8(9) shl 8)).coerceAtMost(1023) shr 2,
                lx = s16(10), ly = s16(12), rx = s16(14), ry = s16(16)
            ), null
        )
    }

    fun state(report: ByteArray, name: String): GamepadState {
        fun axis(i: Int) = ((report[i].toInt() and 0xFF or ((report[i + 1].toInt() and 0xFF) shl 8)) - 32768) / 32768f
        val b = (report[10].toInt() and 0xFF) or ((report[11].toInt() and 0xFF) shl 8)
        val hat = report[12].toInt() and 0x0F
        fun on(n: Int) = b shr (n - 1) and 1 != 0
        return GamepadState(
            leftStickX = axis(0), leftStickY = axis(2), rightStickX = axis(4), rightStickY = axis(6),
            leftTrigger = (report[8].toInt() and 0xFF) / 255f, rightTrigger = (report[9].toInt() and 0xFF) / 255f,
            dpadUp = hat == 1 || hat == 2 || hat == 8, dpadRight = hat in 2..4, dpadDown = hat in 4..6, dpadLeft = hat in 6..8,
            btnA = on(1), btnB = on(2), btnX = on(4), btnY = on(5), btnL1 = on(7), btnR1 = on(8),
            btnSelect = on(11), btnStart = on(12), btnGuide = on(13), btnL3 = on(14), btnR3 = on(15),
            deviceName = name, isConnected = true, timestampNs = System.nanoTime()
        )
    }

    private fun build(
        a: Boolean, b: Boolean, x: Boolean, y: Boolean, lb: Boolean, rb: Boolean, guide: Boolean,
        start: Boolean, back: Boolean, l3: Boolean, r3: Boolean,
        up: Boolean, down: Boolean, left: Boolean, right: Boolean,
        lt: Int, rt: Int, lx: Int, ly: Int, rx: Int, ry: Int
    ): ByteArray {
        val out = ByteArray(REPORT_SIZE)
        // HID Y axes grow downwards, Xbox ones upwards.
        intArrayOf(lx + 32768, 32767 - ly, rx + 32768, 32767 - ry).forEachIndexed { i, v ->
            out[i * 2] = v.toByte(); out[i * 2 + 1] = (v shr 8).toByte()
        }
        out[8] = lt.toByte(); out[9] = rt.toByte()
        // Button n becomes the n-th Linux gamepad button (A, B, C, X, Y, Z, TL, TR, TL2, TR2, Select, Start...).
        var bits = 0
        fun put(n: Int, on: Boolean) { if (on) bits = bits or (1 shl (n - 1)) }
        put(1, a); put(2, b); put(4, x); put(5, y); put(7, lb); put(8, rb)
        put(11, back); put(12, start); put(13, guide); put(14, l3); put(15, r3)
        out[10] = bits.toByte(); out[11] = (bits shr 8).toByte()
        out[12] = when {
            up && right -> 2; right && down -> 4; down && left -> 6; left && up -> 8
            up -> 1; right -> 3; down -> 5; left -> 7; else -> 0
        }.toByte()
        last = out
        return out
    }

    companion object {
        const val REPORT_SIZE = 13

        val REPORT_DESCRIPTOR: ByteArray = bytes(
            0x05, 0x01, 0x09, 0x05, 0xA1, 0x01, // Generic Desktop, Gamepad, Application
            0x15, 0x00, 0x27, 0xFF, 0xFF, 0x00, 0x00, 0x75, 0x10, 0x95, 0x04, // 4 x 16-bit sticks
            0x09, 0x30, 0x09, 0x31, 0x09, 0x32, 0x09, 0x35, 0x81, 0x02, // X, Y, Z, Rz
            0x05, 0x02, 0x26, 0xFF, 0x00, 0x75, 0x08, 0x95, 0x02, // 2 x 8-bit triggers
            0x09, 0xC5, 0x09, 0xC4, 0x81, 0x02, // Brake, Accelerator
            0x05, 0x09, 0x19, 0x01, 0x29, 0x10, 0x25, 0x01, 0x75, 0x01, 0x95, 0x10, 0x81, 0x02, // 16 buttons
            0x05, 0x01, 0x09, 0x39, 0x15, 0x01, 0x25, 0x08, 0x75, 0x04, 0x95, 0x01, 0x81, 0x42, // Hat, null state
            0x75, 0x04, 0x95, 0x01, 0x81, 0x03, // Padding
            0xC0
        )

        private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
    }
}
