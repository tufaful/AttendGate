package com.example.feature.terminal

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.core.audio.VoiceCue
import com.example.core.audio.VoiceFeedbackController
import com.example.core.biometric.AntiSpoofEngine
import com.example.core.biometric.EnrolledTemplate
import com.example.core.biometric.FaceEmbeddingEngine
import com.example.core.biometric.FaceLightingNormalizer
import com.example.core.biometric.FaceObservation
import com.example.core.biometric.FaceQualityAnalyzer
import com.example.core.biometric.FaceQualityResult
import com.example.core.biometric.LivenessDetector
import com.example.core.biometric.LivenessEvaluation
import com.example.core.biometric.QualityIssue
import com.example.core.biometric.QualityThresholds
import com.example.core.biometric.UsbFingerprintDeviceManager
import com.example.core.camera.AutoLightController
import com.example.core.camera.FlashLightMode
import com.example.core.common.ClockIntegrityTracker
import com.example.core.common.TimeProvider
import com.example.core.database.LivenessResult
import com.example.core.database.TerminalState
import com.example.core.database.TerminalStatus
import com.example.core.localization.AppLanguage
import com.example.core.settings.TerminalPreferencesStore
import com.example.data.repository.AttendanceRepository
import com.example.data.repository.PunchSubmissionResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean

@OptIn(ExperimentalCoroutinesApi::class)
class TerminalViewModel(
    private val repository: AttendanceRepository,
    private val prefsStore: TerminalPreferencesStore,
    private val embeddingEngine: FaceEmbeddingEngine,
    private val timeProvider: TimeProvider,
    private val voiceFeedbackController: VoiceFeedbackController,
    private val usbDeviceManager: UsbFingerprintDeviceManager,
    private val antiSpoofEngine: AntiSpoofEngine? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        TerminalUiState(
            nowUtcMs = timeProvider.currentTimeMillis(),
            modelInfo = embeddingEngine.getModelInfo()
        )
    )
    val uiState: StateFlow<TerminalUiState> = _uiState.asStateFlow()

    private val livenessDetector = LivenessDetector()
    private val sessionTracker = ContinuousFaceSessionTracker()
    private val autoLightController = AutoLightController()
    private val standbyController = TerminalStandbyController(viewModelScope, timeProvider)
    private val voiceLoopController = TerminalVoiceLoopController(voiceFeedbackController)
    private val processingPipeline = AtomicBoolean(false)

    @Volatile
    private var cachedTemplates: List<EnrolledTemplate> = emptyList()

    @Volatile
    private var bannerOwnerTrackingId: Int? = null
    @Volatile
    private var pendingBorderlineEmbedding: FloatArray? = null
    private var bannerAutoHideJob: Job? = null

    private val currentDateFlow = prefsStore.configFlow.map { cfg ->
        val zone = ClockIntegrityTracker.safeZoneId(cfg.organizationTimezone)
        Instant.ofEpochMilli(timeProvider.currentTimeMillis()).atZone(zone).toLocalDate().toString()
    }

    init {
        startClockTicker()
        observeConfig()
        observeDailyTelemetry()
        observeActiveTemplates()
        observeEmployees()
        observeUsbDeviceState()
    }

    private fun observeUsbDeviceState() {
        viewModelScope.launch {
            usbDeviceManager.isDeviceConnected.collect { connected ->
                _uiState.update { it.copy(isUsbDeviceConnected = connected) }
            }
        }
        viewModelScope.launch {
            usbDeviceManager.deviceName.collect { name ->
                _uiState.update { it.copy(usbDeviceName = name) }
            }
        }
        viewModelScope.launch {
            usbDeviceManager.capturedTemplates.collect { templateHash ->
                val cfg = _uiState.value.config
                if (cfg.terminalStatus != TerminalStatus.ACTIVE) return@collect
                if (!cfg.allowFingerprintFallback) {
                    showFailureBanner(TerminalState.DEVICE_ERROR, "FINGERPRINT_DISABLED", "", null)
                    return@collect
                }
                bannerAutoHideJob?.cancel()
                voiceLoopController.stop(silenceAudio = true)
                livenessDetector.reset()
                _uiState.update {
                    it.copy(
                        activeBanner = null,
                        terminalState = TerminalState.PUNCH_PROCESSING,
                        qualityIssue = null,
                        livenessProgress = 0f
                    )
                }
                val res = repository.verifyAndRecordAutoFingerprintPunch(templateHash)
                handlePunchSubmission(res, trackingId = null)
            }
        }
    }

    private fun startClockTicker() {
        viewModelScope.launch {
            while (true) {
                _uiState.update { it.copy(nowUtcMs = timeProvider.currentTimeMillis()) }
                delay(1_000L)
            }
        }
    }

    private fun observeConfig() {
        viewModelScope.launch {
            prefsStore.configFlow.collect { cfg ->
                val previousMode = _uiState.value.config.hardwareAccelerationMode
                val previousDefaultLight = _uiState.value.config.defaultLightMode
                _uiState.update { state ->
                    val nextState = if (cfg.terminalStatus == TerminalStatus.REVOKED) {
                        TerminalState.DEVICE_ERROR
                    } else {
                        state.terminalState
                    }
                    val syncLightMode = previousDefaultLight != cfg.defaultLightMode || !state.isCameraActive
                    val nextLightMode = if (syncLightMode) cfg.defaultLightMode else state.lightMode
                    state.copy(
                        config = cfg,
                        terminalState = nextState,
                        lightMode = nextLightMode,
                        isAutoLightActive = if (syncLightMode) false else state.isAutoLightActive,
                        lightBoostEnabled = if (syncLightMode) {
                            nextLightMode == FlashLightMode.ON
                        } else {
                            state.lightBoostEnabled
                        }
                    )
                }
                if (previousMode != cfg.hardwareAccelerationMode) {
                    launch(Dispatchers.IO) {
                        val updatedInfo = embeddingEngine.setHardwareAccelerationMode(cfg.hardwareAccelerationMode)
                        antiSpoofEngine?.setHardwareAccelerationMode(cfg.hardwareAccelerationMode)
                        _uiState.update { it.copy(modelInfo = updatedInfo) }
                    }
                }
                if (!cfg.standbyDashboardEnabled && !_uiState.value.isCameraActive) {
                    wakeCamera(StandbyWakeSource.TAP)
                } else if (cfg.standbyDashboardEnabled && _uiState.value.isCameraActive && !standbyController.isWatchdogActive) {
                    standbyController.onWake()
                    startStandbyWatchdog()
                }
            }
        }
    }

    private fun observeDailyTelemetry() {
        viewModelScope.launch {
            currentDateFlow.flatMapLatest { dateLocal ->
                repository.observePunchesForDate(dateLocal)
            }.collect { punches ->
                _uiState.update {
                    it.copy(
                        stats = it.stats.copy(
                            presentCount = punches.map { p -> p.employeeId }.toSet().size,
                            totalPunches = punches.size,
                            lateCount = punches.count { p -> p.isLate }
                        )
                    )
                }
            }
        }
        viewModelScope.launch {
            repository.latestPunchFlow.collect { latest ->
                _uiState.update { it.copy(latestPunch = latest) }
            }
        }
    }

    private fun observeActiveTemplates() {
        viewModelScope.launch(Dispatchers.IO) {
            repository.activeEnrollmentsFlow.collect {
                val templates = repository.loadDecryptedActiveTemplates()
                cachedTemplates = templates
                _uiState.update { it.copy(enrolledTemplateCount = templates.size) }
            }
        }
    }

    private fun observeEmployees() {
        viewModelScope.launch {
            repository.activeEmployeesFlow.collect { list ->
                _uiState.update { it.copy(activeEmployees = list) }
            }
        }
    }

    fun refreshModelStatus() {
        _uiState.update { it.copy(modelInfo = embeddingEngine.getModelInfo()) }
        viewModelScope.launch(Dispatchers.IO) {
            val templates = repository.loadDecryptedActiveTemplates()
            cachedTemplates = templates
            _uiState.update { it.copy(enrolledTemplateCount = templates.size) }
        }
    }

    fun onCameraPermissionChanged(granted: Boolean) {
        _uiState.update {
            it.copy(
                hasCameraPermission = granted,
                terminalState = if (!granted) TerminalState.DEVICE_ERROR else TerminalState.INITIALIZING,
                deviceErrorDetail = if (!granted) "" else null
            )
        }
    }

    fun updateSensorCapabilities(capabilities: StandbySensorCapabilities) {
        _uiState.update { it.copy(sensorCapabilities = capabilities) }
    }

    fun wakeCamera(source: StandbyWakeSource) {
        val snapshot = _uiState.value
        val nowElapsed = timeProvider.elapsedRealtimeMillis()
        if (snapshot.isCameraActive) {
            standbyController.recordActivity(nowElapsed)
            return
        }
        livenessDetector.reset()
        sessionTracker.resetAll()
        autoLightController.reset()
        standbyController.onWake(nowElapsed)
        _uiState.update { state ->
            val defaultMode = state.config.defaultLightMode
            state.copy(
                isCameraActive = true,
                isCameraBound = false,
                detectedBox = null,
                qualityIssue = null,
                livenessProgress = 0f,
                lightMode = defaultMode,
                isAutoLightActive = false,
                lightBoostEnabled = defaultMode == FlashLightMode.ON,
                standbyCountdownSeconds = null,
                terminalState = when {
                    state.config.terminalStatus == TerminalStatus.REVOKED -> TerminalState.DEVICE_ERROR
                    !state.hasCameraPermission -> TerminalState.DEVICE_ERROR
                    else -> TerminalState.INITIALIZING
                }
            )
        }
        if (snapshot.config.standbyDashboardEnabled) {
            startStandbyWatchdog()
        }
    }

    fun sleepCameraToDashboard(force: Boolean = false) {
        val snapshot = _uiState.value
        if (!force && !snapshot.config.standbyDashboardEnabled) return
        if (!snapshot.isCameraActive && snapshot.standbyCountdownSeconds == null) return

        standbyController.cancel()
        voiceLoopController.stop(silenceAudio = true)
        livenessDetector.reset()
        sessionTracker.resetAll()
        autoLightController.reset()
        _uiState.update {
            it.copy(
                isCameraActive = false,
                isCameraBound = false,
                detectedBox = null,
                qualityIssue = null,
                livenessProgress = 0f,
                lightMode = it.config.defaultLightMode,
                isAutoLightActive = false,
                lightBoostEnabled = false,
                standbyCountdownSeconds = null,
                terminalState = if (it.config.terminalStatus == TerminalStatus.REVOKED) {
                    TerminalState.DEVICE_ERROR
                } else {
                    TerminalState.INITIALIZING
                }
            )
        }
    }

    fun onTerminalScreenDisposed() {
        if (_uiState.value.config.standbyDashboardEnabled) {
            sleepCameraToDashboard(force = true)
        }
    }

    private fun startStandbyWatchdog() {
        standbyController.startWatchdog(
            getState = { _uiState.value },
            isProcessing = { processingPipeline.get() },
            hasDuplicateVoiceLoop = { voiceLoopController.isLoopActive },
            onCountdownChanged = { sec -> _uiState.update { it.copy(standbyCountdownSeconds = sec) } },
            onSleepRequested = { sleepCameraToDashboard() }
        )
    }

    fun onCameraBound() {
        standbyController.recordActivity()
        _uiState.update { it.copy(isCameraBound = true, deviceErrorDetail = null) }
        refreshIdleState()
    }

    fun onCameraError(message: String) {
        _uiState.update {
            it.copy(isCameraBound = false, terminalState = TerminalState.DEVICE_ERROR, deviceErrorDetail = message)
        }
    }

    fun toggleLanguage() {
        val next = if (_uiState.value.config.language == AppLanguage.ENGLISH) AppLanguage.BENGALI else AppLanguage.ENGLISH
        viewModelScope.launch {
            prefsStore.setLanguage(next)
            voiceFeedbackController.refreshLanguageStatus()
        }
    }

    fun toggleCameraLens() {
        standbyController.recordActivity()
        val current = _uiState.value.config.useFrontCamera
        sessionTracker.resetAll()
        livenessDetector.reset()
        autoLightController.reset()
        _uiState.update {
            it.copy(
                isAutoLightActive = false,
                lightBoostEnabled = it.lightMode == FlashLightMode.ON
            )
        }
        viewModelScope.launch { prefsStore.updateConfig { it.copy(useFrontCamera = !current) } }
    }

    fun toggleLightBoost() {
        standbyController.recordActivity()
        autoLightController.onModeChanged()
        _uiState.update { state ->
            val nextMode = state.lightMode.next()
            state.copy(
                lightMode = nextMode,
                isAutoLightActive = false,
                lightBoostEnabled = nextMode == FlashLightMode.ON
            )
        }
    }

    fun dismissBannerNow() {
        bannerAutoHideJob?.cancel()
        bannerOwnerTrackingId = null
        _uiState.update { it.copy(activeBanner = null) }
        refreshIdleState()
    }

    fun currentQualityThresholds(): QualityThresholds {
        val cfg = _uiState.value.config
        return QualityThresholds(
            minWidthRatio = cfg.minFaceWidthRatio,
            minMeanLuma = cfg.minBrightnessLuma,
            checkOcclusion = cfg.occlusionDetectionEnabled
        )
    }

    fun shouldExtractCropForFrame(trackingId: Int?): Boolean {
        val snapshot = _uiState.value
        if (!snapshot.isCameraActive ||
            snapshot.config.terminalStatus != TerminalStatus.ACTIVE ||
            !snapshot.hasCameraPermission ||
            processingPipeline.get()
        ) {
            return false
        }
        return !sessionTracker.isHoldingOutcome(trackingId, timeProvider.elapsedRealtimeMillis())
    }

    fun onFaceObservation(observation: FaceObservation) {
        val snapshot = _uiState.value
        val crop = observation.alignedFaceBitmap
        val contextCrop = observation.antiSpoofContextBitmap

        if (!snapshot.isCameraActive || snapshot.config.terminalStatus != TerminalStatus.ACTIVE ||
            !snapshot.hasCameraPermission || processingPipeline.get()
        ) {
            if (!snapshot.isCameraActive || snapshot.config.terminalStatus != TerminalStatus.ACTIVE || !snapshot.hasCameraPermission) {
                voiceLoopController.stop(silenceAudio = true)
            }
            crop?.recycle()
            contextCrop?.recycle()
            return
        }

        val elapsedNow = timeProvider.elapsedRealtimeMillis()
        val effectiveLightOn = autoLightController.evaluate(
            mode = snapshot.lightMode,
            rawLuma = observation.meanLuma,
            timestampMs = elapsedNow,
            turnOnThresholdLuma = snapshot.config.autoLightThresholdLuma,
            isFrontCamera = snapshot.config.useFrontCamera
        )
        val autoBoostActive = autoLightController.isAutoBoostActive
        _uiState.update {
            it.copy(
                observedSceneLuma = observation.meanLuma,
                isAutoLightActive = autoBoostActive,
                lightBoostEnabled = effectiveLightOn
            )
        }

        if (observation.faceCount == 0) {
            crop?.recycle()
            contextCrop?.recycle()
            if (sessionTracker.onNoFace(elapsedNow)) {
                pendingBorderlineEmbedding = null
                voiceLoopController.stop(silenceAudio = true)
                livenessDetector.reset()
                _uiState.update { it.copy(detectedBox = null, qualityIssue = null, livenessProgress = 0f) }
                refreshIdleState()
            }
            return
        }

        standbyController.recordActivity(elapsedNow)

        if (observation.faceCount > 1) {
            crop?.recycle()
            contextCrop?.recycle()
            voiceLoopController.stop(silenceAudio = true)
            livenessDetector.reset()
            _uiState.update {
                it.copy(
                    terminalState = TerminalState.IMAGE_QUALITY_CHECK,
                    detectedBox = null,
                    qualityIssue = QualityIssue.MULTIPLE_FACES,
                    livenessProgress = 0f
                )
            }
            return
        }

        when (val decision = sessionTracker.evaluateFaceFrame(observation.trackingId, elapsedNow)) {
            FrameTrackingDecision.HoldCurrentOutcome -> {
                crop?.recycle()
                contextCrop?.recycle()
                _uiState.update { it.copy(detectedBox = observation.normalizedBox, qualityIssue = null) }
                return
            }
            is FrameTrackingDecision.Proceed -> {
                val isAnotherPerson = decision.isNewPersonInterrupt ||
                    (snapshot.activeBanner != null && observation.trackingId != null && observation.trackingId != bannerOwnerTrackingId)
                if (isAnotherPerson) {
                    pendingBorderlineEmbedding = null
                    voiceLoopController.stop(silenceAudio = true)
                    bannerAutoHideJob?.cancel()
                    bannerOwnerTrackingId = null
                    livenessDetector.reset()
                    _uiState.update { it.copy(activeBanner = null, livenessProgress = 0f, qualityIssue = null) }
                } else if (voiceLoopController.activeTrackingId != null &&
                    observation.trackingId != null &&
                    observation.trackingId != voiceLoopController.activeTrackingId
                ) {
                    voiceLoopController.stop(silenceAudio = true)
                }
            }
        }

        val cfg = snapshot.config
        _uiState.update { it.copy(terminalState = TerminalState.FACE_DETECTED, detectedBox = observation.normalizedBox) }

        val thresholds = QualityThresholds(
            minWidthRatio = cfg.minFaceWidthRatio,
            minMeanLuma = cfg.minBrightnessLuma,
            checkOcclusion = cfg.occlusionDetectionEnabled
        )
        when (val quality = FaceQualityAnalyzer.evaluate(observation, thresholds)) {
            is FaceQualityResult.Rejected -> {
                crop?.recycle()
                contextCrop?.recycle()
                _uiState.update { it.copy(terminalState = TerminalState.IMAGE_QUALITY_CHECK, qualityIssue = quality.issue) }
                return
            }
            is FaceQualityResult.Acceptable -> _uiState.update { it.copy(qualityIssue = null) }
        }

        val livenessOutcome: LivenessResult = if (cfg.livenessRequired) {
            when (
                val eval = livenessDetector.processFrame(
                    trackingId = observation.trackingId,
                    yawDegrees = observation.headEulerAngleY,
                    leftEyeOpenProb = observation.leftEyeOpenProb,
                    rightEyeOpenProb = observation.rightEyeOpenProb,
                    timestampMs = observation.timestampMs,
                    requireBlink = cfg.requireBlinkForLiveness
                )
            ) {
                is LivenessEvaluation.InProgress -> {
                    crop?.recycle()
                    contextCrop?.recycle()
                    _uiState.update { it.copy(terminalState = TerminalState.LIVENESS_CHECK, livenessProgress = eval.progress) }
                    return
                }
                is LivenessEvaluation.Failed -> {
                    crop?.recycle()
                    contextCrop?.recycle()
                    livenessDetector.reset()
                    sessionTracker.recordOutcome(observation.trackingId, SessionOutcome.FAILURE, elapsedNow)
                    showFailureBanner(TerminalState.LIVENESS_FAILED, "LIVENESS_FAILED", eval.reason, observation.trackingId)
                    return
                }
                is LivenessEvaluation.Passed -> LivenessResult.PASSED
            }
        } else {
            LivenessResult.NOT_APPLICABLE
        }

        if (!embeddingEngine.getModelInfo().isAvailable || cachedTemplates.isEmpty()) {
            crop?.recycle()
            contextCrop?.recycle()
            livenessDetector.reset()
            sessionTracker.recordOutcome(observation.trackingId, SessionOutcome.FAILURE, elapsedNow)
            val code = if (!embeddingEngine.getModelInfo().isAvailable) "MODEL_UNAVAILABLE" else "NO_ENROLLMENTS"
            showFailureBanner(TerminalState.UNKNOWN_FACE, code, "", observation.trackingId)
            return
        }

        if (crop == null || !processingPipeline.compareAndSet(false, true)) {
            crop?.recycle()
            contextCrop?.recycle()
            return
        }

        val capturedTrackingId = observation.trackingId
        _uiState.update { it.copy(terminalState = TerminalState.IDENTIFYING, livenessProgress = 1f) }
        viewModelScope.launch(Dispatchers.Default) {
            var keepLivenessForRetry = false
            val normalizedCrop = if (cfg.adaptiveLightingEnabled) {
                runCatching { FaceLightingNormalizer.normalizeBitmap(crop) }.getOrNull() ?: crop
            } else {
                crop
            }
            try {
                when (
                    val outcome = TerminalFaceProcessor.extractAndMatch(
                        embeddingEngine = embeddingEngine,
                        crop = normalizedCrop,
                        normMode = cfg.modelNormalizationMode,
                        cachedTemplates = cachedTemplates,
                        config = cfg,
                        shouldReportNoMatch = { sessionTracker.shouldReportNoMatch(capturedTrackingId) },
                        antiSpoofEngine = antiSpoofEngine,
                        previousBorderlineEmbedding = pendingBorderlineEmbedding,
                        contextFaceBitmap = contextCrop,
                        antiSpoofAlignedBitmap = crop,
                        shouldReportAntiSpoof = { score, thr ->
                            sessionTracker.shouldReportAntiSpoof(capturedTrackingId, score, thr)
                        },
                        onAntiSpoofPassed = {
                            sessionTracker.clearAntiSpoofCounter(capturedTrackingId)
                        }
                    )
                ) {
                    is FaceRecognitionOutcome.Matched -> {
                        pendingBorderlineEmbedding = null
                        _uiState.update { it.copy(terminalState = TerminalState.PUNCH_PROCESSING) }
                        val submission = repository.recordVerifiedFacePunch(outcome.employeeId, outcome.confidence, livenessOutcome)
                        handlePunchSubmission(submission, trackingId = capturedTrackingId)
                        if (submission is PunchSubmissionResult.Recorded &&
                            cfg.adaptiveTemplateUpdateEnabled &&
                            outcome.matchedVector.isNotEmpty()
                        ) {
                            viewModelScope.launch(Dispatchers.IO) {
                                runCatching {
                                    repository.maybeAdaptEmployeeTemplate(
                                        employeeId = outcome.employeeId,
                                        newEmbedding = outcome.matchedVector,
                                        modelSha256 = outcome.modelSha256,
                                        confidence = outcome.confidence,
                                        marginToSecond = outcome.marginToSecond,
                                        livenessPassed = livenessOutcome == LivenessResult.PASSED,
                                        antiSpoofPassed = outcome.antiSpoofPassed
                                    )
                                }
                            }
                        }
                    }
                    is FaceRecognitionOutcome.RetryQuietly -> {
                        keepLivenessForRetry = outcome.keepLivenessForRetry
                        pendingBorderlineEmbedding = outcome.pendingBorderlineEmbedding
                    }
                    is FaceRecognitionOutcome.Failed -> {
                        pendingBorderlineEmbedding = null
                        sessionTracker.recordOutcome(capturedTrackingId, SessionOutcome.FAILURE, timeProvider.elapsedRealtimeMillis())
                        showFailureBanner(
                            state = outcome.state,
                            code = outcome.code,
                            detail = outcome.detail,
                            trackingId = capturedTrackingId,
                            bestScore = outcome.bestScore,
                            secondScore = outcome.secondScore,
                            thresholdUsed = outcome.thresholdUsed
                        )
                    }
                }
            } finally {
                if (normalizedCrop !== crop) normalizedCrop.recycle()
                crop.recycle()
                contextCrop?.recycle()
                if (!keepLivenessForRetry) livenessDetector.reset()
                processingPipeline.set(false)
            }
        }
    }

    private fun handlePunchSubmission(result: PunchSubmissionResult, trackingId: Int?) {
        val elapsedNow = timeProvider.elapsedRealtimeMillis()
        standbyController.recordActivity(elapsedNow)
        val nowUtc = timeProvider.currentTimeMillis()
        val holdSec = _uiState.value.config.successDisplaySeconds.coerceIn(1, 6)

        when (result) {
            is PunchSubmissionResult.Recorded -> {
                voiceLoopController.stop(silenceAudio = false)
                bannerOwnerTrackingId = trackingId
                val holdMs = holdSec * 1_000L
                sessionTracker.recordOutcome(trackingId, SessionOutcome.SUCCESS, elapsedNow, holdDurationMs = holdMs)
                if (sessionTracker.shouldPlayVoice(trackingId, SessionOutcome.SUCCESS, elapsedNow)) {
                    voiceFeedbackController.speak(VoiceCue.fromPunchEventType(result.event.eventType), _uiState.value.config)
                }
                val banner = TerminalResultBanner.Success(
                    event = result.event,
                    missingPreviousOut = result.missingPreviousOut,
                    missingPreviousIn = result.missingPreviousIn,
                    replacedPreviousOutUtcMs = result.replacedPreviousOutUtcMs,
                    createdAtMs = nowUtc,
                    holdDurationMs = holdMs
                )
                _uiState.update { it.copy(terminalState = TerminalState.PUNCH_SUCCESS, activeBanner = banner, qualityIssue = null) }
                scheduleBannerAutoHide(holdMs)
            }
            is PunchSubmissionResult.Duplicate -> {
                voiceLoopController.stop(silenceAudio = false)
                bannerOwnerTrackingId = trackingId
                val duplicateHoldMs = holdSec.coerceAtLeast(2) * 1_000L
                sessionTracker.recordOutcome(trackingId, SessionOutcome.DUPLICATE, elapsedNow, holdDurationMs = duplicateHoldMs)
                if (sessionTracker.shouldPlayVoice(trackingId, SessionOutcome.DUPLICATE, elapsedNow)) {
                    voiceFeedbackController.speak(VoiceCue.DUPLICATE_PUNCH, _uiState.value.config)
                }
                val banner = TerminalResultBanner.Duplicate(
                    employeeName = result.employee.fullName,
                    employeeNameBn = result.employee.fullNameBn,
                    employeeCode = result.employee.employeeCode,
                    previousEventType = result.previousType.name,
                    reason = result.reason,
                    retryAfterSeconds = result.retryAfterSeconds,
                    createdAtMs = nowUtc,
                    employeePhotoUri = result.employee.photoUri,
                    department = result.employee.departmentName,
                    holdDurationMs = duplicateHoldMs
                )
                _uiState.update { it.copy(terminalState = TerminalState.DUPLICATE_PUNCH, activeBanner = banner, qualityIssue = null) }
                scheduleBannerAutoHide(duplicateHoldMs)
            }
            is PunchSubmissionResult.Rejected -> {
                voiceLoopController.stop(silenceAudio = true)
                sessionTracker.recordOutcome(trackingId, SessionOutcome.FAILURE, elapsedNow)
                val targetState = if (result.reasonCode == "FINGERPRINT_DISABLED") {
                    TerminalState.DEVICE_ERROR
                } else {
                    TerminalState.UNKNOWN_FACE
                }
                showFailureBanner(targetState, result.reasonCode, result.message, trackingId)
            }
        }
    }

    private fun showFailureBanner(
        state: TerminalState,
        code: String,
        detail: String,
        trackingId: Int?,
        bestScore: Float? = null,
        secondScore: Float? = null,
        thresholdUsed: Float? = null
    ) {
        voiceLoopController.stop(silenceAudio = false)
        val elapsedNow = timeProvider.elapsedRealtimeMillis()
        standbyController.recordActivity(elapsedNow)
        val nowUtc = timeProvider.currentTimeMillis()
        val holdSec = _uiState.value.config.successDisplaySeconds.coerceIn(1, 6)

        val failureCue = when {
            state == TerminalState.LIVENESS_FAILED || code == "LIVENESS_FAILED" -> VoiceCue.LIVENESS_FAILED
            code == "UNKNOWN_FACE" || code == "AMBIGUOUS_MATCH" -> VoiceCue.UNKNOWN_FACE
            else -> VoiceCue.FAILURE
        }
        if (sessionTracker.shouldPlayVoice(trackingId, SessionOutcome.FAILURE, elapsedNow)) {
            voiceFeedbackController.speak(failureCue, _uiState.value.config)
        }

        bannerOwnerTrackingId = trackingId
        val banner = TerminalResultBanner.Failure(
            state = state, code = code, detail = detail, createdAtMs = nowUtc,
            bestScore = bestScore, secondScore = secondScore, thresholdUsed = thresholdUsed
        )
        _uiState.update {
            it.copy(
                terminalState = state,
                deviceErrorDetail = if (state == TerminalState.DEVICE_ERROR) detail else it.deviceErrorDetail,
                activeBanner = banner,
                qualityIssue = null,
                livenessProgress = 0f
            )
        }
        scheduleBannerAutoHide(holdSec * 1_000L)
    }

    private fun scheduleBannerAutoHide(durationMs: Long) {
        bannerAutoHideJob?.cancel()
        bannerAutoHideJob = viewModelScope.launch {
            delay(durationMs)
            bannerOwnerTrackingId = null
            _uiState.update { it.copy(activeBanner = null) }
            refreshIdleState()
        }
    }

    private fun refreshIdleState() {
        _uiState.update { s ->
            if (!s.hasCameraPermission || s.config.terminalStatus == TerminalStatus.REVOKED) return@update s
            if (s.detectedBox != null && s.terminalState in ACTIVE_FACE_STATES) return@update s
            s.copy(terminalState = if (!s.isCameraBound) TerminalState.INITIALIZING else TerminalState.READY)
        }
    }

    override fun onCleared() {
        standbyController.cancel()
        voiceLoopController.stop(silenceAudio = true)
        super.onCleared()
    }

    companion object {
        private val ACTIVE_FACE_STATES = setOf(
            TerminalState.FACE_DETECTED,
            TerminalState.IMAGE_QUALITY_CHECK,
            TerminalState.LIVENESS_CHECK,
            TerminalState.IDENTIFYING,
            TerminalState.PUNCH_PROCESSING
        )

        fun factory(container: AppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    TerminalViewModel(
                        repository = container.attendanceRepository,
                        prefsStore = container.preferencesStore,
                        embeddingEngine = container.faceEmbeddingEngine,
                        timeProvider = container.timeProvider,
                        voiceFeedbackController = container.voiceFeedbackController,
                        usbDeviceManager = container.usbFingerprintDeviceManager,
                        antiSpoofEngine = container.antiSpoofEngine
                    ) as T
            }
    }
}
