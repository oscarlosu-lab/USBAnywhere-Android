package com.usbanywhere.server

import org.junit.Assert.assertEquals
import org.junit.Test

class BcdDeviceParsingTest {

    @Test
    fun parsesValidMajorMinorVersionsIntoBcd() {
        assertEquals(0x0543, UsbHostManager.parseBcdDeviceVersion("5.43"))
        assertEquals(0x1209, UsbHostManager.parseBcdDeviceVersion("12.09"))
        assertEquals(0x0100, UsbHostManager.parseBcdDeviceVersion("1.00"))
        assertEquals(0x0000, UsbHostManager.parseBcdDeviceVersion("0.00"))
        assertEquals(0x9999, UsbHostManager.parseBcdDeviceVersion("99.99"))
        assertEquals(0x0215, UsbHostManager.parseBcdDeviceVersion(" 2.15 "))
    }

    @Test
    fun returnsFallbackForMissingOrMalformedVersions() {
        val cases = listOf(
            null,
            "",
            "   ",
            "unknown",
            "100.00",
            "1.5",
            "1.2.3",
            "-1.00",
            "1.ab",
            "a.00"
        )
        for (raw in cases) {
            assertEquals("Unexpected result for '$raw'", 0x0100, UsbHostManager.parseBcdDeviceVersion(raw))
        }
    }
}
