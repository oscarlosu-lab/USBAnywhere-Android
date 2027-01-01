package com.usbanywhere.server

import android.content.Context
import android.content.SharedPreferences
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import com.usbanywhere.data.AppPreferences
import com.usbanywhere.gaming.sunshine.DeviceHandoffPolicy
import com.usbanywhere.gaming.sunshine.HandoffMode
import com.usbanywhere.gaming.sunshine.SunshineHandoffManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito.RETURNS_SELF
import org.mockito.Mockito.anyInt
import org.mockito.Mockito.anyString
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.doReturn
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import java.util.concurrent.ConcurrentHashMap

class HandoffPolicyAndWirelessFilterTest {

    @Before
    fun setUp() {
        SunshineHandoffManager.setMode(HandoffMode.LOCAL_ANDROID_TV)
    }

    @After
    fun tearDown() {
        SunshineHandoffManager.setMode(HandoffMode.LOCAL_ANDROID_TV)
    }

    @Test
    fun defaultPolicyPreservesSharingWithoutSunshine() {
        assertEquals(DeviceHandoffPolicy.ALWAYS_FORWARD, AppPreferences.DEFAULT_DEVICE_HANDOFF_POLICY)
    }

    @Test
    fun handoffPolicyMatrixMatchesAllSixCombinations() {
        assertFalse(UsbHostManager.isAllowedByHandoffPolicy(DeviceHandoffPolicy.ALWAYS_LOCAL, HandoffMode.LOCAL_ANDROID_TV))
        assertFalse(UsbHostManager.isAllowedByHandoffPolicy(DeviceHandoffPolicy.ALWAYS_LOCAL, HandoffMode.STREAMING_PC))
        assertFalse(UsbHostManager.isAllowedByHandoffPolicy(DeviceHandoffPolicy.ONLY_DURING_STREAM, HandoffMode.LOCAL_ANDROID_TV))
        assertTrue(UsbHostManager.isAllowedByHandoffPolicy(DeviceHandoffPolicy.ONLY_DURING_STREAM, HandoffMode.STREAMING_PC))
        assertTrue(UsbHostManager.isAllowedByHandoffPolicy(DeviceHandoffPolicy.ALWAYS_FORWARD, HandoffMode.LOCAL_ANDROID_TV))
        assertTrue(UsbHostManager.isAllowedByHandoffPolicy(DeviceHandoffPolicy.ALWAYS_FORWARD, HandoffMode.STREAMING_PC))
    }

    @Test
    fun handoffModeListenerFiresOnSetAndToggle() {
        val observed = mutableListOf<HandoffMode>()
        val listener: (HandoffMode) -> Unit = { observed.add(it) }
        SunshineHandoffManager.addModeListener(listener)
        try {
            SunshineHandoffManager.setMode(HandoffMode.LOCAL_ANDROID_TV) // unchanged -> no event
            SunshineHandoffManager.setMode(HandoffMode.STREAMING_PC)
            SunshineHandoffManager.toggleMode()
            assertEquals(listOf(HandoffMode.STREAMING_PC, HandoffMode.LOCAL_ANDROID_TV), observed)
        } finally {
            SunshineHandoffManager.removeModeListener(listener)
        }
    }

    @Test
    fun wirelessControllerFilterHidesInternalBtWifiButKeepsUserPeripherals() {
        // Standalone wireless controller (BT/WiFi)
        assertTrue(UsbHostManager.isWirelessControllerDevice(UsbConstants.USB_CLASS_WIRELESS_CONTROLLER, emptyList()))
        // Misc IAD combo chip (0xEF) exposing wireless controller (0xE0) + vendor (0xFF)
        assertTrue(UsbHostManager.isWirelessControllerDevice(UsbConstants.USB_CLASS_MISC, listOf(UsbConstants.USB_CLASS_WIRELESS_CONTROLLER, UsbConstants.USB_CLASS_VENDOR_SPEC)))

        // Non-wireless user peripherals remain untouched
        assertFalse(UsbHostManager.isWirelessControllerDevice(0, listOf(UsbConstants.USB_CLASS_HID)))
        assertFalse(UsbHostManager.isWirelessControllerDevice(UsbConstants.USB_CLASS_VENDOR_SPEC, listOf(UsbConstants.USB_CLASS_VENDOR_SPEC)))
        assertFalse(UsbHostManager.isWirelessControllerDevice(0, listOf(UsbConstants.USB_CLASS_AUDIO)))
        assertFalse(UsbHostManager.isWirelessControllerDevice(UsbConstants.USB_CLASS_VIDEO, listOf(UsbConstants.USB_CLASS_VIDEO)))
        assertFalse(UsbHostManager.isWirelessControllerDevice(0, listOf(UsbConstants.USB_CLASS_MASS_STORAGE)))
        assertFalse(UsbHostManager.isWirelessControllerDevice(UsbConstants.USB_CLASS_COMM, listOf(UsbConstants.USB_CLASS_COMM)))
    }

    @Test
    @Suppress("UNCHECKED_CAST")
    fun wirelessChipStaysVisibleUnsharedByDefault_RespectsSavedChoice_AndIgnoresLegacyPolicyKey() {
        val btWifi = mock(UsbDevice::class.java)
        doReturn("/dev/bus/usb/001/002").`when`(btWifi).deviceName
        doReturn(UsbConstants.USB_CLASS_MISC).`when`(btWifi).deviceClass
        val wirelessIface = mock(UsbInterface::class.java)
        doReturn(UsbConstants.USB_CLASS_WIRELESS_CONTROLLER).`when`(wirelessIface).interfaceClass
        doReturn(1).`when`(btWifi).interfaceCount
        doReturn(wirelessIface).`when`(btWifi).getInterface(0)

        val gamepad = mock(UsbDevice::class.java)
        doReturn("/dev/bus/usb/001/003").`when`(gamepad).deviceName
        doReturn(0).`when`(gamepad).deviceClass
        val hidIface = mock(UsbInterface::class.java)
        doReturn(UsbConstants.USB_CLASS_HID).`when`(hidIface).interfaceClass
        doReturn(1).`when`(gamepad).interfaceCount
        doReturn(hidIface).`when`(gamepad).getInterface(0)

        val devices = hashMapOf(btWifi.deviceName to btWifi, gamepad.deviceName to gamepad)
        val usb = mock(UsbManager::class.java)
        doReturn(devices).`when`(usb).deviceList
        doReturn(true).`when`(usb).hasPermission(gamepad)
        doReturn(true).`when`(usb).hasPermission(btWifi)

        // Pre-seed the legacy key that previously had no effect; update must ignore it and keep sharing.
        val values = mutableMapOf<String, String>(
            "pref_handoff_policy_1-3" to DeviceHandoffPolicy.ONLY_DURING_STREAM.name
        )
        val prefs = mock(SharedPreferences::class.java)
        val editor = mock(SharedPreferences.Editor::class.java, RETURNS_SELF)
        doReturn(editor).`when`(prefs).edit()
        doAnswer { values.toMap() }.`when`(prefs).all
        doAnswer { values[it.getArgument<String>(0)] }.`when`(prefs).getString(anyString(), org.mockito.ArgumentMatchers.nullable(String::class.java))
        doAnswer {
            values[it.getArgument(0)] = it.getArgument(1)
            editor
        }.`when`(editor).putString(anyString(), anyString())

        val context = mock(Context::class.java)
        doReturn(context).`when`(context).applicationContext
        doReturn(prefs).`when`(context).getSharedPreferences(anyString(), anyInt())
        doReturn(usb).`when`(context).getSystemService(Context.USB_SERVICE)

        val host = UsbHostManager::class.java.getDeclaredConstructor(Context::class.java)
            .apply { isAccessible = true }.newInstance(context)
        try {
            val byBus = host.connectedDevices.value.associateBy { it.busId }
            assertEquals(setOf("1-2", "1-3"), byBus.keys)
            assertEquals(0, host.filteredHubCount.value)

            // 0xE0 combo chip stays visible but defaults to NOT shared (no auto-share / no auto-export).
            assertFalse(byBus["1-2"]!!.autoShare)
            assertFalse(byBus["1-2"]!!.isShared)
            assertFalse(host.isExportAllowed("1-2"))

            // Explicit saved choice to share an external BT dongle is respected.
            host.setDeviceShared("1-2", true)
            assertTrue(host.connectedDevices.value.first { it.busId == "1-2" }.isShared)
            assertTrue(host.isExportAllowed("1-2"))

            // Legacy pref_handoff_policy_1-3=ONLY_DURING_STREAM is ignored -> gamepad stays shared outside stream.
            assertTrue(host.isExportAllowed("1-3"))

            // Setting v2 policy to ONLY_DURING_STREAM outside a stream blocks export and closes active session on mode exit.
            AppPreferences.setDeviceHandoffPolicy(context, "1-3", DeviceHandoffPolicy.ONLY_DURING_STREAM)
            assertFalse(host.isExportAllowed("1-3"))

            SunshineHandoffManager.setMode(HandoffMode.STREAMING_PC)
            assertTrue(host.isExportAllowed("1-3"))

            val activeField = UsbHostManager::class.java.getDeclaredField("activeConnections").apply { isAccessible = true }
            val active = activeField.get(host) as ConcurrentHashMap<String, UsbDeviceConnection>
            val conn = mock(UsbDeviceConnection::class.java)
            active["1-3"] = conn
            host.connectedDevices.value.first { it.busId == "1-3" }.isAttached = true

            SunshineHandoffManager.setMode(HandoffMode.LOCAL_ANDROID_TV)
            assertFalse(active.containsKey("1-3"))
            verify(conn).close()
            // The list must stop showing it as in use once the stream is over.
            assertFalse(host.connectedDevices.value.first { it.busId == "1-3" }.isAttached)
        } finally {
            host.destroy()
        }
    }
}
