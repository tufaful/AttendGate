package com.example.feature.terminal

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.CenterFocusWeak
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.core.database.TerminalPunchMode
import com.example.core.designsystem.LocalTerminalStatusColors
import com.example.core.localization.AppLanguage
import com.example.core.localization.LocalAppStrings
import com.example.core.localization.formatLocalizedDate
import com.example.core.localization.formatLocalizedTime
import java.time.ZoneId

@Composable
internal fun TerminalTopBar(
    nowUtcMs: Long,
    zoneId: ZoneId,
    punchMode: TerminalPunchMode,
    voiceEnabled: Boolean,
    isUsbConnected: Boolean,
    usbDeviceName: String?,
    language: AppLanguage,
    showHeaderClock: Boolean,
    onToggleLanguage: () -> Unit,
    onOpenAdmin: () -> Unit
) {
    val strings = LocalAppStrings.current
    val statusColors = LocalTerminalStatusColors.current
    val isBn = language == AppLanguage.BENGALI
    val timeText = formatLocalizedTime(nowUtcMs, zoneId, language, withSeconds = true)
    val dateText = formatLocalizedDate(nowUtcMs, zoneId, language)

    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        border = BorderStroke(0.5.dp, statusColors.borderSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        val (modeLabel, modeIcon, modeColor) = when (punchMode) {
            TerminalPunchMode.IN_ONLY -> Triple(
                if (isBn) "প্রবেশ" else "IN ONLY",
                Icons.AutoMirrored.Filled.Login,
                statusColors.verified
            )
            TerminalPunchMode.OUT_ONLY -> Triple(
                if (isBn) "প্রস্থান" else "OUT ONLY",
                Icons.AutoMirrored.Filled.Logout,
                statusColors.warning
            )
            TerminalPunchMode.AUTO -> Triple(
                if (isBn) "অটো" else "AUTO",
                Icons.Filled.SwapHoriz,
                MaterialTheme.colorScheme.primary
            )
        }
        val usbColor = if (isUsbConnected) statusColors.verified else MaterialTheme.colorScheme.onSurfaceVariant
        val usbText = if (isUsbConnected) {
            usbDeviceName?.take(12) ?: if (isBn) "USB প্রস্তুত" else "USB Ready"
        } else {
            if (isBn) "USB নেই" else "No USB"
        }

        val badgesRow: @Composable () -> Unit = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Surface(
                    color = modeColor.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(4.dp),
                    border = BorderStroke(0.8.dp, modeColor.copy(alpha = 0.5f)),
                    modifier = Modifier.testTag("terminal_mode_badge")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                    ) {
                        Icon(
                            imageVector = modeIcon,
                            contentDescription = modeLabel,
                            tint = modeColor,
                            modifier = Modifier.size(11.dp)
                        )
                        Spacer(Modifier.width(3.dp))
                        Text(
                            text = modeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = modeColor,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }
                Surface(
                    color = if (isUsbConnected) statusColors.verified.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(4.dp),
                    border = BorderStroke(0.8.dp, usbColor.copy(alpha = 0.45f)),
                    modifier = Modifier.testTag("usb_scanner_badge")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Fingerprint,
                            contentDescription = usbText,
                            tint = usbColor,
                            modifier = Modifier.size(11.dp)
                        )
                        Spacer(Modifier.width(3.dp))
                        Text(
                            text = usbText,
                            style = MaterialTheme.typography.labelSmall,
                            color = usbColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        val clockBlock: @Composable (Alignment.Horizontal) -> Unit = { align ->
            Column(horizontalAlignment = align) {
                Text(
                    text = timeText,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.testTag("live_digital_clock")
                )
                Text(
                    text = dateText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        val actionsRow: @Composable () -> Unit = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, statusColors.border),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onToggleLanguage)
                        .testTag("language_toggle_button")
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = 10.dp)
                    ) {
                        Text(
                            text = if (language == AppLanguage.ENGLISH) "বাংলা" else "EN",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                IconButton(
                    onClick = onOpenAdmin,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .border(1.dp, statusColors.border, RoundedCornerShape(10.dp))
                        .testTag("admin_lock_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.AdminPanelSettings,
                        contentDescription = stringResource(R.string.cd_admin_lock),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        val brandRow: @Composable (Modifier) -> Unit = { mod ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = mod
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_attendgate_foreground_1797046058509),
                    contentDescription = stringResource(R.string.cd_app_logo),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                )
                Spacer(Modifier.width(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = strings.appName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!voiceEnabled) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.VolumeOff,
                            contentDescription = if (isBn) "ভয়েস বন্ধ" else "Voice muted",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .size(14.dp)
                                .testTag("voice_muted_indicator")
                        )
                    }
                }
            }
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            val isCompact = maxWidth < 460.dp
            if (isCompact) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        brandRow(Modifier.weight(1f))
                        actionsRow()
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        badgesRow()
                        if (showHeaderClock) {
                            Spacer(Modifier.width(8.dp))
                            clockBlock(Alignment.End)
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_attendgate_foreground_1797046058509),
                            contentDescription = stringResource(R.string.cd_app_logo),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Text(
                                    text = strings.appName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (!voiceEnabled) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.VolumeOff,
                                        contentDescription = if (isBn) "ভয়েস বন্ধ" else "Voice muted",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier
                                            .size(13.dp)
                                            .testTag("voice_muted_indicator")
                                    )
                                }
                            }
                            badgesRow()
                        }
                    }
                    if (showHeaderClock) {
                        clockBlock(Alignment.End)
                    }
                    actionsRow()
                }
            }
        }
    }
}

@Composable
private fun TerminalWallpaperBackground(
    wallpaperTheme: String,
    wallpaperUri: String?,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier) {
        if (wallpaperTheme == "CUSTOM" && !wallpaperUri.isNullOrBlank()) {
            AsyncImage(
                model = wallpaperUri,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f))
            )
        } else {
            val gradientColors = when (wallpaperTheme) {
                "EMERALD" -> listOf(Color(0xFF06281B), Color(0xFF0F4C3A), Color(0xFF1B4D3E))
                "SLATE" -> listOf(Color(0xFF111827), Color(0xFF1F2937), Color(0xFF374151))
                "AMETHYST" -> listOf(Color(0xFF1E1B4B), Color(0xFF312E81), Color(0xFF4C1D95))
                else -> listOf(Color(0xFF0D1B2A), Color(0xFF1B263B), Color(0xFF415A77))
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(gradientColors))
            )
        }
    }
}

@Composable
internal fun MinimalStandbyDashboard(
    nowUtcMs: Long,
    zoneId: ZoneId,
    language: AppLanguage,
    sensorCapabilities: StandbySensorCapabilities,
    hasBanner: Boolean,
    wallpaperTheme: String,
    wallpaperUri: String?,
    onTapToScan: () -> Unit,
    modifier: Modifier = Modifier
) {
    val statusColors = LocalTerminalStatusColors.current
    val isBn = language == AppLanguage.BENGALI
    val timeText = formatLocalizedTime(nowUtcMs, zoneId, language, withSeconds = true)
    val dateText = formatLocalizedDate(nowUtcMs, zoneId, language)

    val pulseTransition = rememberInfiniteTransition(label = "standby_pulse")
    val ringScale by pulseTransition.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.07f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "standby_ring_scale"
    )
    val ringAlpha by pulseTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.78f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "standby_ring_alpha"
    )

    val sensorStatusText = when {
        sensorCapabilities.hasMotionSensor && sensorCapabilities.hasProximitySensor -> {
            if (isBn) "মোশন ও প্রক্সিমিটি সেন্সর সক্রিয়" else "Motion & Proximity Sensors Active"
        }
        sensorCapabilities.hasMotionSensor -> {
            if (isBn) "মোশন ওয়েক সক্রিয়" else "Motion Wake Active"
        }
        sensorCapabilities.hasProximitySensor -> {
            if (isBn) "প্রক্সিমিটি ওয়েক সক্রিয়" else "Proximity Wake Active"
        }
        else -> {
            if (isBn) "ট্যাপ-টু-স্ক্যান প্রস্তুত" else "Tap-to-Scan Ready"
        }
    }

    val promptText = if (sensorCapabilities.hasAnyHardwareSensor) {
        if (isBn) "ক্যামেরা চালু করতে ট্যাপ করুন বা কাছে আসুন" else "Tap anywhere or move near to scan"
    } else {
        if (isBn) "ক্যামেরা চালু করতে স্ক্রিনে ট্যাপ করুন" else "Tap anywhere on screen to scan"
    }

    val primaryColor = MaterialTheme.colorScheme.primary

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clickable(onClick = onTapToScan)
            .testTag("standby_dashboard")
    ) {
        TerminalWallpaperBackground(
            wallpaperTheme = wallpaperTheme,
            wallpaperUri = wallpaperUri,
            modifier = Modifier.fillMaxSize()
        )
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(primaryColor.copy(alpha = 0.14f), Color.Transparent),
                    center = center,
                    radius = size.minDimension * 0.56f
                ),
                radius = size.minDimension * 0.56f,
                center = center
            )
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .widthIn(max = 520.dp)
                .padding(horizontal = 28.dp)
                .padding(bottom = if (hasBanner) 84.dp else 16.dp)
        ) {
            Text(
                text = timeText,
                style = MaterialTheme.typography.displayLarge.copy(
                    fontSize = 56.sp,
                    fontFeatureSettings = "tnum",
                    letterSpacing = 1.5.sp
                ),
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.testTag("standby_live_clock")
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = dateText,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            Spacer(Modifier.height(40.dp))

            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(116.dp)) {
                Box(
                    modifier = Modifier
                        .size(110.dp)
                        .graphicsLayer {
                            scaleX = ringScale
                            scaleY = ringScale
                            alpha = ringAlpha
                        }
                        .clip(CircleShape)
                        .border(1.5.dp, primaryColor.copy(alpha = 0.55f), CircleShape)
                )
                Surface(
                    shape = CircleShape,
                    color = Color(0xFF0B1524),
                    border = BorderStroke(1.5.dp, primaryColor.copy(alpha = 0.85f)),
                    shadowElevation = 6.dp,
                    modifier = Modifier.size(84.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.CenterFocusWeak,
                            contentDescription = promptText,
                            tint = primaryColor,
                            modifier = Modifier.size(38.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(22.dp))

            Text(
                text = promptText,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                textAlign = TextAlign.Center,
                modifier = Modifier.testTag("standby_wake_prompt")
            )

            Spacer(Modifier.height(14.dp))

            Surface(
                color = Color(0xFF0B1422),
                shape = RoundedCornerShape(100.dp),
                border = BorderStroke(
                    1.dp,
                    if (sensorCapabilities.hasAnyHardwareSensor) statusColors.verified.copy(alpha = 0.55f)
                    else statusColors.border
                )
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    Icon(
                        imageVector = if (sensorCapabilities.hasAnyHardwareSensor) {
                            Icons.Filled.Sensors
                        } else {
                            Icons.Filled.TouchApp
                        },
                        contentDescription = null,
                        tint = if (sensorCapabilities.hasAnyHardwareSensor) statusColors.verified else primaryColor,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = sensorStatusText,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (sensorCapabilities.hasAnyHardwareSensor) statusColors.verified else Color.White.copy(alpha = 0.85f)
                    )
                }
            }
        }
    }
}
