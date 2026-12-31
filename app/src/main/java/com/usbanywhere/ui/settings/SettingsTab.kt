package com.usbanywhere.ui.settings

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.WindowManager
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material.icons.filled.Share
import androidx.compose.ui.platform.LocalContext
import com.usbanywhere.BuildConfig
import com.usbanywhere.R
import com.usbanywhere.ui.components.TvSwitch
import com.usbanywhere.ui.components.tvFocusRing
import androidx.compose.foundation.background
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.border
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
import androidx.compose.foundation.border
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Headset
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.VpnLock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.usbanywhere.audio.UsbAudioBridge
import com.usbanywhere.net.wan.CyberQrGenerator
import com.usbanywhere.net.wan.WanInterfaceDetector
import com.usbanywhere.net.wan.WanPairingToken
import com.usbanywhere.theme.CardBorder
import com.usbanywhere.theme.DeepDarkBg
import com.usbanywhere.theme.ElectricBlue
import com.usbanywhere.theme.NeonCyan
import com.usbanywhere.theme.NeonGreen
import com.usbanywhere.theme.SurfaceDark

@Composable
fun SettingsTab(viewModel: SettingsViewModel) {
    val esports8000Hz by viewModel.isEsports8000HzEnabled.collectAsStateWithLifecycle()
    val keepAwake by viewModel.isKeepAwakeEnabled.collectAsStateWithLifecycle()
    val oledDimMode by viewModel.isOledDimModeEnabled.collectAsStateWithLifecycle()
    val autostartOnUsb by viewModel.isAutostartOnUsbEnabled.collectAsStateWithLifecycle()
    val autostartOnBoot by viewModel.isAutostartOnBootEnabled.collectAsStateWithLifecycle()
    val kioskMode by viewModel.isKioskModeEnabled.collectAsStateWithLifecycle()
    val serverPort by viewModel.serverPort.collectAsStateWithLifecycle()
    val sunshinePort by viewModel.sunshinePort.collectAsStateWithLifecycle()
    val notificationsEnabled by viewModel.isNotificationsEnabled.collectAsStateWithLifecycle()
    val hapticFeedbackEnabled by viewModel.isHapticFeedbackEnabled.collectAsStateWithLifecycle()
    val autoCheckUpdates by viewModel.autoCheckUpdates.collectAsStateWithLifecycle()
    val isRootAvailable by viewModel.isRootAvailable.collectAsStateWithLifecycle()
    val bindAddress by viewModel.bindAddress.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val logs by viewModel.logs.collectAsStateWithLifecycle()
    val diagnosticExportStatus by viewModel.diagnosticExportStatus.collectAsStateWithLifecycle()
    val rememberedDevices by viewModel.rememberedDevices.collectAsStateWithLifecycle()
    val isNativeUsbfsAvailable by viewModel.isNativeUsbfsAvailable.collectAsStateWithLifecycle()
    val secureOnlyEnabled by viewModel.secureOnlyEnabled.collectAsStateWithLifecycle()
    val serverPin by viewModel.serverPin.collectAsStateWithLifecycle()
    val approvedClientPins by viewModel.approvedClientPins.collectAsStateWithLifecycle()
    val securePairingStatus by viewModel.securePairingStatus.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        viewModel.refreshRememberedDevices()
    }

    LaunchedEffect(keepAwake, oledDimMode) {
        val win = (context as? Activity)?.window ?: return@LaunchedEffect
        if (keepAwake) {
            win.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            win.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        val lp = win.attributes
        lp.screenBrightness = com.usbanywhere.MainActivity.computeScreenBrightness(
            keepAwake = keepAwake,
            oledDimMode = oledDimMode,
            temporarilyAwake = false
        )
        win.attributes = lp
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(DeepDarkBg)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Section: Mutual TLS Secure Pairing
        item {
            Text(
                text = stringResource(R.string.secure_section_title),
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp
            )
        }

        item {
            SecurePairingCard(
                secureOnlyEnabled = secureOnlyEnabled,
                serverPin = serverPin,
                approvedPins = approvedClientPins,
                statusMessage = securePairingStatus,
                onToggleSecureOnly = { viewModel.toggleSecureOnly(it) },
                onApprovePin = { viewModel.approveClientPin(it) },
                onRevokePin = { viewModel.revokeClientPin(it) },
                onRotateIdentity = { viewModel.rotatePhoneIdentityAndRevokeAll() }
            )
        }

        // Section: Esports & Performance Tuning
        item {
            Text(
                text = stringResource(R.string.settings_section_esports),
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp
            )
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                border = androidx.compose.foundation.BorderStroke(1.dp, CardBorder)
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    SettingToggleRow(
                        icon = Icons.Default.Bolt,
                        iconColor = NeonGreen,
                        title = stringResource(R.string.settings_esports_title),
                        subtitle = stringResource(R.string.settings_esports_subtitle),
                        checked = esports8000Hz,
                        onCheckedChange = { viewModel.toggleEsports8000Hz() }
                    )

                    Spacer(modifier = Modifier.height(14.dp))
                    Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(CardBorder))
                    Spacer(modifier = Modifier.height(14.dp))

                    SettingToggleRow(
                        icon = Icons.Default.Tune,
                        iconColor = NeonCyan,
                        title = stringResource(R.string.settings_wakelock_title),
                        subtitle = stringResource(R.string.settings_wakelock_subtitle),
                        checked = keepAwake,
                        onCheckedChange = { viewModel.toggleKeepAwake() }
                    )

                    Spacer(modifier = Modifier.height(14.dp))
                    Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(CardBorder))
                    Spacer(modifier = Modifier.height(14.dp))

                    SettingToggleRow(
                        icon = Icons.Default.Tune,
                        iconColor = NeonGreen,
                        title = stringResource(R.string.settings_oled_title),
                        subtitle = stringResource(R.string.settings_oled_subtitle),
                        checked = oledDimMode,
                        onCheckedChange = { viewModel.toggleOledDimMode() }
                    )
                }
            }
        }

        // Section: Startup & System Integration (Strictly Opt-in / Non-intrusive)
        item {
            Text(
                text = stringResource(R.string.settings_section_startup),
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp
            )
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                border = androidx.compose.foundation.BorderStroke(1.dp, CardBorder)
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    // Non-Intrusive Privacy Notice Banner
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF0F172A), RoundedCornerShape(10.dp))
                            .border(1.dp, CardBorder, RoundedCornerShape(10.dp))
                            .padding(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.Top) {
                            Icon(
                                imageVector = Icons.Default.Shield,
                                contentDescription = null,
                                tint = NeonCyan,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = stringResource(R.string.settings_zero_intrusion_title),
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = stringResource(R.string.settings_zero_intrusion_body),
                                    color = Color.LightGray,
                                    fontSize = 10.5.sp,
                                    lineHeight = 14.sp
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    SettingToggleRow(
                        icon = Icons.Default.PowerSettingsNew,
                        iconColor = ElectricBlue,
                        title = stringResource(R.string.settings_autostart_boot_title),
                        subtitle = stringResource(R.string.settings_autostart_boot_subtitle),
                        checked = autostartOnBoot,
                        onCheckedChange = { viewModel.toggleAutostartOnBoot() }
                    )

                    Spacer(modifier = Modifier.height(14.dp))
                    Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(CardBorder))
                    Spacer(modifier = Modifier.height(14.dp))

                    SettingToggleRow(
                        icon = Icons.Default.Usb,
                        iconColor = NeonCyan,
                        title = stringResource(R.string.settings_autostart_usb_title),
                        subtitle = stringResource(R.string.settings_autostart_usb_subtitle),
                        checked = autostartOnUsb,
                        onCheckedChange = { viewModel.toggleAutostartOnUsb() }
                    )

                    Spacer(modifier = Modifier.height(14.dp))
                    Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(CardBorder))
                    Spacer(modifier = Modifier.height(14.dp))

                    SettingToggleRow(
                        icon = Icons.Default.Tv,
                        iconColor = NeonGreen,
                        title = stringResource(R.string.settings_kiosk_title),
                        subtitle = stringResource(R.string.settings_kiosk_subtitle),
                        checked = kioskMode,
                        onCheckedChange = { viewModel.toggleKioskMode() }
                    )
                }
            }
        }

        // Section: User Experience & Feedback
        item {
            Text(
                text = stringResource(R.string.settings_section_ux),
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp
            )
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                border = androidx.compose.foundation.BorderStroke(1.dp, CardBorder)
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    val langCtx = androidx.compose.ui.platform.LocalContext.current
                    val forceEnglish = com.usbanywhere.data.AppLanguage.isForceEnglish(langCtx)
                    val systemLocale = com.usbanywhere.data.AppLanguage.systemLocale()
                    SettingToggleRow(
                        icon = Icons.Default.Language,
                        iconColor = NeonCyan,
                        title = stringResource(R.string.language_title),
                        subtitle = if (forceEnglish) stringResource(R.string.language_using_english)
                            else stringResource(R.string.language_using_system, systemLocale.getDisplayName(systemLocale)),
                        checked = forceEnglish,
                        badgeText = com.usbanywhere.data.AppLanguage.badge(com.usbanywhere.data.AppLanguage.currentLanguage(langCtx)),
                        onCheckedChange = { (langCtx as? android.app.Activity)?.let { com.usbanywhere.data.AppLanguage.toggle(it) } }
                    )

                    Spacer(modifier = Modifier.height(14.dp))
                    Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(CardBorder))
                    Spacer(modifier = Modifier.height(14.dp))

                    SettingToggleRow(
                        icon = Icons.Default.Notifications,
                        iconColor = ElectricBlue,
                        title = stringResource(R.string.settings_toasts_title),
                        subtitle = stringResource(R.string.settings_toasts_subtitle),
                        checked = notificationsEnabled,
                        onCheckedChange = { viewModel.toggleNotifications() }
                    )

                    Spacer(modifier = Modifier.height(14.dp))
                    Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(CardBorder))
                    Spacer(modifier = Modifier.height(14.dp))

                    SettingToggleRow(
                        icon = Icons.Default.Vibration,
                        iconColor = NeonGreen,
                        title = stringResource(R.string.settings_haptics_title),
                        subtitle = stringResource(R.string.settings_haptics_subtitle),
                        checked = hapticFeedbackEnabled,
                        onCheckedChange = { viewModel.toggleHapticFeedback() }
                    )
                }
            }
        }

        // Section: Network Ports & Services
        item {
            Text(
                text = stringResource(R.string.settings_section_network),
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp
            )
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                border = androidx.compose.foundation.BorderStroke(1.dp, CardBorder)
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    PortSettingRow(
                        icon = Icons.Default.Lan,
                        iconColor = NeonCyan,
                        title = stringResource(R.string.settings_usbip_port_title),
                        subtitle = stringResource(R.string.settings_usbip_port_subtitle),
                        port = serverPort,
                        defaultPort = com.usbanywhere.data.AppPreferences.DEFAULT_SERVER_PORT,
                        onReset = { viewModel.setServerPort(com.usbanywhere.data.AppPreferences.DEFAULT_SERVER_PORT) }
                    )

                    Spacer(modifier = Modifier.height(14.dp))
                    Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(CardBorder))
                    Spacer(modifier = Modifier.height(14.dp))

                    PortSettingRow(
                        icon = Icons.Default.Router,
                        iconColor = ElectricBlue,
                        title = stringResource(R.string.settings_sunshine_port_title),
                        subtitle = stringResource(R.string.settings_sunshine_port_subtitle),
                        port = sunshinePort,
                        defaultPort = com.usbanywhere.data.AppPreferences.DEFAULT_SUNSHINE_PORT,
                        onReset = { viewModel.setSunshinePort(com.usbanywhere.data.AppPreferences.DEFAULT_SUNSHINE_PORT) }
                    )

                    Spacer(modifier = Modifier.height(14.dp))
                    Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(CardBorder))
                    Spacer(modifier = Modifier.height(14.dp))

                    var bindInput by remember(bindAddress) { mutableStateOf(bindAddress) }
                    Text(
                        text = stringResource(R.string.settings_bind_ip_label),
                        color = Color.Gray,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        androidx.compose.material3.OutlinedTextField(
                            value = bindInput,
                            onValueChange = { bindInput = it },
                            singleLine = true,
                            placeholder = { Text(stringResource(R.string.settings_bind_ip_placeholder), fontSize = 12.sp) },
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = { viewModel.setBindAddress(bindInput) },
                            colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue)
                        ) {
                            Text(stringResource(R.string.settings_save), color = Color.Black, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                    Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(CardBorder))
                    Spacer(modifier = Modifier.height(14.dp))

                    Text(
                        text = stringResource(R.string.settings_section_updates),
                        color = Color.Gray,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.settings_auto_check_updates),
                            color = Color.White,
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f)
                        )
                        TvSwitch(
                            checked = autoCheckUpdates,
                            onCheckedChange = { viewModel.toggleAutoCheckUpdates() }
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    when (val st = updateState) {
                        is UpdateUiState.Idle, is UpdateUiState.UpToDate, is UpdateUiState.Error -> {
                            val label = when (st) {
                                is UpdateUiState.UpToDate -> stringResource(R.string.settings_update_up_to_date, st.currentVersion)
                                is UpdateUiState.Error -> stringResource(R.string.settings_update_error_retry, st.message)
                                else -> stringResource(R.string.settings_update_check)
                            }
                            Button(
                                onClick = { viewModel.checkForUpdates() },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E293B))
                            ) {
                                Text(label, color = Color.White, fontSize = 12.sp)
                            }
                        }
                        is UpdateUiState.Checking -> Text(stringResource(R.string.settings_update_checking), color = NeonCyan, fontSize = 12.sp)
                        is UpdateUiState.Available -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(stringResource(R.string.settings_update_available, st.info.latestVersion), color = NeonGreen, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                Button(
                                    onClick = { viewModel.downloadAndInstallUpdate(st.info) },
                                    colors = ButtonDefaults.buttonColors(containerColor = NeonGreen)
                                ) {
                                    Text(stringResource(R.string.settings_update_download_install), color = Color.Black, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                        is UpdateUiState.Downloading -> Text(stringResource(R.string.settings_update_downloading, st.progress), color = NeonCyan, fontSize = 12.sp)
                        is UpdateUiState.ReadyToInstall -> Text(stringResource(R.string.settings_update_ready, st.version), color = NeonGreen, fontSize = 12.sp)
                    }
                }
            }
        }

        // Section: System Architecture & Root Status
        item {
            Text(
                text = stringResource(R.string.settings_section_architecture),
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp
            )
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                border = androidx.compose.foundation.BorderStroke(1.dp, CardBorder)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Security,
                            contentDescription = null,
                            tint = if (isRootAvailable) NeonGreen else NeonCyan,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = if (isRootAvailable) stringResource(R.string.settings_root_detected) else stringResource(R.string.settings_root_userspace),
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (isRootAvailable) {
                            stringResource(R.string.settings_root_detected_body)
                        } else {
                            stringResource(R.string.settings_root_userspace_body)
                        },
                        color = Color.LightGray,
                        fontSize = 12.sp,
                        lineHeight = 17.sp
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (isNativeUsbfsAvailable) {
                            stringResource(R.string.settings_usbfs_active)
                        } else {
                            stringResource(R.string.settings_usbfs_fallback)
                        },
                        color = if (isNativeUsbfsAvailable) NeonGreen else NeonCyan,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        // Section: WAN Mesh & Tailscale
        item {
            WanMeshCard()
        }

        // Section: UAC2 USB Audio Bridge
        item {
            UsbAudioBridgeCard()
        }

        // Section: Remembered USB Devices
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Usb,
                        contentDescription = null,
                        tint = NeonCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.settings_section_remembered),
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    )
                }
                if (rememberedDevices.isNotEmpty()) {
                    Button(
                        onClick = { viewModel.clearRememberedDevices() },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E293B), contentColor = Color.LightGray),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(stringResource(R.string.settings_clear_all), fontSize = 11.sp)
                    }
                }
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                border = androidx.compose.foundation.BorderStroke(1.dp, CardBorder)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (rememberedDevices.isEmpty()) {
                        Text(
                            text = stringResource(R.string.settings_remembered_empty),
                            color = Color.LightGray,
                            fontSize = 12.sp
                        )
                    } else {
                        rememberedDevices.forEach { dev ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = dev.displayName,
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    val serialSuffix = if (dev.serial.isNotEmpty()) stringResource(R.string.settings_serial_suffix, dev.serial) else ""
                                    Text(
                                        text = "%04X:%04X%s".format(dev.vendorId, dev.productId, serialSuffix),
                                        color = Color.Gray,
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .background(
                                                if (dev.autoShare) NeonGreen.copy(alpha = 0.18f) else Color(0xFF334155),
                                                RoundedCornerShape(8.dp)
                                            )
                                            .padding(horizontal = 8.dp, vertical = 3.dp)
                                    ) {
                                        Text(
                                            text = if (dev.autoShare) stringResource(R.string.settings_auto_share) else stringResource(R.string.settings_blocked),
                                            color = if (dev.autoShare) NeonGreen else Color.LightGray,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                    IconButton(
                                        onClick = { viewModel.forgetRememberedDevice(dev.vendorId, dev.productId) }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Delete,
                                            contentDescription = stringResource(R.string.settings_forget_device),
                                            tint = Color.LightGray,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Section: Diagnostic Terminal
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Terminal,
                        contentDescription = null,
                        tint = NeonCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.settings_section_log),
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Button(
                        onClick = { viewModel.exportDiagnostics() },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E293B), contentColor = NeonCyan),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.height(30.dp).tvFocusRing(RoundedCornerShape(8.dp))
                    ) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = stringResource(R.string.settings_export_diagnostics),
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(text = stringResource(R.string.settings_export), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }

                    IconButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("USBAnywhere Diagnostics", viewModel.buildClipboardDiagnosticText()))
                            viewModel.addLog("Diagnostics summary copied to clipboard.")
                        },
                        modifier = Modifier.tvFocusRing(CircleShape)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = stringResource(R.string.settings_copy_diagnostics),
                            tint = NeonCyan,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    IconButton(onClick = { viewModel.clearLogs() }, modifier = Modifier.tvFocusRing(CircleShape)) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = stringResource(R.string.settings_clear),
                            tint = Color.Gray,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
            if (diagnosticExportStatus != null) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = diagnosticExportStatus!!,
                    color = NeonCyan,
                    fontSize = 11.sp
                )
            }
        }

        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(200.dp),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF070A0F)),
                border = androidx.compose.foundation.BorderStroke(1.dp, CardBorder)
            ) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(12.dp),
                    reverseLayout = false
                ) {
                    items(logs) { logLine ->
                        Text(
                            text = logLine,
                            color = if (logLine.contains("Error", true)) Color(0xFFFF5252) else NeonGreen,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.padding(vertical = 2.dp)
                        )
                    }
                }
            }
        }

        // About / Footer
        item {
            Column(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = stringResource(R.string.settings_footer_version, BuildConfig.VERSION_NAME),
                    color = Color.Gray,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = stringResource(R.string.settings_footer_tagline),
                    color = Color.DarkGray,
                    fontSize = 11.sp
                )
            }
        }
    }
}

@Composable
fun SettingToggleRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconColor: Color,
    title: String,
    subtitle: String,
    checked: Boolean,
    badgeText: String? = null,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconColor,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
                if (badgeText != null) {
                    Spacer(modifier = Modifier.height(3.dp))
                    Box(
                        modifier = Modifier
                            .background(Color(0xFF1E293B), RoundedCornerShape(4.dp))
                            .border(1.dp, CardBorder, RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = badgeText,
                            color = if (checked) NeonGreen else Color.Gray,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    color = Color.LightGray,
                    fontSize = 11.sp,
                    lineHeight = 15.sp
                )
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        TvSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.Black,
                checkedTrackColor = iconColor
            )
        )
    }
}

@Composable
fun PortSettingRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconColor: Color,
    title: String,
    subtitle: String,
    port: Int,
    defaultPort: Int,
    onReset: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconColor,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column {
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    color = Color.LightGray,
                    fontSize = 11.sp,
                    lineHeight = 15.sp
                )
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .background(Color(0xFF0F172A), RoundedCornerShape(8.dp))
                    .border(1.dp, CardBorder, RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text(
                    text = ":$port",
                    color = NeonCyan,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            }
            if (port != defaultPort) {
                Spacer(modifier = Modifier.width(6.dp))
                IconButton(onClick = onReset, modifier = Modifier.size(28.dp).tvFocusRing(CircleShape)) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = stringResource(R.string.settings_reset_port),
                        tint = Color.Gray,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun WanMeshCard() {
    val netInfo by WanInterfaceDetector.networkInfo.collectAsStateWithLifecycle()
    var showQr by remember { mutableStateOf(false) }
    var pairingCode by remember { mutableStateOf(com.usbanywhere.security.PairingCodeManager.createCode()) }

    val host = netInfo.meshIp ?: "127.0.0.1"
    val token = remember(host, pairingCode) {
        WanPairingToken.PairingData(
            host = host,
            port = 3240,
            serverName = "USBAnywhere-Android",
            isTlsEnabled = true,
            tlsPort = 3243,
            pairingCode = pairingCode,
            tlsFingerprint = ""
        ).toUa2Token()
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = androidx.compose.foundation.BorderStroke(1.dp, CardBorder)
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.VpnLock,
                        contentDescription = null,
                        tint = if (netInfo.isVpnActive) NeonGreen else ElectricBlue,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = stringResource(R.string.settings_wan_title),
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.5.sp
                        )
                        Text(
                            text = netInfo.networkTypeDesc,
                            color = if (netInfo.isVpnActive) NeonGreen else Color.Gray,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                IconButton(onClick = { WanInterfaceDetector.refresh() }, modifier = Modifier.tvFocusRing(CircleShape)) {
                    Icon(imageVector = Icons.Default.Refresh, contentDescription = stringResource(R.string.common_refresh), tint = Color.Gray, modifier = Modifier.size(18.dp))
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.settings_wan_body),
                color = Color.LightGray,
                fontSize = 11.sp
            )

            Spacer(modifier = Modifier.height(14.dp))

            // Token Box
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF0D1117), RoundedCornerShape(8.dp))
                    .padding(10.dp)
            ) {
                Text(text = stringResource(R.string.settings_wan_pairing_code, pairingCode.chunked(3).joinToString(" ")), color = NeonGreen, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = token,
                    color = NeonCyan,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { showQr = !showQr },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E293B)),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.tvFocusRing(RoundedCornerShape(8.dp))
                ) {
                    Icon(imageVector = Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = if (showQr) stringResource(R.string.settings_wan_hide_qr) else stringResource(R.string.settings_wan_show_qr), fontSize = 11.sp)
                }
                Button(
                    onClick = { pairingCode = com.usbanywhere.security.PairingCodeManager.createCode() },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E293B)),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.tvFocusRing(RoundedCornerShape(8.dp))
                ) {
                    Icon(imageVector = Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = stringResource(R.string.settings_wan_new_code), fontSize = 11.sp)
                }
            }

            if (showQr) {
                Spacer(modifier = Modifier.height(14.dp))
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    CyberQrMatrixView(data = token)
                }
            }
        }
    }
}

@Composable
fun UsbAudioBridgeCard() {
    val isEnabled by UsbAudioBridge.isEnabled.collectAsStateWithLifecycle()
    val latency by UsbAudioBridge.latencyProfile.collectAsStateWithLifecycle()
    val stats by UsbAudioBridge.stats.collectAsStateWithLifecycle()

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = androidx.compose.foundation.BorderStroke(1.dp, CardBorder)
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Headset,
                        contentDescription = null,
                        tint = if (isEnabled) NeonGreen else Color.Gray,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = stringResource(R.string.settings_audio_title),
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.5.sp
                        )
                        Text(
                            text = if (isEnabled) stringResource(R.string.settings_audio_enabled_desc) else stringResource(R.string.settings_audio_disabled),
                            color = if (isEnabled) NeonGreen else Color.Gray,
                            fontSize = 11.sp
                        )
                    }
                }

                TvSwitch(
                    checked = isEnabled,
                    onCheckedChange = { UsbAudioBridge.setEnabled(it) },
                    colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = NeonGreen)
                )
            }

            if (isEnabled) {
                Spacer(modifier = Modifier.height(14.dp))
                Text(text = stringResource(R.string.settings_audio_jitter_label), color = Color.Gray, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    UsbAudioBridge.AudioBufferLatency.values().forEach { profile ->
                        FilterChip(
                            selected = latency == profile,
                            onClick = { UsbAudioBridge.setLatencyProfile(profile) },
                            modifier = Modifier.tvFocusRing(RoundedCornerShape(8.dp)),
                            label = { Text(text = "${profile.ms}ms", fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ElectricBlue,
                                selectedLabelColor = Color.Black
                            )
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun CyberQrMatrixView(data: String) {
    var matrix by remember(data) { mutableStateOf<Array<BooleanArray>?>(null) }
    LaunchedEffect(data) {
        matrix = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            CyberQrGenerator.generateMatrix(data)
        }
    }
    val resolved = matrix ?: return
    val size = CyberQrGenerator.MATRIX_SIZE

    androidx.compose.foundation.Canvas(
        modifier = Modifier
            .size(150.dp)
            .background(Color.White, RoundedCornerShape(8.dp))
            .padding(10.dp)
    ) {
        val cellSize = this.size.width / size
        for (r in 0 until size) {
            for (c in 0 until size) {
                if (resolved[r][c]) {
                    drawRect(
                        color = Color.Black,
                        topLeft = androidx.compose.ui.geometry.Offset(c * cellSize, r * cellSize),
                        size = androidx.compose.ui.geometry.Size(cellSize, cellSize)
                    )
                }
            }
        }
    }
}
