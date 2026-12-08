package com.usbanywhere.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppPreferencesTest {

    @Test
    fun testNonIntrusiveDefaults() {
        // Strict Zero-Intrusion verification: Boot, USB attach and Kiosk MUST default to false
        assertFalse("Boot auto-start must be disabled by default", AppPreferences.DEFAULT_AUTOSTART_ON_BOOT)
        assertFalse("USB attach auto-start must be disabled by default", AppPreferences.DEFAULT_AUTOSTART_ON_USB)
        assertFalse("Kiosk mode must be disabled by default", AppPreferences.DEFAULT_KIOSK_MODE)

        // Performance & UX defaults
        assertTrue("Esports 8000Hz should default to enabled", AppPreferences.DEFAULT_ESPORTS_8000HZ)
        assertTrue("Keep awake should default to enabled", AppPreferences.DEFAULT_KEEP_AWAKE)
        assertTrue("Notifications should default to enabled", AppPreferences.DEFAULT_NOTIFICATIONS_ENABLED)
        assertTrue("Haptics should default to enabled", AppPreferences.DEFAULT_HAPTIC_FEEDBACK_ENABLED)

        // Ports defaults
        assertEquals(3240, AppPreferences.DEFAULT_SERVER_PORT)
        assertEquals(3242, AppPreferences.DEFAULT_SUNSHINE_PORT)
    }

    @Test
    fun testPreferenceKeysIntegrity() {
        assertEquals("pref_autostart_on_boot", AppPreferences.KEY_AUTOSTART_ON_BOOT)
        assertEquals("pref_autostart_on_usb", AppPreferences.KEY_AUTOSTART_ON_USB)
        assertEquals("pref_kiosk_mode", AppPreferences.KEY_KIOSK_MODE)
        assertEquals("pref_esports_8000hz", AppPreferences.KEY_ESPORTS_8000HZ)
        assertEquals("pref_keep_awake", AppPreferences.KEY_KEEP_AWAKE)
        assertEquals("pref_server_port", AppPreferences.KEY_SERVER_PORT)
        assertEquals("pref_sunshine_port", AppPreferences.KEY_SUNSHINE_PORT)
        assertEquals("pref_notifications_enabled", AppPreferences.KEY_NOTIFICATIONS_ENABLED)
        assertEquals("pref_haptic_feedback_enabled", AppPreferences.KEY_HAPTIC_FEEDBACK_ENABLED)
        assertEquals("pref_bind_address", AppPreferences.KEY_BIND_ADDRESS)
    }

    @Test
    fun testBindAddressValidation() {
        assertTrue(AppPreferences.isValidBindAddress(""))
        assertTrue(AppPreferences.isValidBindAddress("0.0.0.0"))
        assertTrue(AppPreferences.isValidBindAddress("100.64.1.10"))
        assertTrue(AppPreferences.isValidBindAddress("::1"))
        assertFalse(AppPreferences.isValidBindAddress("999.999.1.1"))
        assertFalse(AppPreferences.isValidBindAddress("not-an-ip"))
    }

    @Test
    fun testDeviceHandoffPolicyValues() {
        val policies = com.usbanywhere.gaming.sunshine.DeviceHandoffPolicy.entries
        assertEquals(3, policies.size)
        assertTrue(policies.contains(com.usbanywhere.gaming.sunshine.DeviceHandoffPolicy.ONLY_DURING_STREAM))
    }

    @Test
    fun testOledDimModeDefaultsAndBrightnessCalculation() {
        assertFalse("OLED dim mode should default to disabled", AppPreferences.DEFAULT_OLED_DIM_MODE)
        assertEquals("pref_oled_dim_mode", AppPreferences.KEY_OLED_DIM_MODE)
        assertEquals(0.01f, com.usbanywhere.MainActivity.computeScreenBrightness(keepAwake = true, oledDimMode = true, temporarilyAwake = false), 0.0001f)
        assertEquals(-1.0f, com.usbanywhere.MainActivity.computeScreenBrightness(keepAwake = false, oledDimMode = true, temporarilyAwake = false), 0.0001f)
        assertEquals(-1.0f, com.usbanywhere.MainActivity.computeScreenBrightness(keepAwake = true, oledDimMode = true, temporarilyAwake = true), 0.0001f)
    }
}
