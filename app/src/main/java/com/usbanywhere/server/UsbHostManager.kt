package com.usbanywhere.server

import android.Manifest
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.usbanywhere.data.AppPreferences
import com.usbanywhere.data.SharedDeviceHistory
import com.usbanywhere.data.UsbExportedDevice
import com.usbanywhere.data.UsbInterfaceInfo
import com.usbanywhere.gaming.sunshine.DeviceHandoffPolicy
import com.usbanywhere.gaming.sunshine.HandoffMode
import com.usbanywhere.gaming.sunshine.SunshineHandoffManager
import com.usbanywhere.protocol.UsbIpConstants
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

class UsbHostManager private constructor(private val context: Context) {

    companion object {
        private const val TAG = "UsbHostManager"
        /** An unanswered dialog stops holding back the next automatic request after this long. */
        private const val PERMISSION_DIALOG_TIMEOUT_NS = 60_000_000_000L
        const val ACTION_USB_PERMISSION = "com.usbanywhere.USB_PERMISSION"
        const val HORIZON_USB_CAMERA_PERMISSION = "horizonos.permission.USB_CAMERA"

        /**
         * Horizon OS (Meta Quest) splits external UVC USB camera access out of
         * android.permission.CAMERA into horizonos.permission.USB_CAMERA.
         */
        fun selectVideoDevicePermission(hasHorizonUsbCameraPermission: Boolean): String =
            if (hasHorizonUsbCameraPermission) HORIZON_USB_CAMERA_PERMISSION else Manifest.permission.CAMERA

        fun resolveVideoDevicePermission(context: Context): String {
            val hasHorizonPerm = try {
                context.packageManager.getPermissionInfo(HORIZON_USB_CAMERA_PERMISSION, 0)
                true
            } catch (_: PackageManager.NameNotFoundException) {
                false
            }
            return selectVideoDevicePermission(hasHorizonPerm)
        }

        @Volatile private var instance: UsbHostManager? = null

        /**
         * Single shared instance. The service and the UI used to create one each, so the
         * UI showed a stale list (permission granted, shared state...) until the tab was
         * re-created, and toggling "share" in the UI did not reach the server.
         */
        fun get(context: Context): UsbHostManager =
            instance ?: synchronized(this) {
                instance ?: UsbHostManager(context.applicationContext).also { instance = it }
            }

        /** "/dev/bus/usb/001/005" -> (1, 5). Falls back to (1, deviceId). */
        fun parseBusDev(deviceName: String, deviceId: Int): Pair<Int, Int> {
            val parts = deviceName.trimEnd('/').split('/')
            val bus = parts.getOrNull(parts.size - 2)?.toIntOrNull()
            val dev = parts.lastOrNull()?.toIntOrNull()
            return if (bus != null && dev != null) bus to dev else 1 to deviceId
        }

        fun busIdFor(deviceName: String, deviceId: Int): String {
            val (bus, dev) = parseBusDev(deviceName, deviceId)
            return "$bus-$dev"
        }

        /**
         * Selects non-EP0 Bulk endpoint addresses for USB 2.0 §9.4.7 data-toggle reset on SET_CONFIGURATION.
         * Strictly skips Interrupt and Isochronous endpoints so HID/joystick/gamepad/audio/camera devices
         * are never disturbed.
         */
        fun selectBulkEndpointAddressesForReset(endpoints: List<Pair<Int, Int>>): List<Int> {
            val seen = LinkedHashSet<Int>()
            for ((type, address) in endpoints) {
                if (type == UsbConstants.USB_ENDPOINT_XFER_BULK && (address and 0x0F) != 0) {
                    seen.add(address and 0xFF)
                }
            }
            return seen.toList()
        }

        /**
         * Android does not expose the negotiated speed of a host-mode device, so it is
         * deduced from the endpoint descriptors (which Android reports for the speed the
         * device is actually running at):
         *  - bulk 1024 bytes                      -> SuperSpeed
         *  - bulk 512 or interrupt/iso > 64 bytes -> High Speed
         *  - anything else                        -> Full Speed (descriptor-valid for LS/FS/HS devices)
         * Reporting High Speed for a Full Speed device (old behaviour) makes Windows reject
         * the descriptors (bMaxPacketSize0 != 64, bulk 64 bytes are invalid at HS).
         */
        fun deduceSpeed(endpoints: List<Pair<Int, Int>>): Int {
            var speed = UsbIpConstants.USB_SPEED_FULL
            for ((type, maxPacket) in endpoints) {
                val size = maxPacket and 0x7FF
                when (type) {
                    UsbConstants.USB_ENDPOINT_XFER_BULK -> {
                        if (size >= 1024) return UsbIpConstants.USB_SPEED_SUPER
                        if (size >= 512) speed = UsbIpConstants.USB_SPEED_HIGH
                    }
                    UsbConstants.USB_ENDPOINT_XFER_INT -> if (size > 64) speed = UsbIpConstants.USB_SPEED_HIGH
                    UsbConstants.USB_ENDPOINT_XFER_ISOC -> if (size > 1023 || (maxPacket shr 11) != 0) speed = UsbIpConstants.USB_SPEED_HIGH
                }
            }
            return speed
        }

        fun isHubDevice(deviceClass: Int, interfaceClasses: List<Int>): Boolean {
            if (deviceClass == UsbConstants.USB_CLASS_HUB) return true
            if (deviceClass != 0 || interfaceClasses.isEmpty()) return false
            return interfaceClasses.all { it == UsbConstants.USB_CLASS_HUB }
        }

        /**
         * Identifies built-in or standalone Bluetooth / Wi-Fi wireless controller USB devices (class 0xE0),
         * including Misc IAD combo chips (deviceClass 0xEF) that expose a 0xE0 wireless interface.
         * Leaves HID gamepads (0x03), vendor dongles (0xFF), audio (0x01), UVC (0x0E), storage (0x08),
         * and CDC/Ethernet (0x02) untouched.
         */
        fun isWirelessControllerDevice(deviceClass: Int, interfaceClasses: List<Int>): Boolean {
            if (deviceClass == UsbConstants.USB_CLASS_WIRELESS_CONTROLLER) return true
            return interfaceClasses.any { it == UsbConstants.USB_CLASS_WIRELESS_CONTROLLER }
        }

        fun isAllowedByHandoffPolicy(policy: DeviceHandoffPolicy, mode: HandoffMode): Boolean =
            SunshineHandoffManager.shouldForwardDevice(policy, mode)

        /**
         * Parses Android UsbDevice.getVersion() ("major.minor", e.g. "5.43" or "12.09")
         * into 16-bit USB BCD format (0x0543 / 0x1209). Falls back to 0x0100 when absent or malformed.
         */
        internal fun parseBcdDeviceVersion(version: String?, fallback: Int = 0x0100): Int {
            val trimmed = version?.trim().orEmpty()
            val dot = trimmed.indexOf('.')
            if (dot <= 0 || dot != trimmed.lastIndexOf('.')) return fallback
            val majorStr = trimmed.substring(0, dot)
            val minorStr = trimmed.substring(dot + 1)
            if (majorStr.length !in 1..2 || minorStr.length != 2) return fallback
            if (!majorStr.all { it.isDigit() } || !minorStr.all { it.isDigit() }) return fallback
            val major = majorStr.toInt()
            val minor = minorStr.toInt()
            val bcdMajor = ((major / 10) shl 4) or (major % 10)
            val bcdMinor = ((minor / 10) shl 4) or (minor % 10)
            return (bcdMajor shl 8) or bcdMinor
        }
    }

    /** Extra device-descriptor data that is only available once the device is opened. */
    data class DescriptorInfo(val bcdDevice: Int, val speed: Int)

    private val usbManager: UsbManager =
        context.getSystemService(Context.USB_SERVICE) as UsbManager

    private val _connectedDevices = MutableStateFlow<List<UsbExportedDevice>>(emptyList())
    val connectedDevices: StateFlow<List<UsbExportedDevice>> = _connectedDevices.asStateFlow()

    private val deviceErrors = ConcurrentHashMap<String, String>()
    private val _deviceErrors = MutableStateFlow<Map<String, String>>(emptyMap())
    val deviceErrorsFlow: StateFlow<Map<String, String>> = _deviceErrors.asStateFlow()

    private val _lastEnumerationError = MutableStateFlow<String?>(null)
    val lastEnumerationError: StateFlow<String?> = _lastEnumerationError.asStateFlow()

    private val _filteredHubCount = MutableStateFlow(0)
    val filteredHubCount: StateFlow<Int> = _filteredHubCount.asStateFlow()

    private fun setDeviceError(busId: String, message: String?) {
        if (message.isNullOrBlank()) {
            deviceErrors.remove(busId)
        } else {
            deviceErrors[busId] = message.trim()
        }
        _deviceErrors.value = deviceErrors.toMap()
    }

    fun recordVideoPermissionDenied(busId: String, permissionName: String) {
        setDeviceError(
            busId,
            "Video permission ($permissionName) denied — Android requires it before USB permission for UVC devices."
        )
    }

    private val activeConnections = ConcurrentHashMap<String, UsbDeviceConnection>()
    private val claimedInterfaces = ConcurrentHashMap<String, MutableList<UsbInterface>>()
    private val sharedStates = ConcurrentHashMap<String, Boolean>()
    private val temporarilyUnbound = ConcurrentHashMap.newKeySet<String>()
    /** busId -> when its permission dialog was opened (System.nanoTime) */
    private val pendingPermissions = ConcurrentHashMap<String, Long>()
    /** Devices already asked about since they were plugged in. */
    private val askedPermissions = ConcurrentHashMap.newKeySet<String>()
    private val descriptorCache = ConcurrentHashMap<String, DescriptorInfo>()
    private val deviceHistory = SharedDeviceHistory(context)
    /** busId -> (interface number -> current alternate setting) */
    private val currentAlt = ConcurrentHashMap<String, ConcurrentHashMap<Int, Int>>()

    fun getDeviceHistory(): SharedDeviceHistory = deviceHistory

    private val handoffModeListener: (HandoffMode) -> Unit = { enforceHandoffPolicies() }

    private fun isHub(device: UsbDevice): Boolean {
        val ifaces = (0 until device.interfaceCount).map { device.getInterface(it).interfaceClass }
        return isHubDevice(device.deviceClass, ifaces)
    }

    private fun isWirelessController(device: UsbDevice): Boolean {
        val ifaces = (0 until device.interfaceCount).map { device.getInterface(it).interfaceClass }
        return isWirelessControllerDevice(device.deviceClass, ifaces)
    }

    fun isAllowedByHandoffPolicy(busId: String): Boolean {
        val policy = AppPreferences.getDeviceHandoffPolicy(context, busId)
        return isAllowedByHandoffPolicy(policy, SunshineHandoffManager.currentMode.value)
    }

    fun isExportAllowed(busId: String): Boolean {
        val dev = _connectedDevices.value.find { it.busId == busId } ?: return false
        return dev.isShared && isAllowedByHandoffPolicy(busId)
    }

    @Synchronized
    fun enforceHandoffPolicies() {
        var closed = false
        for (busId in activeConnections.keys.toList()) {
            if (!isExportAllowed(busId)) {
                Log.i(TAG, "Closing $busId: no longer allowed by device handoff policy")
                closed = closeDevice(busId) || closed
            }
        }
        // The session worker sees the connection already closed and leaves the device marked as in use.
        if (closed) refreshDevices()
    }

    private fun safeSerial(device: UsbDevice): String =
        try { device.serialNumber?.trim().orEmpty() } catch (_: Throwable) { "" }

    private fun safeDisplayName(device: UsbDevice): String {
        val prod = try { device.productName?.trim().orEmpty() } catch (_: Throwable) { "" }
        val mfg = try { device.manufacturerName?.trim().orEmpty() } catch (_: Throwable) { "" }
        return when {
            prod.isNotEmpty() && mfg.isNotEmpty() && !prod.startsWith(mfg, ignoreCase = true) -> "$mfg $prod"
            prod.isNotEmpty() -> prod
            mfg.isNotEmpty() -> mfg
            else -> "%04X:%04X".format(device.vendorId, device.productId)
        }
    }

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                ACTION_USB_PERMISSION -> {
                    val device: UsbDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
                    }
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    Log.i(TAG, "USB Permission result for ${device?.deviceName}: granted=$granted")
                    if (device != null && !isHub(device)) {
                        onPermissionResult(device, granted)
                    }
                    refreshDevices()
                    requestMissingPermissionsIfActive()
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    val device: UsbDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
                    }
                    Log.i(TAG, "USB device attach event received: ${device?.deviceName}")
                    refreshDevices()
                    requestMissingPermissionsIfActive()
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    Log.i(TAG, "USB device detach event received")
                    refreshDevices()
                    requestMissingPermissionsIfActive()
                }
            }
        }
    }

    @Synchronized
    internal fun onPermissionResult(device: UsbDevice, granted: Boolean) {
        val busId = busIdFor(device.deviceName, device.deviceId)
        pendingPermissions.remove(busId)
        if (granted) {
            setDeviceError(busId, null)
            deviceHistory.setPermissionDenied(device.vendorId, device.productId, false)
            val defaultShare = !isWirelessController(device)
            if (sharedStates.getOrDefault(busId, defaultShare)) {
                deviceHistory.remember(
                    device.vendorId,
                    device.productId,
                    safeSerial(device),
                    safeDisplayName(device),
                    autoShare = true
                )
            }
        } else {
            val vidPid = "%04X:%04X".format(device.vendorId, device.productId)
            val isUvc = device.deviceClass == UsbConstants.USB_CLASS_VIDEO ||
                (0 until device.interfaceCount).any { device.getInterface(it).interfaceClass == UsbConstants.USB_CLASS_VIDEO }
            val hasCompositeHid = device.interfaceCount > 1 &&
                (0 until device.interfaceCount).any { device.getInterface(it).interfaceClass == UsbConstants.USB_CLASS_HID }
            val reason = when {
                isUvc -> "USB permission denied for UVC device ($vidPid). Ensure Camera/USB_CAMERA permission is granted first."
                hasCompositeHid -> "USB permission denied for composite HID ($vidPid). Android input driver may intercept keyboards in rootless mode."
                else -> "USB permission denied by user or OS policy for $vidPid."
            }
            setDeviceError(busId, reason)
            // Unplugging with the dialog open, or a camera Android blocks by itself, is not the user saying no.
            val stillPresent = findNativeDevice(busId)?.deviceId == device.deviceId
            val blockedByAndroid = isUvc && ContextCompat.checkSelfPermission(
                context, resolveVideoDevicePermission(context)
            ) != PackageManager.PERMISSION_GRANTED
            if (stillPresent && !blockedByAndroid) {
                deviceHistory.setPermissionDenied(device.vendorId, device.productId, true)
            }
        }
    }

    private fun requestMissingPermissionsIfActive() {
        if (AppPreferences.isAutostartOnUsb(context) || UsbIpServerService.serverStats.value.isRunning) {
            requestMissingPermissions()
        }
    }

    /**
     * Asks for the devices the user already chose to share that Android has not granted yet, including
     * those plugged in before the server started. One dialog at a time, once per connection, and never
     * again for a model the user refused until they grant it with the button.
     */
    @Synchronized
    fun requestMissingPermissions() {
        refreshDevices()
        val now = System.nanoTime()
        if (pendingPermissions.values.any { now - it < PERMISSION_DIALOG_TIMEOUT_NS }) return
        for (dev in _connectedDevices.value) {
            if (dev.hasPermission || !dev.isShared || dev.busId in askedPermissions) continue
            if (AppPreferences.getDeviceHandoffPolicy(context, dev.busId) == DeviceHandoffPolicy.ALWAYS_LOCAL) continue
            val raw = findNativeDevice(dev.busId) ?: continue
            if (deviceHistory.lookupAutoShare(raw.vendorId, raw.productId, safeSerial(raw)) != true) continue
            if (deviceHistory.isPermissionDenied(raw.vendorId, raw.productId)) continue
            Log.i(TAG, "Auto-requesting USB permission for remembered device ${dev.busId}")
            requestPermission(dev.busId)
            if (pendingPermissions.containsKey(dev.busId)) return
        }
    }

    init {
        val filter = IntentFilter().apply {
            addAction(ACTION_USB_PERMISSION)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(context, usbReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        SunshineHandoffManager.addModeListener(handoffModeListener)
        refreshDevices()
    }

    fun destroy() {
        SunshineHandoffManager.removeModeListener(handoffModeListener)
        try {
            context.unregisterReceiver(usbReceiver)
        } catch (_: Exception) {}
        closeAll()
    }

    /**
     * Scans currently connected OTG USB devices.
     */
    @Synchronized
    fun refreshDevices() {
        val deviceList = try {
            _lastEnumerationError.value = null
            usbManager.deviceList
        } catch (t: Throwable) {
            val msg = "${t.javaClass.simpleName}: ${t.message ?: "failed to query UsbManager.deviceList"}"
            Log.e(TAG, "Enumeration failed: $msg", t)
            _lastEnumerationError.value = msg
            return
        }
        val exportedList = mutableListOf<UsbExportedDevice>()
        val present = mutableSetOf<String>()
        var hubCount = 0

        for ((_, usbDev) in deviceList) {
            if (isHub(usbDev)) {
                hubCount++
                continue
            }
            val (busNum, devNum) = parseBusDev(usbDev.deviceName, usbDev.deviceId)
            val busId = "$busNum-$devNum"
            present.add(busId)
            if (!sharedStates.containsKey(busId)) {
                deviceHistory.lookupAutoShare(usbDev.vendorId, usbDev.productId, safeSerial(usbDev))?.let {
                    sharedStates[busId] = it
                }
            }

            // Keep wireless controllers (0xE0) visible so external BT dongles remain usable when chosen,
            // but default them to unshared so built-in TV/SoC BT+WiFi chips are never auto-exposed.
            val defaultAutoShare = !isWirelessController(usbDev)
            val autoShare = sharedStates.getOrDefault(busId, defaultAutoShare)

            // Only alternate setting 0 counts as an interface (Android lists every alt setting)
            val interfaces = mutableListOf<UsbInterfaceInfo>()
            for (i in 0 until usbDev.interfaceCount) {
                val iface = usbDev.getInterface(i)
                if (iface.alternateSetting != 0) continue
                interfaces.add(
                    UsbInterfaceInfo(
                        interfaceNumber = iface.id,
                        interfaceClass = iface.interfaceClass,
                        interfaceSubclass = iface.interfaceSubclass,
                        interfaceProtocol = iface.interfaceProtocol,
                        endpointCount = iface.endpointCount
                    )
                )
            }

            val prodName = try { usbDev.productName ?: "USB Device" } catch (_: Exception) { "USB Device" }
            val mfgName = try { usbDev.manufacturerName ?: "Generic" } catch (_: Exception) { "Generic" }
            val cached = descriptorCache[busId]
            val configValue = if (usbDev.configurationCount > 0) usbDev.getConfiguration(0).id else 1

            exportedList.add(
                UsbExportedDevice(
                    busId = busId,
                    path = "/sys/bus/usb/devices/$busId",
                    busNum = busNum,
                    devNum = devNum,
                    speed = cached?.speed ?: mapUsbSpeed(usbDev),
                    vendorId = usbDev.vendorId,
                    productId = usbDev.productId,
                    bcdDevice = cached?.bcdDevice ?: parseBcdDeviceVersion(runCatching { usbDev.version }.getOrNull()),
                    deviceClass = usbDev.deviceClass,
                    deviceSubclass = usbDev.deviceSubclass,
                    deviceProtocol = usbDev.deviceProtocol,
                    configurationValue = configValue,
                    numConfigurations = usbDev.configurationCount.coerceAtLeast(1),
                    interfaces = interfaces,
                    productName = prodName,
                    manufacturerName = mfgName,
                    autoShare = autoShare,
                    isShared = autoShare && busId !in temporarilyUnbound,
                    hasPermission = usbManager.hasPermission(usbDev),
                    isAttached = activeConnections.containsKey(busId)
                )
            )
        }
        temporarilyUnbound.retainAll(present)
        askedPermissions.retainAll(present)
        pendingPermissions.keys.retainAll(present)
        sharedStates.keys.retainAll(present)
        descriptorCache.keys.retainAll(present)
        if (deviceErrors.keys.retainAll(present)) {
            _deviceErrors.value = deviceErrors.toMap()
        }
        _filteredHubCount.value = hubCount
        _connectedDevices.value = exportedList
    }

    private fun mapUsbSpeed(device: UsbDevice): Int {
        val eps = mutableListOf<Pair<Int, Int>>()
        for (i in 0 until device.interfaceCount) {
            val iface = device.getInterface(i)
            for (e in 0 until iface.endpointCount) {
                val ep = iface.getEndpoint(e)
                eps.add(ep.type to ep.maxPacketSize)
            }
        }
        return deduceSpeed(eps)
    }

    /**
     * Reads data only available with an open connection (bcdDevice, HS capability) and
     * returns the device entry updated with it.
     */
    fun refineDevice(busId: String, conn: UsbDeviceConnection): UsbExportedDevice? {
        val base = _connectedDevices.value.find { it.busId == busId } ?: return null
        val raw = try { conn.rawDescriptors } catch (_: Exception) { null }
        var bcdDevice = base.bcdDevice
        var speed = base.speed
        if (raw != null && raw.size >= 18 && raw[1].toInt() == 1) {
            bcdDevice = (raw[12].toInt() and 0xFF) or ((raw[13].toInt() and 0xFF) shl 8)
            val bcdUsb = (raw[2].toInt() and 0xFF) or ((raw[3].toInt() and 0xFF) shl 8)
            val maxPacket0 = raw[7].toInt() and 0xFF
            val isPureHid = base.deviceClass == UsbConstants.USB_CLASS_HID ||
                (base.interfaces.isNotEmpty() && base.interfaces.all { it.interfaceClass == UsbConstants.USB_CLASS_HID })
            if (speed == UsbIpConstants.USB_SPEED_FULL && bcdUsb >= 0x0200 && maxPacket0 == 64 && !isPureHid) {
                // Ambiguous FS/HS: a HS-capable device answers DEVICE_QUALIFIER, FS-only devices stall.
                // Skip on pure HID devices (keyboards/mice/gamepads) whose EP0 can lock up on 0x0600 stalls.
                val q = ByteArray(10)
                val n = try { conn.controlTransfer(0x80, 0x06, 0x0600, 0, q, q.size, 1000) } catch (_: Exception) { -1 }
                if (n >= 10 && q[1].toInt() == 6) speed = UsbIpConstants.USB_SPEED_HIGH
            }
            Log.i(TAG, "Device $busId: bcdUSB=0x${Integer.toHexString(bcdUsb)} maxPacket0=$maxPacket0 bcdDevice=0x${Integer.toHexString(bcdDevice)} speed=$speed")
        }
        descriptorCache[busId] = DescriptorInfo(bcdDevice, speed)
        return base.copy(bcdDevice = bcdDevice, speed = speed)
    }

    fun requiresCameraPermission(busId: String): Boolean {
        val rawDev = findNativeDevice(busId) ?: return false
        if (rawDev.deviceClass == android.hardware.usb.UsbConstants.USB_CLASS_VIDEO) return true
        for (i in 0 until rawDev.interfaceCount) {
            if (rawDev.getInterface(i).interfaceClass == android.hardware.usb.UsbConstants.USB_CLASS_VIDEO) {
                return true
            }
        }
        return false
    }

    /**
     * Request runtime permission for device if needed.
     */
    @Synchronized
    fun requestPermission(busId: String) {
        val rawDev = findNativeDevice(busId) ?: run {
            setDeviceError(busId, "USB device no longer present during permission request")
            return
        }
        val granted = usbManager.hasPermission(rawDev)
        Log.i(
            TAG,
            "requestPermission(busId=$busId, vid=0x${rawDev.vendorId.toString(16)}, pid=0x${rawDev.productId.toString(16)}, hasPermission=$granted, requiresVideoPerm=${requiresCameraPermission(busId)})"
        )
        if (!granted) {
            askedPermissions.add(busId)
            pendingPermissions[busId] = System.nanoTime()
            try {
                val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                } else {
                    PendingIntent.FLAG_UPDATE_CURRENT
                }
                val intent = Intent(ACTION_USB_PERMISSION).apply { setPackage(context.packageName) }
                val pendingIntent = PendingIntent.getBroadcast(context, rawDev.deviceId, intent, flags)
                usbManager.requestPermission(rawDev, pendingIntent)
            } catch (t: Throwable) {
                pendingPermissions.remove(busId)
                val msg = "${t.javaClass.simpleName}: ${t.message ?: "requestPermission failed"}"
                Log.e(TAG, "requestPermission failed for $busId: $msg", t)
                setDeviceError(busId, msg)
            }
        } else {
            setDeviceError(busId, null)
        }
    }

    fun hasPermission(busId: String): Boolean {
        val rawDev = findNativeDevice(busId) ?: return false
        return usbManager.hasPermission(rawDev)
    }

    /** Control commands affect only the current USB instance, never its remembered preference. */
    @Synchronized
    internal fun setTemporaryShare(busId: String, bind: Boolean): Boolean {
        val device = findNativeDevice(busId) ?: return false
        if (bind) {
            val localChoice = sharedStates[busId]
                ?: deviceHistory.lookupAutoShare(device.vendorId, device.productId, safeSerial(device))
                ?: !isWirelessController(device)
            if (!localChoice) return false
            temporarilyUnbound.remove(busId)
        } else {
            // UNBIND has no session ID and could arrive after another client imported the device.
            if (activeConnections.containsKey(busId)) return false
            temporarilyUnbound.add(busId)
        }
        refreshDevices()
        return true
    }

    @Synchronized
    fun setDeviceShared(busId: String, shared: Boolean) {
        temporarilyUnbound.remove(busId)
        sharedStates[busId] = shared
        findNativeDevice(busId)?.let { dev ->
            deviceHistory.remember(
                dev.vendorId,
                dev.productId,
                safeSerial(dev),
                safeDisplayName(dev),
                autoShare = shared
            )
        }
        if (!shared) {
            closeDevice(busId)
        }
        refreshDevices()
    }

    fun findNativeDevice(busId: String): UsbDevice? =
        usbManager.deviceList.values.firstOrNull { !isHub(it) && busIdFor(it.deviceName, it.deviceId) == busId }

    /**
     * Opens USB connection and claims all interfaces (detaching Android's own drivers).
     */
    @Synchronized
    fun openDevice(busId: String, forceReopen: Boolean = false): UsbDeviceConnection? {
        if (sharedStates[busId] == false || busId in temporarilyUnbound) {
            Log.w(TAG, "Refusing to open device $busId: not shared")
            return null
        }
        if (forceReopen) {
            closeDevice(busId)
        } else {
            activeConnections[busId]?.let { return it }
        }

        val rawDev = findNativeDevice(busId) ?: return null
        if (!usbManager.hasPermission(rawDev)) {
            Log.e(TAG, "Cannot open device $busId: Missing permission")
            setDeviceError(busId, "UsbManager.hasPermission=false — tap Grant Android USB Permission")
            return null
        }

        val conn = usbManager.openDevice(rawDev) ?: run {
            Log.e(TAG, "UsbManager.openDevice failed for $busId")
            setDeviceError(busId, "UsbManager.openDevice returned null (OS/driver busy or permission revoked)")
            return null
        }

        val claimed = mutableListOf<UsbInterface>()
        val alts = ConcurrentHashMap<Int, Int>()
        val claimFailures = mutableListOf<String>()
        for (i in 0 until rawDev.interfaceCount) {
            val iface = rawDev.getInterface(i)
            if (iface.alternateSetting != 0 || alts.containsKey(iface.id)) continue
            alts[iface.id] = 0
            if (conn.claimInterface(iface, true)) {
                claimed.add(iface)
                Log.d(TAG, "Claimed interface ${iface.id} on $busId")
            } else {
                Log.w(TAG, "Failed to claim interface ${iface.id} on $busId")
                claimFailures.add("IF#${iface.id}(${iface.interfaceClass}/${iface.interfaceSubclass}/${iface.interfaceProtocol})")
            }
        }
        if (claimFailures.isNotEmpty()) {
            setDeviceError(busId, "OS refused claimInterface on ${claimFailures.joinToString(", ")} in rootless mode")
        } else {
            setDeviceError(busId, null)
        }

        activeConnections[busId] = conn
        claimedInterfaces[busId] = claimed
        currentAlt[busId] = alts
        return conn
    }

    /** Handles SET_INTERFACE through the Android API (the kernel must know about it). */
    fun setInterface(busId: String, conn: UsbDeviceConnection, ifaceNum: Int, alt: Int): Boolean {
        val rawDev = findNativeDevice(busId) ?: return false
        for (i in 0 until rawDev.interfaceCount) {
            val iface = rawDev.getInterface(i)
            if (iface.id == ifaceNum && iface.alternateSetting == alt) {
                val ok = conn.setInterface(iface)
                if (ok) currentAlt[busId]?.put(ifaceNum, alt)
                return ok
            }
        }
        return false
    }

    /** Returns true if [value] is the configuration already active (Android configures devices itself). */
    fun isCurrentConfiguration(busId: String, value: Int): Boolean {
        val rawDev = findNativeDevice(busId) ?: return false
        if (value == 0) return false
        return rawDev.configurationCount == 0 || rawDev.getConfiguration(0).id == value
    }

    fun resetAltSettings(busId: String) {
        currentAlt[busId]?.replaceAll { _, _ -> 0 }
    }

    @Synchronized
    fun getClaimedBulkEndpointAddresses(busId: String): List<Int> {
        val interfaces = claimedInterfaces[busId] ?: run {
            val rawDev = findNativeDevice(busId) ?: return emptyList()
            val seenIfaces = HashSet<Int>()
            val list = mutableListOf<UsbInterface>()
            for (i in 0 until rawDev.interfaceCount) {
                val iface = rawDev.getInterface(i)
                if (iface.alternateSetting == 0 && seenIfaces.add(iface.id)) {
                    list.add(iface)
                }
            }
            list
        }
        val pairs = mutableListOf<Pair<Int, Int>>()
        for (iface in interfaces) {
            for (e in 0 until iface.endpointCount) {
                val ep = iface.getEndpoint(e)
                pairs.add(ep.type to ep.address)
            }
        }
        return selectBulkEndpointAddressesForReset(pairs)
    }

    @Synchronized
    fun closeDevice(busId: String, expectedConnection: UsbDeviceConnection? = null): Boolean {
        val current = activeConnections[busId] ?: return false
        if (expectedConnection != null && current !== expectedConnection) {
            Log.d(TAG, "Skipping closeDevice($busId): connection already replaced by newer session")
            return false
        }
        activeConnections.remove(busId)
        val claimed = claimedInterfaces.remove(busId)
        currentAlt.remove(busId)
        for (iface in claimed.orEmpty()) {
            try { current.releaseInterface(iface) } catch (_: Exception) {}
        }
        try { current.close() } catch (_: Exception) {}
        return true
    }

    @Synchronized
    fun closeAll() {
        for (busId in activeConnections.keys.toList()) {
            closeDevice(busId)
        }
    }

    /**
     * Finds the endpoint with the given number/direction in the currently selected
     * alternate settings.
     */
    fun findEndpoint(busId: String, endpointNumber: Int, direction: Int): UsbEndpoint? {
        val rawDev = findNativeDevice(busId) ?: return null
        val targetDir = if (direction == UsbIpConstants.USBIP_DIR_IN) UsbConstants.USB_DIR_IN else UsbConstants.USB_DIR_OUT
        val alts = currentAlt[busId]
        var fallback: UsbEndpoint? = null

        for (i in 0 until rawDev.interfaceCount) {
            val iface = rawDev.getInterface(i)
            val activeAlt = alts?.get(iface.id) ?: 0
            for (e in 0 until iface.endpointCount) {
                val ep = iface.getEndpoint(e)
                if (ep.endpointNumber == endpointNumber && ep.direction == targetDir) {
                    if (iface.alternateSetting == activeAlt) return ep
                    if (fallback == null) fallback = ep
                }
            }
        }
        return fallback
    }
}
