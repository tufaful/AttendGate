package com.example.feature.enrollment

import android.graphics.Bitmap
import android.graphics.RectF
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.biometric.EnrollmentConsistencyResult
import com.example.core.biometric.QualityIssue
import com.example.core.camera.CameraPreviewSurface
import com.example.core.camera.FaceCameraAnalyzer
import com.example.core.camera.ScreenFillLightOverlay
import com.example.core.database.AdminUserEntity
import com.example.core.database.EmployeeEntity
import com.example.core.database.EnrollmentStatus
import com.example.core.database.FaceEnrollmentEntity
import com.example.core.designsystem.LocalTerminalStatusColors
import com.example.core.localization.AppLanguage
import com.example.core.localization.LocalAppLanguage
import com.example.core.localization.LocalAppStrings
import com.example.core.localization.formatLocalizedAdminRole
import com.example.core.localization.formatLocalizedDate
import com.example.core.localization.formatLocalizedTime
import com.example.core.localization.toBengaliDigits
import com.example.data.repository.DuplicateFaceOwnerConflict
import java.time.ZoneId

@Composable
internal fun EnrollmentEmployeeHeaderCard(
    employee: EmployeeEntity,
    currentAdmin: AdminUserEntity?,
    language: AppLanguage,
    modifier: Modifier = Modifier
) {
    val isBengali = language == AppLanguage.BENGALI
    val statusColors = LocalTerminalStatusColors.current
    val empDisplayName = if (isBengali && employee.fullNameBn.isNotBlank()) {
        employee.fullNameBn
    } else {
        employee.fullName
    }
    val initials = empDisplayName.trim()
        .split(" ")
        .filter { it.isNotBlank() }
        .take(2)
        .joinToString("") { it.first().uppercase() }
        .ifBlank { employee.employeeCode.take(2) }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, statusColors.border),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f))
                    .border(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = initials,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = empDisplayName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = listOf(employee.employeeCode, employee.departmentName, employee.designationTitle)
                        .filter { it.isNotBlank() }
                        .joinToString("  •  "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (isBengali) {
                        "নিবন্ধনকারী: ${currentAdmin?.fullName ?: "—"} (${currentAdmin?.role?.let { formatLocalizedAdminRole(it, language) } ?: "—"})"
                    } else {
                        "Admin: ${currentAdmin?.fullName ?: "—"} (${currentAdmin?.role?.let { formatLocalizedAdminRole(it, language) } ?: "—"})"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
internal fun EnrollmentCameraViewport(
    useFrontCamera: Boolean,
    analyzer: FaceCameraAnalyzer?,
    capturing: Boolean,
    isReviewing: Boolean,
    activeSlotIndex: Int?,
    activePoseTarget: EnrollmentPoseTarget?,
    filledSlots: List<Boolean>,
    saving: Boolean,
    observedSceneLuma: Float,
    liveDetectedBox: RectF?,
    adaptiveLighting: Boolean,
    lightBoostEnabled: Boolean,
    sampleThumbnails: List<Bitmap?>,
    liveTone: EnrollmentLiveTone,
    lastQualityIssue: QualityIssue?,
    guidance: String,
    isBengali: Boolean,
    language: AppLanguage,
    onCameraError: (String) -> Unit,
    onToggleLightBoost: () -> Unit,
    onSwitchCamera: () -> Unit,
    onRetakeSlot: (Int) -> Unit
) {
    val strings = LocalAppStrings.current
    val statusColors = LocalTerminalStatusColors.current
    val fillLightActive = lightBoostEnabled && useFrontCamera
    val hudEdgePadding = if (fillLightActive) 24.dp else 12.dp
    val filledCount = filledSlots.count { it }
    val totalSamples = filledSlots.size
    val badgeText = when {
        isReviewing -> if (isBengali) "পর্যালোচনা: ${toBengaliDigits(filledCount.toString())}/${toBengaliDigits(totalSamples.toString())} নমুনা" else "Review: $filledCount/$totalSamples Samples"
        capturing -> strings.samplesCaptured(filledCount, totalSamples)
        lastQualityIssue == null -> if (isBengali) "লাইভ প্রিভিউ • প্রস্তুত" else "Live Preview • Ready"
        else -> if (isBengali) "লাইভ প্রিভিউ • মুখ ঠিক করুন" else "Live Preview • Align Face"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 620.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = Color(0xFF040810),
            border = if (fillLightActive) {
                null
            } else {
                BorderStroke(
                    width = 2.dp,
                    color = when {
                        isReviewing -> statusColors.verified
                        capturing -> MaterialTheme.colorScheme.primary
                        else -> statusColors.border
                    }
                )
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(420.dp)
                .clip(RoundedCornerShape(22.dp))
                .testTag("enrollment_camera_viewport")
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
                                    Color(0xCC070D17)
                                )
                            )
                        )
                )
                EnrollmentReticleOverlay(
                    filledSlots = filledSlots,
                    activeSlotIndex = activeSlotIndex,
                    activePoseTarget = activePoseTarget,
                    liveTone = liveTone,
                    detectedBox = liveDetectedBox,
                    modifier = Modifier.fillMaxSize()
                )
                ScreenFillLightOverlay(
                    active = fillLightActive,
                    outerCornerRadius = 22.dp,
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
                        border = BorderStroke(
                            1.dp,
                            when {
                                isReviewing -> statusColors.verified.copy(alpha = 0.75f)
                                capturing -> MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
                                else -> statusColors.border
                            }
                        )
                    ) {
                        Text(
                            text = badgeText,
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
                    shape = RoundedCornerShape(14.dp),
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

        EnrollmentSamplePreviewStrip(
            thumbnails = sampleThumbnails,
            activeSlotIndex = activeSlotIndex,
            capturing = capturing,
            retakeEnabled = !saving,
            language = language,
            onRetakeSlot = onRetakeSlot
        )
        EnrollmentStepDotsBar(
            filledSlots = filledSlots,
            activeSlotIndex = activeSlotIndex,
            isReviewing = isReviewing,
            language = language
        )
        LinearProgressIndicator(
            progress = { filledCount.toFloat() / totalSamples.coerceAtLeast(1) },
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
        )
        if (!isReviewing) {
            EnrollmentQualityPills(
                lastIssue = lastQualityIssue,
                language = language
            )
        }
    }
}

@Composable
internal fun EnrollmentReviewSummaryCard(
    consistencyResult: EnrollmentConsistencyResult?,
    isBengali: Boolean,
    modifier: Modifier = Modifier
) {
    val statusColors = LocalTerminalStatusColors.current
    val valid = consistencyResult as? EnrollmentConsistencyResult.Valid
    val inconsistent = consistencyResult as? EnrollmentConsistencyResult.Inconsistent

    val containerColor = if (valid != null) statusColors.verifiedContainer else statusColors.dangerContainer
    val borderColor = if (valid != null) statusColors.verified else statusColors.danger
    val iconColor = if (valid != null) statusColors.verified else statusColors.danger
    val textColor = if (valid != null) statusColors.verifiedOnContainer else statusColors.dangerOnContainer

    Surface(
        color = containerColor,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
            .fillMaxWidth()
            .testTag("enrollment_review_summary_card")
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = if (valid != null) Icons.Filled.CheckCircle else Icons.Filled.WarningAmber,
                contentDescription = null,
                tint = iconColor
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = when {
                        valid != null -> {
                            val pct = (valid.meanSimilarity * 100).toInt()
                            if (isBengali) "৪টি নমুনা যাচাই সম্পন্ন • সঙ্গতি: ${toBengaliDigits(pct.toString())}%"
                            else "4 samples ready • Consistency: $pct%"
                        }
                        inconsistent != null -> {
                            val pct = (inconsistent.minSimilarity * 100).toInt()
                            if (isBengali) "সঙ্গতি কম (${toBengaliDigits(pct.toString())}%, প্রয়োজন ৬০%)"
                            else "Low consistency ($pct%, need 60%)"
                        }
                        else -> if (isBengali) "নমুনা পর্যালোচনা" else "Reviewing Samples"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = when {
                        valid != null -> if (isBengali) {
                            "সবগুলো থাম্বনেইল ঠিক থাকলে নিচের 'নিশ্চিত ও সংরক্ষণ করুন' বাটনে চাপুন।"
                        } else {
                            "Inspect the 4 previews above, then tap Confirm & Save Template."
                        }
                        else -> if (isBengali) {
                            "যেকোনো অস্পষ্ট বা ভিন্ন কোণের থাম্বনেইলে ট্যাপ করে আবার নিন অথবা 'সবগুলো আবার নিন' চাপুন।"
                        } else {
                            "Tap an inconsistent thumbnail above to retake it, or tap Retake All."
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = textColor
                )
            }
        }
    }
}

@Composable
internal fun EnrollmentConsentSection(
    employeeCode: String,
    hasActiveEnrollment: Boolean,
    confirmReplaceExisting: Boolean,
    consentChecked: Boolean,
    isBengali: Boolean,
    onToggleReplaceExisting: (Boolean) -> Unit,
    onToggleConsent: (Boolean) -> Unit
) {
    val strings = LocalAppStrings.current
    val statusColors = LocalTerminalStatusColors.current

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (hasActiveEnrollment) {
            Surface(
                color = statusColors.warningContainer,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, statusColors.warning),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("already_enrolled_notice_card")
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.WarningAmber, contentDescription = null, tint = statusColors.warning)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = if (isBengali) {
                                "এই কর্মচারীর ($employeeCode) ইতিমধ্যে সক্রিয় ফেস নিবন্ধন রয়েছে।"
                            } else {
                                "$employeeCode already has an active face enrollment."
                            },
                            style = MaterialTheme.typography.titleSmall,
                            color = statusColors.warningOnContainer
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onToggleReplaceExisting(!confirmReplaceExisting) }
                    ) {
                        Checkbox(
                            checked = confirmReplaceExisting,
                            onCheckedChange = onToggleReplaceExisting,
                            modifier = Modifier.testTag("enrollment_replace_existing_checkbox")
                        )
                        Text(
                            text = if (isBengali) {
                                "পুরনো টেমপ্লেট বাতিল করে নতুন করে পুনঃনিবন্ধন করতে চাই"
                            } else {
                                "Replace existing active face template (Re-Enroll)"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = statusColors.warningOnContainer
                        )
                    }
                }
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, statusColors.border),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(strings.consentTitle, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(strings.consentBody, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onToggleConsent(!consentChecked) }
                ) {
                    Checkbox(
                        checked = consentChecked,
                        onCheckedChange = onToggleConsent,
                        modifier = Modifier.testTag("enrollment_consent_checkbox")
                    )
                    Text(strings.consentAgree, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
internal fun EnrollmentCompletedCard(
    frontPreview: Bitmap?,
    guidance: String,
    isBengali: Boolean,
    closeLabel: String,
    onClose: () -> Unit
) {
    val statusColors = LocalTerminalStatusColors.current
    Surface(
        color = statusColors.verifiedContainer,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, statusColors.verified),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("enrollment_completed_card")
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (frontPreview != null && !frontPreview.isRecycled) {
                Box(contentAlignment = Alignment.BottomEnd) {
                    Image(
                        bitmap = frontPreview.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(96.dp)
                            .clip(CircleShape)
                            .border(2.5.dp, statusColors.verified, CircleShape)
                    )
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = null,
                        tint = statusColors.verified,
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF06110C))
                    )
                }
            } else {
                Icon(
                    Icons.Filled.CheckCircle,
                    contentDescription = null,
                    tint = statusColors.verified,
                    modifier = Modifier.size(48.dp)
                )
            }
            Text(
                if (isBengali) "ফেস নিবন্ধন সম্পন্ন হয়েছে" else "Face Enrollment Completed",
                style = MaterialTheme.typography.titleLarge,
                color = Color.White,
                textAlign = TextAlign.Center
            )
            Text(
                guidance,
                style = MaterialTheme.typography.bodySmall,
                color = statusColors.verifiedOnContainer,
                textAlign = TextAlign.Center
            )
            Button(
                onClick = onClose,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
            ) {
                Text(closeLabel)
            }
        }
    }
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
