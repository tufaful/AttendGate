package com.example.feature.enrollment

import android.graphics.RectF
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.biometric.QualityIssue
import com.example.core.camera.CameraPreviewSurface
import com.example.core.camera.FaceCameraAnalyzer
import com.example.core.database.FaceEnrollmentEntity
import com.example.core.database.EnrollmentStatus
import com.example.core.designsystem.LocalTerminalStatusColors
import com.example.core.localization.AppLanguage
import com.example.core.localization.LocalAppLanguage
import com.example.core.localization.LocalAppStrings
import com.example.core.localization.formatLocalizedDate
import com.example.core.localization.formatLocalizedTime
import com.example.core.localization.toBengaliDigits
import com.example.data.repository.DuplicateFaceOwnerConflict
import java.time.ZoneId

@Composable
internal fun EnrollmentCameraViewport(
    useFrontCamera: Boolean,
    analyzer: FaceCameraAnalyzer?,
    observedSceneLuma: Float,
    liveDetectedBox: RectF?,
    adaptiveLighting: Boolean,
    lightBoostEnabled: Boolean,
    sampleCountDisplay: Int,
    requiredSamples: Int,
    liveTone: EnrollmentLiveTone,
    lastQualityIssue: QualityIssue?,
    guidance: String,
    isBengali: Boolean,
    language: AppLanguage,
    onCameraError: (String) -> Unit,
    onToggleLightBoost: () -> Unit,
    onSwitchCamera: () -> Unit
) {
    val strings = LocalAppStrings.current
    val statusColors = LocalTerminalStatusColors.current
    val fillLightActive = lightBoostEnabled && useFrontCamera
    val hudEdgePadding = if (fillLightActive) 24.dp else 12.dp

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = Color(0xFF040810),
        border = if (fillLightActive) {
            null
        } else {
            BorderStroke(2.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.8f))
        },
        modifier = Modifier
            .fillMaxWidth()
            .height(340.dp)
            .clip(RoundedCornerShape(20.dp))
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            CameraPreviewSurface(
                useFrontCamera = useFrontCamera,
                analyzer = analyzer,
                contentDesc = stringResource(R.string.cd_camera_preview),
                onCameraBound = {},
                onCameraError = onCameraError,
                observedLuma = observedSceneLuma,
                faceBoxNormalized = liveDetectedBox,
                adaptiveExposureEnabled = adaptiveLighting,
                lightBoostEnabled = lightBoostEnabled,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color(0x99070D17),
                                Color.Transparent,
                                Color.Transparent,
                                Color(0xBB070D17)
                            )
                        )
                    )
            )
            EnrollmentReticleOverlay(
                capturedCount = sampleCountDisplay,
                totalSamples = requiredSamples,
                liveTone = liveTone,
                detectedBox = liveDetectedBox,
                modifier = Modifier.fillMaxSize()
            )
            com.example.core.camera.ScreenFillLightOverlay(
                active = fillLightActive,
                outerCornerRadius = 20.dp,
                innerCornerRadius = 24.dp,
                minThickness = 18.dp,
                maxThickness = 28.dp,
                thicknessFraction = 0.075f
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .padding(horizontal = hudEdgePadding, vertical = if (fillLightActive) 26.dp else 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(100.dp),
                    color = Color(0xCC0B1322),
                    border = BorderStroke(1.dp, statusColors.border)
                ) {
                    Text(
                        text = strings.samplesCaptured(sampleCountDisplay, requiredSamples),
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IconButton(
                        onClick = onToggleLightBoost,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(
                                if (lightBoostEnabled) statusColors.warning.copy(alpha = 0.90f)
                                else Color(0xAA0B1322)
                            )
                            .border(1.dp, statusColors.border, CircleShape)
                            .testTag("enrollment_light_boost_button")
                    ) {
                        Icon(
                            imageVector = if (lightBoostEnabled) Icons.Filled.LightMode else Icons.Outlined.LightMode,
                            contentDescription = if (isBengali) "আলো বাড়ান" else "Toggle Light Boost",
                            tint = if (lightBoostEnabled) Color(0xFF0B1322) else Color.White
                        )
                    }
                    IconButton(
                        onClick = onSwitchCamera,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(Color(0xAA0B1322))
                            .border(1.dp, statusColors.border, CircleShape)
                            .testTag("enrollment_camera_switch_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Cameraswitch,
                            contentDescription = stringResource(R.string.cd_toggle_camera),
                            tint = Color.White
                        )
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color(0xD80B1322),
                border = BorderStroke(1.dp, statusColors.border),
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = hudEdgePadding, vertical = if (fillLightActive) 26.dp else 12.dp)
            ) {
                Text(
                    text = guidance,
                    style = MaterialTheme.typography.titleSmall,
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                )
            }
        }
    }

    EnrollmentStepDotsBar(
        capturedCount = sampleCountDisplay,
        totalSamples = requiredSamples,
        language = language
    )
    LinearProgressIndicator(
        progress = { sampleCountDisplay.toFloat() / requiredSamples },
        modifier = Modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(RoundedCornerShape(4.dp))
    )
    EnrollmentQualityPills(
        lastIssue = lastQualityIssue,
        language = language
    )
}

@Composable
internal fun EnrollmentDuplicateConflictCard(
    conflict: DuplicateFaceOwnerConflict,
    isBengali: Boolean
) {
    val statusColors = LocalTerminalStatusColors.current
    val pct = (conflict.similarity * 100).toInt()
    Surface(
        color = statusColors.dangerContainer,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, statusColors.danger),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("duplicate_face_blocked_card")
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(Icons.Filled.Block, contentDescription = null, tint = statusColors.danger)
            Spacer(Modifier.width(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = if (isBengali) "ডুপ্লিকেট ফেস নিবন্ধন বাতিল" else "Duplicate Face Blocked",
                    style = MaterialTheme.typography.titleSmall,
                    color = statusColors.dangerOnContainer,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (isBengali) {
                        "এই মুখটি ইতিমধ্যে ${conflict.employeeName} (${conflict.employeeCode})-এর নামে নিবন্ধিত আছে (মিল: ${toBengaliDigits(pct.toString())}%)। একই ব্যক্তির মুখ একাধিক কর্মচারী আইডিতে নিবন্ধন করা যাবে না।"
                    } else {
                        "This face is already enrolled under ${conflict.employeeName} (${conflict.employeeCode}) (${pct}% match). The same person cannot enroll under multiple employee IDs."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = statusColors.dangerOnContainer
                )
            }
        }
    }
}

@Composable
internal fun EnrollmentHistorySection(
    history: List<FaceEnrollmentEntity>,
    zoneId: ZoneId
) {
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    val isBengali = language == AppLanguage.BENGALI
    val statusColors = LocalTerminalStatusColors.current

    Text(strings.enrollmentHistory, style = MaterialTheme.typography.titleMedium)
    if (history.isEmpty()) {
        Text(
            if (isBengali) "এই কর্মচারীর কোনো পূর্ববর্তী ফেস নিবন্ধন নেই।"
            else "No prior face enrollments for this employee.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    } else {
        history.forEach { rec ->
            val tone = when (rec.status) {
                EnrollmentStatus.ACTIVE.name -> statusColors.verified
                EnrollmentStatus.REVOKED.name -> statusColors.danger
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            val localizedStatus = when (rec.status) {
                EnrollmentStatus.ACTIVE.name -> strings.active
                EnrollmentStatus.REVOKED.name -> if (isBengali) "বাতিল" else "REVOKED"
                else -> rec.status
            }
            val sampleLabel = if (isBengali) {
                "${rec.modelId} (${toBengaliDigits(rec.embeddingDim.toString())}d • ${toBengaliDigits(rec.sampleCount.toString())}টি নমুনা)"
            } else {
                "${rec.modelId} (${rec.embeddingDim}d • ${rec.sampleCount} samples)"
            }
            val adminLine = if (isBengali) {
                "নিবন্ধন: ${rec.enrolledByAdminName} • ${formatLocalizedDate(rec.createdAtUtcMs, zoneId, language)} ${formatLocalizedTime(rec.createdAtUtcMs, zoneId, language, false)}"
            } else {
                "By ${rec.enrolledByAdminName} • ${formatLocalizedDate(rec.createdAtUtcMs, zoneId, language)} ${formatLocalizedTime(rec.createdAtUtcMs, zoneId, language, false)}"
            }
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, statusColors.borderSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(sampleLabel, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text(adminLine, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        rec.revocationReason?.let {
                            Text(
                                if (isBengali) "কারণ: $it" else "Reason: $it",
                                style = MaterialTheme.typography.bodySmall,
                                color = statusColors.dangerOnContainer
                            )
                        }
                    }
                    Text(localizedStatus, style = MaterialTheme.typography.labelSmall, color = tone)
                }
            }
        }
    }
}
