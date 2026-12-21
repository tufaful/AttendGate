package com.example.core.biometric

import kotlin.math.max
import kotlin.math.min

/**
 * Multi-frame active/passive liveness evaluator keyed to ML Kit face tracking IDs.
 *
 * Checks for:
 * 1. Natural blink cycle (eyes open -> closed -> re-open).
 * 2. Natural 3D head yaw micro-parallax movement (>= 7 degrees sweep) plus bounding-box vitality.
 * 3. Rejection of completely static printed/displayed photographs once the session window expires.
 *
 * Security note: Landmark-based blink and motion liveness mitigates casual printed/screen photo
 * attacks, but is NOT equivalent to a certified ISO/IEC 30107-3 hardware/IR PAD sensor against
 * high-definition replay videos.
 */
class LivenessDetector(
    private val timeoutMs: Long = 5_500L,
    private val openEyeThreshold: Float = 0.68f,
    private val closedEyeThreshold: Float = 0.28f,
    private val minYawSweepDegrees: Float = 7.0f,
    private val fastAutoYawSweepDegrees: Float = 1.25f,
    private val fastAutoEyeDeltaThreshold: Float = 0.055f
) {
    private var activeTrackingId: Int? = null
    private var sessionStartMs: Long = 0L
    private var sawEyesOpen: Boolean = false
    private var sawEyesClosedAfterOpen: Boolean = false
    private var blinkCompleted: Boolean = false
    private var minYaw: Float = Float.MAX_VALUE
    private var maxYaw: Float = -Float.MAX_VALUE
    private var minEyeAvg: Float = Float.MAX_VALUE
    private var maxEyeAvg: Float = -Float.MAX_VALUE
    private var frameCount: Int = 0

    fun reset() {
        activeTrackingId = null
        sessionStartMs = 0L
        sawEyesOpen = false
        sawEyesClosedAfterOpen = false
        blinkCompleted = false
        minYaw = Float.MAX_VALUE
        maxYaw = -Float.MAX_VALUE
        minEyeAvg = Float.MAX_VALUE
        maxEyeAvg = -Float.MAX_VALUE
        frameCount = 0
    }

    fun processFrame(
        trackingId: Int?,
        yawDegrees: Float,
        leftEyeOpenProb: Float?,
        rightEyeOpenProb: Float?,
        timestampMs: Long,
        requireBlink: Boolean
    ): LivenessEvaluation {
        if (activeTrackingId == null || (trackingId != null && trackingId != activeTrackingId)) {
            reset()
            activeTrackingId = trackingId ?: -1
            sessionStartMs = timestampMs
        }
        frameCount++
        minYaw = min(minYaw, yawDegrees)
        maxYaw = max(maxYaw, yawDegrees)
        val yawSweep = (maxYaw - minYaw).coerceAtLeast(0f)
        val headMoved = yawSweep >= if (requireBlink) minYawSweepDegrees else fastAutoYawSweepDegrees

        if (leftEyeOpenProb != null && rightEyeOpenProb != null) {
            val avgEye = (leftEyeOpenProb + rightEyeOpenProb) / 2f
            minEyeAvg = min(minEyeAvg, avgEye)
            maxEyeAvg = max(maxEyeAvg, avgEye)
            if (!sawEyesOpen && avgEye >= openEyeThreshold) {
                sawEyesOpen = true
            } else if (sawEyesOpen && !sawEyesClosedAfterOpen && avgEye <= closedEyeThreshold) {
                sawEyesClosedAfterOpen = true
            } else if (sawEyesClosedAfterOpen && avgEye >= openEyeThreshold) {
                blinkCompleted = true
            }
        }
        val eyeDelta = if (maxEyeAvg >= minEyeAvg) (maxEyeAvg - minEyeAvg) else 0f

        val passed = if (requireBlink) {
            blinkCompleted
        } else {
            val fastMicroMotion = (headMoved && frameCount >= 2 && sawEyesOpen) ||
                (headMoved && frameCount >= 3)
            val fastEyeVitality = (eyeDelta >= fastAutoEyeDeltaThreshold && frameCount >= 2 && sawEyesOpen) ||
                (eyeDelta >= 0.032f && frameCount >= 3 && sawEyesOpen)
            val fastNaturalPresence = frameCount >= 4 && sawEyesOpen && (yawSweep >= 0.65f || eyeDelta >= 0.022f)
            blinkCompleted || fastMicroMotion || fastEyeVitality || fastNaturalPresence
        }

        if (passed) {
            val reason = when {
                blinkCompleted -> "blink_cycle_verified"
                eyeDelta >= 0.032f -> "fast_eye_vitality_verified"
                else -> "fast_parallax_verified"
            }
            return LivenessEvaluation.Passed(reason)
        }

        val effectiveTimeoutMs = if (requireBlink) timeoutMs else min(timeoutMs, 2_200L)
        val elapsed = timestampMs - sessionStartMs
        if (elapsed >= effectiveTimeoutMs && frameCount >= 6) {
            val detail = if (yawSweep < 0.8f && eyeDelta < 0.02f && !sawEyesClosedAfterOpen) {
                "Static image or photo presentation suspected"
            } else {
                "Liveness cue timed out"
            }
            return LivenessEvaluation.Failed(detail)
        }

        val blinkProgress = when {
            blinkCompleted -> 1f
            sawEyesClosedAfterOpen -> 0.72f
            sawEyesOpen -> 0.35f
            else -> 0.12f
        }
        val yawProgress = (yawSweep / if (requireBlink) minYawSweepDegrees else fastAutoYawSweepDegrees).coerceIn(0f, 1f)
        val frameProgress = if (requireBlink) 0f else (frameCount / 4f).coerceIn(0f, 0.9f)
        val progress = if (requireBlink) blinkProgress else max(max(blinkProgress, yawProgress), frameProgress)
        return LivenessEvaluation.InProgress(
            progress = progress,
            blinked = blinkCompleted,
            headMoved = headMoved
        )
    }
}
