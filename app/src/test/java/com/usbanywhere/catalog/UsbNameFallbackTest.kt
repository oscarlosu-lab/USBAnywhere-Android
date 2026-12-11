package com.usbanywhere.catalog

import com.usbanywhere.client.DescriptorName
import com.usbanywhere.client.DescriptorNames
import com.usbanywhere.data.UsbExportedDevice
import com.usbanywhere.data.resolveFriendlyName
import com.usbanywhere.server.DescriptorNameExport
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Naming chain: usb.ids (catalog) -> usb.ids.extra -> device descriptor -> placeholder. */
class UsbNameFallbackTest {

    private val extraText = """
        # usb.ids.extra test fixture
        0000  Wrong vendor ID
        	0538  OPTICAL MOUSE
        f00d  Extra Vendor Inc.
        	0001  Extra Gadget
        		01  some interface line
        f00e  Unknown vendor
        	0002  Product Of Unnamed Vendor
        054c  Extra Sony Name
        	0ce6  Should Never Win Over Curated
        C 00  (Defined at Interface level)
        	01  not a product
    """.trimIndent().lines()

    @After
    fun reset() {
        UsbIdsExtra.install(UsbIdsExtra.Tables(emptyMap(), emptyMap()))
    }

    private fun device(
        vid: Int,
        pid: Int,
        productName: String = "USB Device",
        descriptorProduct: String = "",
        busId: String = "1-1"
    ) = UsbExportedDevice(
        busId = busId, path = "/sys/bus/usb/devices/$busId", busNum = 1, devNum = 1, speed = 3,
        vendorId = vid, productId = pid, deviceClass = 0, deviceSubclass = 0, deviceProtocol = 0,
        interfaces = emptyList(), productName = productName, descriptorProduct = descriptorProduct
    )

    @Test
    fun parse_readsVendorsAndProducts_skipsInterfacesSectionsAndPlaceholders() {
        val t = UsbIdsExtra.parse(extraText.asSequence())
        assertEquals("Extra Vendor Inc.", t.vendorName(0xF00D))
        assertEquals("Extra Gadget", t.productName(0xF00D, 0x0001))
        assertNull(t.vendorName(0xF00E))
        assertEquals("Product Of Unnamed Vendor", t.productName(0xF00E, 0x0002))
        assertNull(t.productName(0x0000, 0x0001)) // "C 00" section line resets the vendor
        assertEquals("OPTICAL MOUSE", t.productName(0x0000, 0x0538))
        assertEquals(4, t.products.size)
    }

    @Test
    fun catalog_usesExtraOnlyAfterPrimaryMiss() {
        UsbIdsExtra.install(UsbIdsExtra.parse(extraText.asSequence()))
        val fromExtra = UsbDeviceCatalog.resolve(0xF00D, 0x0001, 0, 0, 0, emptyList())
        assertEquals("Extra Gadget", fromExtra.productName)
        assertEquals("Extra Vendor Inc.", fromExtra.vendorName)
        assertTrue(fromExtra.isProductKnown)

        // Curated/primary names keep priority over the extra file.
        val curated = UsbDeviceCatalog.resolve(0x054C, 0x0CE6, 0, 0, 0, emptyList())
        assertEquals("DualSense Wireless Controller", curated.productName)
        assertEquals("Sony Corp.", curated.vendorName)
    }

    @Test
    fun friendlyName_fallsBackToDescriptorThenPlaceholder() {
        val unknownIdentity = DeviceIdentity("Unknown (F11F:0042)", "VID:F11F", UsbCategory.values().first(), isProductKnown = false)
        val knownIdentity = DeviceIdentity("Extra Gadget", "Extra Vendor Inc.", UsbCategory.values().first())

        assertEquals("Server Name", resolveFriendlyName("Server Name", knownIdentity, "Descriptor"))
        assertEquals("Extra Gadget", resolveFriendlyName("USB Device", knownIdentity, "Descriptor"))
        assertEquals("Descriptor", resolveFriendlyName("USB Device", unknownIdentity, "Descriptor"))
        assertEquals("Unknown (F11F:0042)", resolveFriendlyName("USB Device", unknownIdentity, ""))
    }

    @Test
    fun device_withNoNameAnywhere_usesDescriptorFromServer() {
        val plain = device(0xF11F, 0x0042)
        assertFalse(plain.identity.isProductKnown)
        assertEquals(plain.identity.productName, plain.friendlyName)
        val named = DescriptorNames.apply(listOf(plain), mapOf("1-1" to DescriptorName("ACME", "Gadget 3000")))
        assertEquals("Gadget 3000", named.single().friendlyName)
        assertEquals("ACME", named.single().descriptorManufacturer)
    }

    @Test
    fun descriptorNames_buildSanitizesAndTopLevelWins() {
        val names = DescriptorNames.build(
            topLevel = mapOf("1-2" to (null to "  Top\r\n\tLevel "), "bad id" to ("x" to "y")),
            perItem = mapOf("1-2" to ("Maker" to "Item"), "1-3" to ("" to "\u0007"))
        )
        assertEquals(DescriptorName("Maker", "Top Level"), names["1-2"])
        assertFalse(names.containsKey("1-3"))
        assertFalse(names.containsKey("bad id"))
        assertEquals(DescriptorNames.MAX_LENGTH, DescriptorNames.sanitize("X".repeat(400)).length)
    }

    @Test
    fun descriptorNames_applyWithoutNamesIsNoOp() {
        val list = listOf(device(0x1234, 0x5678))
        assertSame(list, DescriptorNames.apply(list, emptyMap()))
    }

    @Test
    fun serverExport_skipsPlaceholders() {
        val withNames = device(0x1234, 0x0001, productName = "Gadget", busId = "1-4").copy(manufacturerName = "ACME")
        val placeholders = device(0x1234, 0x0002, busId = "1-5")
        val map = DescriptorNameExport.collect(listOf(withNames, placeholders))
        assertEquals("ACME" to "Gadget", map["1-4"])
        assertFalse(map.containsKey("1-5"))
    }
}
