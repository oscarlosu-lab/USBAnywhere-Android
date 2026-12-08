package com.usbanywhere.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SharedDeviceHistoryTest {

    @Test
    fun buildKeyAndRoundTripParse() {
        val key = SharedDeviceHistory.buildKey(0x054C, 0x0CE6, " SN123 ")
        assertEquals("054c:0ce6:SN123", key)

        val encoded = SharedDeviceHistory.encodeValue(autoShare = true, displayName = "DualSense\nController\r")
        assertEquals("1|DualSense Controller", encoded)

        val parsed = SharedDeviceHistory.parseEntry(key, encoded)!!
        assertEquals(0x054C, parsed.vendorId)
        assertEquals(0x0CE6, parsed.productId)
        assertEquals("SN123", parsed.serial)
        assertEquals("DualSense Controller", parsed.displayName)
        assertEquals(true, parsed.autoShare)
    }

    @Test
    fun resolveAutoShareSupportsExactSerialAndModelFallback() {
        val entries = mapOf(
            "054c:0ce6:SN-A" to "1|DualSense A",
            "054c:0ce6:SN-B" to "1|DualSense B",
            "046d:c52b:" to "0|Unifying Receiver"
        )

        assertEquals(true, SharedDeviceHistory.resolveAutoShare(entries, 0x054C, 0x0CE6, "SN-A"))
        assertEquals(true, SharedDeviceHistory.resolveAutoShare(entries, 0x054C, 0x0CE6, ""))
        assertEquals(false, SharedDeviceHistory.resolveAutoShare(entries, 0x046D, 0xC52B, ""))
        assertNull(SharedDeviceHistory.resolveAutoShare(entries, 0x1234, 0x5678, ""))
    }

    @Test
    fun resolveAutoShareReturnsNullWhenModelEntriesConflict() {
        val conflicting = mapOf(
            "054c:0ce6:SN-1" to "1|Pad 1",
            "054c:0ce6:SN-2" to "0|Pad 2"
        )
        assertNull(SharedDeviceHistory.resolveAutoShare(conflicting, 0x054C, 0x0CE6, ""))
        assertEquals(false, SharedDeviceHistory.resolveAutoShare(conflicting, 0x054C, 0x0CE6, "SN-2"))
    }
}
