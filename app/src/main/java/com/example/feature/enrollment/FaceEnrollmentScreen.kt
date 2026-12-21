package com.example.feature.enrollment

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.RectF
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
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
import com.example.core.biometric.FaceLightingNormalizer
import com.example.core.biometric.FaceMatcher
import com.example.core.biometric.FaceQualityAnalyzer
import com.example.core.biometric.FaceQualityResult
import com.example.core.biometric.QualityIssue
import com.example.core.biometric.QualityThresholds
import com.example.core.camera.FaceCameraAnalyzer
import com.example.core.common.ClockIntegrityTracker
import com.example.core.database.EmployeeEntity
import com.example.core.database.EnrollmentStatus
import com.example.core.designsystem.LocalTerminalStatusColors
import com.example.core.localization.AppLanguage
import com.example.core.localization.LocalAppLanguage
import com.example.core.localization.LocalAppStrings
import com.example.core.localization.toBengaliDigits
import com.example.data.repository.DuplicateBiometricEnrollmentException
import com.example.data.repository.DuplicateFaceOwnerConflict
import com.example.feature.administration.AdminViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

private const val REQUIRED_SAMPLES = 4
private const val MIN_EYE_OPEN_PROB = 0.45f
private const val CAPTURE_ANALYZER_INTERVAL_MS = 150L
private const val SAMPLE_SPACING_MS = 450L
private const val TURN_ASSIST_WAIT_MS = 1_100L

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
    val hapticFeedback = LocalHapticFeedback.current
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
            if (isBengali) "ডিম্বাকৃতি ফ্রেমে মুখ সোজা রাখুন এবং নিচে সম্মতি দিয়ে শুরু করুন।"
            else "Align face inside the oval guide, confirm consent below, and tap Start."
        )
    }
    var statusError by remember { mutableStateOf<String?>(null) }
    var duplicateConflict by remember { mutableStateOf<DuplicateFaceOwnerConflict?>(null) }
    var lastSampleMs by remember { mutableLongStateOf(0L) }
    var stepEnteredMs by remember { mutableLongStateOf(0L) }
    val capturedSamples = remember { mutableStateListOf<FloatArray>() }
    val sampleThumbnails = remember { mutableStateListOf<Bitmap?>(null, null, null, null) }
    var sampleCountDisplay by remember { mutableIntStateOf(0) }
    var liveDetectedBox by remember { mutableStateOf<RectF?>(null) }
    var lastQualityIssue by remember { mutableStateOf<QualityIssue?>(QualityIssue.NO_FACE) }
    var liveTone by remember { mutableStateOf(EnrollmentLiveTone.ADJUSTING) }
    var observedSceneLuma by remember { mutableFloatStateOf(128f) }
    var lightBoostEnabled by remember { mutableStateOf(false) }
    val isProcessingSample = remember { AtomicBoolean(false) }

    fun clearThumbnails() {
        val detached = sampleThumbnails.toList()
        for (i in sampleThumbnails.indices) {
            sampleThumbnails[i] = null
        }
        detached.forEach { bmp ->
            if (bmp != null && !bmp.isRecycled) bmp.recycle()
        }
    }

    DisposableEffect(Unit) {
        onDispose { clearThumbnails() }
    }

    val activeNormMode = state.config.modelNormalizationMode
    val minWidthRatio = state.config.minFaceWidthRatio
    val minBrightnessLuma = state.config.minBrightnessLuma
    val adaptiveLighting = state.config.adaptiveLightingEnabled
    val previewActive = hasCameraPermission && modelInfo.isAvailable && !isSelfEnrollmentBlocked && !completed && !saving

    val analyzer = remember(
        previewActive,
        state.config.useFrontCamera,
        activeNormMode,
        minWidthRatio,
        minBrightnessLuma,
        adaptiveLighting,
        isBengali
    ) {
        if (!previewActive) null
        else FaceCameraAnalyzer(
            minIntervalMs = CAPTURE_ANALYZER_INTERVAL_MS,
            isFrontCamera = state.config.useFrontCamera,
            adaptiveLightingEnabled = adaptiveLighting,
            prefilterThresholds = {
                QualityThresholds(
                    minWidthRatio = minWidthRatio,
                    minMeanLuma = minBrightnessLuma
                )
            },
            deferLightingNormalization = true,
            onObservation = { obs ->
                val crop = obs.alignedFaceBitmap
                observedSceneLuma = obs.meanLuma
                if (saving || completed) {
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
                    if (capturing) {
                        guidance = enrollmentQualityMessage(quality.issue, isBengali)
                    } else {
                        guidance = if (quality.issue == QualityIssue.NO_FACE) {
                            if (isBengali) "ক্যামেরার সামনে মুখ রাখুন, তারপর ক্যাপচার শুরু করুন।"
                            else "Position face inside the oval, then tap Start."
                        } else {
                            enrollmentQualityMessage(quality.issue, isBengali)
                        }
                    }
                    return@FaceCameraAnalyzer
                }

                lastQualityIssue = null
                if (!capturing) {
                    crop?.recycle()
                    liveTone = EnrollmentLiveTone.READY
                    guidance = if (isBengali) {
                        "ফ্রেমিং ও আলো প্রস্তুত — শুরু করতে নিচের বাটনে চাপুন।"
                    } else {
                        "Framing & light ready — tap Start Guided Capture below."
                    }
                    return@FaceCameraAnalyzer
                }

                val leftEyeOpen = obs.leftEyeOpenProb
                val rightEyeOpen = obs.rightEyeOpenProb
                if (leftEyeOpen != null && rightEyeOpen != null &&
                    (leftEyeOpen < MIN_EYE_OPEN_PROB || rightEyeOpen < MIN_EYE_OPEN_PROB)
                ) {
                    crop?.recycle()
                    liveTone = EnrollmentLiveTone.ADJUSTING
                    guidance = if (isBengali) {
                        "চোখ খোলা রাখুন — স্পষ্ট নমুনা নেওয়া হচ্ছে"
                    } else {
                        "Keep both eyes open for a crisp capture"
                    }
                    return@FaceCameraAnalyzer
                }

                liveTone = EnrollmentLiveTone.READY
                val currentStepIndex = capturedSamples.size.coerceIn(0, REQUIRED_SAMPLES - 1)
                val stepPrompt = ENROLLMENT_STEP_PROMPTS[currentStepIndex]
                val elapsedInStep = if (stepEnteredMs == 0L) 0L else obs.timestampMs - stepEnteredMs

                if (stepPrompt.requiresSubtleTurn && abs(obs.headEulerAngleY) < 4.0f && elapsedInStep < TURN_ASSIST_WAIT_MS) {
                    crop?.recycle()
                    guidance = if (isBengali) stepPrompt.titleBn else stepPrompt.titleEn
                    return@FaceCameraAnalyzer
                }

                if (obs.timestampMs - lastSampleMs < SAMPLE_SPACING_MS || crop == null) {
                    crop?.recycle()
                    guidance = if (isBengali) stepPrompt.titleBn else stepPrompt.titleEn
                    return@FaceCameraAnalyzer
                }

                if (!isProcessingSample.compareAndSet(false, true)) {
                    crop.recycle()
                    return@FaceCameraAnalyzer
                }

                lastSampleMs = obs.timestampMs
                val shouldCheckDuplicateLive = capturedSamples.isEmpty()
                scope.launch(Dispatchers.Default) {
                    val previewThumb = runCatching { Bitmap.createScaledBitmap(crop, 96, 96, true) }.getOrNull()
                    val normalizedCrop = if (adaptiveLighting) {
                        runCatching { FaceLightingNormalizer.normalizeBitmap(crop) }.getOrNull() ?: crop
                    } else {
                        crop
                    }
                    val result = try {
                        embeddingEngine.extractEmbedding(normalizedCrop, activeNormMode)
                    } finally {
                        if (normalizedCrop !== crop) normalizedCrop.recycle()
                        crop.recycle()
                    }
                    val liveConflict = if (shouldCheckDuplicateLive && result is EmbeddingResult.Success) {
                        adminViewModel.findDuplicateFaceOwner(
                            targetEmployeeId = employee.id,
                            probe = result.vector,
                            modelSha256 = result.modelSha256
                        )
                    } else {
                        null
                    }
                    withContext(Dispatchers.Main) {
                        try {
                            when (result) {
                                is EmbeddingResult.Success -> {
                                    if (!capturing || saving) {
                                        if (previewThumb != null && !previewThumb.isRecycled) previewThumb.recycle()
                                        return@withContext
                                    }
                                    if (liveConflict != null) {
                                        if (previewThumb != null && !previewThumb.isRecycled) previewThumb.recycle()
                                        capturing = false
                                        capturedSamples.clear()
                                        clearThumbnails()
                                        sampleCountDisplay = 0
                                        liveDetectedBox = null
                                        statusError = null
                                        duplicateConflict = liveConflict
                                        return@withContext
                                    }
                                    val slotIndex = capturedSamples.size.coerceIn(0, REQUIRED_SAMPLES - 1)
                                    val oldThumb = sampleThumbnails[slotIndex]
                                    sampleThumbnails[slotIndex] = previewThumb
                                    if (oldThumb != null && !oldThumb.isRecycled) oldThumb.recycle()

                                    capturedSamples.add(result.vector)
                                    sampleCountDisplay = capturedSamples.size
                                    stepEnteredMs = System.currentTimeMillis()
                                    liveTone = EnrollmentLiveTone.LOCKED
                                    hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)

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
                                                    clearThumbnails()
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
                                                clearThumbnails()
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
                                    if (previewThumb != null && !previewThumb.isRecycled) previewThumb.recycle()
                                    capturing = false
                                    liveDetectedBox = null
                                    statusError = result.reason
                                }
                                is EmbeddingResult.Failure -> {
                                    if (previewThumb != null && !previewThumb.isRecycled) previewThumb.recycle()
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
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            EnrollmentEmployeeHeaderCard(employee = employee, currentAdmin = currentAdmin, language = language)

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
                        Text(strings.errModelUnavailable, style = MaterialTheme.typography.bodyMedium, color = statusColors.warningOnContainer)
                    }
                }
            } else if (completed) {
                EnrollmentCompletedCard(
                    frontPreview = sampleThumbnails.firstOrNull(),
                    guidance = guidance,
                    isBengali = isBengali,
                    closeLabel = strings.close,
                    onClose = onBack
                )
            } else {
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
                                        context.startActivity(
                                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                                        )
                                    },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text(strings.openAppSettings)
                                }
                            }
                        }
                    }
                } else {
                    EnrollmentCameraViewport(
                        useFrontCamera = state.config.useFrontCamera,
                        analyzer = analyzer,
                        capturing = capturing,
                        observedSceneLuma = observedSceneLuma,
                        liveDetectedBox = liveDetectedBox,
                        adaptiveLighting = adaptiveLighting,
                        lightBoostEnabled = lightBoostEnabled,
                        sampleCountDisplay = sampleCountDisplay,
                        requiredSamples = REQUIRED_SAMPLES,
                        sampleThumbnails = sampleThumbnails,
                        liveTone = liveTone,
                        lastQualityIssue = lastQualityIssue,
                        guidance = guidance,
                        isBengali = isBengali,
                        language = language,
                        onCameraError = { statusError = it },
                        onToggleLightBoost = { lightBoostEnabled = !lightBoostEnabled },
                        onSwitchCamera = { adminViewModel.updateConfig { it.copy(useFrontCamera = !it.useFrontCamera) } }
                    )
                }

                AnimatedVisibility(
                    visible = !capturing && !saving,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    EnrollmentConsentSection(
                        employeeCode = employee.employeeCode,
                        hasActiveEnrollment = activeEnrollment != null,
                        confirmReplaceExisting = confirmReplaceExisting,
                        consentChecked = consentChecked,
                        isBengali = isBengali,
                        onToggleReplaceExisting = { confirmReplaceExisting = it },
                        onToggleConsent = { consentChecked = it }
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
                        Text(err, style = MaterialTheme.typography.bodySmall, color = statusColors.dangerOnContainer, modifier = Modifier.padding(12.dp))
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
                        clearThumbnails()
                        sampleCountDisplay = 0
                        lastSampleMs = 0L
                        stepEnteredMs = System.currentTimeMillis()
                        liveTone = EnrollmentLiveTone.ADJUSTING
                        statusError = null
                        duplicateConflict = null
                        capturing = !capturing
                        guidance = if (capturing) {
                            if (isBengali) ENROLLMENT_STEP_PROMPTS.first().titleBn else ENROLLMENT_STEP_PROMPTS.first().titleEn
                        } else {
                            if (isBengali) "ডিম্বাকৃতি ফ্রেমে মুখ সোজা রাখুন এবং নিচে সম্মতি দিয়ে শুরু করুন।"
                            else "Align face inside the oval guide, confirm consent below, and tap Start."
                        }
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
