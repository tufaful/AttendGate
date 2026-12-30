package com.example.feature.terminal

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Update
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.core.database.PunchEventType
import com.example.core.database.TerminalState
import com.example.core.database.VerificationMethod
import com.example.core.designsystem.LocalTerminalStatusColors
import com.example.core.localization.AppLanguage
import com.example.core.localization.LocalAppLanguage
import com.example.core.localization.LocalAppStrings
import com.example.core.localization.formatLocalizedDate
import com.example.core.localization.formatLocalizedMinutesBadge
import com.example.core.localization.formatLocalizedTime
import com.example.core.localization.formatLocalizedVerificationMethod
import com.example.domain.usecase.attendance.DuplicateReason
import java.time.ZoneId

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FullScreenSuccessOverlay(
    banner: TerminalResultBanner.Success,
    zoneId: ZoneId,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    val statusColors = LocalTerminalStatusColors.current
    val event = banner.event
    val isBn = language == AppLanguage.BENGALI
    val isIn = event.eventType == PunchEventType.IN.name || event.eventType == PunchEventType.BREAK_IN.name
    val accentColor = if (isIn) statusColors.verified else statusColors.warning
    val displayName = if (isBn && event.employeeNameBnSnapshot.isNotBlank()) {
        event.employeeNameBnSnapshot
    } else {
        event.employeeNameSnapshot
    }
    val typeLabel = resolvePunchTypeLabel(event.eventType, strings)
    val methodLabel = formatLocalizedVerificationMethod(event.verificationMethod, strings)
    val timeText = formatLocalizedTime(event.captureTimestampUtcMs, zoneId, language, withSeconds = true)
    val dateText = formatLocalizedDate(event.captureTimestampUtcMs, zoneId, language)
    val subtitleText = listOf(event.employeeCodeSnapshot, event.departmentSnapshot)
        .filter { it.isNotBlank() }
        .joinToString("  •  ")

    FullScreenDarkGlowContainer(
        accentColor = accentColor,
        onDismiss = onDismiss,
        testTagName = "floating_punch_success_card",
        modifier = modifier
    ) { isLandscape ->
        val avatarBlock: @Composable () -> Unit = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                StatusHeaderPill(
                    label = strings.statePunchSuccess,
                    accentColor = accentColor
                )
                GlowingPortraitAvatar(
                    photoUri = event.employeePhotoUriSnapshot,
                    accentColor = accentColor,
                    fallbackIcon = Icons.Filled.CheckCircle,
                    badgeIcon = Icons.Filled.Check,
                    avatarSize = if (isLandscape) 144.dp else 132.dp
                )
            }
        }

        val detailsBlock: @Composable () -> Unit = {
            Column(
                horizontalAlignment = if (isLandscape) Alignment.Start else Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    horizontalAlignment = if (isLandscape) Alignment.Start else Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                        textAlign = if (isLandscape) TextAlign.Start else TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (subtitleText.isNotBlank()) {
                        Text(
                            text = subtitleText,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = if (isLandscape) TextAlign.Start else TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Solid high-contrast punch summary panel
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, statusColors.borderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        horizontalAlignment = if (isLandscape) Alignment.Start else Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 20.dp)
                    ) {
                        Surface(
                            color = accentColor,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = typeLabel,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp)
                            )
                        }
                        Text(
                            text = timeText,
                            style = MaterialTheme.typography.displayMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground,
                            textAlign = if (isLandscape) TextAlign.Start else TextAlign.Center,
                            modifier = Modifier.testTag("success_punch_time")
                        )
                        Text(
                            text = dateText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = if (isLandscape) TextAlign.Start else TextAlign.Center,
                            modifier = Modifier.testTag("success_punch_date")
                        )

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(
                                space = 8.dp,
                                alignment = if (isLandscape) Alignment.Start else Alignment.CenterHorizontally
                            ),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp)
                        ) {
                            val methodIcon = if (event.verificationMethod == VerificationMethod.FINGERPRINT.name) {
                                Icons.Filled.Fingerprint
                            } else {
                                Icons.Filled.VerifiedUser
                            }
                            MetaPill(methodIcon, methodLabel, MaterialTheme.colorScheme.primary)
                            if (event.isLate) {
                                MetaPill(
                                    Icons.Filled.WarningAmber,
                                    formatLocalizedMinutesBadge("LATE", "বিলম্ব", event.lateMinutes, language),
                                    statusColors.warning
                                )
                            }
                            if (event.isEarlyLeave) {
                                MetaPill(
                                    Icons.Filled.Schedule,
                                    formatLocalizedMinutesBadge("EARLY", "আগে প্রস্থান", event.earlyLeaveMinutes, language),
                                    statusColors.warning
                                )
                            }
                            if (event.overtimeMinutes > 0) {
                                MetaPill(
                                    Icons.Filled.Storage,
                                    formatLocalizedMinutesBadge("OT", "ওটি", event.overtimeMinutes, language),
                                    statusColors.verified
                                )
                            }
                        }
                    }
                }

                if (event.clockDriftFlagged) {
                    OverlayNoticeStrip(
                        icon = Icons.Filled.WarningAmber,
                        text = strings.errClockDrift,
                        tint = statusColors.warning,
                        textColor = statusColors.warningOnContainer,
                        tag = "clock_drift_notice_banner"
                    )
                }
                if (banner.replacedPreviousOutUtcMs != null) {
                    val prevText = formatLocalizedTime(banner.replacedPreviousOutUtcMs, zoneId, language, withSeconds = false)
                    val newText = formatLocalizedTime(event.captureTimestampUtcMs, zoneId, language, withSeconds = false)
                    OverlayNoticeStrip(
                        icon = Icons.Filled.Update,
                        text = strings.outTimeUpdated(prevText, newText),
                        tint = MaterialTheme.colorScheme.primary,
                        textColor = MaterialTheme.colorScheme.onBackground,
                        tag = "out_time_updated_banner"
                    )
                }
                if (banner.missingPreviousIn) {
                    OverlayNoticeStrip(
                        icon = Icons.Filled.WarningAmber,
                        text = strings.missingPreviousIn,
                        tint = statusColors.warning,
                        textColor = statusColors.warningOnContainer,
                        tag = "missing_previous_in_banner"
                    )
                }
                if (banner.missingPreviousOut) {
                    OverlayNoticeStrip(
                        icon = Icons.Filled.WarningAmber,
                        text = strings.missingPreviousOut,
                        tint = statusColors.warning,
                        textColor = statusColors.warningOnContainer
                    )
                }
            }
        }

        FullScreenOverlayBodyLayout(
            isLandscape = isLandscape,
            accentColor = accentColor,
            countdownKey = banner.createdAtMs,
            holdDurationMs = banner.holdDurationMs,
            isBn = isBn,
            avatarBlock = avatarBlock,
            detailsBlock = detailsBlock
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FullScreenDuplicateOverlay(
    banner: TerminalResultBanner.Duplicate,
    zoneId: ZoneId,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    val statusColors = LocalTerminalStatusColors.current
    val isBn = language == AppLanguage.BENGALI
    val accentColor = statusColors.warning
    val displayName = if (isBn && banner.employeeNameBn.isNotBlank()) {
        banner.employeeNameBn
    } else {
        banner.employeeName
    }
    val subtitleText = listOf(banner.employeeCode, banner.department)
        .filter { it.isNotBlank() }
        .joinToString("  •  ")
    val previousLabel = resolvePunchTypeLabel(banner.previousEventType, strings)
    val timeText = formatLocalizedTime(banner.createdAtMs, zoneId, language, withSeconds = true)
    val dateText = formatLocalizedDate(banner.createdAtMs, zoneId, language)
    val detailText = when (banner.reason) {
        DuplicateReason.ALREADY_CHECKED_IN -> strings.dupAlreadyCheckedIn
        DuplicateReason.ALREADY_CHECKED_OUT -> strings.dupAlreadyCheckedOut
        DuplicateReason.MIN_OUT_GAP -> {
            val waitLabel = formatWaitDuration(banner.retryAfterSeconds ?: 60, isBn)
            strings.dupMinOutGap(waitLabel)
        }
        else -> {
            val suffix = banner.retryAfterSeconds?.let { " (${formatWaitDuration(it, isBn)})" }.orEmpty()
            "${strings.errDuplicatePunch}$suffix"
        }
    }

    FullScreenDarkGlowContainer(
        accentColor = accentColor,
        onDismiss = onDismiss,
        testTagName = "floating_punch_duplicate_card",
        modifier = modifier
    ) { isLandscape ->
        val avatarBlock: @Composable () -> Unit = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                StatusHeaderPill(
                    label = strings.stateDuplicatePunch,
                    accentColor = accentColor
                )
                GlowingPortraitAvatar(
                    photoUri = banner.employeePhotoUri,
                    accentColor = accentColor,
                    fallbackIcon = Icons.Filled.WarningAmber,
                    badgeIcon = Icons.Filled.WarningAmber,
                    avatarSize = if (isLandscape) 140.dp else 128.dp
                )
            }
        }

        val detailsBlock: @Composable () -> Unit = {
            Column(
                horizontalAlignment = if (isLandscape) Alignment.Start else Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    horizontalAlignment = if (isLandscape) Alignment.Start else Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                        textAlign = if (isLandscape) TextAlign.Start else TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (subtitleText.isNotBlank()) {
                        Text(
                            text = subtitleText,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = if (isLandscape) TextAlign.Start else TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, statusColors.borderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        horizontalAlignment = if (isLandscape) Alignment.Start else Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 20.dp)
                    ) {
                        Text(
                            text = detailText,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onBackground,
                            textAlign = if (isLandscape) TextAlign.Start else TextAlign.Center
                        )
                        Text(
                            text = timeText,
                            style = MaterialTheme.typography.displayMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground,
                            textAlign = if (isLandscape) TextAlign.Start else TextAlign.Center,
                            modifier = Modifier.testTag("duplicate_punch_time")
                        )
                        Text(
                            text = dateText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = if (isLandscape) TextAlign.Start else TextAlign.Center,
                            modifier = Modifier.testTag("duplicate_punch_date")
                        )

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(
                                space = 8.dp,
                                alignment = if (isLandscape) Alignment.Start else Alignment.CenterHorizontally
                            ),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp)
                        ) {
                            MetaPill(Icons.Filled.WarningAmber, previousLabel, accentColor)
                            banner.retryAfterSeconds?.let { waitSec ->
                                val waitLabel = formatWaitDuration(waitSec, isBn)
                                MetaPill(Icons.Filled.Schedule, strings.retryInLabel(waitLabel), MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
        }

        FullScreenOverlayBodyLayout(
            isLandscape = isLandscape,
            accentColor = accentColor,
            countdownKey = banner.createdAtMs,
            holdDurationMs = banner.holdDurationMs,
            isBn = isBn,
            avatarBlock = avatarBlock,
            detailsBlock = detailsBlock
        )
    }
}

