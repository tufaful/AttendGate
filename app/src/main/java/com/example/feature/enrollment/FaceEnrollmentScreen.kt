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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import com.example.core.camera.AutoLightController
import com.example.core.camera.FaceCameraAnalyzer
import com.example.core.camera.FlashLightMode
import com.example.core.common.ClockIntegrityTracker
import com.example.core.database.EmployeeEntity
import com.example.core.database.EnrollmentStatus
import com.example.core.database.FaceTemplatePoseLabel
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

private const val REQUIRED_SAMPLES = 4
private const val MIN_EYE_OPEN_PROB = 0.45f
private const val CAPTURE_ANALYZER_INTERVAL_MS = 140L
private const val SAMPLE_SPACING_MS = 550L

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
    var guidance by remember(isBengali) {
        mutableStateOf(
            if (isBengali) "ডিম্বাকৃতি ফ্রেমে মুখ সোজা রাখুন এবং নিচে সম্মতি দিয়ে শুরু করুন।"
            else "Align face inside the oval guide, confirm consent below, and tap Start."
        )
    }
    var statusError by remember { mutableStateOf<String?>(null) }
    var duplicateConflict by remember { mutableStateOf<DuplicateFaceOwnerConflict?>(null) }
    var lastSampleMs by remember { mutableLongStateOf(0L) }
    val sampleVectors = remember { mutableStateListOf<FloatArray?>(null, null, null, null) }
    val sampleThumbnails = remember { mutableStateListOf<Bitmap?>(null, null, null, null) }
    var activeRetakeSlot by remember { mutableStateOf<Int?>(null) }
    var lastCapturedModelId by remember { mutableStateOf(modelInfo.modelId) }
    var lastCapturedModelSha by remember { mutableStateOf(modelInfo.sha256) }
    var liveDetectedBox by remember { mutableStateOf<RectF?>(null) }
    var lastQualityIssue by remember { mutableStateOf<QualityIssue?>(QualityIssue.NO_FACE) }
    var liveTone by remember { mutableStateOf(EnrollmentLiveTone.ADJUSTING) }
    var observedSceneLuma by remember { mutableFloatStateOf(128f) }
    val autoLightController = remember { AutoLightController() }
    var lightMode by remember(state.config.defaultLightMode) { mutableStateOf(state.config.defaultLightMode) }
    var isAutoLightActive by remember { mutableStateOf(false) }
    var lightBoostEnabled by remember { mutableStateOf(state.config.defaultLightMode == FlashLightMode.ON) }
    val isProcessingSample = remember { AtomicBoolean(false) }

    val filledSlots = sampleVectors.map { it != null }
    val allCaptured = filledSlots.all { it }
    val isReviewing = !capturing && allCaptured && !saving && !completed
    val activeSlotIndex = when {
        !capturing -> null
        activeRetakeSlot != null -> activeRetakeSlot!!.coerceIn(0, REQUIRED_SAMPLES - 1)
        else -> sampleVectors.indexOfFirst { it == null }.takeIf { it >= 0 }
    }
    val activePoseTarget = activeSlotIndex?.let { ENROLLMENT_STEP_PROMPTS[it].poseTarget }
    val reviewConsistency = remember(sampleVectors.toList()) {
        if (sampleVectors.all { it != null }) {
            FaceMatcher.aggregateAndValidateEnrollment(sampleVectors.filterNotNull(), REQUIRED_SAMPLES)
        } else {
            null
        }
    }

    fun clearAllSamples() {
        for (i in sampleVectors.indices) {
            sampleVectors[i] = null
        }
        // Let GC reclaim UI-bound thumbnail bitmaps once RenderThread & NavHost exit animations finish.
        for (i in sampleThumbnails.indices) {
            sampleThumbnails[i] = null
        }
        activeRetakeSlot = null
    }

    DisposableEffect(Unit) {
        onDispose { clearAllSamples() }
    }

    fun startRetakeSlot(slotIndex: Int) {
        if (saving || completed) return
        val clamped = slotIndex.coerceIn(0, REQUIRED_SAMPLES - 1)
        val prompt = ENROLLMENT_STEP_PROMPTS[clamped]
        activeRetakeSlot = clamped
        lastSampleMs = System.currentTimeMillis() - 250L
        statusError = null
        duplicateConflict = null
        liveTone = EnrollmentLiveTone.ADJUSTING
        capturing = true
        guidance = if (isBengali) {
            "পুনরায় (${prompt.shortLabelBn}): ${prompt.titleBn}"
        } else {
            "Retaking ${prompt.shortLabelEn}: ${prompt.titleEn}"
        }
    }

    fun resetAndRestartCapture() {
        isProcessingSample.set(false)
        clearAllSamples()
        lastSampleMs = 0L
        liveTone = EnrollmentLiveTone.ADJUSTING
        statusError = null
        duplicateConflict = null
        capturing = true
        val first = ENROLLMENT_STEP_PROMPTS.first()
        guidance = if (isBengali) first.titleBn else first.titleEn
    }

    fun confirmAndSaveTemplate() {
        if (saving || !allCaptured) return
        val vectors = sampleVectors.filterNotNull()
        val consistency = FaceMatcher.aggregateAndValidateEnrollment(vectors, REQUIRED_SAMPLES)
        if (consistency !is EnrollmentConsistencyResult.Valid) {
            val pct = ((consistency as? EnrollmentConsistencyResult.Inconsistent)?.minSimilarity?.times(100f)?.toInt()) ?: 0
            statusError = if (isBengali) {
                "নমুনাগুলোর মধ্যে পর্যাপ্ত মিল পাওয়া যায়নি (সর্বনিম্ন মিল: ${toBengaliDigits(pct.toString())}%, প্রয়োজন: ৬০%)। ভিন্ন থাম্বনেইলে ট্যাপ করে আবার নিন।"
            } else {
                "Samples were inconsistent (min similarity ${pct}%, need 60%). Tap an inconsistent thumbnail to retake."
            }
            return
        }
        saving = true
        statusError = null
        duplicateConflict = null
        guidance = if (isBengali) {
            "এনক্রিপ্টেড ফেস টেমপ্লেট যাচাই ও সংরক্ষণ করা হচ্ছে…"
        } else {
            "Verifying and saving encrypted biometric template…"
        }
        val poseLabels = listOf(
            FaceTemplatePoseLabel.FRONT,
            FaceTemplatePoseLabel.LEFT,
            FaceTemplatePoseLabel.RIGHT,
            FaceTemplatePoseLabel.FINAL
        )
        val poseSamples = vectors.mapIndexed { idx, vec ->
            poseLabels.getOrElse(idx) { FaceTemplatePoseLabel.FINAL } to vec
        }
        scope.launch {
            adminViewModel.completeFaceEnrollmentMultiTemplate(
                employee = employee,
                centroid = consistency.centroid,
                poseSamples = poseSamples,
                modelId = lastCapturedModelId.ifBlank { modelInfo.modelId },
                modelSha256 = lastCapturedModelSha.ifBlank { modelInfo.sha256 },
                consistencyScore = consistency.meanSimilarity
            ).onSuccess {
                saving = false
                completed = true
                statusError = null
                val pct = (consistency.meanSimilarity * 100).toInt()
                guidance = if (isBengali) {
                    "এনক্রিপ্টেড ফেস টেমপ্লেট সফলভাবে সংরক্ষিত হয়েছে (সঙ্গতি: ${toBengaliDigits(pct.toString())}%, ${toBengaliDigits(REQUIRED_SAMPLES.toString())}টি নমুনা)।"
                } else {
                    "Encrypted biometric template saved (${pct}% consistency across $REQUIRED_SAMPLES samples)."
                }
            }.onFailure { err ->
                saving = false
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
    }

    val activeNormMode = state.config.modelNormalizationMode
    val minWidthRatio = state.config.minFaceWidthRatio
    val minBrightnessLuma = state.config.minBrightnessLuma
    val adaptiveLighting = state.config.adaptiveLightingEnabled
    val previewActive = hasCameraPermission && modelInfo.isAvailable && !isSelfEnrollmentBlocked && !completed

    val shouldExtractCropGate = remember { AtomicBoolean(true) }
    androidx.compose.runtime.SideEffect {
        shouldExtractCropGate.set((capturing || !allCaptured) && !saving && !completed)
    }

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
            shouldExtractCrop = { shouldExtractCropGate.get() },
            deferLightingNormalization = true,
            onObservation = { obs ->
                val crop = obs.alignedFaceBitmap
                observedSceneLuma = obs.meanLuma
                val effectiveLight = autoLightController.evaluate(
                    mode = lightMode,
                    rawLuma = obs.meanLuma,
                    timestampMs = obs.timestampMs,
                    turnOnThresholdLuma = state.config.autoLightThresholdLuma,
                    isFrontCamera = state.config.useFrontCamera
                )
                isAutoLightActive = autoLightController.isAutoBoostActive
                lightBoostEnabled = effectiveLight
                if (saving || completed) {
                    crop?.recycle()
                    obs.antiSpoofContextBitmap?.recycle()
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
                    } else if (!allCaptured) {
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
                    liveTone = if (allCaptured) EnrollmentLiveTone.LOCKED else EnrollmentLiveTone.READY
                    if (!allCaptured) {
                        guidance = if (isBengali) {
                            "ফ্রেমিং ও আলো প্রস্তুত — শুরু করতে নিচের বাটনে চাপুন।"
                        } else {
                            "Framing & light ready — tap Start Guided Capture below."
                        }
                    }
                    return@FaceCameraAnalyzer
                }

                val targetSlot = when {
                    activeRetakeSlot != null -> activeRetakeSlot!!.coerceIn(0, REQUIRED_SAMPLES - 1)
                    else -> sampleVectors.indexOfFirst { it == null }
                }
                if (targetSlot !in 0 until REQUIRED_SAMPLES) {
                    crop?.recycle()
                    capturing = false
                    return@FaceCameraAnalyzer
                }
                val stepPrompt = ENROLLMENT_STEP_PROMPTS[targetSlot]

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

                // Strict directional pose gate — never auto-advances on a timer.
                when (
                    val poseCheck = EnrollmentPoseValidator.evaluate(
                        target = stepPrompt.poseTarget,
                        headYawY = obs.headEulerAngleY,
                        headPitchX = obs.headEulerAngleX,
                        headRollZ = obs.headEulerAngleZ,
                        isFrontCamera = state.config.useFrontCamera
                    )
                ) {
                    is PoseGateResult.Adjust -> {
                        crop?.recycle()
                        liveTone = EnrollmentLiveTone.ADJUSTING
                        guidance = if (isBengali) poseCheck.hintBn else poseCheck.hintEn
                        return@FaceCameraAnalyzer
                    }
                    PoseGateResult.Matched -> Unit
                }

                liveTone = EnrollmentLiveTone.READY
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
                val shouldCheckDuplicateLive = sampleVectors.all { it == null } || targetSlot == 0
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
                                        clearAllSamples()
                                        liveDetectedBox = null
                                        statusError = null
                                        duplicateConflict = liveConflict
                                        return@withContext
                                    }

                                    lastCapturedModelId = result.modelId
                                    lastCapturedModelSha = result.modelSha256
                                    sampleVectors[targetSlot] = result.vector
                                    sampleThumbnails[targetSlot] = previewThumb

                                    liveTone = EnrollmentLiveTone.LOCKED
                                    hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)

                                    val wasSingleRetake = activeRetakeSlot != null
                                    activeRetakeSlot = null
                                    val nextEmpty = sampleVectors.indexOfFirst { it == null }

                                    if (nextEmpty == -1 || (wasSingleRetake && sampleVectors.all { it != null })) {
                                        // All 4 samples captured — pause into Review State without auto-saving
                                        capturing = false
                                        liveDetectedBox = null
                                        guidance = if (isBengali) {
                                            "৪টি নমুনা সংগৃহীত হয়েছে — থাম্বনেইল দেখে নিশ্চিত ও সংরক্ষণ করুন।"
                                        } else {
                                            "All 4 samples captured — review thumbnails below and tap Confirm & Save."
                                        }
                                    } else {
                                        val nextPrompt = ENROLLMENT_STEP_PROMPTS[nextEmpty]
                                        guidance = if (isBengali) nextPrompt.titleBn else nextPrompt.titleEn
                                    }
                                }
                                is EmbeddingResult.ModelUnavailable -> {
                                    if (previewThumb != null && !previewThumb.isRecycled) previewThumb.recycle()
                                    capturing = false
                                    activeRetakeSlot = null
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
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            val adaptiveViewportHeight = (maxHeight * 0.42f).coerceIn(280.dp, 400.dp)
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 720.dp)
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
                        isReviewing = isReviewing,
                        activeSlotIndex = activeSlotIndex,
                        activePoseTarget = activePoseTarget,
                        filledSlots = filledSlots,
                        saving = saving,
                        observedSceneLuma = observedSceneLuma,
                        liveDetectedBox = liveDetectedBox,
                        adaptiveLighting = adaptiveLighting,
                        lightMode = lightMode,
                        isAutoLightActive = isAutoLightActive,
                        lightBoostEnabled = lightBoostEnabled,
                        sampleThumbnails = sampleThumbnails,
                        liveTone = liveTone,
                        lastQualityIssue = lastQualityIssue,
                        guidance = guidance,
                        isBengali = isBengali,
                        language = language,
                        onCameraError = { statusError = it },
                        onToggleLightBoost = {
                            autoLightController.onModeChanged()
                            val next = lightMode.next()
                            lightMode = next
                            isAutoLightActive = false
                            lightBoostEnabled = next == FlashLightMode.ON
                        },
                        onSwitchCamera = {
                            autoLightController.reset()
                            isAutoLightActive = false
                            lightBoostEnabled = lightMode == FlashLightMode.ON
                            adminViewModel.updateConfig { it.copy(useFrontCamera = !it.useFrontCamera) }
                        },
                        onRetakeSlot = ::startRetakeSlot,
                        viewportHeight = adaptiveViewportHeight
                    )
                }

                if (isReviewing) {
                    EnrollmentReviewSummaryCard(consistencyResult = reviewConsistency, isBengali = isBengali)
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

                val prerequisitesReady = consentChecked && hasCameraPermission && (activeEnrollment == null || confirmReplaceExisting)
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
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (isReviewing || (saving && allCaptured)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = ::resetAndRestartCapture,
                            enabled = !saving && hasCameraPermission,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 52.dp)
                                .testTag("enrollment_retake_all_button")
                        ) {
                            Text(if (isBengali) "সব আবার নিন" else "Retake All")
                        }
                        Button(
                            onClick = ::confirmAndSaveTemplate,
                            enabled = !saving && prerequisitesReady && reviewConsistency is EnrollmentConsistencyResult.Valid,
                            modifier = Modifier
                                .weight(1.4f)
                                .heightIn(min = 52.dp)
                                .testTag("enrollment_confirm_save_button")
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
                                Text(if (isBengali) "নিশ্চিত ও সংরক্ষণ করুন" else "Confirm & Save")
                            }
                        }
                    }
                } else {
                    val canStartOrCancel = capturing || (prerequisitesReady && !saving)
                    Button(
                        onClick = {
                            if (capturing) {
                                capturing = false
                                activeRetakeSlot = null
                                liveTone = EnrollmentLiveTone.ADJUSTING
                                guidance = if (isBengali) {
                                    "ক্যাপচার থামানো হয়েছে — আবার শুরু করতে নিচে চাপুন।"
                                } else {
                                    "Capture paused — tap Start Guided Capture when ready."
                                }
                            } else {
                                resetAndRestartCapture()
                            }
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
            }

            EnrollmentHistorySection(history = history, zoneId = zoneId)
            }
        }
    }
}
