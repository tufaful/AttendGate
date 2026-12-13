package com.example.core.biometric

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max

data class CanonicalFaceTransform(
    val centerX: Float,
    val centerY: Float,
    val cropSidePx: Float,
    val straightenDegrees: Float
)

/**
 * Pure geometry calculator for canonical eye-aligned 1:1 square face crops.
 * Ensures identical framing, scale, and horizontal eye leveling across both
 * enrollment and live terminal verification without rotated black corner artifacts.
 */
object FaceCropAlignment {
    fun computeTransform(
        boxLeft: Float,
        boxTop: Float,
        boxRight: Float,
        boxBottom: Float,
        leftEyeX: Float?,
        leftEyeY: Float?,
        rightEyeX: Float?,
        rightEyeY: Float?,
        fallbackRollDegrees: Float
    ): CanonicalFaceTransform {
        val boxW = (boxRight - boxLeft).coerceAtLeast(16f)
        val boxH = (boxBottom - boxTop).coerceAtLeast(16f)
        val boxCx = (boxLeft + boxRight) * 0.5f
        val boxCy = (boxTop + boxBottom) * 0.5f

        if (leftEyeX != null && leftEyeY != null && rightEyeX != null && rightEyeY != null) {
            // Order eyes left-to-right in image coordinates so angle stays in [-90, +90].
            val (p1x, p1y, p2x, p2y) = if (leftEyeX <= rightEyeX) {
                Quad(leftEyeX, leftEyeY, rightEyeX, rightEyeY)
            } else {
                Quad(rightEyeX, rightEyeY, leftEyeX, leftEyeY)
            }
            val dx = p2x - p1x
            val dy = p2y - p1y
            val eyeDist = hypot(dx, dy)
            if (eyeDist >= max(8f, boxW * 0.14f)) {
                val eyeAngleDeg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
                    .coerceIn(-40f, 40f)
                val eyeMidX = (p1x + p2x) * 0.5f
                val eyeMidY = (p1y + p2y) * 0.5f
                // Shift center downward along the face's vertical axis so eyes sit in upper ~37% of the square.
                val rad = Math.toRadians(eyeAngleDeg.toDouble())
                val downShift = eyeDist * 0.36f
                val cx = eyeMidX - (kotlin.math.sin(rad) * downShift).toFloat()
                val cy = eyeMidY + (kotlin.math.cos(rad) * downShift).toFloat()
                val side = max(eyeDist * 2.75f, max(boxW, boxH) * 1.15f)
                return CanonicalFaceTransform(
                    centerX = cx,
                    centerY = cy,
                    cropSidePx = side,
                    straightenDegrees = -eyeAngleDeg
                )
            }
        }

        val roll = if (abs(fallbackRollDegrees) <= 40f) fallbackRollDegrees else 0f
        return CanonicalFaceTransform(
            centerX = boxCx,
            centerY = boxCy,
            cropSidePx = max(boxW, boxH) * 1.22f,
            straightenDegrees = roll
        )
    }

    private data class Quad(val a: Float, val b: Float, val c: Float, val d: Float)
}
