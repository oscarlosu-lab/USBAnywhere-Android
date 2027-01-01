package com.usbanywhere.ui

import com.usbanywhere.BuildConfig
import com.usbanywhere.R
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import com.usbanywhere.ui.settings.UpdateUiState
import com.usbanywhere.ui.settings.updateOfferedByBanner
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.usbanywhere.theme.DeepDarkBg
import com.usbanywhere.theme.ElectricBlue
import com.usbanywhere.theme.NeonCyan
import com.usbanywhere.theme.NeonGreen
import com.usbanywhere.theme.SurfaceDark
import com.usbanywhere.ui.client.ClientTab
import com.usbanywhere.ui.components.TvFocusHighlight
import com.usbanywhere.ui.components.tvFocusRing
import com.usbanywhere.ui.client.ClientViewModel
import com.usbanywhere.ui.gamepad.GamepadTesterTab
import com.usbanywhere.ui.server.ServerTab
import com.usbanywhere.ui.server.ServerViewModel
import com.usbanywhere.ui.settings.SettingsTab
import com.usbanywhere.ui.settings.SettingsViewModel

enum class AppTab(@androidx.annotation.StringRes val titleRes: Int, val icon: androidx.compose.ui.graphics.vector.ImageVector) {
    SERVER(R.string.nav_server, Icons.Default.Usb),
    CLIENT(R.string.nav_client, Icons.Default.Computer),
    GAMEPAD(R.string.nav_gamepad, Icons.Default.SportsEsports),
    SETTINGS(R.string.nav_settings, Icons.Default.Tune)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppNavHost(
    isTvMode: Boolean = false,
    serverViewModel: ServerViewModel = viewModel(),
    clientViewModel: ClientViewModel = viewModel(),
    settingsViewModel: SettingsViewModel = viewModel()
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var focusedTab by remember { mutableIntStateOf(-1) }
    val updateState by settingsViewModel.updateState.collectAsState()

    LaunchedEffect(Unit) {
        settingsViewModel.checkUpdatesAutomatically()
    }

    TvFocusHighlight {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "USBAnywhere v${BuildConfig.VERSION_NAME}",
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                        if (isTvMode) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Box(
                                modifier = Modifier
                                    .background(Color(0xFF1E2836), RoundedCornerShape(4.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(imageVector = Icons.Default.Tv, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(12.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(text = "TV", color = NeonCyan, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = SurfaceDark
                ),
                actions = {
                    val ctx = LocalContext.current
                    val lang = com.usbanywhere.data.AppLanguage.currentLanguage(ctx)
                    val toggleDesc = stringResource(
                        if (com.usbanywhere.data.AppLanguage.isForceEnglish(ctx)) R.string.language_switch_to_system
                        else R.string.language_switch_to_english
                    )
                    TextButton(
                        onClick = { (ctx as? android.app.Activity)?.let { com.usbanywhere.data.AppLanguage.toggle(it) } },
                        modifier = Modifier.semantics { contentDescription = toggleDesc }
                    ) {
                        Text(
                            text = com.usbanywhere.data.AppLanguage.badge(lang),
                            color = NeonCyan,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Box(
                        modifier = Modifier
                            .padding(end = 16.dp)
                            .background(Color(0xFF0F261B), RoundedCornerShape(6.dp))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.nav_polling_ready),
                            color = NeonGreen,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar(
                containerColor = SurfaceDark,
                contentColor = Color.White
            ) {
                AppTab.values().forEachIndexed { index, tab ->
                    val isFocused = focusedTab == index
                    val isSelected = selectedTab == index
                    val tabTitle = stringResource(tab.titleRes)

                    NavigationBarItem(
                        selected = isSelected,
                        onClick = { selectedTab = index },
                        icon = {
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = tabTitle,
                                modifier = Modifier.size(if (isFocused) 26.dp else 22.dp)
                            )
                        },
                        label = {
                            Text(
                                text = tabTitle,
                                fontWeight = if (isSelected || isFocused) FontWeight.Bold else FontWeight.Normal,
                                color = if (isFocused) Color.White else Color.Unspecified
                            )
                        },
                        modifier = Modifier
                            .onFocusChanged {
                                if (it.isFocused || it.hasFocus) focusedTab = index
                                else if (focusedTab == index) focusedTab = -1
                            }
                            .tvFocusRing(RoundedCornerShape(16.dp), zoom = 1.0f),
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = NeonGreen,
                            selectedTextColor = NeonGreen,
                            unselectedIconColor = Color.Gray,
                            unselectedTextColor = Color.Gray,
                            indicatorColor = Color(0xFF1E2836)
                        )
                    )
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(DeepDarkBg)
        ) {
            val offered = updateOfferedByBanner(updateState)
            val bannerText = when (val state = updateState) {
                is UpdateUiState.Available -> stringResource(R.string.update_banner_title, state.info.latestVersion)
                is UpdateUiState.Downloading -> stringResource(R.string.settings_update_downloading, state.progress)
                is UpdateUiState.Error -> offered?.let { stringResource(R.string.settings_update_error_retry, state.message) }
                else -> null
            }
            if (bannerText != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF1A2A44))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = bannerText,
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    if (offered != null) {
                        TextButton(
                            onClick = { settingsViewModel.downloadAndInstallUpdate(offered) },
                            modifier = Modifier.tvFocusRing(RoundedCornerShape(8.dp), zoom = 1.0f)
                        ) {
                            Text(stringResource(R.string.update_btn_now), color = NeonGreen, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        TextButton(
                            onClick = { settingsViewModel.postponeUpdate() },
                            modifier = Modifier.tvFocusRing(RoundedCornerShape(8.dp), zoom = 1.0f)
                        ) {
                            Text(stringResource(R.string.update_btn_postpone), color = NeonCyan, fontSize = 11.sp)
                        }
                        TextButton(
                            onClick = { settingsViewModel.skipUpdate(offered.latestVersion) },
                            modifier = Modifier.tvFocusRing(RoundedCornerShape(8.dp), zoom = 1.0f)
                        ) {
                            Text(stringResource(R.string.update_btn_skip), color = Color.LightGray, fontSize = 11.sp)
                        }
                    }
                }
            }
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (selectedTab) {
                    0 -> ServerTab(viewModel = serverViewModel)
                    1 -> ClientTab(viewModel = clientViewModel)
                    2 -> GamepadTesterTab()
                    3 -> SettingsTab(viewModel = settingsViewModel)
                }
            }
        }
    }
    }
}
