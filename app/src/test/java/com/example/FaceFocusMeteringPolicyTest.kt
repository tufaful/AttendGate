package com.example

import com.example.core.camera.FaceFocusMeteringPolicy
import com.example.core.camera.FaceMeteringTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FaceFocusMeteringPolicyTest {

    @Test
    fun `first detected face always triggers focus and metering immediately`() {
        val target = FaceFocusMeteringPolicy.toTarget(0.30f, 0.25f, 0.54f, 0.55f)
        assertTrue(
            FaceFocusMeteringPolicy.shouldTrigger(
                current = target,
                lastTarget = null,
                elapsedSinceLastMs = 0L
            )
        )
        assertEquals(0.42f, target.centerX, 0.001f)
        assertEquals(0.40f, target.centerY, 0.001f)
        assertEquals(0.30f, target.pointSize, 0.001f)
    }

    @Test
    fun `small head jitter does not retrigger autofocus before periodic refresh`() {
        val initial = FaceFocusMeteringPolicy.toTarget(0.30f, 0.25f, 0.54f, 0.55f)
        val jittered = FaceFocusMeteringPolicy.toTarget(0.32f, 0.26f, 0.56f, 0.56f)

        assertFalse(
            FaceFocusMeteringPolicy.shouldTrigger(
                current = jittered,
                lastTarget = initial,
                elapsedSinceLastMs = 1_500L
            )
        )
    }

    @Test
    fun `significant movement or distance change retriggers after cooldown`() {
        val initial = FaceFocusMeteringPolicy.toTarget(0.30f, 0.25f, 0.54f, 0.55f)
        val moved = FaceFocusMeteringPolicy.toTarget(0.45f, 0.25f, 0.69f, 0.55f)
        val closer = FaceFocusMeteringPolicy.toTarget(0.24f, 0.20f, 0.60f, 0.60f)

        // Blocked inside cooldown even when moved significantly
        assertFalse(
            FaceFocusMeteringPolicy.shouldTrigger(
                current = moved,
                lastTarget = initial,
                elapsedSinceLastMs = 500L
            )
        )
        // Allowed once cooldown passes
        assertTrue(
            FaceFocusMeteringPolicy.shouldTrigger(
                current = moved,
                lastTarget = initial,
                elapsedSinceLastMs = FaceFocusMeteringPolicy.MIN_RETRIGGER_MS
            )
        )
        assertTrue(
            FaceFocusMeteringPolicy.shouldTrigger(
                current = closer,
                lastTarget = initial,
                elapsedSinceLastMs = FaceFocusMeteringPolicy.MIN_RETRIGGER_MS
            )
        )
    }

    @Test
    fun `periodic refresh triggers for steady face after refresh interval`() {
        val target = FaceFocusMeteringPolicy.toTarget(0.30f, 0.25f, 0.54f, 0.55f)
        assertTrue(
            FaceFocusMeteringPolicy.shouldTrigger(
                current = target,
                lastTarget = target,
                elapsedSinceLastMs = FaceFocusMeteringPolicy.PERIODIC_REFRESH_MS
            )
        )
    }

    @Test
    fun `metering point size stays safely clamped`() {
        val tiny = FaceFocusMeteringPolicy.toTarget(0.48f, 0.48f, 0.52f, 0.52f)
        val huge = FaceFocusMeteringPolicy.toTarget(0.0f, 0.0f, 0.9f, 0.9f)
        assertEquals(FaceMeteringTarget.MIN_POINT_SIZE, tiny.pointSize, 0.001f)
        assertEquals(FaceMeteringTarget.MAX_POINT_SIZE, huge.pointSize, 0.001f)
    }

    @Test
    fun `computeFlags composes AF AE AWB bits properly`() {
        val af = 1
        val ae = 2
        val awb = 4
        assertEquals(af or ae or awb, FaceFocusMeteringPolicy.computeFlags(af, ae, awb, includeAf = true, includeAeAwb = true))
        assertEquals(af, FaceFocusMeteringPolicy.computeFlags(af, ae, awb, includeAf = true, includeAeAwb = false))
        assertEquals(ae or awb, FaceFocusMeteringPolicy.computeFlags(af, ae, awb, includeAf = false, includeAeAwb = true))
        assertEquals(0, FaceFocusMeteringPolicy.computeFlags(af, ae, awb, includeAf = false, includeAeAwb = false))
    }
}
