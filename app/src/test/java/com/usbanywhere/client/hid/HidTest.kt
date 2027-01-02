package com.usbanywhere.client.hid

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.random.Random

class HidTest {
    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    private val keyboard = bytes(
        0x05, 1, 0x09, 6, 0xA1, 1, 0x05, 7, 0x19, 0xE0, 0x29, 0xE7, 0x15, 0, 0x25, 1, 0x75, 1, 0x95, 8, 0x81, 2,
        0x95, 1, 0x75, 8, 0x81, 3, 0x95, 6, 0x75, 8, 0x15, 0, 0x25, 0x65, 0x19, 0, 0x29, 0x65, 0x81, 0, 0xC0
    )

    @Test
    fun bootKeyboard() {
        val p = HidReportParser(keyboard)
        assertTrue(p.isKeyboard && !p.isMouse && !p.isGamepad)
        assertEquals(8, p.maxInputReport)
        assertEquals(setOf(0xE1, 4, 5), p.keys(bytes(2, 0, 4, 5, 0, 0, 0, 0)))
        assertEquals(emptySet<Int>(), p.keys(ByteArray(8)))
        assertNull(p.mouse(ByteArray(8)))
    }

    @Test
    fun xboxDescriptorAgreesWithItsReports() {
        val p = HidReportParser(XboxPad.REPORT_DESCRIPTOR)
        assertTrue(p.isGamepad)
        assertEquals(XboxPad.REPORT_SIZE, p.maxInputReport)
        val raw = ByteArray(20).also { it[1] = 20; it[2] = 8; it[3] = 0x10; it[5] = -1; it[8] = -1; it[9] = 0x7F }
        val t = XboxPad(false).translate(raw).hidReport!!
        val s = p.gamepad(t, "x")!!
        assertTrue(s.btnA && s.dpadRight && !s.dpadUp && !s.dpadDown)
        assertEquals(-1f, s.leftStickY, 0.001f)
        assertEquals(0f, s.leftStickX, 0.001f)
        assertEquals(1f, s.rightTrigger, 0.001f)
        assertEquals(0f, s.leftTrigger, 0.001f)
        val idle = p.gamepad(XboxPad(false).translate(ByteArray(20)).hidReport!!, "x")!!
        assertFalse(idle.dpadUp || idle.dpadDown || idle.dpadLeft || idle.dpadRight)
    }

    @Test
    fun guideButtonIsAcknowledged() {
        val pad = XboxPad(true)
        val out = pad.translate(bytes(7, 0x30, 9, 2, 1, 0x5B))
        assertEquals(9, out.reply!![2].toInt())
        assertNull(out.hidReport)
    }

    @Test
    fun brokenDescriptorsNeverCrash() {
        val r = Random(1)
        repeat(3000) {
            val d = if (it % 2 == 0) r.nextBytes(r.nextInt(200)) else keyboard.copyOf().also { k -> k[r.nextInt(k.size)] = r.nextInt().toByte() }
            val p = HidReportParser(d)
            val rep = r.nextBytes(r.nextInt(65))
            p.mouse(rep); p.keys(rep); p.gamepad(rep, "x"); p.maxInputReport
        }
    }

    @Test
    fun uhidEventsFollowTheKernelLayout() {
        val c = UhidProtocol.create("Mouse", "1-8", 0x258A, 0x29, 0x100, keyboard)
        val b = ByteBuffer.wrap(c).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(4376, c.size)
        assertEquals(11, b.getInt(0))
        assertEquals(keyboard.size, b.getShort(260).toInt())
        assertEquals(3, b.getShort(262).toInt())
        assertEquals(0x258A, b.getInt(264))
        // For the generic driver only the bus changes: the brand and model stay.
        val generic = UhidProtocol.create("Mouse", "1-8", 0x258A, 0x29, 0x100, keyboard, UhidProtocol.BUS_VIRTUAL)
        assertEquals(6, generic[262].toInt())
        assertArrayEquals(c, generic.copyOf().also { it[262] = 3 })
        assertArrayEquals(keyboard, c.copyOfRange(280, 280 + keyboard.size))
        assertArrayEquals(bytes(12, 0, 0, 0, 2, 0, 7, 8), UhidProtocol.input(bytes(7, 8)))
        val out = ByteArray(4376).also { it[0] = 6; it[4] = 2; it[5] = 1; it[4100] = 2; it[4102] = 1 }
        val r = UhidProtocol.parseRequest(out)!!
        assertArrayEquals(bytes(2, 1), r.data)
        assertEquals(2, r.type)
    }

    @Test
    fun helperFindsWhoOwnsAConnection() {
        fun row(l: String, r: String, uid: Int) = "  12: $l $r 01 00000000:00000000 00:00000000 00000000 $uid        0 99 1 0 20 4 30 10 -1"
        val table = listOf("  sl  local_address rem_address   st", row("0100007F:1F90", "0100007F:C000", 2000), row("0100007F:C000", "0100007F:1F90", 10670), row("0100007F:C001", "0100007F:1F90", 10999))
        assertEquals(10670, UhidProtocol.ownerUid(table.asSequence(), 0xC000, 0x1F90))
        assertEquals(10999, UhidProtocol.ownerUid(table.asSequence(), 0xC001, 0x1F90))
        assertNull(UhidProtocol.ownerUid(table.asSequence(), 0xC002, 0x1F90))
    }

    @Test
    fun zeroInFrontOfUnnumberedReportsIsRemoved() {
        fun b(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
        val leds = intArrayOf(0x05, 1, 0x09, 6, 0xA1, 1, 0x05, 8, 0x19, 1, 0x29, 5, 0x75, 1, 0x95, 5, 0x91, 2, 0x95, 1, 0x75, 3, 0x91, 3, 0xC0)
        val plain = HidReportParser(b(*leds))
        assertArrayEquals(b(2), plain.deviceData(2, b(0, 2)))
        assertArrayEquals(b(0), plain.deviceData(2, b(0)))
        assertArrayEquals(b(0, 2), plain.deviceData(3, b(0, 2)))
        val numbered = HidReportParser(b(*leds.take(6).toIntArray(), 0x85, 1, *leds.drop(6).toIntArray()))
        assertArrayEquals(b(0, 2), numbered.deviceData(2, b(0, 2)))
    }
}
