package com.usbanywhere.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.usbanywhere.R
import com.usbanywhere.catalog.UsbCategory

/** Localized display title for a device category (falls back to the catalog title for tech tokens like "USB"). */
@Composable
fun categoryTitle(category: UsbCategory): String = when (category) {
    UsbCategory.ALL -> stringResource(R.string.common_category_all)
    UsbCategory.CONTROLLER -> stringResource(R.string.common_category_controller)
    UsbCategory.STEERING_WHEEL -> stringResource(R.string.common_category_steering_wheel)
    UsbCategory.MOUSE -> stringResource(R.string.common_category_mouse)
    UsbCategory.KEYBOARD -> stringResource(R.string.common_category_keyboard)
    UsbCategory.CAMERA -> stringResource(R.string.common_category_camera)
    UsbCategory.PRINTER -> stringResource(R.string.common_category_printer)
    UsbCategory.SERIAL -> stringResource(R.string.common_category_serial)
    UsbCategory.PRINTER_3D -> stringResource(R.string.common_category_printer_3d)
    UsbCategory.AUDIO -> stringResource(R.string.common_category_audio)
    UsbCategory.STORAGE -> stringResource(R.string.common_category_storage)
    UsbCategory.GENERIC -> category.title
}

@Composable
fun CategoryBadge(category: UsbCategory, modifier: Modifier = Modifier) {
    val badgeColor = Color(category.badgeColorHex)
    Box(
        modifier = modifier
            .background(badgeColor.copy(alpha = 0.18f), RoundedCornerShape(6.dp))
            .border(1.dp, badgeColor.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = category.emoji,
                fontSize = 11.sp
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = categoryTitle(category).uppercase(),
                color = badgeColor,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.5.sp,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}
