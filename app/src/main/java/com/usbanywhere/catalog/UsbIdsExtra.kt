package com.usbanywhere.catalog

import android.content.Context
import android.util.Log

/**
 * Extra VID/PID names (asset `usb.ids.extra`, usb.ids syntax) gathered from the USB-IF
 * vendor list, community databases and Windows driver INFs. It only fills gaps: the
 * catalog database (built from usb.ids) is always looked up first.
 */
object UsbIdsExtra {
    private const val TAG = "UsbIdsExtra"
    const val ASSET_NAME = "usb.ids.extra"

    class Tables(val vendors: Map<Int, String>, val products: Map<Int, String>) {
        fun vendorName(vendorId: Int): String? = vendors[vendorId]
        fun productName(vendorId: Int, productId: Int): String? = products[key(vendorId, productId)]
    }

    @Volatile
    private var tables: Tables = Tables(emptyMap(), emptyMap())

    val isLoaded: Boolean get() = tables.vendors.isNotEmpty() || tables.products.isNotEmpty()

    fun initialize(context: Context) {
        if (isLoaded) return
        try {
            context.assets.open(ASSET_NAME).bufferedReader(Charsets.UTF_8).useLines { lines ->
                tables = parse(lines)
            }
            Log.i(TAG, "Loaded ${tables.vendors.size} vendors / ${tables.products.size} products from $ASSET_NAME")
        } catch (e: Exception) {
            Log.w(TAG, "Could not load $ASSET_NAME: ${e.message}")
        }
    }

    fun vendorName(vendorId: Int): String? = tables.vendorName(vendorId)

    fun productName(vendorId: Int, productId: Int): String? = tables.productName(vendorId, productId)

    /** Test hook: installs tables built with [parse]. */
    internal fun install(newTables: Tables) {
        tables = newTables
    }

    internal fun key(vendorId: Int, productId: Int): Int = ((vendorId and 0xFFFF) shl 16) or (productId and 0xFFFF)

    /**
     * Parses usb.ids syntax: `vvvv  Vendor` and `\tpppp  Product`. Interface lines (two
     * tabs), comments and other sections are ignored. "Unknown vendor" placeholders only
     * anchor product lines and are not used as names.
     */
    fun parse(lines: Sequence<String>): Tables {
        val vendors = HashMap<Int, String>()
        val products = HashMap<Int, String>()
        var currentVendor = -1
        for (raw in lines) {
            if (raw.isEmpty() || raw.startsWith("#")) continue
            if (raw.startsWith("\t\t")) continue
            if (raw.startsWith("\t")) {
                if (currentVendor < 0) continue
                val (id, name) = splitIdName(raw.substring(1)) ?: continue
                products.putIfAbsent(key(currentVendor, id), name)
                continue
            }
            val parsed = splitIdName(raw)
            if (parsed == null) {
                currentVendor = -1 // another section (C, AT, HID, ...) or junk
                continue
            }
            currentVendor = parsed.first
            if (!parsed.second.startsWith("Unknown", ignoreCase = true)) {
                vendors.putIfAbsent(parsed.first, parsed.second)
            }
        }
        return Tables(vendors, products)
    }

    private fun splitIdName(text: String): Pair<Int, String>? {
        if (text.length < 6) return null
        val id = text.substring(0, 4)
        if (!id.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
        if (text[4] != ' ') return null
        val name = text.substring(4).trim()
        if (name.isEmpty()) return null
        return id.toInt(16) to name
    }
}
