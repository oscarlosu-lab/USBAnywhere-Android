package com.usbanywhere.client

import com.usbanywhere.data.UsbExportedDevice
import org.json.JSONObject

/** iManufacturer / iProduct strings that a server read from the device itself. */
internal data class DescriptorName(val manufacturer: String, val product: String)

/**
 * Optional "descriptor_names" data of the LIST reply on TCP 3241:
 * `{"descriptor_names": {"<busid>": {"manufacturer": "...", "product": "..."}}}` and/or
 * `manufacturer` / `product` fields on object items. Servers that predate it send
 * neither, and then nothing changes.
 */
internal object DescriptorNames {
    const val MAX_LENGTH = 126
    private val busIdPattern = Regex("""\d+-[\d.]+""")

    fun sanitize(value: String?): String {
        if (value.isNullOrBlank()) return ""
        val sb = StringBuilder(value.length)
        for (ch in value) {
            when {
                ch.isWhitespace() -> sb.append(' ')
                Character.isISOControl(ch) || ch == '�' -> Unit
                else -> sb.append(ch)
            }
        }
        val text = sb.toString().trim().replace(Regex("""\s+"""), " ")
        return if (text.length > MAX_LENGTH) text.substring(0, MAX_LENGTH).trimEnd() else text
    }

    /** Builds the busid map; the top-level map wins over per-item fields. */
    fun build(
        topLevel: Map<String, Pair<String?, String?>>,
        perItem: Map<String, Pair<String?, String?>>
    ): Map<String, DescriptorName> {
        val result = LinkedHashMap<String, DescriptorName>()
        for (source in listOf(perItem, topLevel)) {
            for ((rawBusId, pair) in source) {
                val busId = rawBusId.trim()
                if (!busIdPattern.matches(busId)) continue
                val previous = result[busId]
                val manufacturer = sanitize(pair.first).ifEmpty { previous?.manufacturer.orEmpty() }
                val product = sanitize(pair.second).ifEmpty { previous?.product.orEmpty() }
                if (manufacturer.isNotEmpty() || product.isNotEmpty()) {
                    result[busId] = DescriptorName(manufacturer, product)
                }
            }
        }
        return result
    }

    fun parse(root: JSONObject): Map<String, DescriptorName> {
        val topLevel = LinkedHashMap<String, Pair<String?, String?>>()
        root.optJSONObject("descriptor_names")?.let { map ->
            val keys = map.keys()
            while (keys.hasNext()) {
                val busId = keys.next()
                val entry = map.optJSONObject(busId) ?: continue
                topLevel[busId] = entry.optString("manufacturer", "") to entry.optString("product", "")
            }
        }
        val perItem = LinkedHashMap<String, Pair<String?, String?>>()
        root.optJSONArray("devices")?.let { arr ->
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val busId = obj.optString("busid", "")
                if (busId.isBlank()) continue
                perItem[busId] = obj.optString("manufacturer", "") to obj.optString("product", "")
            }
        }
        return build(topLevel, perItem)
    }

    /** Attaches descriptor names to every device by busid (USB/IP-listed ones too). */
    fun apply(devices: List<UsbExportedDevice>, names: Map<String, DescriptorName>): List<UsbExportedDevice> {
        if (names.isEmpty()) return devices
        return devices.map { device ->
            val name = names[device.busId] ?: return@map device
            device.copy(
                descriptorManufacturer = name.manufacturer,
                descriptorProduct = name.product
            )
        }
    }
}
