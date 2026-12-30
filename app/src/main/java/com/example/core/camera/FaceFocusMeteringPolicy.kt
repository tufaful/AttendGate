package com.example.core.camera

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/**
 * Snapshot of the currently targeted face region in normalized preview coordinates [0f, 1f].
 */
data class FaceMeteringTarget(
    val centerX: Float,
    val centerY: Float,
    val width: Float,
    val height: Float
) {
    val area: Float get() = (width * height).coerceAtLeast(0.0001f)
    val pointSize: Float get() = max(width, height).coerceIn(MIN_POINT_SIZE, MAX_POINT_SIZE)

    companion object {
        const val MIN_POINT_SIZE = 0.14f
        const val MAX_POINT_SIZE = 0.36f
    }
}

/**
 * Pure policy governing when to trigger face-centered AF/AE/AWB metering on CameraX so that:
 * - Autofocus locks promptly onto a newly arriving person (even in a queue).
 * - Small head jitters do NOT repeatedly re-trigger AF and cause lens hunting / blur mid-scan.
 * - Significant movement or distance changes refresh focus smoothly after a short cooldown.
 * - Gentle periodic refresh keeps exposure and white balance accurate when ambient light shifts.
 */
object FaceFocusMeteringPolicy {
    const val MIN_RETRIGGER_MS = 1_100L
    const val PERIODIC_REFRESH_MS = 2_800L
    const val MIN_CENTER_SHIFT = 0.08f
    const val MIN_SIZE_CHANGE_RATIO = 0.22f
    const val CLEAR_DELAY_MS = 900L

    fun toTarget(left: Float, top: Float, right: Float, bottom: Float): FaceMeteringTarget {
        val clampedLeft = left.coerceIn(0f, 1f)
        val clampedTop = top.coerceIn(0f, 1f)
        val clampedRight = right.coerceIn(clampedLeft, 1f)
        val clampedBottom = bottom.coerceIn(clampedTop, 1f)
        val width = (clampedRight - clampedLeft).coerceAtLeast(0.01f)
        val height = (clampedBottom - clampedTop).coerceAtLeast(0.01f)
        val cx = ((clampedLeft + clampedRight) * 0.5f).coerceIn(0.08f, 0.92f)
        val cy = ((clampedTop + clampedBottom) * 0.5f).coerceIn(0.08f, 0.92f)
        return FaceMeteringTarget(centerX = cx, centerY = cy, width = width, height = height)
    }

    fun shouldTrigger(
        current: FaceMeteringTarget,
        lastTarget: FaceMeteringTarget?,
        elapsedSinceLastMs: Long
    ): Boolean {
        if (lastTarget == null) return true
        if (elapsedSinceLastMs < MIN_RETRIGGER_MS) return false
        if (elapsedSinceLastMs >= PERIODIC_REFRESH_MS) return true

        val centerShift = hypot(
            (current.centerX - lastTarget.centerX).toDouble(),
            (current.centerY - lastTarget.centerY).toDouble()
        ).toFloat()
        if (centerShift >= MIN_CENTER_SHIFT) return true

        val sizeChangeRatio = abs(current.area - lastTarget.area) / lastTarget.area
        return sizeChangeRatio >= MIN_SIZE_CHANGE_RATIO
    }

    /**
     * Resolves which CameraX FocusMeteringAction bitmask flags to request.
     */
    fun computeFlags(
        autoFocusFlag: Int,
        autoExposureFlag: Int,
        autoWhiteBalanceFlag: Int,
        includeAf: Boolean,
        includeAeAwb: Boolean
    ): Int {
        var flags = 0
        if (includeAf) flags = flags or autoFocusFlag
        if (includeAeAwb) flags = flags or autoExposureFlag or autoWhiteBalanceFlag
        return flags
    }
}
