package com.example.feature.enrollment

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.RectF
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.core.biometric.EmbeddingResult
import com.example.core.biometric.EnrollmentConsistencyResult
import com.example.core.biometric.FaceEmbeddingEngine
import com.example.core.biometric.FaceMatcher
import com.example.core.biometric.FaceQualityAnalyzer
import com.example.core.biometric.FaceQualityResult
import com.example.core.biometric.QualityIssue
import com.example.core.biometric.QualityThresholds
import com.example.core.camera.CameraPreviewSurface
import com.example.core.camera.FaceCameraAnalyzer
import com.example.core.common.ClockIntegrityTracker
import com.example.core.database.EmployeeEntity
import com.example.core.database.EnrollmentStatus
import com.example.core.designsystem.LocalTerminalStatusColors
import com.example.core.localization.AppLanguage
import com.example.core.localization.LocalAppLanguage
import com.example.core.localization.LocalAppStrings
import com.example.core.localization.formatLocalizedDate
import com.example.core.localization.formatLocalizedTime
import com.example.core.localization.toBengaliDigits
import com.example.data.repository.DuplicateBiometricEnrollmentException
import com.example.data.repository.DuplicateFaceOwnerConflict
import com.example.feature.administration.AdminViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

private const val REQUIRED_SAMPLES = 5

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FaceEnrollmentScreen(
    employee: EmployeeEntity,
    adminViewModel: AdminViewModel,
    embeddingEngine: FaceEmbeddingEngine,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val state by adminViewModel.uiState.collectAsStateWithLifecycle()
    val history by adminViewModel.observeEnrollmentHistory(employee.id).collectAsStateWithLifecycle(initialValue = emptyList())
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    val isBengali = language == AppLanguage.BENGALI
    val statusColors = LocalTerminalStatusColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val zoneId = remember(state.config.organizationTimezone) {
        ClockIntegrityTracker.safeZoneId(state.config.organizationTimezone)
    }

    val currentAdmin = state.currentAdmin
    val isSelfEnrollmentBlocked = currentAdmin != null &&
        !currentAdmin.linkedEmployeeCode.isNullOrBlank() &&
        currentAdmin.linkedEmployeeCode.equals(employee.employeeCode, ignoreCase = true)

    val modelInfo = remember(state.modelInfo) { embeddingEngine.getModelInfo() }
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    val activeEnrollment = remember(history) {
        history.firstOrNull { it.status == EnrollmentStatus.ACTIVE.name }
    }
    var consentChecked by remember { mutableStateOf(false) }
    var confirmReplaceExisting by remember { mutableStateOf(false) }
    var capturing by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var completed by remember { mutableStateOf(false) }
    var completionConsistencyPct by remember { mutableIntStateOf(0) }
    var guidance by remember(isBengali) {
        mutableStateOf(
            if (isBengali) "পর্যাপ্ত আলো ও সোজা অবস্থান নিশ্চিত করুন।"
            else "Hold face centered with steady lighting."
        )
    }
    var statusError by remember { mutableStateOf<String?>(null) }
    var duplicateConflict by remember { mutableStateOf<DuplicateFaceOwnerConflict?>(null) }
    var lastSampleMs by remember { mutableLongStateOf(0L) }
    var stepEnteredMs by remember { mutableLongStateOf(0L) }
    val capturedSamples = remember { mutableStateListOf<FloatArray>() }
    var sampleCountDisplay by remember { mutableIntStateOf(0) }
    var liveDetectedBox by remember { mutableStateOf<RectF?>(null) }
    var lastQualityIssue by remember { mutableStateOf<QualityIssue?>(QualityIssue.NO_FACE) }
    var liveTone by remember { mutableStateOf(EnrollmentLiveTone.ADJUSTING) }
    var observedSceneLuma by remember { mutableFloatStateOf(128f) }
    var lightBoostEnabled by remember { mutableStateOf(false) }
    val isProcessingSample = remember { AtomicBoolean(false) }

    val activeNormMode = state.config.modelNormalizationMode
    val minWidthRatio = state.config.minFaceWidthRatio
    val minBrightnessLuma = state.config.minBrightnessLuma
    val adaptiveLighting = state.config.adaptiveLightingEnabled

    val analyzer = remember(
        capturing,
        modelInfo.isAvailable,
        state.config.useFrontCamera,
        activeNormMode,
        minWidthRatio,
        minBrightnessLuma,
        adaptiveLighting,
        isBengali
    ) {
        if (!capturing || !modelInfo.isAvailable) null
        else FaceCameraAnalyzer(
            minIntervalMs = 360L,
            isFrontCamera = state.config.useFrontCamera,
            adaptiveLightingEnabled = adaptiveLighting,
            onObservation = { obs ->
                val crop = obs.alignedFaceBitmap
                observedSceneLuma = obs.meanLuma
                if (!capturing || saving) {
                    crop?.recycle()
                    return@FaceCameraAnalyzer
                }
                liveDetectedBox = obs.normalizedBox
                val quality = FaceQualityAnalyzer.evaluate(
                    obs,
                    QualityThresholds(
                        minWidthRatio = minWidthRatio,
                        minMeanLuma = minBrightnessLuma
                    )
                )
                if (quality is FaceQualityResult.Rejected) {
                    crop?.recycle()
                    lastQualityIssue = quality.issue
                    liveTone = EnrollmentLiveTone.ADJUSTING
                    guidance = enrollmentQualityMessage(quality.issue, isBengali)
                    return@FaceCameraAnalyzer
                }

                lastQualityIssue = null
                liveTone = EnrollmentLiveTone.READY
                val currentStepIndex = capturedSamples.size.coerceIn(0, REQUIRED_SAMPLES - 1)
                val stepPrompt = ENROLLMENT_STEP_PROMPTS[currentStepIndex]
                val elapsedInStep = if (stepEnteredMs == 0L) 0L else obs.timestampMs - stepEnteredMs

                // For slight left/right pose prompts (steps 3 & 4), allow up to 1.4s for a gentle turn
                // without deadlocking steady users if they hold straight.
                if (stepPrompt.requiresSubtleTurn && abs(obs.headEulerAngleY) < 4.0f && elapsedInStep < 1_400L) {
                    crop?.recycle()
                    guidance = if (isBengali) stepPrompt.titleBn else stepPrompt.titleEn
                    return@FaceCameraAnalyzer
                }

                if (obs.timestampMs - lastSampleMs < 650L || crop == null) {
                    crop?.recycle()
                    guidance = if (isBengali) stepPrompt.titleBn else stepPrompt.titleEn
                    return@FaceCameraAnalyzer
                }

                if (!isProcessingSample.compareAndSet(false, true)) {
                    crop.recycle()
                    return@FaceCameraAnalyzer
                }

                lastSampleMs = obs.timestampMs
                scope.launch(Dispatchers.Default) {
                    val result = try {
                        embeddingEngine.extractEmbedding(crop, activeNormMode)
                    } finally {
                        crop.recycle()
                    }
                    val liveConflict = if (result is EmbeddingResult.Success) {
                        adminViewModel.findDuplicateFaceOwner(
                            targetEmployeeId = employee.id,
                            probe = result.vector,
                            modelSha256 = result.modelSha256
                        )
                    } else null
                    withContext(Dispatchers.Main) {
                        try {
                            when (result) {
                                is EmbeddingResult.Success -> {
                                    if (!capturing || saving) return@withContext
                                    if (liveConflict != null) {
                                        capturing = false
                                        capturedSamples.clear()
                                        sampleCountDisplay = 0
                                        liveDetectedBox = null
                                        statusError = null
                                        duplicateConflict = liveConflict
                                        return@withContext
                                    }
                                    capturedSamples.add(result.vector)
                                    sampleCountDisplay = capturedSamples.size
                                    stepEnteredMs = System.currentTimeMillis()
                                    liveTone = EnrollmentLiveTone.LOCKED

                                    if (capturedSamples.size < REQUIRED_SAMPLES) {
                                        val nextPrompt = ENROLLMENT_STEP_PROMPTS[capturedSamples.size]
                                        guidance = if (isBengali) nextPrompt.titleBn else nextPrompt.titleEn
                                    } else {
                                        capturing = false
                                        saving = true
                                        liveDetectedBox = null
                                        guidance = if (isBengali) {
                                            "নমুনার সঙ্গতি যাচাই ও এনক্রিপ্ট করে সংরক্ষণ করা হচ্ছে…"
                                        } else {
                                            "Validating consistency & saving encrypted template…"
                                        }
                                        when (
                                            val check = FaceMatcher.aggregateAndValidateEnrollment(
                                                capturedSamples.toList(),
                                                REQUIRED_SAMPLES
                                            )
                                        ) {
                                            is EnrollmentConsistencyResult.Valid -> {
                                                adminViewModel.completeFaceEnrollment(
                                                    employee = employee,
                                                    centroid = check.centroid,
                                                    modelId = result.modelId,
                                                    modelSha256 = result.modelSha256,
                                                    sampleCount = capturedSamples.size,
                                                    consistencyScore = check.meanSimilarity
                                                ).onSuccess {
                                                    saving = false
                                                    completed = true
                                                    statusError = null
                                                    completionConsistencyPct = (check.meanSimilarity * 100).toInt()
                                                    guidance = if (isBengali) {
                                                        "এনক্রিপ্টেড ফেস টেমপ্লেট সফলভাবে সংরক্ষিত হয়েছে (সঙ্গতি: ${toBengaliDigits(completionConsistencyPct.toString())}%, ${toBengaliDigits(REQUIRED_SAMPLES.toString())}টি নমুনা)।"
                                                    } else {
                                                        "Encrypted biometric template saved (${completionConsistencyPct}% consistency across $REQUIRED_SAMPLES samples)."
                                                    }
                                                }.onFailure { err ->
                                                    saving = false
                                                    capturedSamples.clear()
                                                    sampleCountDisplay = 0
                                                    if (err is DuplicateBiometricEnrollmentException) {
                                                        duplicateConflict = err.conflict
                                                        statusError = null
                                                    } else {
                                                        statusError = err.message ?: if (isBengali) {
                                                            "এনক্রিপ্টেড টেমপ্লেট সংরক্ষণ করা যায়নি।"
                                                        } else {
                                                            "Failed to save encrypted template."
                                                        }
                                                    }
                                                }
                                            }
                                            is EnrollmentConsistencyResult.Inconsistent -> {
                                                saving = false
                                                capturedSamples.clear()
                                                sampleCountDisplay = 0
                                                val pct = (check.minSimilarity * 100).toInt()
                                                statusError = if (isBengali) {
                                                    "নমুনাগুলোর মধ্যে পর্যাপ্ত মিল পাওয়া যায়নি (সর্বনিম্ন মিল: ${toBengaliDigits(pct.toString())}%, প্রয়োজন: ৬০%)। একা স্থির হয়ে পুনরায় চেষ্টা করুন।"
                                                } else {
                                                    "Samples were inconsistent (min similarity ${pct}%, need 60%). Ensure only one person is centered and retry."
                                                }
                                            }
                                            is EnrollmentConsistencyResult.InsufficientSamples -> {
                                                saving = false
                                            }
                                        }
                                    }
                                }
                                is EmbeddingResult.ModelUnavailable -> {
                                    capturing = false
                                    liveDetectedBox = null
                                    statusError = result.reason
                                }
                                is EmbeddingResult.Failure -> {
                                    statusError = result.reason
                                }
                            }
                        } finally {
                            isProcessingSample.set(false)
                        }
                    }
                }
            },
            onAnalyzerError = { statusError = it }
        )
    }
    DisposableEffect(analyzer) { onDispose { analyzer?.release() } }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("${strings.enrollFace} — ${employee.employeeCode}") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Employee & Operator Header
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, statusColors.border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(employee.fullName, style = MaterialTheme.typography.titleLarge)
                    Text(
                        "${employee.employeeCode}  •  ${employee.departmentName}  •  ${employee.designationTitle}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        if (isBengali) {
                            "নিবন্ধনকারী অ্যাডমিন: ${currentAdmin?.fullName ?: "—"} (${currentAdmin?.role ?: "—"})"
                        } else {
                            "Enrolling Admin: ${currentAdmin?.fullName ?: "—"} (${currentAdmin?.role ?: "—"})"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            if (isSelfEnrollmentBlocked) {
                Surface(
                    color = statusColors.dangerContainer,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, statusColors.danger),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Block, contentDescription = null, tint = statusColors.danger)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            if (isBengali) {
                                "নিজের ফেস নিজে নিবন্ধন করা নিষিদ্ধ। অন্য একজন অনুমোদিত অ্যাডমিনকে ${employee.employeeCode} নিবন্ধন করতে হবে।"
                            } else {
                                "Self-enrollment is prohibited. Another authorized administrator must enroll ${employee.employeeCode}."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = statusColors.dangerOnContainer
                        )
                    }
                }
            } else if (!modelInfo.isAvailable) {
                Surface(
                    color = statusColors.warningContainer,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, statusColors.warning),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.WarningAmber, contentDescription = null, tint = statusColors.warning)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            strings.errModelUnavailable,
                            style = MaterialTheme.typography.bodyMedium,
                            color = statusColors.warningOnContainer
                        )
                    }
                }
            } else if (completed) {
                Surface(
                    color = statusColors.verifiedContainer,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, statusColors.verified),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("enrollment_completed_card")
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = statusColors.verified,
                            modifier = Modifier.size(48.dp)
                        )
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
                            onClick = onBack,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                        ) {
                            Text(strings.close)
                        }
                    }
                }
            } else {
                if (activeEnrollment != null) {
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
                                        "এই কর্মচারীর (${employee.employeeCode}) ইতিমধ্যে সক্রিয় ফেস নিবন্ধন রয়েছে।"
                                    } else {
                                        "${employee.employeeCode} already has an active face enrollment."
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    color = statusColors.warningOnContainer
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { confirmReplaceExisting = !confirmReplaceExisting }
                            ) {
                                Checkbox(
                                    checked = confirmReplaceExisting,
                                    onCheckedChange = { confirmReplaceExisting = it },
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

                // Consent card
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, statusColors.border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(strings.consentTitle, style = MaterialTheme.typography.titleMedium)
                        Text(strings.consentBody, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { consentChecked = !consentChecked }
                        ) {
                            Checkbox(
                                checked = consentChecked,
                                onCheckedChange = { consentChecked = it },
                                modifier = Modifier.testTag("enrollment_consent_checkbox")
                            )
                            Text(strings.consentAgree, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }

                if (!hasCameraPermission) {
                    Surface(
                        color = statusColors.warningContainer,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, statusColors.warning),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Filled.VideocamOff, contentDescription = null, tint = statusColors.warning, modifier = Modifier.size(36.dp))
                            Text(strings.errCameraPermission, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                            Button(
                                onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text(strings.grantCameraPermission)
                            }
                        }
                    }
                } else if (capturing) {
                    val fillLightActive = lightBoostEnabled && state.config.useFrontCamera
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = Color(0xFF040810),
                        border = if (fillLightActive) {
                            BorderStroke(12.dp, Color.White.copy(alpha = 0.92f))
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
                                useFrontCamera = state.config.useFrontCamera,
                                analyzer = analyzer,
                                contentDesc = stringResource(R.string.cd_camera_preview),
                                onCameraBound = {},
                                onCameraError = { statusError = it },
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
                                totalSamples = REQUIRED_SAMPLES,
                                liveTone = liveTone,
                                detectedBox = liveDetectedBox,
                                modifier = Modifier.fillMaxSize()
                            )

                            // Top overlay: active step pill + front/rear lens switch
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .align(Alignment.TopCenter)
                                    .padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(100.dp),
                                    color = Color(0xCC0B1322),
                                    border = BorderStroke(1.dp, statusColors.border)
                                ) {
                                    Text(
                                        text = strings.samplesCaptured(sampleCountDisplay, REQUIRED_SAMPLES),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = Color.White,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    IconButton(
                                        onClick = { lightBoostEnabled = !lightBoostEnabled },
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
                                        onClick = {
                                            adminViewModel.updateConfig { it.copy(useFrontCamera = !it.useFrontCamera) }
                                        },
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

                            // Bottom overlay: live bilingual guidance
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = Color(0xD80B1322),
                                border = BorderStroke(1.dp, statusColors.border),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .align(Alignment.BottomCenter)
                                    .padding(12.dp)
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
                        totalSamples = REQUIRED_SAMPLES,
                        language = language
                    )
                    LinearProgressIndicator(
                        progress = { sampleCountDisplay.toFloat() / REQUIRED_SAMPLES },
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

                duplicateConflict?.let { conflict ->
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

                statusError?.let { err ->
                    Surface(
                        color = statusColors.dangerContainer,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, statusColors.danger.copy(alpha = 0.6f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = statusColors.dangerOnContainer,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                val canStartOrCancel = capturing || (
                    consentChecked &&
                        hasCameraPermission &&
                        !saving &&
                        (activeEnrollment == null || confirmReplaceExisting)
                    )
                Button(
                    onClick = {
                        isProcessingSample.set(false)
                        capturedSamples.clear()
                        sampleCountDisplay = 0
                        lastSampleMs = 0L
                        stepEnteredMs = System.currentTimeMillis()
                        liveDetectedBox = null
                        lastQualityIssue = QualityIssue.NO_FACE
                        liveTone = EnrollmentLiveTone.ADJUSTING
                        statusError = null
                        duplicateConflict = null
                        guidance = if (isBengali) {
                            ENROLLMENT_STEP_PROMPTS.first().titleBn
                        } else {
                            ENROLLMENT_STEP_PROMPTS.first().titleEn
                        }
                        capturing = !capturing
                    },
                    enabled = canStartOrCancel,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .testTag("enrollment_start_capture_button")
                ) {
                    Text(
                        when {
                            capturing -> strings.cancel
                            activeEnrollment != null -> if (isBengali) "পুনঃনিবন্ধন শুরু করুন" else strings.reEnrollFace
                            else -> strings.startCapture
                        }
                    )
                }
            }

            // Enrollment History Audit Trail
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
                                Text(
                                    sampleLabel,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    adminLine,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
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
    }
}
