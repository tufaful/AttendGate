package com.example.feature.terminal

import android.graphics.RectF
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.core.audio.VoiceCue
import com.example.core.audio.VoiceFeedbackController
import com.example.core.biometric.EmbeddingResult
import com.example.core.biometric.EnrolledTemplate
import com.example.core.biometric.FaceEmbeddingEngine
import com.example.core.biometric.FaceMatchResult
import com.example.core.biometric.FaceMatcher
import com.example.core.biometric.FaceObservation
import com.example.core.biometric.FaceQualityAnalyzer
import com.example.core.biometric.FaceQualityResult
import com.example.core.biometric.LivenessDetector
import com.example.core.biometric.LivenessEvaluation
import com.example.core.biometric.ModelInfo
import com.example.core.biometric.QualityIssue
import com.example.core.biometric.QualityThresholds
import com.example.core.common.ClockIntegrityTracker
import com.example.core.common.TimeProvider
import com.example.core.database.EmployeeEntity
import com.example.core.database.LivenessResult
import com.example.core.database.PunchEventEntity
import com.example.core.database.TerminalState
import com.example.core.database.TerminalStatus
import com.example.core.localization.AppLanguage
import com.example.core.settings.TerminalConfig
import com.example.core.settings.TerminalPreferencesStore
import com.example.data.repository.AttendanceRepository
import com.example.data.repository.PunchSubmissionResult
import com.example.domain.usecase.attendance.DuplicateReason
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

data class DailyTerminalStats(
    val presentCount: Int = 0,
    val totalPunches: Int = 0,
    val lateCount: Int = 0
)

sealed interface TerminalResultBanner {
    val createdAtMs: Long

    data class Success(
        val event: PunchEventEntity,
        val missingPreviousOut: Boolean,
        val missingPreviousIn: Boolean,
        val replacedPreviousOutUtcMs: Long?,
        override val createdAtMs: Long,
        val holdDurationMs: Long = 3_000L
    ) : TerminalResultBanner

    data class Duplicate(
        val employeeName: String,
        val employeeNameBn: String,
        val employeeCode: String,
        val previousEventType: String,
        val reason: DuplicateReason?,
        val retryAfterSeconds: Int?,
        override val createdAtMs: Long,
        val employeePhotoUri: String? = null,
        val department: String = "",
        val holdDurationMs: Long = 3_000L
    ) : TerminalResultBanner

    data class Failure(
        val state: TerminalState,
        val code: String,
        val detail: String,
        override val createdAtMs: Long,
        val bestScore: Float? = null,
        val secondScore: Float? = null,
        val thresholdUsed: Float? = null
    ) : TerminalResultBanner
}

data class TerminalUiState(
    val config: TerminalConfig = TerminalConfig(),
    val nowUtcMs: Long = System.currentTimeMillis(),
    val isCameraBound: Boolean = false,
    val hasCameraPermission: Boolean = false,
    val terminalState: TerminalState = TerminalState.INITIALIZING,
    val qualityIssue: QualityIssue? = null,
    val detectedBox: RectF? = null,
    val livenessProgress: Float = 0f,
    val observedSceneLuma: Float = 128f,
    val lightBoostEnabled: Boolean = false,
    val modelInfo: ModelInfo = ModelInfo(isAvailable = false),
    val enrolledTemplateCount: Int = 0,
    val activeBanner: TerminalResultBanner? = null,
    val deviceErrorDetail: String? = null,
    val stats: DailyTerminalStats = DailyTerminalStats(),
    val latestPunch: PunchEventEntity? = null,
    val activeEmployees: List<EmployeeEntity> = emptyList(),
    val isUsbDeviceConnected: Boolean = false,
    val usbDeviceName: String? = null,
    val isCameraActive: Boolean = false,
    val sensorCapabilities: StandbySensorCapabilities = StandbySensorCapabilities(),
    val standbyCountdownSeconds: Int? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class TerminalViewModel(
    private val repository: AttendanceRepository,
    private val prefsStore: TerminalPreferencesStore,
    private val embeddingEngine: FaceEmbeddingEngine,
    private val timeProvider: TimeProvider,
    private val voiceFeedbackController: VoiceFeedbackController,
    private val usbDeviceManager: com.example.core.biometric.UsbFingerprintDeviceManager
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
    private val inactivityWatchdog = StandbyInactivityWatchdog()
    private val processingPipeline = AtomicBoolean(false)
    @Volatile
    private var cachedTemplates: List<EnrolledTemplate> = emptyList()
    @Volatile
    private var bannerOwnerTrackingId: Int? = null
    @Volatile
    private var duplicateVoiceTrackingId: Int? = null
    private var duplicateVoiceJob: Job? = null
    private var bannerAutoHideJob: Job? = null
    private var inactivityWatchJob: Job? = null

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
                if (cfg.terminalStatus == TerminalStatus.ACTIVE && cfg.allowFingerprintFallback) {
                    bannerAutoHideJob?.cancel()
                    stopDuplicateVoiceLoop(silenceAudio = true)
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
                _uiState.update { state ->
                    val nextTerminalState = when {
                        cfg.terminalStatus == TerminalStatus.REVOKED -> TerminalState.DEVICE_ERROR
                        else -> state.terminalState
                    }
                    state.copy(config = cfg, terminalState = nextTerminalState)
                }
                if (!cfg.standbyDashboardEnabled && !_uiState.value.isCameraActive) {
                    wakeCamera(StandbyWakeSource.TAP)
                } else if (cfg.standbyDashboardEnabled && _uiState.value.isCameraActive && inactivityWatchJob?.isActive != true) {
                    inactivityWatchdog.onWake(timeProvider.elapsedRealtimeMillis())
                    startInactivityWatchdog()
                }
            }
        }
    }

    private fun observeDailyTelemetry() {
        viewModelScope.launch {
            currentDateFlow.flatMapLatest { dateLocal ->
                repository.observePunchesForDate(dateLocal)
            }.collect { punches ->
                val present = punches.map { it.employeeId }.toSet().size
                val late = punches.count { it.isLate }
                _uiState.update {
                    it.copy(
                        stats = it.stats.copy(
                            presentCount = present,
                            totalPunches = punches.size,
                            lateCount = late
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
        val info = embeddingEngine.getModelInfo()
        _uiState.update { it.copy(modelInfo = info) }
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
            inactivityWatchdog.recordActivity(nowElapsed)
            return
        }
        livenessDetector.reset()
        sessionTracker.resetAll()
        inactivityWatchdog.onWake(nowElapsed)
        _uiState.update { state ->
            state.copy(
                isCameraActive = true,
                isCameraBound = false,
                detectedBox = null,
                qualityIssue = null,
                livenessProgress = 0f,
                standbyCountdownSeconds = null,
                terminalState = when {
                    state.config.terminalStatus == TerminalStatus.REVOKED -> TerminalState.DEVICE_ERROR
                    !state.hasCameraPermission -> TerminalState.DEVICE_ERROR
                    else -> TerminalState.INITIALIZING
                }
            )
        }
        if (snapshot.config.standbyDashboardEnabled) {
            startInactivityWatchdog()
        }
    }

    fun sleepCameraToDashboard(force: Boolean = false) {
        val snapshot = _uiState.value
        if (!force && !snapshot.config.standbyDashboardEnabled) return
        if (!snapshot.isCameraActive && snapshot.standbyCountdownSeconds == null) return

        inactivityWatchJob?.cancel()
        inactivityWatchJob = null
        stopDuplicateVoiceLoop(silenceAudio = true)
        livenessDetector.reset()
        sessionTracker.resetAll()
        _uiState.update {
            it.copy(
                isCameraActive = false,
                isCameraBound = false,
                detectedBox = null,
                qualityIssue = null,
                livenessProgress = 0f,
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

    private fun startInactivityWatchdog() {
        inactivityWatchJob?.cancel()
        inactivityWatchJob = viewModelScope.launch {
            while (true) {
                val snapshot = _uiState.value
                if (!snapshot.isCameraActive || !snapshot.config.standbyDashboardEnabled) {
                    if (snapshot.standbyCountdownSeconds != null) {
                        _uiState.update { it.copy(standbyCountdownSeconds = null) }
                    }
                    break
                }
                val timeoutMs = snapshot.config.cameraIdleTimeoutSeconds.coerceIn(5, 60) * 1_000L
                val hasActiveFace = snapshot.detectedBox != null ||
                    snapshot.terminalState in setOf(
                        TerminalState.FACE_DETECTED,
                        TerminalState.IMAGE_QUALITY_CHECK,
                        TerminalState.LIVENESS_CHECK,
                        TerminalState.IDENTIFYING,
                        TerminalState.PUNCH_PROCESSING
                    )
                val decision = inactivityWatchdog.evaluate(
                    elapsedNowMs = timeProvider.elapsedRealtimeMillis(),
                    standbyEnabled = snapshot.config.standbyDashboardEnabled,
                    isCameraActive = snapshot.isCameraActive,
                    hasActiveFace = hasActiveFace,
                    hasBanner = snapshot.activeBanner != null,
                    hasModal = false,
                    isProcessing = processingPipeline.get(),
                    hasDuplicateVoiceLoop = duplicateVoiceTrackingId != null && duplicateVoiceJob?.isActive == true,
                    timeoutMs = timeoutMs
                )
                if (decision.shouldSleep) {
                    sleepCameraToDashboard()
                    break
                }
                val visibleCountdown = decision.remainingSeconds?.takeIf { it <= 5 }
                if (snapshot.standbyCountdownSeconds != visibleCountdown) {
                    _uiState.update { it.copy(standbyCountdownSeconds = visibleCountdown) }
                }
                delay(250L)
            }
        }
    }

    fun onCameraBound() {
        inactivityWatchdog.recordActivity(timeProvider.elapsedRealtimeMillis())
        _uiState.update { it.copy(isCameraBound = true, deviceErrorDetail = null) }
        refreshIdleState()
    }

    fun onCameraError(message: String) {
        _uiState.update {
            it.copy(
                isCameraBound = false,
                terminalState = TerminalState.DEVICE_ERROR,
                deviceErrorDetail = message
            )
        }
    }

    fun toggleLanguage() {
        val next = if (_uiState.value.config.language == AppLanguage.ENGLISH) {
            AppLanguage.BENGALI
        } else {
            AppLanguage.ENGLISH
        }
        viewModelScope.launch {
            prefsStore.setLanguage(next)
            voiceFeedbackController.refreshLanguageStatus()
        }
    }

    fun toggleCameraLens() {
        inactivityWatchdog.recordActivity(timeProvider.elapsedRealtimeMillis())
        val current = _uiState.value.config.useFrontCamera
        sessionTracker.resetAll()
        livenessDetector.reset()
        viewModelScope.launch {
            prefsStore.updateConfig { it.copy(useFrontCamera = !current) }
        }
    }

    fun toggleLightBoost() {
        inactivityWatchdog.recordActivity(timeProvider.elapsedRealtimeMillis())
        _uiState.update { it.copy(lightBoostEnabled = !it.lightBoostEnabled) }
    }

    fun dismissBannerNow() {
        bannerAutoHideJob?.cancel()
        bannerOwnerTrackingId = null
        _uiState.update { it.copy(activeBanner = null) }
        refreshIdleState()
    }

    fun onFaceObservation(observation: FaceObservation) {
        val snapshot = _uiState.value
        val crop = observation.alignedFaceBitmap

        // Only pause continuous scanning when standby dashboard is active, device is revoked, or inference is mid-flight.
        if (!snapshot.isCameraActive ||
            snapshot.config.terminalStatus != TerminalStatus.ACTIVE ||
            !snapshot.hasCameraPermission ||
            processingPipeline.get()
        ) {
            if (!snapshot.isCameraActive ||
                snapshot.config.terminalStatus != TerminalStatus.ACTIVE ||
                !snapshot.hasCameraPermission
            ) {
                stopDuplicateVoiceLoop(silenceAudio = true)
            }
            crop?.recycle()
            return
        }

        val elapsedNow = timeProvider.elapsedRealtimeMillis()
        _uiState.update { it.copy(observedSceneLuma = observation.meanLuma) }

        if (observation.faceCount == 0) {
            crop?.recycle()
            if (sessionTracker.onNoFace(elapsedNow)) {
                stopDuplicateVoiceLoop(silenceAudio = true)
                livenessDetector.reset()
                _uiState.update {
                    it.copy(
                        detectedBox = null,
                        qualityIssue = null,
                        livenessProgress = 0f
                    )
                }
                refreshIdleState()
            }
            return
        }

        inactivityWatchdog.recordActivity(elapsedNow)

        if (observation.faceCount > 1) {
            crop?.recycle()
            stopDuplicateVoiceLoop(silenceAudio = true)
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
                _uiState.update {
                    it.copy(
                        detectedBox = observation.normalizedBox,
                        qualityIssue = null
                    )
                }
                return
            }
            is FrameTrackingDecision.Proceed -> {
                val isAnotherPerson = decision.isNewPersonInterrupt ||
                    (snapshot.activeBanner != null && observation.trackingId != null && observation.trackingId != bannerOwnerTrackingId)
                if (isAnotherPerson) {
                    stopDuplicateVoiceLoop(silenceAudio = true)
                    bannerAutoHideJob?.cancel()
                    bannerOwnerTrackingId = null
                    livenessDetector.reset()
                    _uiState.update {
                        it.copy(
                            activeBanner = null,
                            livenessProgress = 0f,
                            qualityIssue = null
                        )
                    }
                } else if (duplicateVoiceTrackingId != null &&
                    observation.trackingId != null &&
                    observation.trackingId != duplicateVoiceTrackingId
                ) {
                    stopDuplicateVoiceLoop(silenceAudio = true)
                }
            }
        }

        val cfg = snapshot.config
        _uiState.update {
            it.copy(
                terminalState = TerminalState.FACE_DETECTED,
                detectedBox = observation.normalizedBox
            )
        }

        val thresholds = QualityThresholds(
            minWidthRatio = cfg.minFaceWidthRatio,
            minMeanLuma = cfg.minBrightnessLuma
        )
        when (val quality = FaceQualityAnalyzer.evaluate(observation, thresholds)) {
            is FaceQualityResult.Rejected -> {
                crop?.recycle()
                _uiState.update {
                    it.copy(
                        terminalState = TerminalState.IMAGE_QUALITY_CHECK,
                        qualityIssue = quality.issue
                    )
                }
                return
            }
            is FaceQualityResult.Acceptable -> {
                _uiState.update { it.copy(qualityIssue = null) }
            }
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
                    _uiState.update {
                        it.copy(
                            terminalState = TerminalState.LIVENESS_CHECK,
                            livenessProgress = eval.progress
                        )
                    }
                    return
                }
                is LivenessEvaluation.Failed -> {
                    crop?.recycle()
                    livenessDetector.reset()
                    sessionTracker.recordOutcome(observation.trackingId, SessionOutcome.FAILURE, elapsedNow)
                    showFailureBanner(
                        state = TerminalState.LIVENESS_FAILED,
                        code = "LIVENESS_FAILED",
                        detail = eval.reason,
                        trackingId = observation.trackingId
                    )
                    return
                }
                is LivenessEvaluation.Passed -> LivenessResult.PASSED
            }
        } else {
            LivenessResult.NOT_APPLICABLE
        }

        if (!embeddingEngine.getModelInfo().isAvailable) {
            crop?.recycle()
            livenessDetector.reset()
            sessionTracker.recordOutcome(observation.trackingId, SessionOutcome.FAILURE, elapsedNow)
            showFailureBanner(
                state = TerminalState.UNKNOWN_FACE,
                code = "MODEL_UNAVAILABLE",
                detail = "",
                trackingId = observation.trackingId
            )
            return
        }

        if (cachedTemplates.isEmpty()) {
            crop?.recycle()
            livenessDetector.reset()
            sessionTracker.recordOutcome(observation.trackingId, SessionOutcome.FAILURE, elapsedNow)
            showFailureBanner(
                state = TerminalState.UNKNOWN_FACE,
                code = "NO_ENROLLMENTS",
                detail = "",
                trackingId = observation.trackingId
            )
            return
        }

        if (crop == null || !processingPipeline.compareAndSet(false, true)) {
            crop?.recycle()
            return
        }

        val capturedTrackingId = observation.trackingId
        val normMode = cfg.modelNormalizationMode
        _uiState.update { it.copy(terminalState = TerminalState.IDENTIFYING, livenessProgress = 1f) }
        viewModelScope.launch(Dispatchers.Default) {
            var keepLivenessForRetry = false
            try {
                when (val embeddingResult = embeddingEngine.extractEmbedding(crop, normMode)) {
                    is EmbeddingResult.ModelUnavailable -> {
                        sessionTracker.recordOutcome(
                            capturedTrackingId,
                            SessionOutcome.FAILURE,
                            timeProvider.elapsedRealtimeMillis()
                        )
                        showFailureBanner(
                            state = TerminalState.UNKNOWN_FACE,
                            code = "MODEL_UNAVAILABLE",
                            detail = embeddingResult.reason,
                            trackingId = capturedTrackingId
                        )
                    }
                    is EmbeddingResult.Failure -> {
                        sessionTracker.recordOutcome(
                            capturedTrackingId,
                            SessionOutcome.FAILURE,
                            timeProvider.elapsedRealtimeMillis()
                        )
                        showFailureBanner(
                            state = TerminalState.DEVICE_ERROR,
                            code = "INFERENCE_ERROR",
                            detail = embeddingResult.reason,
                            trackingId = capturedTrackingId
                        )
                    }
                    is EmbeddingResult.Success -> {
                        val match = FaceMatcher.match(
                            probe = embeddingResult.vector,
                            probeModelSha256 = embeddingResult.modelSha256,
                            candidates = cachedTemplates,
                            threshold = cfg.matchThreshold,
                            ambiguityMargin = cfg.ambiguityMargin
                        )
                        when (match) {
                            is FaceMatchResult.Matched -> {
                                _uiState.update { it.copy(terminalState = TerminalState.PUNCH_PROCESSING) }
                                val submission = repository.recordVerifiedFacePunch(
                                    employeeId = match.employeeId,
                                    confidence = match.confidence,
                                    livenessResult = livenessOutcome
                                )
                                handlePunchSubmission(submission, trackingId = capturedTrackingId)
                            }
                            is FaceMatchResult.Ambiguous -> {
                                sessionTracker.recordOutcome(
                                    capturedTrackingId,
                                    SessionOutcome.FAILURE,
                                    timeProvider.elapsedRealtimeMillis()
                                )
                                showFailureBanner(
                                    state = TerminalState.UNKNOWN_FACE,
                                    code = "AMBIGUOUS_MATCH",
                                    detail = "Ambiguous face match rejected for security.",
                                    trackingId = capturedTrackingId,
                                    bestScore = match.topScore,
                                    secondScore = match.secondScore,
                                    thresholdUsed = cfg.matchThreshold
                                )
                            }
                            is FaceMatchResult.NoMatch -> {
                                if (!sessionTracker.shouldReportNoMatch(capturedTrackingId)) {
                                    keepLivenessForRetry = true
                                } else {
                                    sessionTracker.recordOutcome(
                                        capturedTrackingId,
                                        SessionOutcome.FAILURE,
                                        timeProvider.elapsedRealtimeMillis()
                                    )
                                    showFailureBanner(
                                        state = TerminalState.UNKNOWN_FACE,
                                        code = "UNKNOWN_FACE",
                                        detail = "",
                                        trackingId = capturedTrackingId,
                                        bestScore = match.bestScore,
                                        thresholdUsed = cfg.matchThreshold
                                    )
                                }
                            }
                            FaceMatchResult.NoTemplatesEnrolled -> {
                                sessionTracker.recordOutcome(
                                    capturedTrackingId,
                                    SessionOutcome.FAILURE,
                                    timeProvider.elapsedRealtimeMillis()
                                )
                                showFailureBanner(
                                    state = TerminalState.UNKNOWN_FACE,
                                    code = "NO_ENROLLMENTS",
                                    detail = "",
                                    trackingId = capturedTrackingId
                                )
                            }
                            FaceMatchResult.ModelMismatch -> {
                                sessionTracker.recordOutcome(
                                    capturedTrackingId,
                                    SessionOutcome.FAILURE,
                                    timeProvider.elapsedRealtimeMillis()
                                )
                                showFailureBanner(
                                    state = TerminalState.UNKNOWN_FACE,
                                    code = "MODEL_MISMATCH",
                                    detail = "Active recognition model changed. Re-enroll employee faces.",
                                    trackingId = capturedTrackingId
                                )
                            }
                        }
                    }
                }
            } finally {
                crop.recycle()
                if (!keepLivenessForRetry) {
                    livenessDetector.reset()
                }
                processingPipeline.set(false)
            }
        }
    }

    private fun handlePunchSubmission(result: PunchSubmissionResult, trackingId: Int?) {
        val elapsedNow = timeProvider.elapsedRealtimeMillis()
        inactivityWatchdog.recordActivity(elapsedNow)
        val nowUtc = timeProvider.currentTimeMillis()
        val holdSec = _uiState.value.config.successDisplaySeconds.coerceIn(1, 6)

        when (result) {
            is PunchSubmissionResult.Recorded -> {
                stopDuplicateVoiceLoop(silenceAudio = false)
                bannerOwnerTrackingId = trackingId
                sessionTracker.recordOutcome(trackingId, SessionOutcome.SUCCESS, elapsedNow)
                if (sessionTracker.shouldPlayVoice(trackingId, SessionOutcome.SUCCESS, elapsedNow)) {
                    voiceFeedbackController.speak(
                        cue = VoiceCue.fromPunchEventType(result.event.eventType),
                        config = _uiState.value.config
                    )
                }
                val holdMs = holdSec * 1_000L
                val banner = TerminalResultBanner.Success(
                    event = result.event,
                    missingPreviousOut = result.missingPreviousOut,
                    missingPreviousIn = result.missingPreviousIn,
                    replacedPreviousOutUtcMs = result.replacedPreviousOutUtcMs,
                    createdAtMs = nowUtc,
                    holdDurationMs = holdMs
                )
                _uiState.update {
                    it.copy(
                        terminalState = TerminalState.PUNCH_SUCCESS,
                        activeBanner = banner,
                        qualityIssue = null
                    )
                }
                scheduleBannerAutoHide(holdMs)
            }
            is PunchSubmissionResult.Duplicate -> {
                bannerOwnerTrackingId = trackingId
                sessionTracker.recordOutcome(trackingId, SessionOutcome.DUPLICATE, elapsedNow)
                if (trackingId != null) {
                    if (duplicateVoiceTrackingId != trackingId || duplicateVoiceJob?.isActive != true) {
                        startDuplicateVoiceLoop(trackingId)
                    }
                } else {
                    stopDuplicateVoiceLoop(silenceAudio = false)
                    if (sessionTracker.shouldPlayVoice(null, SessionOutcome.DUPLICATE, elapsedNow)) {
                        voiceFeedbackController.speak(
                            cue = VoiceCue.DUPLICATE_PUNCH,
                            config = _uiState.value.config
                        )
                    }
                }
                val duplicateHoldMs = (holdSec.coerceAtLeast(2)) * 1_000L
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
                _uiState.update {
                    it.copy(
                        terminalState = TerminalState.DUPLICATE_PUNCH,
                        activeBanner = banner,
                        qualityIssue = null
                    )
                }
                scheduleBannerAutoHide(duplicateHoldMs)
            }
            is PunchSubmissionResult.Rejected -> {
                stopDuplicateVoiceLoop(silenceAudio = true)
                sessionTracker.recordOutcome(trackingId, SessionOutcome.FAILURE, elapsedNow)
                showFailureBanner(
                    state = TerminalState.UNKNOWN_FACE,
                    code = result.reasonCode,
                    detail = result.message,
                    trackingId = trackingId
                )
            }
        }
    }

    private fun startDuplicateVoiceLoop(trackingId: Int) {
        duplicateVoiceJob?.cancel()
        duplicateVoiceTrackingId = trackingId
        duplicateVoiceJob = viewModelScope.launch {
            while (duplicateVoiceTrackingId == trackingId) {
                val snapshot = _uiState.value
                val cfg = snapshot.config
                if (cfg.terminalStatus != TerminalStatus.ACTIVE ||
                    !cfg.voiceFeedbackEnabled
                ) {
                    break
                }
                if (!voiceFeedbackController.isSpeaking()) {
                    voiceFeedbackController.speak(
                        cue = VoiceCue.DUPLICATE_PUNCH,
                        config = cfg,
                        force = true
                    )
                }
                delay(220L)
            }
        }
    }

    private fun stopDuplicateVoiceLoop(silenceAudio: Boolean) {
        val wasRunning = duplicateVoiceTrackingId != null || duplicateVoiceJob?.isActive == true
        duplicateVoiceTrackingId = null
        duplicateVoiceJob?.cancel()
        duplicateVoiceJob = null
        if (silenceAudio && wasRunning) {
            voiceFeedbackController.stop()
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
        stopDuplicateVoiceLoop(silenceAudio = false)
        val elapsedNow = timeProvider.elapsedRealtimeMillis()
        inactivityWatchdog.recordActivity(elapsedNow)
        val nowUtc = timeProvider.currentTimeMillis()
        val holdSec = _uiState.value.config.successDisplaySeconds.coerceIn(1, 6)

        val failureCue = when {
            state == TerminalState.LIVENESS_FAILED -> VoiceCue.LIVENESS_FAILED
            state == TerminalState.UNKNOWN_FACE && (code == "UNKNOWN_FACE" || code == "AMBIGUOUS_MATCH") ->
                VoiceCue.UNKNOWN_FACE
            else -> null
        }
        if (failureCue != null && sessionTracker.shouldPlayVoice(trackingId, SessionOutcome.FAILURE, elapsedNow)) {
            voiceFeedbackController.speak(failureCue, _uiState.value.config)
        }

        bannerOwnerTrackingId = trackingId
        val banner = TerminalResultBanner.Failure(
            state = state,
            code = code,
            detail = detail,
            createdAtMs = nowUtc,
            bestScore = bestScore,
            secondScore = secondScore,
            thresholdUsed = thresholdUsed
        )
        if (state == TerminalState.DEVICE_ERROR) {
            _uiState.update {
                it.copy(
                    terminalState = TerminalState.DEVICE_ERROR,
                    deviceErrorDetail = detail,
                    activeBanner = banner,
                    qualityIssue = null,
                    livenessProgress = 0f
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    terminalState = state,
                    activeBanner = banner,
                    qualityIssue = null,
                    livenessProgress = 0f
                )
            }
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
            if (!s.hasCameraPermission || s.config.terminalStatus == TerminalStatus.REVOKED) {
                return@update s
            }
            if (s.detectedBox != null && s.terminalState in setOf(
                    TerminalState.FACE_DETECTED,
                    TerminalState.IMAGE_QUALITY_CHECK,
                    TerminalState.LIVENESS_CHECK,
                    TerminalState.IDENTIFYING,
                    TerminalState.PUNCH_PROCESSING
                )
            ) {
                return@update s
            }
            val idle = if (!s.isCameraBound) TerminalState.INITIALIZING else TerminalState.READY
            s.copy(terminalState = idle)
        }
    }

    override fun onCleared() {
        inactivityWatchJob?.cancel()
        stopDuplicateVoiceLoop(silenceAudio = true)
        super.onCleared()
    }

    companion object {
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
                        usbDeviceManager = container.usbFingerprintDeviceManager
                    ) as T
            }
    }
}
