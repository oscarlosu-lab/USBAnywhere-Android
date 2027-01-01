package com.usbanywhere.ui.server

import com.usbanywhere.ui.components.TvSwitch
import com.usbanywhere.ui.components.tvFocusRing
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.Warning
import android.os.Build
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import com.usbanywhere.server.UsbDeviceDiagnostics
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import android.content.pm.PackageManager
import android.util.Log
import com.usbanywhere.server.UsbHostManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.usbanywhere.R
import com.usbanywhere.data.ServerRuntimeStats
import com.usbanywhere.data.UsbExportedDevice
import com.usbanywhere.theme.AccentError
import com.usbanywhere.theme.AccentWarning
import com.usbanywhere.theme.CardBorder
import com.usbanywhere.theme.DeepDarkBg
import com.usbanywhere.theme.NeonCyan
import com.usbanywhere.theme.NeonGreen
import com.usbanywhere.theme.SurfaceDark
import com.usbanywhere.ui.components.CategoryBadge

@Composable
fun ServerTab(viewModel: ServerViewModel) {
    val stats by viewModel.serverStats.collectAsStateWithLifecycle()
    val devices by viewModel.connectedDevices.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val deviceErrors by viewModel.deviceErrors.collectAsStateWithLifecycle()
    val lastEnumerationError by viewModel.lastEnumerationError.collectAsStateWithLifecycle()
    val filteredHubCount by viewModel.filteredHubCount.collectAsStateWithLifecycle()
    val extendedBackgroundSharing by viewModel.extendedBackgroundSharing.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val videoPermission = remember(context) { UsbHostManager.resolveVideoDevicePermission(context) }
    var pendingBusIdForCamera by remember { mutableStateOf<String?>(null) }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val busId = pendingBusIdForCamera
        pendingBusIdForCamera = null
        Log.i("ServerTab", "Video permission ($videoPermission) granted=$granted for busId=$busId")
        if (busId != null) {
            if (granted) {
                viewModel.requestPermission(busId)
            } else {
                viewModel.recordVideoPermissionDenied(busId, videoPermission)
            }
        }
    }

    // Returning from the system USB-permission dialog resumes the activity: re-read state
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        viewModel.refreshDevices()
        onPauseOrDispose { }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(DeepDarkBg)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Hero Server Status Card
        item {
            ServerStatusHeroCard(
                stats = stats,
                devicesCount = devices.size,
                sharedCount = devices.count { it.isShared },
                onToggle = { viewModel.toggleServer() },
                onDisconnectAll = { viewModel.disconnectAllClients() }
            )
        }

        // Opt-in Background Sharing & Notification/Battery Shortcuts
        item {
            BackgroundSharingCard(
                enabled = extendedBackgroundSharing,
                onToggle = { viewModel.setExtendedBackgroundSharing(it) }
            )
        }

        // Section Title: Connected OTG Devices
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Usb,
                        contentDescription = "USB",
                        tint = NeonGreen,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.server_local_devices, devices.size),
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    )
                }

                IconButton(
                    onClick = { viewModel.refreshDevices() },
                    enabled = !isRefreshing,
                    modifier = Modifier.tvFocusRing(CircleShape)
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = stringResource(R.string.common_refresh),
                        tint = NeonCyan
                    )
                }
            }
        }

        if (devices.isEmpty()) {
            item {
                EmptyDevicesCard(
                    lastEnumerationError = lastEnumerationError,
                    filteredHubCount = filteredHubCount,
                    onCopyDiagnostic = {
                        val diag = UsbDeviceDiagnostics.buildEnumerationDiagnostic(
                            deviceCount = 0,
                            filteredHubCount = filteredHubCount,
                            lastEnumError = lastEnumerationError,
                            sdkInt = Build.VERSION.SDK_INT,
                            appLabel = "USBAnywhere-Android"
                        )
                        clipboard.setText(AnnotatedString(diag))
                    }
                )
            }
        } else {
            items(devices, key = { it.busId }) { device ->
                val isUvc = UsbDeviceDiagnostics.isUvcDevice(device.deviceClass, device.interfaces)
                val videoPermGranted = if (isUvc) {
                    ContextCompat.checkSelfPermission(context, videoPermission) == PackageManager.PERMISSION_GRANTED
                } else {
                    null
                }
                OtgDeviceCard(
                    device = device,
                    hasPermission = device.hasPermission,
                    videoPermissionGranted = videoPermGranted,
                    lastError = deviceErrors[device.busId],
                    onCopyDiagnostic = { text -> clipboard.setText(AnnotatedString(text)) },
                    onRequestPermission = {
                        if (viewModel.requiresCameraPermission(device.busId) &&
                            ContextCompat.checkSelfPermission(context, videoPermission) != PackageManager.PERMISSION_GRANTED
                        ) {
                            pendingBusIdForCamera = device.busId
                            cameraPermissionLauncher.launch(videoPermission)
                        } else {
                            viewModel.requestPermission(device.busId)
                        }
                    },
                    onToggleShare = { viewModel.toggleShare(device.busId) }
                )
            }
        }
    }
}

@Composable
fun ServerStatusHeroCard(
    stats: ServerRuntimeStats,
    devicesCount: Int,
    sharedCount: Int,
    onToggle: () -> Unit,
    onDisconnectAll: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = androidx.compose.foundation.BorderStroke(1.dp, CardBorder)
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(if (stats.isRunning) NeonGreen else AccentError)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (stats.isRunning) stringResource(R.string.server_status_active) else stringResource(R.string.server_status_stopped),
                            color = if (stats.isRunning) NeonGreen else AccentError,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            letterSpacing = 1.sp
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = if (stats.isRunning) "${stats.listeningIp}:${stats.listeningPort}" else stringResource(R.string.server_ready_to_share),
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Button(
                    onClick = onToggle,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (stats.isRunning) AccentError else NeonGreen,
                        contentColor = if (stats.isRunning) Color.White else Color.Black
                    ),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    modifier = Modifier
                        .defaultMinSize(minWidth = 105.dp)
                        .tvFocusRing(RoundedCornerShape(12.dp))
                ) {
                    Icon(
                        imageVector = if (stats.isRunning) Icons.Default.Stop else Icons.Default.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (stats.isRunning) stringResource(R.string.server_stop) else stringResource(R.string.server_start),
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            val modeContext = LocalContext.current
            val isSecureMode = remember(stats.isRunning, stats.listeningPort) {
                com.usbanywhere.security.AndroidServerIdentityStore(modeContext).isSecureOnlyEnabled()
            }
            BadgeText(
                text = if (isSecureMode) stringResource(R.string.server_mode_mtls) else stringResource(R.string.server_mode_classic, if (stats.isRunning) stats.listeningPort else com.usbanywhere.data.AppPreferences.getServerPort(modeContext)),
                color = if (isSecureMode) NeonGreen else NeonCyan
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.server_devices_summary, devicesCount, sharedCount),
                    color = Color.LightGray,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                )
                if (stats.isRunning && stats.activeClientsCount > 0) {
                    OutlinedButton(
                        onClick = onDisconnectAll,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.tvFocusRing(RoundedCornerShape(8.dp))
                    ) {
                        Text(
                            text = stringResource(R.string.server_disconnect_all),
                            color = AccentWarning,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            if (stats.isRunning) {
                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF0F141C), RoundedCornerShape(10.dp))
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceAround
                ) {
                    MetricColumn(stringResource(R.string.server_metric_clients), "${stats.activeClientsCount}")
                    MetricColumn(stringResource(R.string.server_metric_polling), String.format("%.0f Hz", stats.currentPollingRateHz))
                    MetricColumn(stringResource(R.string.server_metric_packets), "${stats.totalPacketsSent}")
                }
            }
        }
    }
}

@Composable
fun MetricColumn(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            color = Color.Gray,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.sp
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            color = NeonCyan,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OtgDeviceCard(
    device: UsbExportedDevice,
    hasPermission: Boolean,
    videoPermissionGranted: Boolean?,
    lastError: String?,
    onCopyDiagnostic: (String) -> Unit,
    onRequestPermission: () -> Unit,
    onToggleShare: () -> Unit
) {
    val diagReport = remember(device, hasPermission, videoPermissionGranted, lastError) {
        UsbDeviceDiagnostics.analyze(
            device = device,
            hasVideoPermission = videoPermissionGranted,
            lastError = lastError
        )
    }
    var copiedFeedback by remember(device.busId, diagReport.readableStatus) { mutableStateOf(false) }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = androidx.compose.foundation.BorderStroke(1.dp, CardBorder)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CategoryBadge(category = device.category)
                        Text(
                            text = device.friendlyName,
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "${device.manufacturerName} • ${device.speedLabel}",
                        color = Color.LightGray,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                TvSwitch(
                    checked = device.autoShare,
                    onCheckedChange = { onToggleShare() },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.Black,
                        checkedTrackColor = NeonGreen
                    )
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            val policyCtx = LocalContext.current
            var handoffPolicy by remember(device.busId) {
                mutableStateOf(com.usbanywhere.data.AppPreferences.getDeviceHandoffPolicy(policyCtx, device.busId))
            }
            val policyLabel = when (handoffPolicy) {
                com.usbanywhere.gaming.sunshine.DeviceHandoffPolicy.ALWAYS_LOCAL -> stringResource(R.string.server_policy_local)
                com.usbanywhere.gaming.sunshine.DeviceHandoffPolicy.ONLY_DURING_STREAM -> stringResource(R.string.server_policy_stream_only)
                com.usbanywhere.gaming.sunshine.DeviceHandoffPolicy.ALWAYS_FORWARD -> stringResource(R.string.server_policy_always_pc)
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                BadgeText(stringResource(R.string.common_bus_badge, device.busId), NeonCyan)
                BadgeText("VID:${device.vendorHex} PID:${device.productHex}", Color.LightGray)
                androidx.compose.material3.OutlinedButton(
                    onClick = {
                        val entries = com.usbanywhere.gaming.sunshine.DeviceHandoffPolicy.entries
                        val next = entries[(entries.indexOf(handoffPolicy) + 1) % entries.size]
                        handoffPolicy = next
                        com.usbanywhere.data.AppPreferences.setDeviceHandoffPolicy(policyCtx, device.busId, next)
                        com.usbanywhere.server.UsbHostManager.get(policyCtx).enforceHandoffPolicies()
                    },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    modifier = Modifier.defaultMinSize(minWidth = 1.dp, minHeight = 24.dp)
                ) {
                    Text(policyLabel, fontSize = 10.sp, color = NeonCyan)
                }

                if (device.isAttached) {
                    BadgeText(stringResource(R.string.server_streaming), NeonGreen)
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (!hasPermission) {
                Button(
                    onClick = onRequestPermission,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentWarning,
                        contentColor = Color.Black
                    ),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .tvFocusRing(RoundedCornerShape(8.dp), zoom = 1.02f)
                ) {
                    Icon(imageVector = Icons.Default.Warning, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.server_grant_permission), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = stringResource(R.string.server_permission_ok),
                            tint = NeonGreen,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "UsbManager.hasPermission: true (No-Root)",
                            color = NeonGreen,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            onCopyDiagnostic(
                                UsbDeviceDiagnostics.buildTechnicalReport(
                                    report = diagReport,
                                    sdkInt = Build.VERSION.SDK_INT,
                                    appLabel = "USBAnywhere-Android"
                                )
                            )
                            copiedFeedback = true
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.defaultMinSize(minWidth = 1.dp, minHeight = 28.dp)
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(12.dp), tint = NeonCyan)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (copiedFeedback) stringResource(R.string.common_copied) else stringResource(R.string.server_copy_diag_short),
                            fontSize = 10.sp,
                            color = NeonCyan,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            if (diagReport.hasIssue || diagReport.isCompositeHidKeyboard || diagReport.isUvcCamera) {
                Spacer(modifier = Modifier.height(10.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            if (diagReport.hasIssue) Color(0xFF26181A) else Color(0xFF161B22),
                            RoundedCornerShape(10.dp)
                        )
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "UsbManager.hasPermission=${diagReport.hasUsbPermission} • VID:PID ${diagReport.vidPid}",
                        color = if (diagReport.hasIssue) AccentWarning else NeonCyan,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = stringResource(R.string.server_interfaces, diagReport.interfaceSummary),
                        color = Color.LightGray,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace
                    )
                    Text(
                        text = diagReport.readableStatus,
                        color = if (diagReport.hasIssue) AccentError else NeonGreen,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                    diagReport.guidance?.let { guide ->
                        Text(
                            text = guide,
                            color = Color(0xFFD0D7DE),
                            fontSize = 10.sp
                        )
                    }
                    if (!hasPermission) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            OutlinedButton(
                                onClick = {
                                    onCopyDiagnostic(
                                        UsbDeviceDiagnostics.buildTechnicalReport(
                                            report = diagReport,
                                            sdkInt = Build.VERSION.SDK_INT,
                                            appLabel = "USBAnywhere-Android"
                                        )
                                    )
                                    copiedFeedback = true
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.defaultMinSize(minWidth = 1.dp, minHeight = 28.dp)
                            ) {
                                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(13.dp), tint = NeonCyan)
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(if (copiedFeedback) stringResource(R.string.common_copied) else stringResource(R.string.server_copy_diagnostic), fontSize = 11.sp, color = NeonCyan)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun BadgeText(text: String, color: Color) {
    Box(
        modifier = Modifier
            .background(Color(0xFF18191E), RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            text = text,
            color = color,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun EmptyDevicesCard(
    lastEnumerationError: String? = null,
    filteredHubCount: Int = 0,
    onCopyDiagnostic: () -> Unit = {}
) {
    var copiedEmptyDiag by remember(lastEnumerationError, filteredHubCount) { mutableStateOf(false) }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = androidx.compose.foundation.BorderStroke(1.dp, CardBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.Default.Usb,
                contentDescription = null,
                tint = Color.Gray,
                modifier = Modifier.size(48.dp)
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.server_no_devices_title),
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.server_no_devices_body),
                color = Color.Gray,
                fontSize = 12.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            if (!lastEnumerationError.isNullOrBlank() || filteredHubCount > 0) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = lastEnumerationError
                        ?: stringResource(R.string.server_hubs_only, filteredHubCount),
                    color = AccentWarning,
                    fontSize = 11.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        onCopyDiagnostic()
                        copiedEmptyDiag = true
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp), tint = NeonCyan)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (copiedEmptyDiag) stringResource(R.string.common_copied) else stringResource(R.string.server_copy_diagnostic), fontSize = 11.sp, color = NeonCyan)
                }
            }
        }
    }
}
