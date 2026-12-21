package com.example

import com.example.feature.terminal.ContinuousFaceSessionTracker
import com.example.feature.terminal.FrameTrackingDecision
import com.example.feature.terminal.SessionOutcome
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContinuousFaceSessionTrackerTest {

    @Test
    fun `new trackingId interrupts previous person immediately with zero wait`() {
        val tracker = ContinuousFaceSessionTracker(successHoldMs = 1_200L)

        // Employee A arrives and succeeds at t = 1000
        assertTrue(tracker.evaluateFaceFrame(trackingId = 1, elapsedMs = 1_000L) is FrameTrackingDecision.Proceed)
        tracker.recordOutcome(trackingId = 1, outcome = SessionOutcome.SUCCESS, elapsedMs = 1_100L)

        // Same Employee A stays briefly: held for confirmation card
        assertTrue(tracker.evaluateFaceFrame(trackingId = 1, elapsedMs = 1_400L) is FrameTrackingDecision.HoldCurrentOutcome)

        // Employee B steps in immediately at t = 1450 (only 350ms later!) -> instant interrupt
        val decisionB = tracker.evaluateFaceFrame(trackingId = 2, elapsedMs = 1_450L)
        assertTrue(decisionB is FrameTrackingDecision.Proceed)
        assertTrue((decisionB as FrameTrackingDecision.Proceed).isNewPersonInterrupt)
    }

    @Test
    fun `stationary punched employee transitions to duplicate check and throttles repeat voice alerts`() {
        val tracker = ContinuousFaceSessionTracker(
            successHoldMs = 1_200L,
            duplicateRecheckIntervalMs = 1_500L,
            voiceRepeatCooldownMs = 5_000L
        )

        tracker.recordOutcome(trackingId = 7, outcome = SessionOutcome.SUCCESS, elapsedMs = 1_000L)
        assertTrue(tracker.shouldPlayVoice(trackingId = 7, outcome = SessionOutcome.SUCCESS, elapsedMs = 1_000L))

        // During 1.2s success confirmation hold -> hold card
        assertTrue(tracker.evaluateFaceFrame(7, 1_800L) is FrameTrackingDecision.HoldCurrentOutcome)

        // Still standing in frame at 2.3s -> proceeds so repository triggers DUPLICATE banner immediately
        val proceedForDuplicate = tracker.evaluateFaceFrame(7, 2_300L)
        assertTrue(proceedForDuplicate is FrameTrackingDecision.Proceed)
        assertFalse((proceedForDuplicate as FrameTrackingDecision.Proceed).isNewPersonInterrupt)

        // Record Duplicate outcome -> plays voice once for this session
        tracker.recordOutcome(trackingId = 7, outcome = SessionOutcome.DUPLICATE, elapsedMs = 2_320L)
        assertTrue(tracker.shouldPlayVoice(trackingId = 7, outcome = SessionOutcome.DUPLICATE, elapsedMs = 2_320L))

        // Within duplicate recheck interval -> holds banner without hammering inference
        assertTrue(tracker.evaluateFaceFrame(7, 3_000L) is FrameTrackingDecision.HoldCurrentOutcome)

        // Recheck triggers at 3.9s -> voice stays muted because same trackingId within 5s cooldown
        assertTrue(tracker.evaluateFaceFrame(7, 3_900L) is FrameTrackingDecision.Proceed)
        assertFalse(tracker.shouldPlayVoice(trackingId = 7, outcome = SessionOutcome.DUPLICATE, elapsedMs = 3_920L))

        // Different person enters -> voice immediately re-enabled
        assertTrue(tracker.shouldPlayVoice(trackingId = 8, outcome = SessionOutcome.DUPLICATE, elapsedMs = 4_000L))
    }

    @Test
    fun `leaving frame clears tracking session after debounce`() {
        val tracker = ContinuousFaceSessionTracker(noFaceClearDelayMs = 350L)
        tracker.recordOutcome(trackingId = 5, outcome = SessionOutcome.SUCCESS, elapsedMs = 1_000L)

        // Brief single missed frame doesn't drop session
        assertFalse(tracker.onNoFace(1_200L))
        // Sustained empty frames clear session
        assertTrue(tracker.onNoFace(1_600L))

        // Next arrival (even same trackingId reused) proceeds immediately
        val decision = tracker.evaluateFaceFrame(trackingId = 5, elapsedMs = 1_700L)
        assertTrue(decision is FrameTrackingDecision.Proceed)
        assertFalse((decision as FrameTrackingDecision.Proceed).isNewPersonInterrupt)
    }

    @Test
    fun `consecutive no match guard absorbs single noisy frame and resets on person change or match`() {
        val tracker = ContinuousFaceSessionTracker()

        // First NoMatch on tracked person 42 -> absorbed (gives immediate retry without red flash)
        assertFalse(tracker.shouldReportNoMatch(trackingId = 42, requiredAttempts = 2))
        // Second consecutive NoMatch on same person 42 -> surfaces Unknown Face
        assertTrue(tracker.shouldReportNoMatch(trackingId = 42, requiredAttempts = 2))

        // Different person 43 enters -> resets streak
        assertFalse(tracker.shouldReportNoMatch(trackingId = 43, requiredAttempts = 2))

        // Recording a Matched outcome clears streak for person 43
        tracker.recordOutcome(trackingId = 43, outcome = SessionOutcome.SUCCESS, elapsedMs = 2_000L)
        assertFalse(tracker.shouldReportNoMatch(trackingId = 43, requiredAttempts = 2))
    }

    @Test
    fun `camera face approaching after non-camera fingerprint punch interrupts hold immediately`() {
        val tracker = ContinuousFaceSessionTracker(successHoldMs = 3_000L)

        // USB fingerprint punch completes with trackingId = null at t = 1000
        tracker.recordOutcome(trackingId = null, outcome = SessionOutcome.SUCCESS, elapsedMs = 1_000L)

        // New person approaches camera at t = 1400 -> immediately interrupts the 3s hold
        val decision = tracker.evaluateFaceFrame(trackingId = 9, elapsedMs = 1_400L)
        assertTrue(decision is FrameTrackingDecision.Proceed)
        assertTrue((decision as FrameTrackingDecision.Proceed).isNewPersonInterrupt)
    }

    @Test
    fun `custom holdDurationMs keeps stationary success banner visible full configured time`() {
        val tracker = ContinuousFaceSessionTracker(successHoldMs = 1_200L)
        tracker.recordOutcome(
            trackingId = 12,
            outcome = SessionOutcome.SUCCESS,
            elapsedMs = 1_000L,
            holdDurationMs = 4_000L
        )

        // Still held at 3.5s elapsed (well past default 1.2s)
        assertTrue(tracker.evaluateFaceFrame(trackingId = 12, elapsedMs = 4_500L) is FrameTrackingDecision.HoldCurrentOutcome)

        // Proceeds once full 4s hold elapses
        assertTrue(tracker.evaluateFaceFrame(trackingId = 12, elapsedMs = 5_000L) is FrameTrackingDecision.Proceed)

        // Different person interrupts immediately even within custom 4s hold
        tracker.recordOutcome(
            trackingId = 12,
            outcome = SessionOutcome.SUCCESS,
            elapsedMs = 6_000L,
            holdDurationMs = 4_000L
        )
        val interrupt = tracker.evaluateFaceFrame(trackingId = 13, elapsedMs = 6_500L)
        assertTrue(interrupt is FrameTrackingDecision.Proceed)
        assertTrue((interrupt as FrameTrackingDecision.Proceed).isNewPersonInterrupt)
    }

    @Test
    fun `isHoldingOutcome reports active hold without mutating state and releases for new person`() {
        val tracker = ContinuousFaceSessionTracker(successHoldMs = 1_200L)
        assertFalse(tracker.isHoldingOutcome(trackingId = 20, elapsedMs = 1_000L))

        tracker.recordOutcome(trackingId = 20, outcome = SessionOutcome.SUCCESS, elapsedMs = 1_000L, holdDurationMs = 2_000L)
        assertTrue(tracker.isHoldingOutcome(trackingId = 20, elapsedMs = 1_500L))
        assertFalse(tracker.isHoldingOutcome(trackingId = 21, elapsedMs = 1_500L))
        assertFalse(tracker.isHoldingOutcome(trackingId = 20, elapsedMs = 3_100L))
    }
}
