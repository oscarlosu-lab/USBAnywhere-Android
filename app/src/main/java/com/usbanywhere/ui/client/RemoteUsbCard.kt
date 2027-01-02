package com.usbanywhere.ui.client

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.usbanywhere.R
import com.usbanywhere.client.urb.RemoteUsbPhase
import com.usbanywhere.client.urb.RemoteUsbState
import com.usbanywhere.theme.AccentError
import com.usbanywhere.theme.CardBorder
import com.usbanywhere.theme.ElectricBlue
import com.usbanywhere.theme.NeonCyan
import com.usbanywhere.theme.NeonGreen
import com.usbanywhere.theme.SurfaceDark
import com.usbanywhere.ui.components.tvFocusRing
import com.usbanywhere.ui.server.BadgeText
import kotlinx.coroutines.launch
import java.util.Locale

private val COMMON_BAUD_RATES = listOf(9600, 19200, 38400, 57600, 115200, 250000)

private fun copyToClipboard(context: Context, label: String, text: String): Boolean {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return false
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    return true
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RemoteUsbCard(
    state: RemoteUsbState,
    onSetSerialBaud: (Int) -> Unit,
    onPrepareSystemInputCommand: suspend () -> String?,
    onStartSystemInputWithRoot: suspend () -> Boolean
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var adbCommand by remember { mutableStateOf<String?>(null) }
    var inputFeedback by remember { mutableStateOf<String?>(null) }
    var inputFeedbackColor by remember { mutableStateOf(NeonCyan) }
    var rootBusy by remember { mutableStateOf(false) }
    var addressFeedback by remember { mutableStateOf<String?>(null) }

    val cmdCopiedText = stringResource(R.string.client_usb_cmd_copied)
    val cmdUnavailableText = stringResource(R.string.client_usb_cmd_unavailable)
    val rootFailedText = stringResource(R.string.client_usb_root_failed)
    val copiedText = stringResource(R.string.client_usb_copied)

    when (state.phase) {
        RemoteUsbPhase.IDLE -> return

        RemoteUsbPhase.STARTING -> {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                border = BorderStroke(1.dp, NeonCyan)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator(
                        color = NeonCyan,
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp
                    )
                    Text(
                        text = stringResource(R.string.client_usb_starting),
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        RemoteUsbPhase.UNSUPPORTED -> {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF2B181A)),
                border = BorderStroke(1.dp, AccentError)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = null,
                            tint = AccentError,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = stringResource(R.string.client_usb_unsupported),
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    state.unsupportedClass?.let { cls ->
                        BadgeText(
                            text = stringResource(
                                R.string.client_usb_class_code,
                                String.format(Locale.US, "0x%02X", cls)
                            ),
                            color = AccentError
                        )
                    }
                }
            }
        }

        RemoteUsbPhase.FAILED -> {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF2B181A)),
                border = BorderStroke(1.dp, AccentError)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = null,
                        tint = AccentError,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = stringResource(R.string.client_usb_failed),
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        RemoteUsbPhase.READY -> {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                border = BorderStroke(1.dp, NeonGreen)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (state.hasInput) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Usb,
                                    contentDescription = null,
                                    tint = if (state.systemInputActive) NeonGreen else NeonCyan,
                                    modifier = Modifier.size(18.dp)
                                )
                                BadgeText(
                                    text = if (state.systemInputActive) {
                                        stringResource(R.string.client_usb_system_input_active)
                                    } else {
                                        stringResource(R.string.client_usb_receiving_data)
                                    },
                                    color = if (state.systemInputActive) NeonGreen else NeonCyan
                                )
                            }
                            Text(
                                text = stringResource(R.string.client_usb_reports_count, state.reports),
                                color = Color.LightGray,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }

                        if (state.lastInput.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Color(0xFF121418), RoundedCornerShape(8.dp))
                                    .border(1.dp, CardBorder, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = state.lastInput,
                                    color = NeonCyan,
                                    fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }

                        if (!state.systemInputActive) {
                            Text(
                                text = stringResource(R.string.client_usb_app_only_explain),
                                color = Color.LightGray,
                                fontSize = 12.sp,
                                lineHeight = 17.sp
                            )

                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = {
                                        scope.launch {
                                            val cmd = onPrepareSystemInputCommand()
                                            if (!cmd.isNullOrBlank()) {
                                                adbCommand = cmd
                                                copyToClipboard(context, "USBAnywhere ADB", cmd)
                                                inputFeedbackColor = NeonGreen
                                                inputFeedback = cmdCopiedText
                                            } else {
                                                inputFeedbackColor = AccentError
                                                inputFeedback = cmdUnavailableText
                                            }
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = ElectricBlue,
                                        contentColor = Color.Black
                                    ),
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                    modifier = Modifier.tvFocusRing(RoundedCornerShape(8.dp))
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ContentCopy,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.client_usb_copy_adb_cmd),
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp
                                    )
                                }

                                Button(
                                    onClick = {
                                        if (!rootBusy) {
                                            rootBusy = true
                                            inputFeedback = null
                                            scope.launch {
                                                val ok = onStartSystemInputWithRoot()
                                                rootBusy = false
                                                if (!ok) {
                                                    inputFeedbackColor = AccentError
                                                    inputFeedback = rootFailedText
                                                }
                                            }
                                        }
                                    },
                                    enabled = !rootBusy,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFF18191E),
                                        contentColor = Color.White,
                                        disabledContainerColor = Color(0xFF18191E),
                                        disabledContentColor = Color.Gray
                                    ),
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                    modifier = Modifier.tvFocusRing(RoundedCornerShape(8.dp))
                                ) {
                                    if (rootBusy) {
                                        CircularProgressIndicator(
                                            color = NeonCyan,
                                            modifier = Modifier.size(14.dp),
                                            strokeWidth = 2.dp
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                    }
                                    Text(
                                        text = stringResource(R.string.client_usb_enable_root),
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 12.sp
                                    )
                                }
                            }

                            inputFeedback?.let { msg ->
                                Text(
                                    text = msg,
                                    color = inputFeedbackColor,
                                    fontSize = 11.sp
                                )
                            }

                            adbCommand?.let { cmd ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(Color(0xFF121418), RoundedCornerShape(8.dp))
                                        .border(1.dp, CardBorder, RoundedCornerShape(8.dp))
                                        .padding(10.dp)
                                ) {
                                    Text(
                                        text = cmd,
                                        color = Color.LightGray,
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                            }
                        }
                    }

                    state.serialPort?.let { port ->
                        val addr = "127.0.0.1:$port"
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Terminal,
                                    contentDescription = null,
                                    tint = NeonCyan,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = stringResource(R.string.client_usb_serial_title),
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = addr,
                                    color = NeonCyan,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace
                                )
                                Button(
                                    onClick = {
                                        if (copyToClipboard(context, "USBAnywhere Serial", addr)) {
                                            addressFeedback = copiedText
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFF18191E),
                                        contentColor = Color.White
                                    ),
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    modifier = Modifier.tvFocusRing(RoundedCornerShape(8.dp))
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ContentCopy,
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = stringResource(R.string.client_usb_copy_address),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }

                            Text(
                                text = stringResource(R.string.client_usb_baud_label),
                                color = Color.LightGray,
                                fontSize = 11.sp
                            )

                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                COMMON_BAUD_RATES.forEach { baud ->
                                    val selected = state.serialBaud == baud
                                    Box(
                                        modifier = Modifier
                                            .background(
                                                if (selected) NeonCyan.copy(alpha = 0.22f) else Color(0xFF18191E),
                                                RoundedCornerShape(8.dp)
                                            )
                                            .border(
                                                1.dp,
                                                if (selected) NeonCyan else CardBorder,
                                                RoundedCornerShape(8.dp)
                                            )
                                            .tvFocusRing(RoundedCornerShape(8.dp))
                                            .clickable { onSetSerialBaud(baud) }
                                            .padding(horizontal = 10.dp, vertical = 6.dp)
                                    ) {
                                        Text(
                                            text = baud.toString(),
                                            color = if (selected) Color.White else Color.LightGray,
                                            fontSize = 11.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            fontFamily = FontFamily.Monospace
                                        )
                                    }
                                }
                            }

                            Text(
                                text = stringResource(R.string.client_usb_bytes_rx_tx, state.bytesIn, state.bytesOut),
                                color = Color.LightGray,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }

                    state.printerPort?.let { port ->
                        val addr = "127.0.0.1:$port"
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Print,
                                    contentDescription = null,
                                    tint = NeonCyan,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = stringResource(R.string.client_usb_printer_title),
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                BadgeText(
                                    text = stringResource(R.string.client_usb_raw_badge),
                                    color = NeonCyan
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = addr,
                                    color = NeonCyan,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace
                                )
                                Button(
                                    onClick = {
                                        if (copyToClipboard(context, "USBAnywhere Printer", addr)) {
                                            addressFeedback = copiedText
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFF18191E),
                                        contentColor = Color.White
                                    ),
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    modifier = Modifier.tvFocusRing(RoundedCornerShape(8.dp))
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ContentCopy,
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = stringResource(R.string.client_usb_copy_address),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }

                            if (state.serialPort == null) {
                                Text(
                                    text = stringResource(R.string.client_usb_bytes_rx_tx, state.bytesIn, state.bytesOut),
                                    color = Color.LightGray,
                                    fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                    }

                    addressFeedback?.let { msg ->
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = msg,
                            color = NeonGreen,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }
    }
}
