package com.example.feature.terminal

enum class SessionOutcome {
    SUCCESS,
    DUPLICATE,
    FAILURE
}

sealed interface FrameTrackingDecision {
    data class Proceed(val isNewPersonInterrupt: Boolean) : FrameTrackingDecision
    data object HoldCurrentOutcome : FrameTrackingDecision
}

/**
 * Coordinates continuous ZKTeco-style tracking-ID handoff and stationary duplicate/voice throttling.
 *
 * Rules:
 * 1. Whenever a new ML Kit trackingId enters the frame, any previous person's outcome/banner hold
 *    is interrupted immediately with zero delay.
 * 2. When the same person remains stationary in frame after a successful punch, the success card is
 *    held briefly (~1.2s) so the user can read it, after which the very next frame proceeds and
 *    transitions to a non-blocking Duplicate Warning banner.
 * 3. While the same person remains stationary in Duplicate/Failure state, re-checks and voice cues
 *    are throttled so the HUD stays steady without audio stuttering.
 */
class ContinuousFaceSessionTracker(
    private val successHoldMs: Long = 1_200L,
    private val duplicateRecheckIntervalMs: Long = 1_500L,
    private val failureRetryIntervalMs: Long = 1_200L,
    private val noFaceClearDelayMs: Long = 350L,
    private val voiceRepeatCooldownMs: Long = 5_000L
) {
    private var lastTrackingId: Int? = null
    private var lastOutcome: SessionOutcome? = null
    private var lastOutcomeAtMs: Long = Long.MIN_VALUE
    private var lastOutcomeHoldMs: Long? = null
    private var firstNoFaceAtMs: Long? = null

    private var lastVoiceTrackingId: Int? = null
    private var lastVoiceOutcome: SessionOutcome? = null
    private var lastVoiceAtMs: Long = Long.MIN_VALUE

    private var noMatchTrackingId: Int? = null
    private var consecutiveNoMatchCount: Int = 0

    private var antiSpoofTrackingId: Int? = null
    private var consecutiveAntiSpoofCount: Int = 0

    @Synchronized
    fun isHoldingOutcome(trackingId: Int?, elapsedMs: Long): Boolean {
        val previousId = lastTrackingId
        val outcome = lastOutcome ?: return false
        if (trackingId == null || trackingId != previousId || lastOutcomeAtMs == Long.MIN_VALUE) {
            return false
        }
        val holdMs = lastOutcomeHoldMs ?: when (outcome) {
            SessionOutcome.SUCCESS -> successHoldMs
            SessionOutcome.DUPLICATE -> duplicateRecheckIntervalMs
            SessionOutcome.FAILURE -> failureRetryIntervalMs
        }
        return (elapsedMs - lastOutcomeAtMs) in 0L until holdMs
    }

    @Synchronized
    fun evaluateFaceFrame(trackingId: Int?, elapsedMs: Long): FrameTrackingDecision {
        firstNoFaceAtMs = null

        val previousId = lastTrackingId
        if (trackingId != null && lastOutcome != null && (previousId == null || trackingId != previousId)) {
            resetTrackingOutcomeOnly()
            return FrameTrackingDecision.Proceed(isNewPersonInterrupt = true)
        }
        if (trackingId != null && noMatchTrackingId != null && trackingId != noMatchTrackingId) {
            noMatchTrackingId = null
            consecutiveNoMatchCount = 0
            antiSpoofTrackingId = null
            consecutiveAntiSpoofCount = 0
            return FrameTrackingDecision.Proceed(isNewPersonInterrupt = true)
        }
        if (trackingId != null && antiSpoofTrackingId != null && trackingId != antiSpoofTrackingId) {
            antiSpoofTrackingId = null
            consecutiveAntiSpoofCount = 0
            return FrameTrackingDecision.Proceed(isNewPersonInterrupt = true)
        }

        val outcome = lastOutcome
        if (outcome != null && trackingId != null && trackingId == previousId && lastOutcomeAtMs != Long.MIN_VALUE) {
            val holdMs = lastOutcomeHoldMs ?: when (outcome) {
                SessionOutcome.SUCCESS -> successHoldMs
                SessionOutcome.DUPLICATE -> duplicateRecheckIntervalMs
                SessionOutcome.FAILURE -> failureRetryIntervalMs
            }
            if (elapsedMs - lastOutcomeAtMs in 0L until holdMs) {
                return FrameTrackingDecision.HoldCurrentOutcome
            }
        }
        return FrameTrackingDecision.Proceed(isNewPersonInterrupt = false)
    }

    /**
     * Requires 2 consecutive NoMatch evaluations for the same tracked face before surfacing
     * an Unknown Face failure banner, preventing single-frame motion blur false rejects.
     */
    @Synchronized
    fun shouldReportNoMatch(trackingId: Int?, requiredAttempts: Int = 2): Boolean {
        if (trackingId == null) {
            consecutiveNoMatchCount = 0
            noMatchTrackingId = null
            return true
        }
        if (noMatchTrackingId != trackingId) {
            noMatchTrackingId = trackingId
            consecutiveNoMatchCount = 1
        } else {
            consecutiveNoMatchCount++
        }
        return consecutiveNoMatchCount >= requiredAttempts.coerceAtLeast(1)
    }

    /**
     * Requires 2 consecutive failed frames for high-confidence spoof detections (score far below
     * threshold) and 3 consecutive frames for borderline dips caused by lighting or motion.
     */
    @Synchronized
    fun shouldReportAntiSpoof(trackingId: Int?, liveScore: Float, threshold: Float): Boolean {
        val requiredFrames = if (liveScore < threshold * 0.45f) 2 else 3
        if (trackingId == null) {
            antiSpoofTrackingId = null
            consecutiveAntiSpoofCount++
            return consecutiveAntiSpoofCount >= requiredFrames
        }
        if (antiSpoofTrackingId != trackingId) {
            antiSpoofTrackingId = trackingId
            consecutiveAntiSpoofCount = 1
        } else {
            consecutiveAntiSpoofCount++
        }
        return consecutiveAntiSpoofCount >= requiredFrames
    }

    @Synchronized
    fun clearAntiSpoofCounter(trackingId: Int?) {
        if (trackingId == null || antiSpoofTrackingId == trackingId) {
            antiSpoofTrackingId = null
            consecutiveAntiSpoofCount = 0
        }
    }

    /**
     * Returns true when consecutive empty frames exceed [noFaceClearDelayMs] and the face session
     * should transition back to idle READY.
     */
    @Synchronized
    fun onNoFace(elapsedMs: Long): Boolean {
        val started = firstNoFaceAtMs
        if (started == null) {
            firstNoFaceAtMs = elapsedMs
            return false
        }
        if (elapsedMs - started >= noFaceClearDelayMs) {
            resetTrackingOutcomeOnly()
            return true
        }
        return false
    }

    @Synchronized
    fun recordOutcome(
        trackingId: Int?,
        outcome: SessionOutcome,
        elapsedMs: Long,
        holdDurationMs: Long? = null
    ) {
        lastTrackingId = trackingId
        lastOutcome = outcome
        lastOutcomeAtMs = elapsedMs
        lastOutcomeHoldMs = holdDurationMs?.coerceAtLeast(0L)
        firstNoFaceAtMs = null
        noMatchTrackingId = null
        consecutiveNoMatchCount = 0
        antiSpoofTrackingId = null
        consecutiveAntiSpoofCount = 0
    }

    @Synchronized
    fun shouldPlayVoice(trackingId: Int?, outcome: SessionOutcome, elapsedMs: Long): Boolean {
        if (outcome == SessionOutcome.SUCCESS) {
            lastVoiceTrackingId = trackingId
            lastVoiceOutcome = outcome
            lastVoiceAtMs = elapsedMs
            return true
        }
        val samePersonSameOutcome = trackingId != null &&
            trackingId == lastVoiceTrackingId &&
            outcome == lastVoiceOutcome &&
            lastVoiceAtMs != Long.MIN_VALUE &&
            (elapsedMs - lastVoiceAtMs) in 0L until voiceRepeatCooldownMs
        if (samePersonSameOutcome) {
            return false
        }
        lastVoiceTrackingId = trackingId
        lastVoiceOutcome = outcome
        lastVoiceAtMs = elapsedMs
        return true
    }

    @Synchronized
    fun resetAll() {
        resetTrackingOutcomeOnly()
        lastVoiceTrackingId = null
        lastVoiceOutcome = null
        lastVoiceAtMs = Long.MIN_VALUE
    }

    private fun resetTrackingOutcomeOnly() {
        lastTrackingId = null
        lastOutcome = null
        lastOutcomeAtMs = Long.MIN_VALUE
        lastOutcomeHoldMs = null
        firstNoFaceAtMs = null
        noMatchTrackingId = null
        consecutiveNoMatchCount = 0
        antiSpoofTrackingId = null
        consecutiveAntiSpoofCount = 0
    }
}
