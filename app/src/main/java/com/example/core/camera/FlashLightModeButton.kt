package com.example.core.camera

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FlashAuto
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.LocalTerminalStatusColors

/**
 * Shared 48.dp 3-state light button cycling AUTO -> ON -> OFF -> AUTO
 * with smooth animated color transitions and an active glow when AUTO engages in low light.
 */
@Composable
fun FlashLightModeButton(
    mode: FlashLightMode,
    isAutoBoostActive: Boolean,
    isBengali: Boolean,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showSubtleBorderWhenOff: Boolean = false
) {
    val statusColors = LocalTerminalStatusColors.current
    val effectivelyLit = AutoLightController.isLightBoostActive(mode, isAutoBoostActive)

    val containerColor by animateColorAsState(
        targetValue = when {
            effectivelyLit -> statusColors.warning.copy(alpha = 0.92f)
            mode == FlashLightMode.AUTO -> Color(0xBB101B2E)
            else -> Color(0x990B1322)
        },
        animationSpec = spring(),
        label = "flash_mode_bg"
    )
    val iconTint by animateColorAsState(
        targetValue = when {
            effectivelyLit -> Color(0xFF0B1322)
            mode == FlashLightMode.AUTO -> statusColors.warning
            else -> Color.White.copy(alpha = 0.85f)
        },
        animationSpec = spring(),
        label = "flash_mode_tint"
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            effectivelyLit -> statusColors.warning
            mode == FlashLightMode.AUTO -> statusColors.warning.copy(alpha = 0.72f)
            showSubtleBorderWhenOff -> statusColors.border
            else -> Color.Transparent
        },
        animationSpec = spring(),
        label = "flash_mode_border"
    )

    val icon = when (mode) {
        FlashLightMode.AUTO -> Icons.Filled.FlashAuto
        FlashLightMode.ON -> Icons.Filled.LightMode
        FlashLightMode.OFF -> Icons.Outlined.LightMode
    }
    val contentDesc = when (mode) {
        FlashLightMode.AUTO -> if (isBengali) {
            if (isAutoBoostActive) "আলো: অটো (চালু)" else "আলো: অটো (অপেক্ষমাণ)"
        } else {
            if (isAutoBoostActive) "Light: Auto (Active)" else "Light: Auto (Standby)"
        }
        FlashLightMode.ON -> if (isBengali) "আলো: চালু" else "Light: On"
        FlashLightMode.OFF -> if (isBengali) "আলো: বন্ধ" else "Light: Off"
    }

    Surface(
        shape = CircleShape,
        color = containerColor,
        border = if (borderColor != Color.Transparent) BorderStroke(1.25.dp, borderColor) else null,
        modifier = modifier.size(48.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            IconButton(
                onClick = onClick,
                modifier = Modifier
                    .size(48.dp)
                    .testTag(testTag)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDesc,
                    tint = iconTint,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}
