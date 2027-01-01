package com.usbanywhere.server

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import com.usbanywhere.data.AppPreferences
import com.usbanywhere.gaming.sunshine.DeviceHandoffPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.RETURNS_SELF
import org.mockito.Mockito.anyInt
import org.mockito.Mockito.anyString
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.doReturn
import org.mockito.Mockito.mock

/** Issue 20: remembered devices already plugged in when the server starts must be asked for, once. */
class AutoPermissionRequestTest {
    private val devices = linkedMapOf<String, UsbDevice>()
    private val granted = mutableSetOf<UsbDevice>()
    private val asked = mutableListOf<String>()
    private val stores = mutableMapOf<String, MutableMap<String, String>>()
    private val usb = mock(UsbManager::class.java)
    private val context = mock(Context::class.java)
    private var host: UsbHostManager

    init {
        doAnswer { HashMap(devices) }.`when`(usb).deviceList
        doAnswer { it.getArgument<UsbDevice>(0) in granted }.`when`(usb).hasPermission(any(UsbDevice::class.java))
        doAnswer { call ->
            val device = call.getArgument<UsbDevice>(0)
            asked.add(UsbHostManager.busIdFor(device.deviceName, device.deviceId))
        }.`when`(usb).requestPermission(any(UsbDevice::class.java), any())
        doReturn(context).`when`(context).applicationContext
        doReturn(usb).`when`(context).getSystemService(Context.USB_SERVICE)
        doReturn(mock(PackageManager::class.java)).`when`(context).packageManager
        doAnswer { prefs(it.getArgument(0)) }.`when`(context).getSharedPreferences(anyString(), anyInt())
        host = newHost()
    }

    private fun newHost() = UsbHostManager::class.java.getDeclaredConstructor(Context::class.java)
        .apply { isAccessible = true }.newInstance(context)

    private fun prefs(name: String): SharedPreferences {
        val values = stores.getOrPut(name) { mutableMapOf() }
        val prefs = mock(SharedPreferences::class.java)
        val editor = mock(SharedPreferences.Editor::class.java, RETURNS_SELF)
        doReturn(editor).`when`(prefs).edit()
        doAnswer { values.toMap() }.`when`(prefs).all
        doAnswer { values.containsKey(it.getArgument<String>(0)) }.`when`(prefs).contains(anyString())
        doAnswer { values[it.getArgument<String>(0)] ?: it.getArgument<String?>(1) }.`when`(prefs).getString(anyString(), any())
        doAnswer { values[it.getArgument(0)] = it.getArgument(1); editor }.`when`(editor).putString(anyString(), anyString())
        doAnswer { values.remove(it.getArgument<String>(0)); editor }.`when`(editor).remove(anyString())
        doAnswer { values.clear(); editor }.`when`(editor).clear()
        return prefs
    }

    private fun plug(number: Int, productId: Int = 0x0CE6, deviceClass: Int = 0): UsbDevice {
        val device = mock(UsbDevice::class.java)
        doReturn("/dev/bus/usb/001/%03d".format(number)).`when`(device).deviceName
        doReturn(1000 + number).`when`(device).deviceId
        doReturn(0x054C).`when`(device).vendorId
        doReturn(productId).`when`(device).productId
        doReturn(deviceClass).`when`(device).deviceClass
        devices[device.deviceName] = device
        return device
    }

    private fun unplug(device: UsbDevice) {
        devices.remove(device.deviceName)
        host.refreshDevices()
    }

    private fun remember(productId: Int = 0x0CE6, share: Boolean = true) =
        host.getDeviceHistory().remember(0x054C, productId, "", "Pad", share)

    private fun answer(device: UsbDevice, yes: Boolean) {
        if (yes) granted.add(device)
        host.onPermissionResult(device, yes)
    }

    @Test
    fun rememberedDevicePluggedInBeforeStartIsAskedOnce() {
        remember()
        plug(2)
        host.requestMissingPermissions()
        host.requestMissingPermissions()
        host.refreshDevices()
        host.requestMissingPermissions()
        assertEquals(listOf("1-2"), asked)
    }

    @Test
    fun nothingIsAskedWhenAlreadyGrantedUnknownBlockedOrLocalOnly() {
        remember()
        granted.add(plug(2))
        plug(3, productId = 0x0001)
        remember(0x0002, share = false)
        plug(4, productId = 0x0002)
        plug(5, productId = 0x0003, deviceClass = UsbConstants.USB_CLASS_WIRELESS_CONTROLLER)
        remember(0x0004)
        plug(6, productId = 0x0004)
        AppPreferences.setDeviceHandoffPolicy(context, "1-6", DeviceHandoffPolicy.ALWAYS_LOCAL)
        host.requestMissingPermissions()
        assertEquals(emptyList<String>(), asked)
    }

    @Test
    fun wirelessDongleTheUserChoseIsAsked() {
        remember()
        plug(2, deviceClass = UsbConstants.USB_CLASS_WIRELESS_CONTROLLER)
        host.requestMissingPermissions()
        assertEquals(listOf("1-2"), asked)
    }

    @Test
    fun severalDevicesAreAskedOneAtATime() {
        remember(0x0001)
        remember(0x0002)
        val first = plug(2, 0x0001)
        val second = plug(3, 0x0002)
        host.requestMissingPermissions()
        assertEquals(1, asked.size)
        val shown = if (asked[0] == "1-2") first else second
        answer(shown, yes = true)
        host.requestMissingPermissions()
        assertEquals(setOf("1-2", "1-3"), asked.toSet())
        assertEquals(2, asked.size)
    }

    @Test
    fun reenumeratedDeviceIsAskedAgain() {
        remember()
        val old = plug(2)
        host.requestMissingPermissions()
        answer(old, yes = true)
        unplug(old)
        plug(7)
        host.requestMissingPermissions()
        assertEquals(listOf("1-2", "1-7"), asked)
    }

    @Test
    fun denialIsRespectedAcrossReconnectsAndRestartsUntilTheUserGrantsIt() {
        remember()
        val old = plug(2)
        host.requestMissingPermissions()
        answer(old, yes = false)
        unplug(old)
        val again = plug(3)
        host.requestMissingPermissions()
        host = newHost()
        host.requestMissingPermissions()
        assertEquals(listOf("1-2"), asked)

        host.requestPermission("1-3") // the button always asks
        answer(again, yes = false)
        host.requestPermission("1-3")
        assertEquals(listOf("1-2", "1-3", "1-3"), asked)
        answer(again, yes = true)

        unplug(again)
        plug(4)
        host.requestMissingPermissions()
        assertEquals("1-4", asked.last())
    }

    @Test
    fun unpluggingWithTheDialogOpenIsNotADenial() {
        remember()
        val old = plug(2)
        host.requestMissingPermissions()
        unplug(old)
        answer(old, yes = false)
        plug(3)
        host.requestMissingPermissions()
        assertEquals(listOf("1-2", "1-3"), asked)
    }

    @Test
    fun cameraBlockedByAndroidIsNotADenialByTheUser() {
        remember()
        val old = plug(2, deviceClass = UsbConstants.USB_CLASS_VIDEO)
        doReturn(-1).`when`(context).checkPermission(anyString(), anyInt(), anyInt())
        doReturn(-1).`when`(context).checkSelfPermission(anyString())
        host.requestMissingPermissions()
        answer(old, yes = false)
        assertTrue(host.deviceErrorsFlow.value.getValue("1-2").contains("Camera"))
        unplug(old)
        plug(3, deviceClass = UsbConstants.USB_CLASS_VIDEO)
        host.requestMissingPermissions()
        assertEquals(listOf("1-2", "1-3"), asked)
    }

    @Test
    fun forgettingTheDeviceAlsoForgetsTheDenial() {
        remember()
        val old = plug(2)
        host.requestMissingPermissions()
        answer(old, yes = false)
        unplug(old)
        host.getDeviceHistory().forgetModel(0x054C, 0x0CE6)
        remember()
        plug(3)
        host.requestMissingPermissions()
        assertEquals(listOf("1-2", "1-3"), asked)
    }

    @Test
    fun temporarilyUnboundDeviceIsNotAsked() {
        remember()
        plug(2)
        host.refreshDevices()
        host.setTemporaryShare("1-2", false)
        host.requestMissingPermissions()
        assertEquals(emptyList<String>(), asked)
    }
}
