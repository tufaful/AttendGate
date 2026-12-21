package com.example.feature.terminal

import com.example.core.common.TimeProvider
import com.example.core.database.TerminalState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Coordinates the terminal's camera inactivity watchdog and standby countdown.
 */
internal class TerminalStandbyController(
    private val scope: CoroutineScope,
    private val timeProvider: TimeProvider,
    private val watchdog: StandbyInactivityWatchdog = StandbyInactivityWatchdog()
) {
    private var inactivityWatchJob: Job? = null

    val isWatchdogActive: Boolean
        get() = inactivityWatchJob?.isActive == true

    fun onWake(nowElapsedMs: Long = timeProvider.elapsedRealtimeMillis()) {
        watchdog.onWake(nowElapsedMs)
    }

    fun recordActivity(nowElapsedMs: Long = timeProvider.elapsedRealtimeMillis()) {
        watchdog.recordActivity(nowElapsedMs)
    }

    fun cancel() {
        inactivityWatchJob?.cancel()
        inactivityWatchJob = null
    }

    fun startWatchdog(
        getState: () -> TerminalUiState,
        isProcessing: () -> Boolean,
        hasDuplicateVoiceLoop: () -> Boolean,
        onCountdownChanged: (Int?) -> Unit,
        onSleepRequested: () -> Unit
    ) {
        inactivityWatchJob?.cancel()
        inactivityWatchJob = scope.launch {
            while (true) {
                val snapshot = getState()
                if (!snapshot.isCameraActive || !snapshot.config.standbyDashboardEnabled) {
                    if (snapshot.standbyCountdownSeconds != null) {
                        onCountdownChanged(null)
                    }
                    break
                }
                val timeoutMs = snapshot.config.cameraIdleTimeoutSeconds.coerceIn(5, 60) * 1_000L
                val hasActiveFace = snapshot.detectedBox != null ||
                    snapshot.terminalState in ACTIVE_FACE_STATES
                val decision = watchdog.evaluate(
                    elapsedNowMs = timeProvider.elapsedRealtimeMillis(),
                    standbyEnabled = snapshot.config.standbyDashboardEnabled,
                    isCameraActive = snapshot.isCameraActive,
                    hasActiveFace = hasActiveFace,
                    hasBanner = snapshot.activeBanner != null,
                    hasModal = false,
                    isProcessing = isProcessing(),
                    hasDuplicateVoiceLoop = hasDuplicateVoiceLoop(),
                    timeoutMs = timeoutMs
                )
                if (decision.shouldSleep) {
                    onSleepRequested()
                    break
                }
                val visibleCountdown = decision.remainingSeconds?.takeIf { it <= 5 }
                if (snapshot.standbyCountdownSeconds != visibleCountdown) {
                    onCountdownChanged(visibleCountdown)
                }
                delay(250L)
            }
        }
    }

    private companion object {
        val ACTIVE_FACE_STATES = setOf(
            TerminalState.FACE_DETECTED,
            TerminalState.IMAGE_QUALITY_CHECK,
            TerminalState.LIVENESS_CHECK,
            TerminalState.IDENTIFYING,
            TerminalState.PUNCH_PROCESSING
        )
    }
}
