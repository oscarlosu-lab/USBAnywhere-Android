package com.usbanywhere.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class UsbDeviceFilterTest {

    private fun resolveProjectFile(relative: String): File {
        val candidates = listOf(File(relative), File("app/$relative"))
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate $relative from ${File(".").absolutePath}")
    }

    private fun parseXml(file: File) = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
        setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
    }.newDocumentBuilder().parse(file)

    @Test
    fun deviceFilterUsesDecimalIdsExcludesHubsAndIncludesKeyDevices() {
        val doc = parseXml(resolveProjectFile("src/main/res/xml/device_filter.xml"))
        val nodes = doc.getElementsByTagName("usb-device")
        assertTrue("device_filter.xml should declare usb-device entries", nodes.length > 0)

        val entries = mutableListOf<Map<String, Int>>()
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as Element
            val map = mutableMapOf<String, Int>()
            for (attr in listOf("vendor-id", "product-id", "class")) {
                if (el.hasAttribute(attr)) {
                    val raw = el.getAttribute(attr)
                    assertFalse("Attribute $attr must be decimal, got '$raw'", raw.startsWith("0x", ignoreCase = true))
                    val value = raw.toIntOrNull()
                    assertNotNull("Attribute $attr must be a valid integer, got '$raw'", value)
                    assertTrue("Attribute $attr must be non-negative, got $value", value!! >= 0)
                    map[attr] = value
                }
            }
            assertFalse("USB Hub class 9 must be excluded from device_filter.xml", map["class"] == 9)
            entries.add(map)
        }

        assertTrue(entries.any { it["vendor-id"] == 1027 }) // FTDI
        assertTrue(entries.any { it["vendor-id"] == 2965 && it["product-id"] == 6032 }) // ASIX AX88179
        assertTrue(entries.any { it["vendor-id"] == 1021 && it["product-id"] == 15 }) // Xilinx loader
        assertTrue(entries.any { it["vendor-id"] == 1021 && it["product-id"] == 8 }) // Xilinx active
    }

    @Test
    fun manifestKeepsUsbDeviceAttachedOnDisabledByDefaultActivityAlias() {
        val doc = parseXml(resolveProjectFile("src/main/AndroidManifest.xml"))
        val androidNs = "http://schemas.android.com/apk/res/android"

        // MainActivity itself must NOT declare USB_DEVICE_ATTACHED (Zero-Intrusion)
        val activities = doc.getElementsByTagName("activity")
        for (i in 0 until activities.length) {
            val act = activities.item(i) as Element
            if (act.getAttributeNS(androidNs, "name") == ".MainActivity") {
                val actions = act.getElementsByTagName("action")
                for (j in 0 until actions.length) {
                    val action = (actions.item(j) as Element).getAttributeNS(androidNs, "name")
                    assertFalse(
                        "MainActivity must not register USB_DEVICE_ATTACHED directly",
                        action == "android.hardware.usb.action.USB_DEVICE_ATTACHED"
                    )
                }
            }
        }

        // Disabled-by-default alias must reference @xml/device_filter
        val aliases = doc.getElementsByTagName("activity-alias")
        var foundAlias: Element? = null
        for (i in 0 until aliases.length) {
            val el = aliases.item(i) as Element
            if (el.getAttributeNS(androidNs, "name") == ".UsbAutoPermissionActivity") {
                foundAlias = el
                break
            }
        }
        assertNotNull("Expected .UsbAutoPermissionActivity alias in AndroidManifest.xml", foundAlias)
        assertEquals(".MainActivity", foundAlias!!.getAttributeNS(androidNs, "targetActivity"))
        assertEquals("false", foundAlias.getAttributeNS(androidNs, "enabled"))
        assertEquals("true", foundAlias.getAttributeNS(androidNs, "exported"))

        val metaNodes = foundAlias.getElementsByTagName("meta-data")
        var foundMeta = false
        for (i in 0 until metaNodes.length) {
            val m = metaNodes.item(i) as Element
            if (m.getAttributeNS(androidNs, "name") == "android.hardware.usb.action.USB_DEVICE_ATTACHED" &&
                m.getAttributeNS(androidNs, "resource") == "@xml/device_filter"
            ) {
                foundMeta = true
            }
        }
        assertTrue("Alias must reference @xml/device_filter metadata", foundMeta)
    }
}
