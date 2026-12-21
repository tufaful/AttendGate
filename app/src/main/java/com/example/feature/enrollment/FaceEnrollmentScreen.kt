package com.example.feature.enrollment

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.RectF
import android.net.Uri
import android.provider.Settings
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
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
import com.example.core.localization.formatLocalizedAdminRole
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
    val lifecycleOwner = LocalLifecycleOwner.current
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
    var permissionDeniedOnce by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        permissionDeniedOnce = !granted
    }
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                hasCameraPermission = granted
                if (granted) permissionDeniedOnce = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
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
                    val empDisplayName = if (isBengali && employee.fullNameBn.isNotBlank()) {
                        employee.fullNameBn
                    } else {
                        employee.fullName
                    }
                    Text(empDisplayName, style = MaterialTheme.typography.titleLarge)
                    Text(
                        listOf(employee.employeeCode, employee.departmentName, employee.designationTitle)
                            .filter { it.isNotBlank() }
                            .joinToString("  •  "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        if (isBengali) {
                            "নিবন্ধনকারী অ্যাডমিন: ${currentAdmin?.fullName ?: "—"} (${currentAdmin?.role?.let { formatLocalizedAdminRole(it, language) } ?: "—"})"
                        } else {
                            "Enrolling Admin: ${currentAdmin?.fullName ?: "—"} (${currentAdmin?.role?.let { formatLocalizedAdminRole(it, language) } ?: "—"})"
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
                if (!capturing && !saving) {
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
                            if (permissionDeniedOnce) {
                                OutlinedButton(
                                    onClick = {
                                        val intent = Intent(
                                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                            Uri.fromParts("package", context.packageName, null)
                                        )
                                        context.startActivity(intent)
                                    },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text(strings.openAppSettings)
                                }
                            }
                        }
                    }
                } else if (capturing) {
                    EnrollmentCameraViewport(
                        useFrontCamera = state.config.useFrontCamera,
                        analyzer = analyzer,
                        observedSceneLuma = observedSceneLuma,
                        liveDetectedBox = liveDetectedBox,
                        adaptiveLighting = adaptiveLighting,
                        lightBoostEnabled = lightBoostEnabled,
                        sampleCountDisplay = sampleCountDisplay,
                        requiredSamples = REQUIRED_SAMPLES,
                        liveTone = liveTone,
                        lastQualityIssue = lastQualityIssue,
                        guidance = guidance,
                        isBengali = isBengali,
                        language = language,
                        onCameraError = { statusError = it },
                        onToggleLightBoost = { lightBoostEnabled = !lightBoostEnabled },
                        onSwitchCamera = {
                            adminViewModel.updateConfig { it.copy(useFrontCamera = !it.useFrontCamera) }
                        }
                    )
                }

                duplicateConflict?.let { conflict ->
                    EnrollmentDuplicateConflictCard(conflict = conflict, isBengali = isBengali)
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

                val disabledReason = when {
                    capturing || saving -> null
                    !hasCameraPermission -> if (isBengali) "প্রথমে ক্যামেরার অনুমতি দিন।" else "Enable camera access first."
                    activeEnrollment != null && !confirmReplaceExisting -> if (isBengali) "শুরু করতে পুনঃনিবন্ধনের টিকচিহ্ন দিন।" else "Check the replace existing template box to continue."
                    !consentChecked -> if (isBengali) "শুরু করতে সম্মতি টিকচিহ্ন দিন।" else "Check the biometric consent box to start."
                    else -> null
                }
                if (disabledReason != null) {
                    Text(
                        text = disabledReason,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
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
                    if (saving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(strings.saving)
                    } else {
                        Text(
                            when {
                                capturing -> strings.cancel
                                activeEnrollment != null -> if (isBengali) "পুনঃনিবন্ধন শুরু করুন" else strings.reEnrollFace
                                else -> strings.startCapture
                            }
                        )
                    }
                }
            }

            EnrollmentHistorySection(history = history, zoneId = zoneId)
        }
    }
}

