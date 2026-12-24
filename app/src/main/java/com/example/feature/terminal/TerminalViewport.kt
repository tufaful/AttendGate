package com.example.feature.terminal

import android.graphics.RectF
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
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.biometric.QualityIssue
import com.example.core.camera.CameraPreviewSurface
import com.example.core.camera.FaceCameraAnalyzer
import com.example.core.camera.FlashLightModeButton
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

    val (stateLabel, guidanceText) = resolveStateCopy(state, strings)
    val fillLightActive = state.lightBoostEnabled && state.config.useFrontCamera && state.hasCameraPermission
    val hudEdgePadding = if (fillLightActive) 34.dp else 14.dp
    val bracketColor = when (state.terminalState) {
        TerminalState.READY -> Color.White.copy(alpha = 0.72f)
        else -> accentColor
    }

    Surface(
        shape = RectangleShape,
        color = Color(0xFF0A0C0F),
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
                                    Color(0x9E0F1114),
                                    Color.Transparent,
                                    Color.Transparent,
                                    Color(0xC20F1114)
                                )
                            )
                        )
                )
                FaceReticleOverlay(
                    bracketColor = bracketColor,
                    progressColor = accentColor,
                    livenessProgress = if (state.terminalState == TerminalState.LIVENESS_CHECK) state.livenessProgress else 0f,
                    detectedBox = state.detectedBox,
                    isActiveDetection = state.terminalState in setOf(
                        TerminalState.FACE_DETECTED,
                        TerminalState.LIVENESS_CHECK,
                        TerminalState.IDENTIFYING,
                        TerminalState.EMPLOYEE_FOUND,
                        TerminalState.PUNCH_SUCCESS
                    ),
                    modifier = Modifier.fillMaxSize()
                )
                ScreenFillLightOverlay(
                    active = fillLightActive,
                    outerCornerRadius = 0.dp,
                    innerCornerRadius = 24.dp,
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
                        modifier = Modifier.size(48.dp)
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
                        shape = MaterialTheme.shapes.medium,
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
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("open_app_settings_button")
                        ) {
                            Text(strings.openAppSettings)
                        }
                    }
                }
            }

            // Minimal hardware-style HUD row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .padding(horizontal = hudEdgePadding, vertical = if (fillLightActive) 38.dp else 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = Color(0xCC15181E),
                    border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.14f)),
                    modifier = Modifier.weight(1f, fill = false)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(accentColor)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stateLabel,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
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
                                shape = RoundedCornerShape(6.dp),
                                color = Color(0xCC15181E),
                                border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.14f)),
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
                                .background(Color(0xB315181E))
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
                        FlashLightModeButton(
                            mode = state.lightMode,
                            isAutoBoostActive = state.isAutoLightActive,
                            isBengali = language == AppLanguage.BENGALI,
                            testTag = "toggle_light_boost_button",
                            onClick = onToggleLightBoost
                        )
                        IconButton(
                            onClick = onToggleLens,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(Color(0xB315181E))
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
                        .padding(horizontal = hudEdgePadding, vertical = if (fillLightActive) 38.dp else 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!state.modelInfo.isAvailable && state.hasCameraPermission) {
                        Surface(
                            color = statusColors.warningContainer.copy(alpha = 0.96f),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(0.5.dp, statusColors.warning.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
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
                            shape = RoundedCornerShape(8.dp),
                            color = if (fillLightActive) Color(0xD915181E) else Color(0x880F1114)
                        ) {
                            Text(
                                text = guidanceText,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Medium,
                                color = Color.White,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Clean hardware-grade geometric viewfinder — replaces sci-fi laser scan line
 * with calm precision corner brackets and a crisp circular liveness progress ring.
 */
@Composable
private fun FaceReticleOverlay(
    bracketColor: Color,
    progressColor: Color,
    livenessProgress: Float,
    detectedBox: RectF?,
    isActiveDetection: Boolean,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val maxFrameH = (size.height * 0.58f).coerceAtLeast(120f)
        val rawFrameW = (size.width * 0.60f).coerceAtMost(size.height * 0.54f)
        val frameH = (rawFrameW * 1.18f).coerceAtMost(maxFrameH)
        val frameW = (frameH / 1.18f).coerceAtMost(size.width * 0.76f)
        val left = (size.width - frameW) / 2f
        val top = (size.height - frameH) / 2f
        val cornerLen = frameW * 0.14f
        val strokePx = if (isActiveDetection) 3.5.dp.toPx() else 2.5.dp.toPx()

        // Subtle outer tracking box only when face is actively locked
        if (detectedBox != null && isActiveDetection) {
            drawRoundRect(
                color = progressColor.copy(alpha = 0.24f),
                topLeft = Offset(detectedBox.left * size.width, detectedBox.top * size.height),
                size = Size(detectedBox.width() * size.width, detectedBox.height() * size.height),
                cornerRadius = CornerRadius(8.dp.toPx()),
                style = Stroke(width = 1.dp.toPx())
            )
        }

        // Crisp stationary corner brackets
        drawLine(bracketColor, Offset(left, top + cornerLen), Offset(left, top), strokePx, StrokeCap.Square)
        drawLine(bracketColor, Offset(left, top), Offset(left + cornerLen, top), strokePx, StrokeCap.Square)
        drawLine(bracketColor, Offset(left + frameW - cornerLen, top), Offset(left + frameW, top), strokePx, StrokeCap.Square)
        drawLine(bracketColor, Offset(left + frameW, top), Offset(left + frameW, top + cornerLen), strokePx, StrokeCap.Square)
        drawLine(bracketColor, Offset(left, top + frameH - cornerLen), Offset(left, top + frameH), strokePx, StrokeCap.Square)
        drawLine(bracketColor, Offset(left, top + frameH), Offset(left + cornerLen, top + frameH), strokePx, StrokeCap.Square)
        drawLine(bracketColor, Offset(left + frameW - cornerLen, top + frameH), Offset(left + frameW, top + frameH), strokePx, StrokeCap.Square)
        drawLine(bracketColor, Offset(left + frameW, top + frameH), Offset(left + frameW, top + frameH - cornerLen), strokePx, StrokeCap.Square)

        // Subtle center reticle hairline tick marks
        val tickHalf = 6.dp.toPx()
        val midX = left + frameW / 2f
        val midY = top + frameH / 2f
        val tickColor = Color.White.copy(alpha = 0.22f)
        drawLine(tickColor, Offset(midX - tickHalf, top), Offset(midX + tickHalf, top), 1.dp.toPx())
        drawLine(tickColor, Offset(midX - tickHalf, top + frameH), Offset(midX + tickHalf, top + frameH), 1.dp.toPx())
        drawLine(tickColor, Offset(left, midY - tickHalf), Offset(left, midY + tickHalf), 1.dp.toPx())
        drawLine(tickColor, Offset(left + frameW, midY - tickHalf), Offset(left + frameW, midY + tickHalf), 1.dp.toPx())

        if (livenessProgress > 0f) {
            val arcMargin = 14.dp.toPx()
            val ringSize = Size(frameW + arcMargin * 2, frameH + arcMargin * 2)
            val ringTopLeft = Offset(left - arcMargin, top - arcMargin)
            drawArc(
                color = Color.White.copy(alpha = 0.14f),
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = ringTopLeft,
                size = ringSize,
                style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
            )
            drawArc(
                color = progressColor,
                startAngle = -90f,
                sweepAngle = 360f * livenessProgress.coerceIn(0f, 1f),
                useCenter = false,
                topLeft = ringTopLeft,
                size = ringSize,
                style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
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
