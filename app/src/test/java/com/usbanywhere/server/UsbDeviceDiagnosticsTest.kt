package com.usbanywhere.server

import android.hardware.usb.UsbConstants
import com.usbanywhere.data.UsbExportedDevice
import com.usbanywhere.data.UsbInterfaceInfo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UsbDeviceDiagnosticsTest {

    @Test
    fun compositeHidKeyboardWithoutPermissionReportsReadableStatusAndGuidance() {
        val keyboard = UsbExportedDevice(
            busId = "1-2",
            path = "/sys/bus/usb/devices/1-2",
            busNum = 1,
            devNum = 2,
            speed = 2,
            vendorId = 0x046D,
            productId = 0xC31C,
            deviceClass = 0,
            deviceSubclass = 0,
            deviceProtocol = 0,
            interfaces = listOf(
                UsbInterfaceInfo(0, UsbConstants.USB_CLASS_HID, 1, 1, 1),
                UsbInterfaceInfo(1, UsbConstants.USB_CLASS_HID, 0, 0, 1)
            ),
            productName = "USB Keyboard",
            hasPermission = false
        )

        val report = UsbDeviceDiagnostics.analyze(keyboard)
        assertTrue(report.isCompositeHid)
        assertTrue(report.isCompositeHidKeyboard)
        assertFalse(report.isUvcCamera)
        assertTrue(report.hasIssue)
        assertTrue(report.readableStatus.contains("UsbManager.hasPermission=false"))
        assertTrue(report.interfaceSummary.contains("HID(3/1/1, ep=1)"))
        assertTrue(report.guidance?.contains("Composite HID") == true)
    }

    @Test
    fun uvcCameraMissingVideoPermissionReportsExplicitReasonAndSanitizedReport() {
        val camera = UsbExportedDevice(
            busId = "1-3",
            path = "/sys/bus/usb/devices/1-3",
            busNum = 1,
            devNum = 3,
            speed = 3,
            vendorId = 0x28DE,
            productId = 0x2400,
            deviceClass = UsbConstants.USB_CLASS_VIDEO,
            deviceSubclass = 2,
            deviceProtocol = 0,
            interfaces = listOf(
                UsbInterfaceInfo(0, UsbConstants.USB_CLASS_VIDEO, 1, 0, 1),
                UsbInterfaceInfo(1, UsbConstants.USB_CLASS_VIDEO, 2, 0, 1)
            ),
            productName = "UVC Tracker",
            hasPermission = false
        )

        val report = UsbDeviceDiagnostics.analyze(
            device = camera,
            hasVideoPermission = false,
            lastError = "Video permission denied"
        )
        assertTrue(report.isUvcCamera)
        assertTrue(report.hasIssue)
        assertTrue(report.guidance?.contains("UVC Camera") == true)

        val text = UsbDeviceDiagnostics.buildTechnicalReport(report, sdkInt = 35, appLabel = "USBAnywhere-Android")
        assertTrue(text.contains("VID:PID=28DE:2400"))
        assertTrue(text.contains("UsbManager.hasPermission=false"))
        assertTrue(text.contains("VideoPermission=denied"))
        assertTrue(text.contains("IF#0: UVC(14/1/0, ep=1)"))
        assertTrue(text.contains("LastError=Video permission denied"))
        assertFalse(text.contains("/dev/"))
        assertFalse(text.contains("/sys/"))
        assertFalse(text.contains("/data/"))
        assertFalse(text.contains("/storage/"))
    }

    @Test
    fun enumerationDiagnosticFormatsHubOnlyAndErrorCleanly() {
        val text = UsbDeviceDiagnostics.buildEnumerationDiagnostic(
            deviceCount = 0,
            filteredHubCount = 2,
            lastEnumError = "SecurityException during deviceList",
            sdkInt = 34,
            appLabel = "USBAnywhere-Android"
        )
        assertTrue(text.contains("EnumeratedDevices=0 | FilteredHubs=2"))
        assertTrue(text.contains("LastEnumerationError=SecurityException during deviceList"))
        assertFalse(text.contains("/dev/"))
    }
}
