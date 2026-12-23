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
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Fingerprint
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
import com.example.core.designsystem.LocalTerminalStatusColors
import com.example.core.localization.AppLanguage
import com.example.core.localization.AppStrings
import com.example.core.localization.LocalAppLanguage
import com.example.core.localization.LocalAppStrings
import com.example.core.localization.formatLocalizedPunchType
import com.example.core.localization.toBengaliDigits

@Composable
internal fun FloatingFailureBanner(
    banner: TerminalResultBanner.Failure,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    val statusColors = LocalTerminalStatusColors.current
    val isBn = LocalAppLanguage.current == AppLanguage.BENGALI
    val headline = when (banner.code) {
        "FINGERPRINT_MISMATCH" -> strings.stateFingerprintNotRecognized
        "FINGERPRINT_DISABLED" -> strings.stateFingerprintDisabled
        "INACTIVE" -> strings.stateAccountInactive
        "MODEL_UNAVAILABLE" -> strings.stateModelUnavailable
        "MODEL_MISMATCH" -> strings.stateModelMismatch
        "NO_ENROLLMENTS" -> strings.stateNoEnrollments
        "INFERENCE_ERROR", "NOT_FOUND" -> strings.stateSystemError
        "LIVENESS_FAILED" -> strings.stateLivenessFailed
        "ANTI_SPOOF_FAILED" -> strings.stateAntiSpoofFailed
        else -> when (banner.state) {
            TerminalState.LIVENESS_FAILED -> strings.stateLivenessFailed
            TerminalState.DEVICE_ERROR -> strings.stateDeviceError
            else -> strings.stateUnknownFace
        }
    }
    val message = when (banner.code) {
        "LIVENESS_FAILED" -> strings.errLivenessFailed
        "ANTI_SPOOF_FAILED" -> strings.errAntiSpoofFailed
        "MODEL_UNAVAILABLE" -> strings.errModelUnavailable
        "NO_ENROLLMENTS" -> strings.errEnrollmentUnavailable
        "UNKNOWN_FACE" -> strings.errUnknownFace
        "FINGERPRINT_MISMATCH" -> strings.errFingerprintMismatch
        "FINGERPRINT_DISABLED" -> strings.errFingerprintDisabled
        "INACTIVE" -> strings.errAccountInactive(banner.detail)
        "AMBIGUOUS_MATCH" -> strings.errAmbiguousMatch
        "MODEL_MISMATCH" -> strings.errModelMismatch
        "INFERENCE_ERROR", "NOT_FOUND" -> strings.errSystemError
        else -> banner.detail.ifBlank { strings.errUnknownFace }
    }

    val diagnosticLine = remember(banner.code, banner.bestScore, banner.secondScore, banner.thresholdUsed, isBn) {
        val pct = { v: Float ->
            val p = (v.coerceIn(0f, 1f) * 100f).toInt().toString()
            if (isBn) "${toBengaliDigits(p)}%" else "$p%"
        }
        when {
            banner.code == "AMBIGUOUS_MATCH" && banner.bestScore != null && banner.secondScore != null -> {
                if (isBn) "১ম মিল: ${pct(banner.bestScore)}  •  ২য় মিল: ${pct(banner.secondScore)}"
                else "Top: ${pct(banner.bestScore)}  •  2nd: ${pct(banner.secondScore)}"
            }
            banner.code == "UNKNOWN_FACE" && banner.bestScore != null && banner.thresholdUsed != null -> {
                if (isBn) "সেরা মিল: ${pct(banner.bestScore)} (প্রয়োজন: ${pct(banner.thresholdUsed)})"
                else "Best match: ${pct(banner.bestScore)} (threshold: ${pct(banner.thresholdUsed)})"
            }
            else -> null
        }
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = statusColors.dangerContainer.copy(alpha = 0.94f),
        border = BorderStroke(1.5.dp, statusColors.danger.copy(alpha = 0.88f)),
        shadowElevation = 10.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onDismiss)
            .testTag("floating_punch_failure_card")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(statusColors.danger.copy(alpha = 0.18f))
                    .border(1.5.dp, statusColors.danger, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (banner.code.startsWith("FINGERPRINT")) Icons.Filled.Fingerprint else Icons.Filled.ErrorOutline,
                    contentDescription = null,
                    tint = statusColors.danger,
                    modifier = Modifier.size(24.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = headline,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = statusColors.danger
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.92f)
                )
                if (diagnosticLine != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = diagnosticLine,
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColors.dangerOnContainer.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("failure_diagnostic_score")
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = strings.tapAnywhereToDismiss,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
internal fun FullScreenDarkGlowContainer(
    accentColor: Color,
    onDismiss: () -> Unit,
    testTagName: String,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.(isLandscape: Boolean) -> Unit
) {
    val baseDark = MaterialTheme.colorScheme.background

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(baseDark.copy(alpha = 0.96f))
            .drawBehind {
                val landscape = size.width >= size.height && size.width >= 600.dp.toPx()
                val glowCenter = if (landscape) {
                    Offset(size.width * 0.28f, size.height * 0.48f)
                } else {
                    Offset(size.width * 0.5f, size.height * 0.28f)
                }
                val primaryRadius = size.maxDimension * 0.72f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            accentColor.copy(alpha = 0.28f),
                            accentColor.copy(alpha = 0.10f),
                            Color.Transparent
                        ),
                        center = glowCenter,
                        radius = primaryRadius
                    ),
                    radius = primaryRadius,
                    center = glowCenter
                )
                val bottomCenter = Offset(size.width * 0.5f, size.height * 1.05f)
                val bottomRadius = size.maxDimension * 0.55f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            accentColor.copy(alpha = 0.14f),
                            Color.Transparent
                        ),
                        center = bottomCenter,
                        radius = bottomRadius
                    ),
                    radius = bottomRadius,
                    center = bottomCenter
                )
            }
            .clickable(onClick = onDismiss)
            .testTag(testTagName)
    ) {
        val isLandscape = maxWidth >= 600.dp && maxWidth > maxHeight
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 20.dp),
            contentAlignment = Alignment.Center
        ) {
            content(isLandscape)
        }
    }
}

@Composable
internal fun FullScreenOverlayBodyLayout(
    isLandscape: Boolean,
    accentColor: Color,
    countdownKey: Long,
    holdDurationMs: Long,
    isBn: Boolean,
    avatarBlock: @Composable () -> Unit,
    detailsBlock: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = if (isLandscape) 820.dp else 520.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Spacer(Modifier.height(8.dp))

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            contentAlignment = Alignment.Center
        ) {
            if (isLandscape) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(32.dp)
                ) {
                    Box(modifier = Modifier.weight(0.42f), contentAlignment = Alignment.Center) {
                        avatarBlock()
                    }
                    Box(modifier = Modifier.weight(0.58f), contentAlignment = Alignment.CenterStart) {
                        detailsBlock()
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(22.dp)
                ) {
                    avatarBlock()
                    detailsBlock()
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AutoHideCountdownBar(
                countdownKey = countdownKey,
                durationMs = holdDurationMs,
                accentColor = accentColor,
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                text = LocalAppStrings.current.tapAnywhereToDismiss,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.88f),
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
internal fun StatusHeaderPill(
    label: String,
    accentColor: Color
) {
    Surface(
        shape = RoundedCornerShape(100.dp),
        color = accentColor.copy(alpha = 0.16f),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.65f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(accentColor)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = accentColor
            )
        }
    }
}

@Composable
internal fun GlowingPortraitAvatar(
    photoUri: String?,
    accentColor: Color,
    fallbackIcon: ImageVector,
    badgeIcon: ImageVector,
    avatarSize: Dp
) {
    val infiniteTransition = rememberInfiniteTransition(label = "avatar_halo")
    val haloAlpha by infiniteTransition.animateFloat(
        initialValue = 0.18f,
        targetValue = 0.42f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "halo_alpha"
    )

    Box(
        modifier = Modifier.size(avatarSize + 34.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(avatarSize + 30.dp)
                .clip(CircleShape)
                .background(accentColor.copy(alpha = haloAlpha * 0.45f))
                .border(1.dp, accentColor.copy(alpha = haloAlpha), CircleShape)
        )
        Box(
            modifier = Modifier
                .size(avatarSize)
                .clip(CircleShape)
                .background(accentColor.copy(alpha = 0.14f))
                .border(3.dp, accentColor, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (!photoUri.isNullOrBlank()) {
                AsyncImage(
                    model = photoUri,
                    contentDescription = stringResource(R.string.cd_employee_photo),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = fallbackIcon,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(avatarSize * 0.48f)
                )
            }
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 10.dp, bottom = 10.dp)
                .size(38.dp)
                .clip(CircleShape)
                .background(accentColor)
                .border(3.dp, MaterialTheme.colorScheme.background, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = badgeIcon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
private fun AutoHideCountdownBar(
    countdownKey: Long,
    durationMs: Long,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val progress = remember(countdownKey) { Animatable(1f) }
    LaunchedEffect(countdownKey, durationMs) {
        progress.snapTo(1f)
        progress.animateTo(
            targetValue = 0f,
            animationSpec = tween(
                durationMillis = durationMs.coerceIn(500L, 15_000L).toInt(),
                easing = LinearEasing
            )
        )
    }

    Box(
        modifier = modifier
            .height(5.dp)
            .clip(RoundedCornerShape(100.dp))
            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
            .testTag("overlay_countdown_bar")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(progress.value.coerceIn(0f, 1f))
                .fillMaxHeight()
                .clip(RoundedCornerShape(100.dp))
                .background(accentColor)
        )
    }
}

@Composable
internal fun OverlayNoticeStrip(
    icon: ImageVector,
    text: String,
    tint: Color,
    textColor: Color,
    tag: String? = null
) {
    Surface(
        color = tint.copy(alpha = 0.16f),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.5f)),
        modifier = Modifier
            .fillMaxWidth()
            .let { base -> if (tag != null) base.testTag(tag) else base }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = textColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun MetaPill(icon: ImageVector, label: String, color: Color) {
    Surface(
        color = color.copy(alpha = 0.16f),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, color.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
        }
    }
}

internal fun resolvePunchTypeLabel(
    eventType: String,
    strings: AppStrings
): String = formatLocalizedPunchType(eventType, strings)

internal fun formatWaitDuration(totalSeconds: Int, isBn: Boolean): String {
    val safe = totalSeconds.coerceAtLeast(1)
    fun digits(v: Int): String = if (isBn) toBengaliDigits(v.toString()) else v.toString()
    val hours = safe / 3600
    val minutes = (safe % 3600) / 60
    val seconds = safe % 60
    return when {
        hours > 0 && minutes > 0 -> if (isBn) "${digits(hours)} ঘণ্টা ${digits(minutes)} মিনিট" else "${hours}h ${minutes}m"
        hours > 0 -> if (isBn) "${digits(hours)} ঘণ্টা" else "${hours}h"
        minutes > 0 -> if (isBn) "${digits(minutes)} মিনিট" else "${minutes} min"
        else -> if (isBn) "${digits(seconds)} সেকেন্ড" else "${seconds}s"
    }
}
