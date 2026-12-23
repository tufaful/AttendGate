package com.example.feature.terminal

import android.graphics.RectF
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.biometric.QualityIssue
import com.example.core.camera.CameraPreviewSurface
import com.example.core.camera.FaceCameraAnalyzer
import com.example.core.camera.ScreenFillLightOverlay
import com.example.core.database.TerminalState
import com.example.core.designsystem.LocalTerminalStatusColors
import com.example.core.localization.AppLanguage
import com.example.core.localization.AppStrings
import com.example.core.localization.LocalAppLanguage
import com.example.core.localization.LocalAppStrings
import com.example.core.localization.toBengaliDigits

@Composable
internal fun BiometricViewportCard(
    state: TerminalUiState,
    accentColor: Color,
    analyzer: FaceCameraAnalyzer?,
    showOpenSettings: Boolean,
    onRequestCamera: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onCameraBound: () -> Unit,
    onCameraError: (String) -> Unit,
    onToggleLens: () -> Unit,
    onToggleLightBoost: () -> Unit,
    onSleepCamera: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    val statusColors = LocalTerminalStatusColors.current
    val infiniteTransition = rememberInfiniteTransition(label = "scan_beam")
    val scanProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "beam_y"
    )

    val (stateLabel, guidanceText) = resolveStateCopy(state, strings)
    val fillLightActive = state.lightBoostEnabled && state.config.useFrontCamera && state.hasCameraPermission
    val hudEdgePadding = if (fillLightActive) 34.dp else 12.dp

    Surface(
        shape = RectangleShape,
        color = Color(0xFF040810),
        modifier = modifier
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (state.hasCameraPermission) {
                CameraPreviewSurface(
                    useFrontCamera = state.config.useFrontCamera,
                    analyzer = analyzer,
                    contentDesc = stringResource(R.string.cd_camera_preview),
                    onCameraBound = onCameraBound,
                    onCameraError = onCameraError,
                    observedLuma = state.observedSceneLuma,
                    faceBoxNormalized = state.detectedBox,
                    adaptiveExposureEnabled = state.config.adaptiveLightingEnabled,
                    lightBoostEnabled = state.lightBoostEnabled,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color(0xAA070D17),
                                    Color.Transparent,
                                    Color.Transparent,
                                    Color(0xCC070D17)
                                )
                            )
                        )
                )
                FaceReticleOverlay(
                    accentColor = accentColor,
                    scanProgress = scanProgress,
                    animateBeam = state.terminalState in setOf(
                        TerminalState.READY,
                        TerminalState.FACE_DETECTED,
                        TerminalState.LIVENESS_CHECK,
                        TerminalState.IDENTIFYING
                    ),
                    livenessProgress = if (state.terminalState == TerminalState.LIVENESS_CHECK) state.livenessProgress else 0f,
                    detectedBox = state.detectedBox,
                    modifier = Modifier.fillMaxSize()
                )
                ScreenFillLightOverlay(
                    active = fillLightActive,
                    outerCornerRadius = 0.dp,
                    innerCornerRadius = 32.dp,
                    minThickness = 28.dp,
                    maxThickness = 44.dp,
                    thicknessFraction = 0.09f
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.VideocamOff,
                        contentDescription = null,
                        tint = statusColors.warning,
                        modifier = Modifier.size(52.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = strings.errCameraPermission,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = onRequestCamera,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("grant_camera_button")
                    ) {
                        Text(strings.grantCameraPermission)
                    }
                    if (showOpenSettings) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = onOpenAppSettings,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("open_app_settings_button")
                        ) {
                            Text(strings.openAppSettings)
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .padding(horizontal = hudEdgePadding, vertical = if (fillLightActive) 38.dp else 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(100.dp),
                    color = Color(0xCC0B1322),
                    border = BorderStroke(1.dp, accentColor),
                    modifier = Modifier.weight(1f, fill = false)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(accentColor)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stateLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("terminal_state_badge")
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (state.config.standbyDashboardEnabled) {
                        state.standbyCountdownSeconds?.let { sec ->
                            val label = if (language == AppLanguage.BENGALI) {
                                "${toBengaliDigits(sec.toString())} সে."
                            } else {
                                "${sec}s"
                            }
                            Surface(
                                shape = RoundedCornerShape(100.dp),
                                color = Color(0xCC0B1322),
                                border = BorderStroke(1.dp, statusColors.borderSubtle),
                                modifier = Modifier.testTag("standby_countdown_chip")
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White.copy(alpha = 0.85f),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                        IconButton(
                            onClick = onSleepCamera,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(Color(0x990B1322))
                                .testTag("sleep_camera_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Bedtime,
                                contentDescription = if (language == AppLanguage.BENGALI) {
                                    "স্ট্যান্ডবাই ড্যাশবোর্ডে ফিরুন"
                                } else {
                                    "Return to Standby Dashboard"
                                },
                                tint = Color.White
                            )
                        }
                    }
                    if (state.hasCameraPermission) {
                        IconButton(
                            onClick = onToggleLightBoost,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(
                                    if (state.lightBoostEnabled) statusColors.warning.copy(alpha = 0.90f)
                                    else Color(0x990B1322)
                                )
                                .testTag("toggle_light_boost_button")
                        ) {
                            Icon(
                                imageVector = if (state.lightBoostEnabled) Icons.Filled.LightMode else Icons.Outlined.LightMode,
                                contentDescription = if (language == AppLanguage.BENGALI) "আলো বাড়ান" else "Toggle Light Boost",
                                tint = if (state.lightBoostEnabled) Color(0xFF0B1322) else Color.White
                            )
                        }
                        IconButton(
                            onClick = onToggleLens,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(Color(0x990B1322))
                                .testTag("toggle_camera_lens_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Cameraswitch,
                                contentDescription = stringResource(R.string.cd_toggle_camera),
                                tint = Color.White
                            )
                        }
                    }
                }
            }

            if (state.activeBanner == null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = hudEdgePadding, vertical = if (fillLightActive) 38.dp else 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (!state.modelInfo.isAvailable && state.hasCameraPermission) {
                        Surface(
                            color = statusColors.warningContainer.copy(alpha = 0.92f),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, statusColors.warning.copy(alpha = 0.6f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Filled.WarningAmber,
                                    contentDescription = null,
                                    tint = statusColors.warning,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = strings.errModelUnavailable,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = statusColors.warningOnContainer
                                )
                            }
                        }
                    }
                    if (guidanceText.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(100.dp),
                            color = if (fillLightActive) Color(0xCC0B1322) else Color.Transparent
                        ) {
                            Text(
                                text = guidanceText,
                                style = MaterialTheme.typography.titleSmall,
                                color = Color.White,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FaceReticleOverlay(
    accentColor: Color,
    scanProgress: Float,
    animateBeam: Boolean,
    livenessProgress: Float,
    detectedBox: RectF?,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val maxFrameH = (size.height * 0.60f).coerceAtLeast(120f)
        val rawFrameW = (size.width * 0.62f).coerceAtMost(size.height * 0.56f)
        val frameH = (rawFrameW * 1.18f).coerceAtMost(maxFrameH)
        val frameW = (frameH / 1.18f).coerceAtMost(size.width * 0.78f)
        val left = (size.width - frameW) / 2f
        val top = (size.height - frameH) / 2f
        val cornerLen = frameW * 0.19f
        val strokePx = 4.5.dp.toPx()

        if (detectedBox != null) {
            drawRoundRect(
                color = accentColor.copy(alpha = 0.28f),
                topLeft = Offset(detectedBox.left * size.width, detectedBox.top * size.height),
                size = Size(detectedBox.width() * size.width, detectedBox.height() * size.height),
                cornerRadius = CornerRadius(14.dp.toPx()),
                style = Stroke(width = 1.5.dp.toPx())
            )
        }

        drawLine(accentColor, Offset(left, top + cornerLen), Offset(left, top), strokePx, StrokeCap.Round)
        drawLine(accentColor, Offset(left, top), Offset(left + cornerLen, top), strokePx, StrokeCap.Round)
        drawLine(accentColor, Offset(left + frameW - cornerLen, top), Offset(left + frameW, top), strokePx, StrokeCap.Round)
        drawLine(accentColor, Offset(left + frameW, top), Offset(left + frameW, top + cornerLen), strokePx, StrokeCap.Round)
        drawLine(accentColor, Offset(left, top + frameH - cornerLen), Offset(left, top + frameH), strokePx, StrokeCap.Round)
        drawLine(accentColor, Offset(left, top + frameH), Offset(left + cornerLen, top + frameH), strokePx, StrokeCap.Round)
        drawLine(accentColor, Offset(left + frameW - cornerLen, top + frameH), Offset(left + frameW, top + frameH), strokePx, StrokeCap.Round)
        drawLine(accentColor, Offset(left + frameW, top + frameH), Offset(left + frameW, top + frameH - cornerLen), strokePx, StrokeCap.Round)

        if (animateBeam) {
            val beamY = top + 12f + (frameH - 24f) * scanProgress
            drawLine(
                brush = Brush.horizontalGradient(
                    listOf(Color.Transparent, accentColor, Color.White.copy(alpha = 0.85f), accentColor, Color.Transparent),
                    startX = left,
                    endX = left + frameW
                ),
                start = Offset(left + 8f, beamY),
                end = Offset(left + frameW - 8f, beamY),
                strokeWidth = 2.5.dp.toPx()
            )
        }

        if (livenessProgress > 0f) {
            val arcMargin = 10.dp.toPx()
            drawArc(
                color = accentColor,
                startAngle = -90f,
                sweepAngle = 360f * livenessProgress.coerceIn(0f, 1f),
                useCenter = false,
                topLeft = Offset(left - arcMargin, top - arcMargin),
                size = Size(frameW + arcMargin * 2, frameH + arcMargin * 2),
                style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
            )
        }
    }
}

private fun resolveStateCopy(
    state: TerminalUiState,
    strings: AppStrings
): Pair<String, String> {
    if (state.terminalState == TerminalState.IMAGE_QUALITY_CHECK && state.qualityIssue != null) {
        val hint = when (state.qualityIssue) {
            QualityIssue.MULTIPLE_FACES -> strings.errMultipleFaces
            QualityIssue.TOO_FAR -> strings.errMoveCloser
            QualityIssue.TOO_CLOSE -> strings.errMoveBack
            QualityIssue.OFF_CENTER -> strings.errCenterFace
            QualityIssue.BAD_POSE -> strings.errLookStraight
            QualityIssue.LOW_LIGHT -> strings.errImproveLighting
            QualityIssue.OVEREXPOSED -> strings.errReduceLighting
            QualityIssue.BLURRY -> strings.errHoldStill
            QualityIssue.OCCLUDED_FACE -> strings.errOccludedFace
            QualityIssue.NO_FACE -> strings.stateReadyHint
        }
        return strings.stateQualityCheck to hint
    }
    return when (state.terminalState) {
        TerminalState.INITIALIZING -> strings.stateInitializing to strings.stateInitializingHint
        TerminalState.READY -> strings.stateReady to strings.stateReadyHint
        TerminalState.FACE_DETECTED -> strings.stateFaceDetected to strings.stateFaceDetectedHint
        TerminalState.IMAGE_QUALITY_CHECK -> strings.stateQualityCheck to strings.stateQualityCheckHint
        TerminalState.LIVENESS_CHECK -> strings.stateLivenessCheck to strings.stateLivenessCheckHint
        TerminalState.IDENTIFYING -> strings.stateIdentifying to strings.stateIdentifyingHint
        TerminalState.EMPLOYEE_FOUND -> strings.stateEmployeeFound to strings.stateEmployeeFoundHint
        TerminalState.PUNCH_PROCESSING -> strings.statePunchProcessing to strings.statePunchProcessingHint
        TerminalState.PUNCH_SUCCESS -> strings.statePunchSuccess to ""
        TerminalState.UNKNOWN_FACE -> strings.stateUnknownFace to strings.errUnknownFace
        TerminalState.LIVENESS_FAILED -> strings.stateLivenessFailed to strings.errLivenessFailed
        TerminalState.DUPLICATE_PUNCH -> strings.stateDuplicatePunch to strings.errDuplicatePunch
        TerminalState.DEVICE_ERROR -> strings.stateDeviceError to (state.deviceErrorDetail?.ifBlank { strings.errCameraPermission } ?: strings.errCameraPermission)
    }
}
