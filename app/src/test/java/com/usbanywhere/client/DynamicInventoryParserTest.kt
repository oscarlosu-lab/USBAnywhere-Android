package com.usbanywhere.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DynamicInventoryParserTest {
    private fun line(text: String) = requireNotNull(DynamicInventoryParser.parseLine(text)) { text }

    @Test
    fun readsTheTextLinesOfLinuxServers() {
        val serial = line("  6-1    : USB Serial (1a86:7523)")
        assertEquals("6-1", serial.busId)
        assertEquals(0x1A86, serial.vendorId)
        assertEquals(0x7523, serial.productId)
        assertEquals("USB Serial", serial.productName)
        assertFalse(serial.isShared)

        val disk = line("  1-1.4    : SanDisk Cruzer Blade [Storage] (0781:5567)")
        assertEquals("1-1.4", disk.busId)
        assertEquals("SanDisk Cruzer Blade [Storage]", disk.productName)
        assertFalse(disk.isShared)
    }

    @Test
    fun keepsNamesWithColonsAndBrackets() {
        val pad = line("  3-2    : Pad: Pro (2024) (045e:0b12)")
        assertEquals("Pad: Pro (2024)", pad.productName)
        assertEquals(0x045E, pad.vendorId)
    }

    @Test
    fun readsTheSharedStatus() {
        assertTrue(line("  2-1    : Gaming Mouse [Shared] (046d:c08b)").isShared)
        assertFalse(line("  2-1    : Gaming Mouse [Not shared] (046d:c08b)").isShared)
        assertEquals("Gaming Mouse", line("  2-1    : Gaming Mouse [Shared] (046d:c08b)").productName)
    }

    @Test
    fun readsTheTextLinesOfWindowsServers() {
        val shared = line("2-3 : USB-SERIAL CH340 [Shared (forced)] (1a86:7523) [Rev:0264]")
        assertEquals("USB-SERIAL CH340", shared.productName)
        assertEquals(0x1A86, shared.vendorId)
        assertEquals(0x7523, shared.productId)
        assertTrue(shared.isShared)

        val local = line("1-4 : Logitech Extreme 3D [Local] (046d:c215) [Rev:0204]")
        assertEquals("Logitech Extreme 3D", local.productName)
        assertEquals(0xC215, local.productId)
        assertFalse(local.isShared)
    }

    @Test
    fun ignoresLinesWithoutABusId() {
        assertNull(DynamicInventoryParser.parseLine("• Apple Keyboard (Product ID: 0x024f)"))
        assertNull(DynamicInventoryParser.parseLine("usb1 : Root hub (1d6b:0002)"))
        assertNull(DynamicInventoryParser.parseLine(""))
    }

    @Test
    fun oneDevicePerBusId() {
        val twice = listOf(line("1-1 : A (0001:0002)"), line("1-1 : B (0003:0004)"), line("1-2 : C (0005:0006)"))
        assertEquals(listOf("1-1", "1-2"), DynamicInventoryParser.createDevices(twice).map { it.busId })
    }
}
