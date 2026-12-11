package com.usbanywhere.server

import com.usbanywhere.client.DescriptorNames
import com.usbanywhere.data.UsbExportedDevice

/**
 * iManufacturer / iProduct strings (read through UsbDevice.getManufacturerName() /
 * getProductName()) that the LIST reply exposes as a naming fallback for clients.
 * The default placeholders of [UsbExportedDevice] are not real descriptor strings.
 */
internal object DescriptorNameExport {
    private const val PLACEHOLDER_PRODUCT = "USB Device"
    private const val PLACEHOLDER_MANUFACTURER = "Generic"

    fun manufacturer(device: UsbExportedDevice): String =
        DescriptorNames.sanitize(device.manufacturerName).takeIf { it != PLACEHOLDER_MANUFACTURER }.orEmpty()

    fun product(device: UsbExportedDevice): String =
        DescriptorNames.sanitize(device.productName).takeIf { it != PLACEHOLDER_PRODUCT }.orEmpty()

    /** busid -> (manufacturer, product); devices without any real string are left out. */
    fun collect(devices: Iterable<UsbExportedDevice>): Map<String, Pair<String, String>> {
        val result = LinkedHashMap<String, Pair<String, String>>()
        for (device in devices) {
            val manufacturer = manufacturer(device)
            val product = product(device)
            if (manufacturer.isNotEmpty() || product.isNotEmpty()) result[device.busId] = manufacturer to product
        }
        return result
    }
}
