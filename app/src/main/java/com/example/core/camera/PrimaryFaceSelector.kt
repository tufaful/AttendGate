package com.example.core.camera

import kotlin.math.abs
import kotlin.math.hypot

/**
 * Normalized bounding-box representation of a detected face for queue prioritization.
 */
data class FaceCandidate(
    val index: Int,
    val trackingId: Int?,
    val normLeft: Float,
    val normTop: Float,
    val normRight: Float,
    val normBottom: Float
) {
    val width: Float get() = (normRight - normLeft).coerceAtLeast(0f)
    val height: Float get() = (normBottom - normTop).coerceAtLeast(0f)
    val area: Float get() = width * height
    val centerX: Float get() = (normLeft + normRight) * 0.5f
    val centerY: Float get() = (normTop + normBottom) * 0.5f
}

sealed interface PrimaryFaceSelection {
    data class Selected(val index: Int) : PrimaryFaceSelection
    data object AmbiguousSideBySide : PrimaryFaceSelection
    data object None : PrimaryFaceSelection
}

/**
 * Pure JVM-testable selector that picks the closest, most-centered person standing at the front
 * of a queue while ignoring smaller faces behind them and keeping sticky focus on the active user.
 */
object PrimaryFaceSelector {
    const val DEFAULT_BACKGROUND_IGNORE_RATIO = 0.50f
    const val DEFAULT_EQUAL_SIZE_RATIO = 0.85f
    private const val WEIGHT_AREA = 0.70f
    private const val WEIGHT_CENTER = 0.30f
    private const val AMBIGUOUS_SCORE_DELTA = 0.08f
    private const val MAX_CENTER_DIST = 0.71f
    private const val TARGET_CENTER_X = 0.50f
    private const val TARGET_CENTER_Y = 0.48f

    fun select(
        candidates: List<FaceCandidate>,
        stickyTrackingId: Int?,
        backgroundIgnoreRatio: Float = DEFAULT_BACKGROUND_IGNORE_RATIO,
        blockEqualSideBySide: Boolean = true
    ): PrimaryFaceSelection {
        if (candidates.isEmpty()) return PrimaryFaceSelection.None
        if (candidates.size == 1) return PrimaryFaceSelection.Selected(candidates[0].index)

        val maxArea = candidates.maxOf { it.area }
        if (maxArea <= 0f) return PrimaryFaceSelection.Selected(candidates[0].index)

        val minForegroundArea = maxArea * backgroundIgnoreRatio.coerceIn(0.10f, 0.95f)
        val foreground = candidates.filter { it.area > minForegroundArea }
        if (foreground.isEmpty()) return PrimaryFaceSelection.Selected(candidates[0].index)
        if (foreground.size == 1) return PrimaryFaceSelection.Selected(foreground[0].index)

        // Keep sticky focus on the currently scanned person as long as they remain in the foreground.
        if (stickyTrackingId != null) {
            val stickyMatch = foreground.firstOrNull { it.trackingId == stickyTrackingId }
            if (stickyMatch != null) {
                return PrimaryFaceSelection.Selected(stickyMatch.index)
            }
        }

        val scored = foreground
            .map { candidate ->
                val areaNorm = (candidate.area / maxArea).coerceIn(0f, 1f)
                val centerDist = hypot(
                    candidate.centerX - TARGET_CENTER_X,
                    candidate.centerY - TARGET_CENTER_Y
                )
                val centerNorm = (1f - (centerDist / MAX_CENTER_DIST)).coerceIn(0f, 1f)
                val score = WEIGHT_AREA * areaNorm + WEIGHT_CENTER * centerNorm
                candidate to score
            }
            .sortedByDescending { it.second }

        val (best, bestScore) = scored[0]
        val (runnerUp, runnerUpScore) = scored[1]

        if (blockEqualSideBySide &&
            runnerUp.area >= best.area * DEFAULT_EQUAL_SIZE_RATIO &&
            abs(bestScore - runnerUpScore) <= AMBIGUOUS_SCORE_DELTA
        ) {
            return PrimaryFaceSelection.AmbiguousSideBySide
        }

        return PrimaryFaceSelection.Selected(best.index)
    }
}
