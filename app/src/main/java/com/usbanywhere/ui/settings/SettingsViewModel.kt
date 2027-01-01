package com.usbanywhere.ui.settings

import android.os.Build
import com.usbanywhere.BuildConfig
import com.usbanywhere.R
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.usbanywhere.data.AppPreferences
import com.usbanywhere.data.RememberedUsbDevice
import com.usbanywhere.data.SharedDeviceHistory
import com.usbanywhere.diagnostics.AndroidDiagnosticsExporter
import com.usbanywhere.diagnostics.DiagnosticSnapshot
import com.usbanywhere.security.AndroidServerIdentityStore
import com.usbanywhere.security.PinFormatter
import com.usbanywhere.server.NativeUsbfsBridge
import com.usbanywhere.server.UsbIpServerService
import com.usbanywhere.update.AndroidUpdateChecker
import com.usbanywhere.update.UpdateCheckResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data class UpToDate(val currentVersion: String) : UpdateUiState
    data class Available(val info: UpdateCheckResult) : UpdateUiState
    data class Downloading(val progress: Int) : UpdateUiState
    data class ReadyToInstall(val version: String) : UpdateUiState
    /** [info] is set when a download failed, so the banner can offer to try it again. */
    data class Error(val message: String, val info: UpdateCheckResult? = null) : UpdateUiState
}

/** The version the banner offers, or null when there is nothing to install or retry. */
internal fun updateOfferedByBanner(state: UpdateUiState): UpdateCheckResult? = when (state) {
    is UpdateUiState.Available -> state.info
    is UpdateUiState.Error -> state.info
    else -> null
}

class SettingsViewModel(application: Application) : AndroidViewModel(application) {

    private val context = application.applicationContext

    private val _isEsports8000HzEnabled = MutableStateFlow(AppPreferences.isEsports8000Hz(context))
    val isEsports8000HzEnabled: StateFlow<Boolean> = _isEsports8000HzEnabled.asStateFlow()

    private val _isKeepAwakeEnabled = MutableStateFlow(AppPreferences.isKeepAwake(context))
    val isKeepAwakeEnabled: StateFlow<Boolean> = _isKeepAwakeEnabled.asStateFlow()

    private val _isOledDimModeEnabled = MutableStateFlow(AppPreferences.isOledDimMode(context))
    val isOledDimModeEnabled: StateFlow<Boolean> = _isOledDimModeEnabled.asStateFlow()

    private val _isAutostartOnUsbEnabled = MutableStateFlow(AppPreferences.isAutostartOnUsb(context))
    val isAutostartOnUsbEnabled: StateFlow<Boolean> = _isAutostartOnUsbEnabled.asStateFlow()

    private val _isAutostartOnBootEnabled = MutableStateFlow(AppPreferences.isAutostartOnBoot(context))
    val isAutostartOnBootEnabled: StateFlow<Boolean> = _isAutostartOnBootEnabled.asStateFlow()

    private val _isKioskModeEnabled = MutableStateFlow(AppPreferences.isKioskMode(context))
    val isKioskModeEnabled: StateFlow<Boolean> = _isKioskModeEnabled.asStateFlow()

    private val _serverPort = MutableStateFlow(AppPreferences.getServerPort(context))
    val serverPort: StateFlow<Int> = _serverPort.asStateFlow()

    private val _sunshinePort = MutableStateFlow(AppPreferences.getSunshinePort(context))
    val sunshinePort: StateFlow<Int> = _sunshinePort.asStateFlow()

    private val _isNotificationsEnabled = MutableStateFlow(AppPreferences.isNotificationsEnabled(context))
    val isNotificationsEnabled: StateFlow<Boolean> = _isNotificationsEnabled.asStateFlow()

    private val _isHapticFeedbackEnabled = MutableStateFlow(AppPreferences.isHapticFeedbackEnabled(context))
    val isHapticFeedbackEnabled: StateFlow<Boolean> = _isHapticFeedbackEnabled.asStateFlow()

    private val _autoCheckUpdates = MutableStateFlow(AppPreferences.isAutoCheckUpdates(context))
    val autoCheckUpdates: StateFlow<Boolean> = _autoCheckUpdates.asStateFlow()

    private val _isRootAvailable = MutableStateFlow(false)
    val isRootAvailable: StateFlow<Boolean> = _isRootAvailable.asStateFlow()

    private val _bindAddress = MutableStateFlow(AppPreferences.getBindAddress(context))
    val bindAddress: StateFlow<String> = _bindAddress.asStateFlow()

    private val _updateState = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val updateState: StateFlow<UpdateUiState> = _updateState.asStateFlow()

    private val _logs = MutableStateFlow<List<String>>(emptyList())
    val logs: StateFlow<List<String>> = _logs.asStateFlow()

    private val _diagnosticExportStatus = MutableStateFlow<String?>(null)
    val diagnosticExportStatus: StateFlow<String?> = _diagnosticExportStatus.asStateFlow()

    private val deviceHistory = SharedDeviceHistory(context)
    private val _rememberedDevices = MutableStateFlow(deviceHistory.listAll())
    val rememberedDevices: StateFlow<List<RememberedUsbDevice>> = _rememberedDevices.asStateFlow()

    private val identityStore = AndroidServerIdentityStore(context)
    private val _secureOnlyEnabled = MutableStateFlow(identityStore.isSecureOnlyEnabled())
    val secureOnlyEnabled: StateFlow<Boolean> = _secureOnlyEnabled.asStateFlow()

    private val _serverPin = MutableStateFlow(
        try { identityStore.getOrCreateIdentity().pinSha256 } catch (_: Exception) { "" }
    )
    val serverPin: StateFlow<String> = _serverPin.asStateFlow()

    private val _approvedClientPins = MutableStateFlow(identityStore.getApprovedClientPins().toList().sorted())
    val approvedClientPins: StateFlow<List<String>> = _approvedClientPins.asStateFlow()

    private val _securePairingStatus = MutableStateFlow<String?>(null)
    val securePairingStatus: StateFlow<String?> = _securePairingStatus.asStateFlow()

    val isNativeUsbfsAvailable: StateFlow<Boolean> =
        MutableStateFlow(NativeUsbfsBridge.isAvailable).asStateFlow()

    private val logList = mutableListOf<String>()
    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault())

    init {
        checkRootAccess()
        addLog("USBAnywhere initialized.")
        addLog("Non-Intrusive Engine: Boot=${_isAutostartOnBootEnabled.value}, USB=${_isAutostartOnUsbEnabled.value}")
        addLog("Ports: USB/IP=${_serverPort.value}, Sunshine=${_sunshinePort.value}")
        addLog("Low-Latency WSK / 8000Hz Engine: ${if (_isEsports8000HzEnabled.value) "Active" else "Standard"}")
        addLog("Root VHCI Mode: ${if (_isRootAvailable.value) "Available (Kernel)" else "Userspace (No-Root)"}")
        addLog("Native usbfs ISO/CLEAR_HALT Engine: ${if (NativeUsbfsBridge.isAvailable) "Active" else "Fallback"}")
    }

    fun refreshRememberedDevices() {
        _rememberedDevices.value = deviceHistory.listAll()
    }

    fun forgetRememberedDevice(vendorId: Int, productId: Int) {
        deviceHistory.forgetModel(vendorId, productId)
        _rememberedDevices.value = deviceHistory.listAll()
        addLog("Forgot remembered USB device %04X:%04X".format(vendorId, productId))
    }

    fun clearRememberedDevices() {
        deviceHistory.clear()
        _rememberedDevices.value = emptyList()
        addLog("Cleared all remembered USB devices")
    }

    fun toggleSecureOnly(enabled: Boolean) {
        identityStore.setSecureOnlyEnabled(enabled)
        _secureOnlyEnabled.value = enabled
        if (UsbIpServerService.serverStats.value.isRunning) {
            UsbIpServerService.restartService(context)
        }
        _securePairingStatus.value = if (enabled) {
            context.getString(R.string.secure_status_mode_mtls)
        } else {
            context.getString(R.string.secure_status_mode_classic)
        }
        addLog("Secure-only mTLS mode set to $enabled")
    }

    fun approveClientPin(raw: String) {
        val norm = identityStore.approveClientPin(raw)
        if (norm == null) {
            _securePairingStatus.value = context.getString(R.string.secure_err_invalid_pin)
            return
        }
        _approvedClientPins.value = identityStore.getApprovedClientPins().toList().sorted()
        _securePairingStatus.value = context.getString(R.string.secure_status_pin_approved, PinFormatter.shortPreview(norm))
        addLog("Approved PC mTLS pin ${PinFormatter.shortPreview(norm)}...")
    }

    fun revokeClientPin(pin: String) {
        if (identityStore.revokeClientPin(pin)) {
            UsbIpServerService.disconnectClientPin(context, pin)
            _approvedClientPins.value = identityStore.getApprovedClientPins().toList().sorted()
            _securePairingStatus.value = context.getString(R.string.secure_status_pin_revoked, PinFormatter.shortPreview(pin))
            addLog("Revoked PC mTLS pin ${PinFormatter.shortPreview(pin)}...")
        }
    }

    fun rotatePhoneIdentityAndRevokeAll() {
        viewModelScope.launch(Dispatchers.IO) {
            val fresh = identityStore.rotateIdentity()
            UsbIpServerService.disconnectAllClients(context)
            _serverPin.value = fresh.pinSha256
            _approvedClientPins.value = emptyList()
            _securePairingStatus.value = context.getString(R.string.secure_status_key_rotated)
            addLog("Rotated Android mTLS key (pin=${PinFormatter.shortPreview(fresh.pinSha256)}...) and revoked all PCs")
            if (UsbIpServerService.serverStats.value.isRunning && _secureOnlyEnabled.value) {
                UsbIpServerService.restartService(context)
            }
        }
    }

    private fun checkRootAccess() {
        val paths = arrayOf(
            "/system/bin/su",
            "/system/xbin/su",
            "/sbin/su",
            "/data/local/xbin/su",
            "/data/local/bin/su",
            "/system/sd/xbin/su"
        )
        val hasSu = paths.any { File(it).exists() }
        _isRootAvailable.value = hasSu
    }

    fun toggleEsports8000Hz() {
        val next = !_isEsports8000HzEnabled.value
        _isEsports8000HzEnabled.value = next
        AppPreferences.setEsports8000Hz(context, next)
        addLog("Esports 8000Hz mode: ${if (next) "Enabled (TCP_NODELAY + Urgent Priority)" else "Disabled"}")
    }

    fun toggleKeepAwake() {
        val next = !_isKeepAwakeEnabled.value
        _isKeepAwakeEnabled.value = next
        AppPreferences.setKeepAwake(context, next)
        addLog("Keep Screen Awake / WakeLock: ${if (next) "Enabled" else "Disabled"}")
    }

    fun toggleOledDimMode() {
        val next = !_isOledDimModeEnabled.value
        _isOledDimModeEnabled.value = next
        AppPreferences.setOledDimMode(context, next)
        addLog("OLED Dim Mode (Burn-in Protection): ${if (next) "Enabled" else "Disabled"}")
    }

    fun toggleAutostartOnUsb() {
        val next = !_isAutostartOnUsbEnabled.value
        _isAutostartOnUsbEnabled.value = next
        AppPreferences.setAutostartOnUsb(context, next)
        addLog("Non-Intrusive Autostart on USB attach: ${if (next) "Enabled (Opt-in)" else "Disabled (Zero Intrusion)"}")
    }

    fun toggleAutostartOnBoot() {
        val next = !_isAutostartOnBootEnabled.value
        _isAutostartOnBootEnabled.value = next
        AppPreferences.setAutostartOnBoot(context, next)
        addLog("Non-Intrusive Autostart on Boot: ${if (next) "Enabled (Opt-in)" else "Disabled (Zero Intrusion)"}")
    }

    fun toggleKioskMode() {
        val next = !_isKioskModeEnabled.value
        _isKioskModeEnabled.value = next
        AppPreferences.setKioskMode(context, next)
        addLog("Kiosk / Headless Mode: ${if (next) "Enabled (Dedicated Appliance)" else "Disabled"}")
    }

    fun setServerPort(port: Int) {
        val validPort = if (port in 1024..65535) port else AppPreferences.DEFAULT_SERVER_PORT
        _serverPort.value = validPort
        AppPreferences.setServerPort(context, validPort)
        addLog("USB/IP Server Port set to: $validPort (Requires server restart to rebind)")
    }

    fun setSunshinePort(port: Int) {
        val validPort = if (port in 1024..65535) port else AppPreferences.DEFAULT_SUNSHINE_PORT
        _sunshinePort.value = validPort
        AppPreferences.setSunshinePort(context, validPort)
        addLog("Sunshine Webhook Port set to: $validPort (Requires app restart to rebind)")
    }

    fun toggleNotifications() {
        val next = !_isNotificationsEnabled.value
        _isNotificationsEnabled.value = next
        AppPreferences.setNotificationsEnabled(context, next)
        addLog("Mode Transition Toasts & Alerts: ${if (next) "Enabled" else "Disabled (Silent Mode)"}")
    }

    fun toggleHapticFeedback() {
        val next = !_isHapticFeedbackEnabled.value
        _isHapticFeedbackEnabled.value = next
        AppPreferences.setHapticFeedbackEnabled(context, next)
        addLog("Haptic Feedback & Rumble: ${if (next) "Enabled" else "Disabled"}")
    }

    fun setBindAddress(ip: String): Boolean {
        if (!AppPreferences.isValidBindAddress(ip)) return false
        AppPreferences.setBindAddress(context, ip)
        val saved = AppPreferences.getBindAddress(context)
        _bindAddress.value = saved
        addLog("Bind interface IP: ${if (saved.isEmpty()) "0.0.0.0 (All)" else saved}")
        return true
    }

    fun toggleAutoCheckUpdates() {
        val next = !_autoCheckUpdates.value
        _autoCheckUpdates.value = next
        AppPreferences.setAutoCheckUpdates(context, next)
    }

    private val autoCheckInFlight = java.util.concurrent.atomic.AtomicBoolean(false)

    private fun currentAppVersion(): String {
        return try {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: BuildConfig.VERSION_NAME
        } catch (_: Exception) {
            BuildConfig.VERSION_NAME
        }
    }

    fun checkUpdatesAutomatically() {
        val now = System.currentTimeMillis()
        if (!AndroidUpdateChecker.shouldRunAutomaticCheck(
                autoCheckEnabled = AppPreferences.isAutoCheckUpdates(context),
                lastCheckMs = AppPreferences.getLastUpdateCheckMs(context),
                nowMs = now
            )
        ) {
            return
        }
        if (!autoCheckInFlight.compareAndSet(false, true)) return
        val currentVersion = currentAppVersion()
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val res = AndroidUpdateChecker.checkForUpdate(currentVersion)
                if (res.error != null) return@launch
                AppPreferences.setLastUpdateCheckMs(context, now)
                if (!AndroidUpdateChecker.shouldPromptForUpdate(
                        currentVersion = currentVersion,
                        latestVersion = res.latestVersion,
                        autoCheckEnabled = AppPreferences.isAutoCheckUpdates(context),
                        skippedVersion = AppPreferences.getSkippedUpdateVersion(context),
                        snoozeUntilMs = AppPreferences.getUpdateSnoozeUntilMs(context),
                        nowMs = System.currentTimeMillis(),
                        isManualCheck = false
                    )
                ) {
                    return@launch
                }
                if (_updateState.value is UpdateUiState.Idle) {
                    _updateState.value = UpdateUiState.Available(res)
                }
            } finally {
                autoCheckInFlight.set(false)
            }
        }
    }

    fun postponeUpdate() {
        val snooze = System.currentTimeMillis() + AndroidUpdateChecker.DEFAULT_POSTPONE_DURATION_MS
        AppPreferences.setUpdateSnoozeUntilMs(context, snooze)
        _updateState.value = UpdateUiState.Idle
    }

    fun skipUpdate(version: String) {
        AppPreferences.setSkippedUpdateVersion(context, AndroidUpdateChecker.normalizeVersion(version))
        AppPreferences.setUpdateSnoozeUntilMs(context, 0L)
        _updateState.value = UpdateUiState.Idle
    }

    fun checkForUpdates() {
        val currentVersion = currentAppVersion()
        _updateState.value = UpdateUiState.Checking
        viewModelScope.launch(Dispatchers.IO) {
            val res = AndroidUpdateChecker.checkForUpdate(currentVersion)
            _updateState.value = when {
                res.error != null -> UpdateUiState.Error(res.error)
                res.updateAvailable -> UpdateUiState.Available(res)
                else -> UpdateUiState.UpToDate(currentVersion)
            }
        }
    }

    fun downloadAndInstallUpdate(info: UpdateCheckResult) {
        AppPreferences.setUpdateSnoozeUntilMs(context, 0L)
        AppPreferences.setSkippedUpdateVersion(context, "")
        _updateState.value = UpdateUiState.Downloading(0)
        viewModelScope.launch(Dispatchers.IO) {
            val dl = AndroidUpdateChecker.downloadAndVerifyApk(context, info) { pct ->
                _updateState.value = UpdateUiState.Downloading(pct)
            }
            dl.fold(
                onSuccess = { apk ->
                    _updateState.value = UpdateUiState.ReadyToInstall(info.latestVersion)
                    AndroidUpdateChecker.launchApkInstaller(context, apk)
                },
                onFailure = { err ->
                    _updateState.value = UpdateUiState.Error(
                        err.message ?: context.getString(R.string.settings_update_verification_failed),
                        info
                    )
                }
            )
        }
    }

    fun addLog(message: String) {
        val entry = "[${timeFormat.format(Date())}] $message"
        synchronized(logList) {
            logList.add(0, entry)
            if (logList.size > 150) logList.removeAt(logList.size - 1)
            _logs.value = logList.toList()
        }
    }

    fun clearLogs() {
        synchronized(logList) {
            logList.clear()
            _logs.value = emptyList()
        }
    }

    private fun buildCurrentSnapshot(usbDevices: List<String>, logcatLines: List<String>): DiagnosticSnapshot {
        return DiagnosticSnapshot(
            appName = "USBAnywhere",
            appVersion = BuildConfig.VERSION_NAME,
            versionCode = BuildConfig.VERSION_CODE,
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}",
            androidVersion = Build.VERSION.RELEASE ?: "unknown",
            sdkInt = Build.VERSION.SDK_INT,
            serverPort = _serverPort.value,
            sunshinePort = _sunshinePort.value,
            bindAddress = _bindAddress.value,
            isRootAvailable = _isRootAvailable.value,
            esports8000Hz = _isEsports8000HzEnabled.value,
            keepAwake = _isKeepAwakeEnabled.value,
            autostartOnBoot = _isAutostartOnBootEnabled.value,
            autostartOnUsb = _isAutostartOnUsbEnabled.value,
            kioskMode = _isKioskModeEnabled.value,
            usbDevicesSummary = usbDevices,
            appLogs = _logs.value,
            logcatLines = logcatLines,
            secureOnlyMode = _secureOnlyEnabled.value,
            approvedClientCount = _approvedClientPins.value.size,
            serverPinPreview = _serverPin.value.take(12).let { if (it.isNotEmpty()) "$it..." else "" }
        )
    }

    fun buildClipboardDiagnosticText(): String {
        val usb = AndroidDiagnosticsExporter.collectConnectedUsbSummary(context)
        return AndroidDiagnosticsExporter.buildSummaryText(buildCurrentSnapshot(usb, emptyList()))
    }

    fun exportDiagnostics() {
        _diagnosticExportStatus.value = context.getString(R.string.settings_diag_exporting)
        viewModelScope.launch(Dispatchers.IO) {
            val usb = AndroidDiagnosticsExporter.collectConnectedUsbSummary(context)
            val logcat = AndroidDiagnosticsExporter.captureOwnLogcat()
            val snapshot = buildCurrentSnapshot(usb, logcat)
            val res = AndroidDiagnosticsExporter.exportAndShare(context, snapshot)
            res.fold(
                onSuccess = { zipFile ->
                    _diagnosticExportStatus.value = context.getString(R.string.settings_diag_ready, zipFile.name)
                    addLog("Diagnostics ready: ${zipFile.name}")
                },
                onFailure = { err ->
                    _diagnosticExportStatus.value = context.getString(R.string.settings_diag_error, err.message.toString())
                    addLog("Diagnostic export error: ${err.message}")
                }
            )
        }
    }
}
