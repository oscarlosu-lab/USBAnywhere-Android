package com.usbanywhere.server

import android.hardware.usb.UsbConstants
import com.usbanywhere.data.UsbExportedDevice
import com.usbanywhere.data.UsbInterfaceInfo

data class UsbDeviceDiagnosticReport(
    val busId: String,
    val vidPid: String,
    val speedLabel: String,
    val deviceClassTriple: String,
    val hasUsbPermission: Boolean,
    val isCompositeHid: Boolean,
    val isCompositeHidKeyboard: Boolean,
    val isUvcCamera: Boolean,
    val hasVideoPermission: Boolean?,
    val interfaceSummary: String,
    val lastError: String?,
    val readableStatus: String,
    val guidance: String?,
    val hasIssue: Boolean
)

object UsbDeviceDiagnostics {

    fun interfaceClassName(cls: Int): String = when (cls) {
        UsbConstants.USB_CLASS_AUDIO -> "Audio"
        UsbConstants.USB_CLASS_COMM -> "CDC"
        UsbConstants.USB_CLASS_HID -> "HID"
        UsbConstants.USB_CLASS_MASS_STORAGE -> "MassStorage"
        UsbConstants.USB_CLASS_HUB -> "Hub"
        UsbConstants.USB_CLASS_CDC_DATA -> "CDC-Data"
        UsbConstants.USB_CLASS_VIDEO -> "UVC"
        UsbConstants.USB_CLASS_WIRELESS_CONTROLLER -> "Wireless"
        UsbConstants.USB_CLASS_VENDOR_SPEC -> "Vendor"
        else -> "Class($cls)"
    }

    fun formatInterfaces(interfaces: List<UsbInterfaceInfo>): String {
        if (interfaces.isEmpty()) return "none (0 interfaces enumerated)"
        return interfaces.joinToString(", ") { iface ->
            val name = interfaceClassName(iface.interfaceClass)
            "IF#${iface.interfaceNumber}: $name(${iface.interfaceClass}/${iface.interfaceSubclass}/${iface.interfaceProtocol}, ep=${iface.endpointCount})"
        }
    }

    fun isHidKeyboardInterface(iface: UsbInterfaceInfo): Boolean =
        iface.interfaceClass == UsbConstants.USB_CLASS_HID &&
            iface.interfaceSubclass == 1 &&
            iface.interfaceProtocol == 1

    fun isCompositeHid(interfaces: List<UsbInterfaceInfo>): Boolean =
        interfaces.size > 1 && interfaces.any { it.interfaceClass == UsbConstants.USB_CLASS_HID }

    fun isCompositeHidKeyboard(interfaces: List<UsbInterfaceInfo>): Boolean =
        interfaces.size > 1 && interfaces.any { isHidKeyboardInterface(it) }

    fun isUvcDevice(deviceClass: Int, interfaces: List<UsbInterfaceInfo>): Boolean =
        deviceClass == UsbConstants.USB_CLASS_VIDEO ||
            interfaces.any { it.interfaceClass == UsbConstants.USB_CLASS_VIDEO }

    fun analyze(
        device: UsbExportedDevice,
        hasVideoPermission: Boolean? = null,
        lastError: String? = null
    ): UsbDeviceDiagnosticReport {
        val vidPid = "${device.vendorHex}:${device.productHex}"
        val deviceClassTriple = "${device.deviceClass}/${device.deviceSubclass}/${device.deviceProtocol}"
        val compositeHid = isCompositeHid(device.interfaces)
        val compositeKeyboard = isCompositeHidKeyboard(device.interfaces)
        val uvc = isUvcDevice(device.deviceClass, device.interfaces)
        val ifaceSummary = formatInterfaces(device.interfaces)
        val cleanError = lastError?.trim()?.takeIf { it.isNotEmpty() }

        val effectiveVideoPerm = if (uvc) hasVideoPermission else null
        val hasIssue = !device.hasPermission ||
            cleanError != null ||
            (uvc && effectiveVideoPerm == false) ||
            device.interfaces.isEmpty()

        val readableStatus = when {
            cleanError != null -> cleanError
            uvc && effectiveVideoPerm == false ->
                "Missing Android Video/Camera runtime permission (required before USB access on Android 10+ / Horizon OS)"
            device.interfaces.isEmpty() ->
                "Android USB Host enumerated 0 interfaces for this device"
            !device.hasPermission && compositeKeyboard ->
                "UsbManager.hasPermission=false on composite HID keyboard"
            !device.hasPermission && uvc ->
                "UsbManager.hasPermission=false on UVC camera"
            !device.hasPermission ->
                "UsbManager.hasPermission=false (tap Grant Android USB Permission)"
            else ->
                "USB Host ready (no-root)"
        }

        val guidance = when {
            uvc && (effectiveVideoPerm == false || !device.hasPermission || cleanError != null) ->
                "UVC Camera (class 14): Android requires Camera / Horizon USB_CAMERA permission before UsbManager.requestPermission can succeed."
            (compositeKeyboard || compositeHid) && (!device.hasPermission || cleanError != null) ->
                "Composite HID (${device.interfaces.size} interfaces): Android's input driver may intercept keyboards/media keys in rootless mode. Re-tap Grant, or unplug/replug OTG."
            device.interfaces.isEmpty() ->
                "No USB interfaces exposed by Android USB Host API; try a powered OTG hub or another USB-C cable."
            else -> null
        }

        return UsbDeviceDiagnosticReport(
            busId = device.busId,
            vidPid = vidPid,
            speedLabel = device.speedLabel,
            deviceClassTriple = deviceClassTriple,
            hasUsbPermission = device.hasPermission,
            isCompositeHid = compositeHid,
            isCompositeHidKeyboard = compositeKeyboard,
            isUvcCamera = uvc,
            hasVideoPermission = effectiveVideoPerm,
            interfaceSummary = ifaceSummary,
            lastError = cleanError,
            readableStatus = readableStatus,
            guidance = guidance,
            hasIssue = hasIssue
        )
    }

    fun buildTechnicalReport(
        report: UsbDeviceDiagnosticReport,
        sdkInt: Int,
        appLabel: String = "USBAnywhere-Android"
    ): String = buildString {
        appendLine("$appLabel USB Diagnostic (Android API $sdkInt, Mode: Rootless USB Host)")
        appendLine("VID:PID=${report.vidPid} | BusID=${report.busId} | Speed=${report.speedLabel}")
        appendLine("DeviceClass=${report.deviceClassTriple} | CompositeHID=${report.isCompositeHid} (Keyboard=${report.isCompositeHidKeyboard}) | UVC=${report.isUvcCamera}")
        appendLine("Interfaces=${report.interfaceSummary}")
        appendLine("UsbManager.hasPermission=${report.hasUsbPermission}")
        appendLine("VideoPermission=${report.hasVideoPermission?.let { if (it) "granted" else "denied" } ?: "N/A"}")
        appendLine("Status=${report.readableStatus}")
        append("LastError=${report.lastError ?: "None"}")
    }

    fun buildEnumerationDiagnostic(
        deviceCount: Int,
        filteredHubCount: Int,
        lastEnumError: String?,
        sdkInt: Int,
        appLabel: String = "USBAnywhere-Android"
    ): String = buildString {
        appendLine("$appLabel USB Enumeration Diagnostic (Android API $sdkInt, Mode: Rootless USB Host)")
        appendLine("EnumeratedDevices=$deviceCount | FilteredHubs=$filteredHubCount")
        append("LastEnumerationError=${lastEnumError?.takeIf { it.isNotBlank() } ?: "None"}")
    }
}
