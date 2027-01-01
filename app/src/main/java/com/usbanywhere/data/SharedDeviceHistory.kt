package com.usbanywhere.data

import android.content.Context
import android.content.SharedPreferences

data class RememberedUsbDevice(
    val vendorId: Int,
    val productId: Int,
    val serial: String,
    val displayName: String,
    val autoShare: Boolean
)

/**
 * Persistent preference store for remembered USB devices keyed by VID:PID:serial.
 * Restores share state across reconnects and reboots without storing PII.
 */
class SharedDeviceHistory(context: Context) {

    companion object {
        private const val PREFS_NAME = "usbanywhere_device_history"
        private const val DENIED_PREFS_NAME = "usbanywhere_usb_permission_denied"

        fun buildKey(vendorId: Int, productId: Int, serial: String?): String {
            val cleanSerial = serial?.trim().orEmpty()
            return "%04x:%04x:%s".format(vendorId and 0xFFFF, productId and 0xFFFF, cleanSerial)
        }

        fun modelPrefix(vendorId: Int, productId: Int): String =
            "%04x:%04x:".format(vendorId and 0xFFFF, productId and 0xFFFF)

        fun encodeValue(autoShare: Boolean, displayName: String): String {
            val cleanName = displayName.replace('\n', ' ').replace('\r', ' ').trim()
            return "${if (autoShare) 1 else 0}|$cleanName"
        }

        fun parseEntry(key: String, rawValue: String): RememberedUsbDevice? {
            val parts = key.split(':', limit = 3)
            if (parts.size < 2) return null
            val vid = parts[0].toIntOrNull(16) ?: return null
            val pid = parts[1].toIntOrNull(16) ?: return null
            val serial = if (parts.size == 3) parts[2] else ""
            val sep = rawValue.indexOf('|')
            if (sep <= 0) return null
            val autoShare = when (rawValue.substring(0, sep)) {
                "1" -> true
                "0" -> false
                else -> return null
            }
            val displayName = rawValue.substring(sep + 1).ifBlank { "%04x:%04x".format(vid, pid) }
            return RememberedUsbDevice(
                vendorId = vid,
                productId = pid,
                serial = serial,
                displayName = displayName,
                autoShare = autoShare
            )
        }

        fun resolveAutoShare(
            entries: Map<String, String>,
            vendorId: Int,
            productId: Int,
            serial: String?
        ): Boolean? {
            val cleanSerial = serial?.trim().orEmpty()
            if (cleanSerial.isNotEmpty()) {
                val exactRaw = entries[buildKey(vendorId, productId, cleanSerial)]
                if (exactRaw != null) {
                    return parseEntry(buildKey(vendorId, productId, cleanSerial), exactRaw)?.autoShare
                }
            }
            val blankKey = buildKey(vendorId, productId, "")
            entries[blankKey]?.let { raw ->
                return parseEntry(blankKey, raw)?.autoShare
            }
            val prefix = modelPrefix(vendorId, productId)
            val matching = entries.entries
                .filter { it.key.startsWith(prefix) }
                .mapNotNull { parseEntry(it.key, it.value)?.autoShare }
                .distinct()
            return if (matching.size == 1) matching[0] else null
        }
    }

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // By model: Android hides the serial number until the permission is granted.
    private val deniedPrefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(DENIED_PREFS_NAME, Context.MODE_PRIVATE)

    fun isPermissionDenied(vendorId: Int, productId: Int): Boolean =
        deniedPrefs.contains(modelPrefix(vendorId, productId))

    fun setPermissionDenied(vendorId: Int, productId: Int, denied: Boolean) {
        val key = modelPrefix(vendorId, productId)
        if (denied) deniedPrefs.edit().putString(key, "1").apply()
        else if (deniedPrefs.contains(key)) deniedPrefs.edit().remove(key).apply()
    }

    @Synchronized
    fun remember(
        vendorId: Int,
        productId: Int,
        serial: String?,
        displayName: String,
        autoShare: Boolean
    ) {
        val cleanSerial = serial?.trim().orEmpty()
        val key = buildKey(vendorId, productId, cleanSerial)
        val editor = prefs.edit()
        editor.putString(key, encodeValue(autoShare, displayName))
        if (cleanSerial.isNotEmpty()) {
            val blankKey = buildKey(vendorId, productId, "")
            if (prefs.contains(blankKey)) {
                editor.remove(blankKey)
            }
        }
        editor.apply()
    }

    @Synchronized
    fun lookupAutoShare(vendorId: Int, productId: Int, serial: String?): Boolean? {
        val snapshot = prefs.all.mapNotNull { (k, v) ->
            (v as? String)?.let { k to it }
        }.toMap()
        return resolveAutoShare(snapshot, vendorId, productId, serial)
    }

    @Synchronized
    fun forgetModel(vendorId: Int, productId: Int) {
        setPermissionDenied(vendorId, productId, false)
        val prefix = modelPrefix(vendorId, productId)
        val editor = prefs.edit()
        for (k in prefs.all.keys) {
            if (k.startsWith(prefix)) {
                editor.remove(k)
            }
        }
        editor.apply()
    }

    @Synchronized
    fun clear() {
        prefs.edit().clear().apply()
        deniedPrefs.edit().clear().apply()
    }

    @Synchronized
    fun listAll(): List<RememberedUsbDevice> {
        return prefs.all.entries
            .mapNotNull { (k, v) -> (v as? String)?.let { parseEntry(k, it) } }
            .sortedWith(compareBy({ it.vendorId }, { it.productId }, { it.serial }))
    }
}
