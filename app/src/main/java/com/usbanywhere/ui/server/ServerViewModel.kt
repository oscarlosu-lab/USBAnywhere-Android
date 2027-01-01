package com.usbanywhere.ui.server

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.usbanywhere.data.AppPreferences
import com.usbanywhere.data.ServerRuntimeStats
import com.usbanywhere.data.UsbExportedDevice
import com.usbanywhere.server.UsbHostManager
import com.usbanywhere.server.UsbIpServerService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class ServerViewModel(application: Application) : AndroidViewModel(application) {

    val serverStats: StateFlow<ServerRuntimeStats> = UsbIpServerService.serverStats

    private val hostManager: UsbHostManager = UsbHostManager.get(application)

    val connectedDevices: StateFlow<List<UsbExportedDevice>> = hostManager.connectedDevices
    val deviceErrors: StateFlow<Map<String, String>> = hostManager.deviceErrorsFlow
    val lastEnumerationError: StateFlow<String?> = hostManager.lastEnumerationError
    val filteredHubCount: StateFlow<Int> = hostManager.filteredHubCount

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    private val _extendedBackgroundSharing = MutableStateFlow(AppPreferences.isExtendedBackgroundSharing(application))
    val extendedBackgroundSharing: StateFlow<Boolean> = _extendedBackgroundSharing.asStateFlow()

    init {
        refreshDevices()
    }

    fun toggleServer() {
        val currentStats = serverStats.value
        if (currentStats.isRunning) {
            UsbIpServerService.stopService(getApplication())
        } else {
            UsbIpServerService.startService(getApplication())
        }
    }

    fun disconnectAllClients() {
        UsbIpServerService.disconnectAllClients(getApplication())
    }

    fun refreshDevices() {
        viewModelScope.launch {
            _isRefreshing.value = true
            hostManager.refreshDevices()
            _isRefreshing.value = false
        }
    }

    fun requestPermission(busId: String) {
        hostManager.requestPermission(busId)
    }

    fun recordVideoPermissionDenied(busId: String, permissionName: String) {
        hostManager.recordVideoPermissionDenied(busId, permissionName)
    }

    fun requiresCameraPermission(busId: String): Boolean {
        return hostManager.requiresCameraPermission(busId)
    }

    fun hasPermission(busId: String): Boolean {
        return hostManager.hasPermission(busId)
    }

    fun toggleShare(busId: String) {
        val list = connectedDevices.value
        val dev = list.find { it.busId == busId }
        dev?.let {
            hostManager.setDeviceShared(busId, !it.autoShare)
        }
    }

    fun setExtendedBackgroundSharing(enabled: Boolean) {
        AppPreferences.setExtendedBackgroundSharing(getApplication(), enabled)
        _extendedBackgroundSharing.value = enabled
    }
}
