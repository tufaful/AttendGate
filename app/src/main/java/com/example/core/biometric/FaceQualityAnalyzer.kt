package com.example.core.biometric

import android.graphics.Bitmap
import kotlin.math.abs

data class QualityThresholds(
    val minWidthRatio: Float = 0.20f,
    val maxWidthRatio: Float = 0.80f,
    val maxCenterOffset: Float = 0.25f,
    val maxYawDegrees: Float = 20f,
    val maxPitchDegrees: Float = 18f,
    val maxRollDegrees: Float = 18f,
    val minMeanLuma: Float = 18f,
    val maxMeanLuma: Float = 250f,
    val minSharpness: Float = 9f
)

object FaceQualityAnalyzer {
    fun evaluateGeometry(
        faceCount: Int,
        normalizedBox: android.graphics.RectF?,
        headEulerAngleX: Float,
        headEulerAngleY: Float,
        headEulerAngleZ: Float,
        thresholds: QualityThresholds = QualityThresholds()
    ): QualityIssue? {
        if (faceCount == 0 || normalizedBox == null) {
            return QualityIssue.NO_FACE
        }
        if (faceCount > 1) {
            return QualityIssue.MULTIPLE_FACES
        }
        val widthRatio = normalizedBox.width()
        if (widthRatio < thresholds.minWidthRatio) {
            return QualityIssue.TOO_FAR
        }
        if (widthRatio > thresholds.maxWidthRatio) {
            return QualityIssue.TOO_CLOSE
        }
        val offsetX = abs(normalizedBox.centerX() - 0.5f)
        val offsetY = abs(normalizedBox.centerY() - 0.48f)
        if (offsetX > thresholds.maxCenterOffset || offsetY > thresholds.maxCenterOffset) {
            return QualityIssue.OFF_CENTER
        }
        if (abs(headEulerAngleY) > thresholds.maxYawDegrees ||
            abs(headEulerAngleX) > thresholds.maxPitchDegrees ||
            abs(headEulerAngleZ) > thresholds.maxRollDegrees
        ) {
            return QualityIssue.BAD_POSE
        }
        return null
    }

    fun evaluate(observation: FaceObservation, thresholds: QualityThresholds = QualityThresholds()): FaceQualityResult {
        val geometricIssue = evaluateGeometry(
            faceCount = observation.faceCount,
            normalizedBox = observation.normalizedBox,
            headEulerAngleX = observation.headEulerAngleX,
            headEulerAngleY = observation.headEulerAngleY,
            headEulerAngleZ = observation.headEulerAngleZ,
            thresholds = thresholds
        )
        if (geometricIssue != null) {
            return FaceQualityResult.Rejected(geometricIssue)
        }
        if (observation.meanLuma < thresholds.minMeanLuma) {
            return FaceQualityResult.Rejected(QualityIssue.LOW_LIGHT)
        }
        if (observation.meanLuma > thresholds.maxMeanLuma) {
            return FaceQualityResult.Rejected(QualityIssue.OVEREXPOSED)
        }
        if (observation.sharpnessScore < thresholds.minSharpness) {
            return FaceQualityResult.Rejected(QualityIssue.BLURRY)
        }
        return FaceQualityResult.Acceptable(
            luma = observation.meanLuma,
            sharpness = observation.sharpnessScore,
            widthRatio = observation.normalizedBox!!.width()
        )
    }

    /**
     * Computes average Rec.601 luminance (0..255) and simplified Laplacian variance on a small
     * subsampled region of the cropped face bitmap for fast CPU execution.
     */
    fun measureLumaAndSharpness(bitmap: Bitmap): Pair<Float, Float> {
        val sampleW = 32
        val sampleH = 32
        val scaled = if (bitmap.width == sampleW && bitmap.height == sampleH) {
            bitmap
        } else {
            Bitmap.createScaledBitmap(bitmap, sampleW, sampleH, false)
        }
        val pixels = IntArray(sampleW * sampleH)
        scaled.getPixels(pixels, 0, sampleW, 0, 0, sampleW, sampleH)
        if (scaled !== bitmap) scaled.recycle()

        val luma = FloatArray(pixels.size)
        var sum = 0f
        for (i in pixels.indices) {
            val c = pixels[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            val y = 0.299f * r + 0.587f * g + 0.114f * b
            luma[i] = y
            sum += y
        }
        val meanLuma = sum / luma.size

        var lapSum = 0.0
        var lapSqSum = 0.0
        var count = 0
        for (y in 1 until sampleH - 1) {
            val row = y * sampleW
            for (x in 1 until sampleW - 1) {
                val center = luma[row + x]
                val lap = 4f * center -
                    luma[row + x - 1] -
                    luma[row + x + 1] -
                    luma[row - sampleW + x] -
                    luma[row + sampleW + x]
                lapSum += lap
                lapSqSum += lap * lap
                count++
            }
        }
        val meanLap = if (count > 0) lapSum / count else 0.0
        val variance = if (count > 0) (lapSqSum / count) - (meanLap * meanLap) else 0.0
        return meanLuma to variance.toFloat().coerceAtLeast(0f)
    }

    fun measureMeanLuma(bitmap: Bitmap): Float = measureLumaAndSharpness(bitmap).first
}
