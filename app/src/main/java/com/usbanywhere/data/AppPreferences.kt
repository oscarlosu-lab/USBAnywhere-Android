package com.usbanywhere.data

import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.util.Log

/**
 * Centralized persistent preferences manager with strict Non-Intrusive design.
 *
 * All auto-start and background hooks (Boot completed, USB plug-in, Kiosk mode)
 * are DISABLED BY DEFAULT (opt-in only). USBAnywhere never runs in the background
 * or triggers Android system prompts without explicit user consent.
 */
object AppPreferences {

    private const val TAG = "AppPreferences"
    private const val PREFS_NAME = "snakeusbip_preferences"

    // Preference keys
    const val KEY_AUTOSTART_ON_BOOT = "pref_autostart_on_boot"
    const val KEY_AUTOSTART_ON_USB = "pref_autostart_on_usb"
    const val KEY_ESPORTS_8000HZ = "pref_esports_8000hz"
    const val KEY_KEEP_AWAKE = "pref_keep_awake"
    const val KEY_KIOSK_MODE = "pref_kiosk_mode"
    const val KEY_SERVER_PORT = "pref_server_port"
    const val KEY_SUNSHINE_PORT = "pref_sunshine_port"
    const val KEY_SUNSHINE_TOKEN = "pref_sunshine_token"
    const val KEY_NOTIFICATIONS_ENABLED = "pref_notifications_enabled"
    const val KEY_HAPTIC_FEEDBACK_ENABLED = "pref_haptic_feedback_enabled"
    const val KEY_BIND_ADDRESS = "pref_bind_address"
    const val KEY_OLED_DIM_MODE = "pref_oled_dim_mode"
    const val KEY_AUTO_CHECK_UPDATES = "pref_auto_check_updates"
    const val KEY_EXTENDED_BACKGROUND_SHARING = "pref_extended_background_sharing"
    const val KEY_SKIPPED_UPDATE_VERSION = "pref_skipped_update_version"
    const val KEY_UPDATE_SNOOZE_UNTIL_MS = "pref_update_snooze_until_ms"
    const val KEY_LAST_UPDATE_CHECK_MS = "pref_last_update_check_ms"

    // Default values: Strictly Non-Intrusive & Opt-in
    const val DEFAULT_AUTOSTART_ON_BOOT = false
    const val DEFAULT_AUTOSTART_ON_USB = false
    const val DEFAULT_ESPORTS_8000HZ = true
    const val DEFAULT_KEEP_AWAKE = true
    const val DEFAULT_OLED_DIM_MODE = false
    const val DEFAULT_KIOSK_MODE = false
    const val DEFAULT_SERVER_PORT = 3240
    const val DEFAULT_SUNSHINE_PORT = 3242
    const val DEFAULT_NOTIFICATIONS_ENABLED = true
    const val DEFAULT_HAPTIC_FEEDBACK_ENABLED = true
    const val DEFAULT_AUTO_CHECK_UPDATES = true
    const val DEFAULT_EXTENDED_BACKGROUND_SHARING = false

    private fun getPrefs(context: Context): SharedPreferences {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun isAutostartOnBoot(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_AUTOSTART_ON_BOOT, DEFAULT_AUTOSTART_ON_BOOT)
    }

    fun setAutostartOnBoot(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_AUTOSTART_ON_BOOT, enabled).apply()
        syncComponentState(context)
    }

    fun isAutostartOnUsb(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_AUTOSTART_ON_USB, DEFAULT_AUTOSTART_ON_USB)
    }

    fun setAutostartOnUsb(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_AUTOSTART_ON_USB, enabled).apply()
        syncComponentState(context)
    }

    fun isEsports8000Hz(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_ESPORTS_8000HZ, DEFAULT_ESPORTS_8000HZ)
    }

    fun setEsports8000Hz(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_ESPORTS_8000HZ, enabled).apply()
    }

    fun isKeepAwake(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_KEEP_AWAKE, DEFAULT_KEEP_AWAKE)
    }

    fun setKeepAwake(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_KEEP_AWAKE, enabled).apply()
    }

    fun isOledDimMode(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_OLED_DIM_MODE, DEFAULT_OLED_DIM_MODE)
    }

    fun setOledDimMode(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_OLED_DIM_MODE, enabled).apply()
    }

    fun isAutoCheckUpdates(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_AUTO_CHECK_UPDATES, DEFAULT_AUTO_CHECK_UPDATES)
    }

    fun setAutoCheckUpdates(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_AUTO_CHECK_UPDATES, enabled).apply()
    }

    fun isExtendedBackgroundSharing(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_EXTENDED_BACKGROUND_SHARING, DEFAULT_EXTENDED_BACKGROUND_SHARING)
    }

    fun setExtendedBackgroundSharing(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_EXTENDED_BACKGROUND_SHARING, enabled).apply()
    }

    fun getSkippedUpdateVersion(context: Context): String {
        return getPrefs(context).getString(KEY_SKIPPED_UPDATE_VERSION, "").orEmpty()
    }

    fun setSkippedUpdateVersion(context: Context, version: String) {
        getPrefs(context).edit().putString(KEY_SKIPPED_UPDATE_VERSION, version).apply()
    }

    fun getUpdateSnoozeUntilMs(context: Context): Long {
        return getPrefs(context).getLong(KEY_UPDATE_SNOOZE_UNTIL_MS, 0L)
    }

    fun setUpdateSnoozeUntilMs(context: Context, timestampMs: Long) {
        getPrefs(context).edit().putLong(KEY_UPDATE_SNOOZE_UNTIL_MS, timestampMs).apply()
    }

    fun getLastUpdateCheckMs(context: Context): Long {
        return getPrefs(context).getLong(KEY_LAST_UPDATE_CHECK_MS, 0L)
    }

    fun setLastUpdateCheckMs(context: Context, timestampMs: Long) {
        getPrefs(context).edit().putLong(KEY_LAST_UPDATE_CHECK_MS, timestampMs).apply()
    }

    fun isKioskMode(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_KIOSK_MODE, DEFAULT_KIOSK_MODE)
    }

    fun setKioskMode(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_KIOSK_MODE, enabled).apply()
    }

    fun getServerPort(context: Context): Int {
        val port = getPrefs(context).getInt(KEY_SERVER_PORT, DEFAULT_SERVER_PORT)
        return if (port in 1024..65535) port else DEFAULT_SERVER_PORT
    }

    fun setServerPort(context: Context, port: Int) {
        val validPort = if (port in 1024..65535) port else DEFAULT_SERVER_PORT
        getPrefs(context).edit().putInt(KEY_SERVER_PORT, validPort).apply()
    }

    fun getSunshinePort(context: Context): Int {
        val port = getPrefs(context).getInt(KEY_SUNSHINE_PORT, DEFAULT_SUNSHINE_PORT)
        return if (port in 1024..65535) port else DEFAULT_SUNSHINE_PORT
    }

    fun setSunshinePort(context: Context, port: Int) {
        val validPort = if (port in 1024..65535) port else DEFAULT_SUNSHINE_PORT
        getPrefs(context).edit().putInt(KEY_SUNSHINE_PORT, validPort).apply()
    }

    fun getSunshineToken(context: Context): String {
        return getPrefs(context).getString(KEY_SUNSHINE_TOKEN, "")?.trim().orEmpty()
    }

    fun setSunshineToken(context: Context, token: String) {
        getPrefs(context).edit().putString(KEY_SUNSHINE_TOKEN, token.trim()).apply()
    }

    fun isNotificationsEnabled(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_NOTIFICATIONS_ENABLED, DEFAULT_NOTIFICATIONS_ENABLED)
    }

    fun setNotificationsEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_NOTIFICATIONS_ENABLED, enabled).apply()
    }

    fun isHapticFeedbackEnabled(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_HAPTIC_FEEDBACK_ENABLED, DEFAULT_HAPTIC_FEEDBACK_ENABLED)
    }

    fun setHapticFeedbackEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_HAPTIC_FEEDBACK_ENABLED, enabled).apply()
    }

    fun isValidBindAddress(ip: String?): Boolean {
        val s = ip?.trim().orEmpty()
        if (s.isEmpty() || s == "0.0.0.0" || s == "::" || s.equals("any", ignoreCase = true)) return true
        val ipv4 = Regex("""^((25[0-5]|2[0-4]\d|[01]?\d\d?)\.){3}(25[0-5]|2[0-4]\d|[01]?\d\d?)$""")
        if (ipv4.matches(s)) return true
        return s.contains(':') && s.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' || it == ':' || it == '.' }
    }

    fun getBindAddress(context: Context): String {
        val raw = getPrefs(context).getString(KEY_BIND_ADDRESS, "")?.trim().orEmpty()
        return if (isValidBindAddress(raw)) raw else ""
    }

    fun setBindAddress(context: Context, ip: String) {
        val s = ip.trim()
        val normalized = if (s == "0.0.0.0" || s.equals("any", ignoreCase = true) || !isValidBindAddress(s)) "" else s
        getPrefs(context).edit().putString(KEY_BIND_ADDRESS, normalized).apply()
    }

    const val KEY_HANDOFF_POLICY_PREFIX = "pref_handoff_policy_v2_"
    val DEFAULT_DEVICE_HANDOFF_POLICY = com.usbanywhere.gaming.sunshine.DeviceHandoffPolicy.ALWAYS_FORWARD

    fun getDeviceHandoffPolicy(context: Context, busId: String): com.usbanywhere.gaming.sunshine.DeviceHandoffPolicy {
        // Use a v2 key so legacy values saved before policy enforcement was wired never lock out existing devices.
        val raw = getPrefs(context).getString("$KEY_HANDOFF_POLICY_PREFIX$busId", null)
        return try {
            if (raw != null) com.usbanywhere.gaming.sunshine.DeviceHandoffPolicy.valueOf(raw)
            else DEFAULT_DEVICE_HANDOFF_POLICY
        } catch (_: Exception) {
            DEFAULT_DEVICE_HANDOFF_POLICY
        }
    }

    fun setDeviceHandoffPolicy(context: Context, busId: String, policy: com.usbanywhere.gaming.sunshine.DeviceHandoffPolicy) {
        getPrefs(context).edit().putString("$KEY_HANDOFF_POLICY_PREFIX$busId", policy.name).apply()
    }

    private val syncExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()

    /**
     * Synchronizes Android OS Component visibility with user preferences off the main thread.
     * Only calls PackageManager.setComponentEnabledSetting when state actually differs.
     */
    fun syncComponentState(context: Context) {
        val appCtx = context.applicationContext ?: context
        syncExecutor.execute {
            try {
                val pm = appCtx.packageManager ?: return@execute
                val bootComponent = ComponentName(appCtx, "com.usbanywhere.receiver.BootCompletedReceiver")
                val usbComponent = ComponentName(appCtx, "com.usbanywhere.receiver.UsbAttachedReceiver")
                val usbAliasComponent = ComponentName(appCtx, "com.usbanywhere.UsbAutoPermissionActivity")

                val bootWanted = isAutostartOnBoot(appCtx)
                val usbWanted = isAutostartOnUsb(appCtx)

                val bootState = if (bootWanted) {
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                } else {
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                }

                val usbState = if (usbWanted) {
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                } else {
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                }

                if (pm.getComponentEnabledSetting(bootComponent) != bootState) {
                    pm.setComponentEnabledSetting(bootComponent, bootState, PackageManager.DONT_KILL_APP)
                }
                if (pm.getComponentEnabledSetting(usbComponent) != usbState) {
                    pm.setComponentEnabledSetting(usbComponent, usbState, PackageManager.DONT_KILL_APP)
                }
                if (pm.getComponentEnabledSetting(usbAliasComponent) != usbState) {
                    pm.setComponentEnabledSetting(usbAliasComponent, usbState, PackageManager.DONT_KILL_APP)
                }

                Log.d(TAG, "Component state synchronized: BootReceiver=$bootWanted, UsbReceiver=$usbWanted, UsbAlias=$usbWanted")
            } catch (e: Throwable) {
                // Defensive wrapper for mock test environments or restricted devices
                Log.w(TAG, "Could not sync component enabled settings: ${e.message}")
            }
        }
    }
}
