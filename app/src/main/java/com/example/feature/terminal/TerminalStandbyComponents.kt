package com.example.feature.terminal

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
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
                MaterialTheme.colorScheme.onSurfaceVariant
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
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .background(modeColor.copy(alpha = 0.14f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                        .testTag("terminal_mode_badge")
                ) {
                    Icon(
                        imageVector = modeIcon,
                        contentDescription = modeLabel,
                        tint = modeColor,
                        modifier = Modifier.size(11.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = modeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = modeColor,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .background(
                            color = if (isUsbConnected) statusColors.verified.copy(alpha = 0.14f)
                            else MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(4.dp)
                        )
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                        .testTag("usb_scanner_badge")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Fingerprint,
                        contentDescription = usbText,
                        tint = usbColor,
                        modifier = Modifier.size(11.dp)
                    )
                    Spacer(Modifier.width(4.dp))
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
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onToggleLanguage)
                        .padding(horizontal = 12.dp)
                        .testTag("language_toggle_button")
                ) {
                    Text(
                        text = if (language == AppLanguage.ENGLISH) "বাংলা" else "EN",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                IconButton(
                    onClick = onOpenAdmin,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("admin_lock_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.AdminPanelSettings,
                        contentDescription = stringResource(R.string.cd_admin_lock),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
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
                        .size(28.dp)
                        .clip(RoundedCornerShape(6.dp))
                )
                Spacer(Modifier.width(10.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = strings.appName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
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
                .padding(horizontal = 12.dp, vertical = 6.dp)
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
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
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
                                .size(30.dp)
                                .clip(RoundedCornerShape(6.dp))
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = strings.appName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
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
        HorizontalDivider(color = statusColors.borderSubtle)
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
                    .background(Color.Black.copy(alpha = 0.56f))
            )
        } else {
            val gradientColors = when (wallpaperTheme) {
                "EMERALD" -> listOf(Color(0xFF0E1714), Color(0xFF13221C))
                "SLATE" -> listOf(Color(0xFF13161B), Color(0xFF1D2229))
                "AMETHYST" -> listOf(Color(0xFF16141E), Color(0xFF211E2D))
                else -> listOf(Color(0xFF0F1114), Color(0xFF171A1F))
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(gradientColors))
            )
        }
    }
}

/**
 * Calm, office-grade standby clock screen — replaces pulsing rings and radial
 * neon orbs with crisp typography and a straightforward touch target.
 */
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

    val sensorStatusText = when {
        sensorCapabilities.hasMotionSensor && sensorCapabilities.hasProximitySensor -> {
            if (isBn) "মোশন ও প্রক্সিমিটি সেন্সর সক্রিয়" else "Motion & Proximity Active"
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
        if (isBn) "স্ক্যান শুরু করতে ট্যাপ করুন বা কাছে আসুন" else "Tap screen or step closer to punch"
    } else {
        if (isBn) "স্ক্যান শুরু করতে স্ক্রিনে ট্যাপ করুন" else "Tap anywhere to start punch"
    }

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

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .widthIn(max = 520.dp)
                .padding(horizontal = 32.dp)
                .padding(bottom = if (hasBanner) 84.dp else 16.dp)
        ) {
            Text(
                text = timeText,
                style = MaterialTheme.typography.displayLarge.copy(
                    fontSize = 60.sp,
                    lineHeight = 66.sp,
                    fontFeatureSettings = "tnum",
                    letterSpacing = 0.5.sp
                ),
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.testTag("standby_live_clock")
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = dateText,
                style = MaterialTheme.typography.titleMedium,
                color = Color.White.copy(alpha = 0.72f),
                textAlign = TextAlign.Center
            )

            Spacer(Modifier.height(48.dp))

            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                modifier = Modifier.size(72.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.CenterFocusWeak,
                        contentDescription = promptText,
                        tint = Color.White,
                        modifier = Modifier.size(32.dp)
                    )
                }
            }

            Spacer(Modifier.height(18.dp))

            Text(
                text = promptText,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                color = Color.White.copy(alpha = 0.92f),
                textAlign = TextAlign.Center,
                modifier = Modifier.testTag("standby_wake_prompt")
            )

            Spacer(Modifier.height(10.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = if (sensorCapabilities.hasAnyHardwareSensor) {
                        Icons.Filled.Sensors
                    } else {
                        Icons.Filled.TouchApp
                    },
                    contentDescription = null,
                    tint = if (sensorCapabilities.hasAnyHardwareSensor) statusColors.verified else Color.White.copy(alpha = 0.6f),
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = sensorStatusText,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (sensorCapabilities.hasAnyHardwareSensor) statusColors.verified else Color.White.copy(alpha = 0.6f)
                )
            }
        }
    }
}
