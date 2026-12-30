package com.example.core.biometric

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sqrt

data class CanonicalFaceTransform(
    val centerX: Float,
    val centerY: Float,
    val cropSidePx: Float,
    val straightenDegrees: Float
)

/**
 * Clamped source-space crop rectangle for context-sensitive anti-spoofing models
 * (e.g. MiniFASNetV2 / Silent-Face requiring a 2.7x face-centered region).
 */
data class ContextCropRect(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val width: Int get() = (right - left + 1).coerceAtLeast(1)
    val height: Int get() = (bottom - top + 1).coerceAtLeast(1)
}

/**
 * 3x3 affine similarity matrix in row-major order compatible with Android `Matrix.setValues`.
 */
data class SimilarityTransform2D(
    val values: FloatArray,
    val scale: Float,
    val rotationDegrees: Float,
    val meanReprojectionErrorPx: Float
) {
    fun mapPoint(x: Float, y: Float): Pair<Float, Float> {
        val mx = values[0] * x + values[1] * y + values[2]
        val my = values[3] * x + values[4] * y + values[5]
        return mx to my
    }

    override fun equals(other: Any?): Boolean =
        other is SimilarityTransform2D && values.contentEquals(other.values)

    override fun hashCode(): Int = values.contentHashCode()
}

/**
 * Pure geometry calculator for canonical eye-aligned 1:1 square face crops.
 * Supports 5-point Umeyama similarity alignment (2 eyes, nose base, 2 mouth corners)
 * with automatic fallback to 2-point eye leveling when landmarks are missing or degenerate.
 */
object FaceCropAlignment {
    // Normalized canonical 5-point template preserving ArcFace facial geometry ratios
    // while keeping comfortable forehead/chin headroom for FaceNet & ArcFace models.
    private val CANONICAL_5 = arrayOf(
        0.350f to 0.400f, // image-left eye
        0.650f to 0.400f, // image-right eye
        0.500f to 0.571f, // nose base
        0.376f to 0.746f, // image-left mouth corner
        0.624f to 0.746f  // image-right mouth corner
    )

    /**
     * Computes a 5-point similarity transform mapping [landmarks] in upright source image
     * coordinates directly to an [outSize] x [outSize] canonical square crop.
     *
     * Returns null if landmarks are degenerate or imply an extreme/non-frontal distortion,
     * allowing callers to fall back cleanly to [computeTransform].
     */
    fun computeSimilarityTransform5Point(
        landmarks: FaceLandmark5,
        outSize: Int,
        maxRotationDegrees: Float = 42f
    ): SimilarityTransform2D? {
        if (outSize < 32) return null

        // Order eyes and mouth corners left-to-right in image X coordinates so mirrored
        // front-camera frames never trigger an upside-down 180-degree alignment.
        val (leX, leY, reX, reY) = if (landmarks.leftEyeX <= landmarks.rightEyeX) {
            Quad(landmarks.leftEyeX, landmarks.leftEyeY, landmarks.rightEyeX, landmarks.rightEyeY)
        } else {
            Quad(landmarks.rightEyeX, landmarks.rightEyeY, landmarks.leftEyeX, landmarks.leftEyeY)
        }
        val (lmX, lmY, rmX, rmY) = if (landmarks.mouthLeftX <= landmarks.mouthRightX) {
            Quad(landmarks.mouthLeftX, landmarks.mouthLeftY, landmarks.mouthRightX, landmarks.mouthRightY)
        } else {
            Quad(landmarks.mouthRightX, landmarks.mouthRightY, landmarks.mouthLeftX, landmarks.mouthLeftY)
        }

        val eyeDist = hypot(reX - leX, reY - leY)
        if (eyeDist < 8f) return null

        val src = arrayOf(
            leX to leY,
            reX to reY,
            landmarks.noseBaseX to landmarks.noseBaseY,
            lmX to lmY,
            rmX to rmY
        )
        val dst = Array(5) { i ->
            (CANONICAL_5[i].first * outSize) to (CANONICAL_5[i].second * outSize)
        }

        var smx = 0.0
        var smy = 0.0
        var dmx = 0.0
        var dmy = 0.0
        for (i in 0 until 5) {
            smx += src[i].first
            smy += src[i].second
            dmx += dst[i].first
            dmy += dst[i].second
        }
        smx /= 5.0
        smy /= 5.0
        dmx /= 5.0
        dmy /= 5.0

        var srcVar = 0.0
        var a = 0.0
        var b = 0.0
        for (i in 0 until 5) {
            val psx = src[i].first - smx
            val psy = src[i].second - smy
            val pdx = dst[i].first - dmx
            val pdy = dst[i].second - dmy
            srcVar += psx * psx + psy * psy
            a += pdx * psx + pdy * psy
            b += pdy * psx - pdx * psy
        }
        srcVar /= 5.0
        a /= 5.0
        b /= 5.0

        if (srcVar < 1e-3) return null
        val r = sqrt(a * a + b * b)
        if (r < 1e-6) return null

        val cosT = a / r
        val sinT = b / r
        val scale = r / srcVar
        val rotDeg = Math.toDegrees(atan2(sinT, cosT)).toFloat()
        if (!scale.isFinite() || scale <= 0.01 || abs(rotDeg) > maxRotationDegrees) {
            return null
        }

        val tx = (dmx - scale * (cosT * smx - sinT * smy)).toFloat()
        val ty = (dmy - scale * (sinT * smx + cosT * smy)).toFloat()
        val m00 = (scale * cosT).toFloat()
        val m01 = (-scale * sinT).toFloat()
        val m10 = (scale * sinT).toFloat()
        val m11 = (scale * cosT).toFloat()

        var errorSum = 0.0
        for (i in 0 until 5) {
            val px = m00 * src[i].first + m01 * src[i].second + tx
            val py = m10 * src[i].first + m11 * src[i].second + ty
            errorSum += hypot((px - dst[i].first).toDouble(), (py - dst[i].second).toDouble())
        }
        val meanErr = (errorSum / 5.0).toFloat()
        // Reject wildly inconsistent landmark fits (e.g., heavily occluded or distorted profile).
        if (!meanErr.isFinite() || meanErr > outSize * 0.22f) return null

        // Verify mouth stays below eyes after alignment.
        val mappedEyeMidY = (m10 * ((leX + reX) * 0.5f) + m11 * ((leY + reY) * 0.5f) + ty)
        val mappedMouthMidY = (m10 * ((lmX + rmX) * 0.5f) + m11 * ((lmY + rmY) * 0.5f) + ty)
        if (mappedMouthMidY <= mappedEyeMidY) return null

        return SimilarityTransform2D(
            values = floatArrayOf(m00, m01, tx, m10, m11, ty, 0f, 0f, 1f),
            scale = scale.toFloat(),
            rotationDegrees = rotDeg,
            meanReprojectionErrorPx = meanErr
        )
    }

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

    /**
     * Computes a Minivision-compatible context crop rectangle scaled by [scale] (default 2.7x)
     * around the face bounding box center, shifting/clamping inward inside `[0..imageWidth-1]`
     * and `[0..imageHeight-1]` so spoofing cues (phone bezels, paper edges) are preserved.
     */
    fun computeContextCropRect(
        boxLeft: Float,
        boxTop: Float,
        boxRight: Float,
        boxBottom: Float,
        imageWidth: Int,
        imageHeight: Int,
        scale: Float = 2.7f
    ): ContextCropRect {
        val safeW = imageWidth.coerceAtLeast(1)
        val safeH = imageHeight.coerceAtLeast(1)
        val maxX = (safeW - 1).toFloat()
        val maxY = (safeH - 1).toFloat()

        val boxW = (boxRight - boxLeft).coerceAtLeast(1f)
        val boxH = (boxBottom - boxTop).coerceAtLeast(1f)
        val effectiveScale = minOf(maxY / boxH, minOf(maxX / boxW, scale.coerceAtLeast(1f)))

        val newWidth = boxW * effectiveScale
        val newHeight = boxH * effectiveScale
        val centerX = boxLeft + boxW * 0.5f
        val centerY = boxTop + boxH * 0.5f

        var leftTopX = centerX - newWidth * 0.5f
        var leftTopY = centerY - newHeight * 0.5f
        var rightBottomX = centerX + newWidth * 0.5f
        var rightBottomY = centerY + newHeight * 0.5f

        if (leftTopX < 0f) {
            rightBottomX -= leftTopX
            leftTopX = 0f
        }
        if (leftTopY < 0f) {
            rightBottomY -= leftTopY
            leftTopY = 0f
        }
        if (rightBottomX > maxX) {
            leftTopX -= (rightBottomX - maxX)
            rightBottomX = maxX
        }
        if (rightBottomY > maxY) {
            leftTopY -= (rightBottomY - maxY)
            rightBottomY = maxY
        }

        val l = leftTopX.toInt().coerceIn(0, safeW - 1)
        val t = leftTopY.toInt().coerceIn(0, safeH - 1)
        val r = rightBottomX.toInt().coerceIn(l, safeW - 1)
        val b = rightBottomY.toInt().coerceIn(t, safeH - 1)
        return ContextCropRect(left = l, top = t, right = r, bottom = b)
    }

    /**
     * Computes a square context crop centered on the face at the full target [scale] (default 2.7x)
     * without shrinking the scale when the face approaches a frame boundary or sits close to the lens.
     * Callers draw onto a neutral mid-gray canvas so out-of-bounds margins stay harmless to PAD models.
     */
    fun computePaddedContextSquareCropRect(
        boxLeft: Float,
        boxTop: Float,
        boxRight: Float,
        boxBottom: Float,
        scale: Float = 2.7f
    ): ContextCropRect {
        val boxW = (boxRight - boxLeft).coerceAtLeast(16f)
        val boxH = (boxBottom - boxTop).coerceAtLeast(16f)
        val side = max(boxW, boxH) * scale.coerceAtLeast(1f)
        val centerX = (boxLeft + boxRight) * 0.5f
        val centerY = (boxTop + boxBottom) * 0.5f
        val half = side * 0.5f
        val l = (centerX - half).toInt()
        val t = (centerY - half).toInt()
        val r = (centerX + half).toInt().coerceAtLeast(l + 1)
        val b = (centerY + half).toInt().coerceAtLeast(t + 1)
        return ContextCropRect(left = l, top = t, right = r, bottom = b)
    }

    private data class Quad(val a: Float, val b: Float, val c: Float, val d: Float)
}
