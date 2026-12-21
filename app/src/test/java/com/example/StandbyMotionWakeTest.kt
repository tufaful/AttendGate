package com.example

import com.example.feature.terminal.StandbyInactivityWatchdog
import com.example.feature.terminal.StandbyWakeEvaluator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StandbyMotionWakeTest {

    @Test
    fun `post-sleep settling cooldown ignores early motion spikes`() {
        val evaluator = StandbyWakeEvaluator(motionThresholdMps2 = 1.45f, settlingCooldownMs = 1_200L)
        evaluator.arm(elapsedNowMs = 1_000L)

        // Large motion within settling window must not wake immediately
        assertFalse(evaluator.onLinearAcceleration(3.2f, 2.5f, 1.0f, elapsedNowMs = 1_500L))
        assertFalse(evaluator.onLinearAcceleration(3.2f, 2.5f, 1.0f, elapsedNowMs = 2_199L))

        // Once settling period passes, sustained or sharp movement triggers wake
        assertTrue(evaluator.onLinearAcceleration(2.6f, 0.0f, 0.0f, elapsedNowMs = 2_250L))
        // Latched until re-armed
        assertFalse(evaluator.onLinearAcceleration(4.0f, 0.0f, 0.0f, elapsedNowMs = 2_400L))
    }

    @Test
    fun `linear acceleration ignores stationary jitter and wakes on two consecutive deliberate readings`() {
        val evaluator = StandbyWakeEvaluator(motionThresholdMps2 = 1.45f, settlingCooldownMs = 500L)
        evaluator.arm(elapsedNowMs = 0L)

        // Small micro-noise below threshold does not wake
        assertFalse(evaluator.onLinearAcceleration(0.3f, 0.2f, 0.1f, elapsedNowMs = 1_000L))
        assertFalse(evaluator.onLinearAcceleration(0.4f, 0.2f, 0.2f, elapsedNowMs = 1_100L))

        // First mild hit above 1.45 but below 1.45*1.45 (~2.10) primes streak; second wakes
        assertFalse(evaluator.onLinearAcceleration(1.6f, 0.0f, 0.0f, elapsedNowMs = 1_200L))
        assertTrue(evaluator.onLinearAcceleration(1.55f, 0.0f, 0.0f, elapsedNowMs = 1_300L))
    }

    @Test
    fun `raw accelerometer high-pass filter ignores resting gravity and detects movement`() {
        val evaluator = StandbyWakeEvaluator(motionThresholdMps2 = 1.45f, settlingCooldownMs = 500L)
        evaluator.arm(elapsedNowMs = 0L)

        // Resting gravity on Z-axis across baseline + settling samples must stay asleep
        for (i in 0..8) {
            assertFalse(evaluator.onRawAccelerometer(0.05f, 0.02f, 9.81f, elapsedNowMs = i * 100L))
        }

        // Sudden shake/lift delta well above gravity baseline wakes camera
        assertTrue(evaluator.onRawAccelerometer(3.8f, 1.9f, 11.4f, elapsedNowMs = 1_200L))
    }

    @Test
    fun `proximity sensor ignores sticky initial near and wakes on far-to-near transition`() {
        val evaluator = StandbyWakeEvaluator(settlingCooldownMs = 1_000L)
        evaluator.arm(elapsedNowMs = 0L)

        // Initial sticky NEAR reading before FAR was ever observed does not false-wake
        assertFalse(evaluator.onProximity(distanceCm = 0.0f, maxRangeCm = 5.0f, elapsedNowMs = 1_500L))

        // Clear to FAR
        assertFalse(evaluator.onProximity(distanceCm = 5.0f, maxRangeCm = 5.0f, elapsedNowMs = 1_700L))

        // Approach to NEAR wakes immediately
        assertTrue(evaluator.onProximity(distanceCm = 0.0f, maxRangeCm = 5.0f, elapsedNowMs = 1_900L))
    }

    @Test
    fun `proximity sensor ignores invalid values and handles binary and analog ranges accurately`() {
        val evaluator = StandbyWakeEvaluator(settlingCooldownMs = 500L)
        evaluator.arm(elapsedNowMs = 0L)

        // Invalid readings never observe FAR or trigger wake
        assertFalse(evaluator.onProximity(distanceCm = Float.NaN, maxRangeCm = 5.0f, elapsedNowMs = 1_000L))
        assertFalse(evaluator.onProximity(distanceCm = -1.0f, maxRangeCm = 5.0f, elapsedNowMs = 1_100L))
        assertFalse(evaluator.onProximity(distanceCm = 0.0f, maxRangeCm = 0.0f, elapsedNowMs = 1_200L))
        assertFalse(evaluator.onProximity(distanceCm = 0.0f, maxRangeCm = Float.POSITIVE_INFINITY, elapsedNowMs = 1_300L))

        // Binary sensor with maxRange = 0.5f: FAR at 0.5f, NEAR at 0.0f (cutoff 0.25f)
        assertFalse(evaluator.onProximity(distanceCm = 0.5f, maxRangeCm = 0.5f, elapsedNowMs = 1_400L))
        assertTrue(evaluator.onProximity(distanceCm = 0.0f, maxRangeCm = 0.5f, elapsedNowMs = 1_600L))

        // Re-arm and verify binary sensor with maxRange = 1.0f (cutoff 0.5f)
        evaluator.arm(elapsedNowMs = 2_000L)
        assertFalse(evaluator.onProximity(distanceCm = 1.0f, maxRangeCm = 1.0f, elapsedNowMs = 2_600L))
        assertTrue(evaluator.onProximity(distanceCm = 0.0f, maxRangeCm = 1.0f, elapsedNowMs = 2_800L))

        // Re-arm and verify analog sensor with maxRange = 8.0f (cutoff capped at 5.0f)
        evaluator.arm(elapsedNowMs = 3_000L)
        assertFalse(evaluator.onProximity(distanceCm = 8.0f, maxRangeCm = 8.0f, elapsedNowMs = 3_600L))
        assertFalse(evaluator.onProximity(distanceCm = 5.5f, maxRangeCm = 8.0f, elapsedNowMs = 3_700L))
        assertTrue(evaluator.onProximity(distanceCm = 3.2f, maxRangeCm = 8.0f, elapsedNowMs = 3_900L))
    }

    @Test
    fun `inactivity watchdog sleeps at exact 10s no-face mark and resets during active face or banner`() {
        val watchdog = StandbyInactivityWatchdog(defaultTimeoutMs = 10_000L)
        watchdog.onWake(elapsedNowMs = 10_000L)

        // At 5s idle -> 5s remaining, not sleeping
        val mid = watchdog.evaluate(
            elapsedNowMs = 15_000L,
            standbyEnabled = true,
            isCameraActive = true,
            hasActiveFace = false,
            hasBanner = false,
            hasModal = false,
            isProcessing = false,
            hasDuplicateVoiceLoop = false
        )
        assertFalse(mid.shouldSleep)
        assertEquals(5, mid.remainingSeconds)

        // Face enters at 17s -> timer pauses/resets
        val withFace = watchdog.evaluate(
            elapsedNowMs = 17_000L,
            standbyEnabled = true,
            isCameraActive = true,
            hasActiveFace = true,
            hasBanner = false,
            hasModal = false,
            isProcessing = false,
            hasDuplicateVoiceLoop = false
        )
        assertFalse(withFace.shouldSleep)
        assertNull(withFace.remainingSeconds)

        // Face leaves; 9.9s later (26_900ms) -> still awake (1s remaining)
        val almostExpired = watchdog.evaluate(
            elapsedNowMs = 26_900L,
            standbyEnabled = true,
            isCameraActive = true,
            hasActiveFace = false,
            hasBanner = false,
            hasModal = false,
            isProcessing = false,
            hasDuplicateVoiceLoop = false
        )
        assertFalse(almostExpired.shouldSleep)
        assertEquals(1, almostExpired.remainingSeconds)

        // While banner is showing at 27_500ms -> stays awake and resets timer
        val bannerHold = watchdog.evaluate(
            elapsedNowMs = 27_500L,
            standbyEnabled = true,
            isCameraActive = true,
            hasActiveFace = false,
            hasBanner = true,
            hasModal = false,
            isProcessing = false,
            hasDuplicateVoiceLoop = false
        )
        assertFalse(bannerHold.shouldSleep)

        // Exactly 10s after banner clears (37_500ms) -> sleeps camera to dashboard
        val expired = watchdog.evaluate(
            elapsedNowMs = 37_500L,
            standbyEnabled = true,
            isCameraActive = true,
            hasActiveFace = false,
            hasBanner = false,
            hasModal = false,
            isProcessing = false,
            hasDuplicateVoiceLoop = false
        )
        assertTrue(expired.shouldSleep)
    }

    @Test
    fun `inactivity watchdog never sleeps when standby mode is disabled`() {
        val watchdog = StandbyInactivityWatchdog(defaultTimeoutMs = 10_000L)
        watchdog.onWake(elapsedNowMs = 0L)

        val decision = watchdog.evaluate(
            elapsedNowMs = 120_000L,
            standbyEnabled = false,
            isCameraActive = true,
            hasActiveFace = false,
            hasBanner = false,
            hasModal = false,
            isProcessing = false,
            hasDuplicateVoiceLoop = false
        )
        assertFalse(decision.shouldSleep)
        assertNull(decision.remainingSeconds)
    }
}
