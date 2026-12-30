package com.example.core.biometric

import android.graphics.Bitmap
import kotlin.math.abs

data class QualityThresholds(
    val minWidthRatio: Float = 0.16f,
    val maxWidthRatio: Float = 0.85f,
    val maxCenterOffset: Float = 0.28f,
    val maxYawDegrees: Float = 25f,
    val maxPitchDegrees: Float = 22f,
    val maxRollDegrees: Float = 22f,
    val minMeanLuma: Float = 14f,
    val maxMeanLuma: Float = 252f,
    val minSharpness: Float = 6.5f,
    val checkOcclusion: Boolean = true
)

object FaceQualityAnalyzer {
    const val SHARPNESS_SAMPLE_SIZE = 96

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
        if (thresholds.checkOcclusion && observation.occlusionDetected) {
            return FaceQualityResult.Rejected(QualityIssue.OCCLUDED_FACE)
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
     * Detects likely facial occlusion (surgical/cloth mask, hand covering nose/mouth, or very dark
     * sunglasses) using landmark completeness and conservative regional contrast cues.
     */
    fun detectOcclusion(
        bitmap: Bitmap?,
        landmarksPresent: Boolean,
        hasEyes: Boolean,
        hasNose: Boolean,
        hasMouth: Boolean,
        headEulerAngleY: Float
    ): Boolean {
        // Only apply strict landmark presence checks when the face is nearly frontal.
        if (abs(headEulerAngleY) <= 18f) {
            if (!hasEyes) return true
            if (landmarksPresent && (!hasNose && !hasMouth)) return true
        }
        if (bitmap == null || bitmap.isRecycled || bitmap.width < 48 || bitmap.height < 48) {
            return false
        }
        val size = 64
        val scaled = if (bitmap.width == size && bitmap.height == size) {
            bitmap
        } else {
            Bitmap.createScaledBitmap(bitmap, size, size, false)
        }
        val pixels = IntArray(size * size)
        scaled.getPixels(pixels, 0, size, 0, 0, size, size)
        if (scaled !== bitmap) scaled.recycle()

        return isOccludedFromPixels(pixels, size, size)
    }

    /**
     * Pure-pixel occlusion detector testable directly on JVM without Android bitmaps.
     */
    fun isOccludedFromPixels(pixels: IntArray, width: Int, height: Int): Boolean {
        if (width < 16 || height < 16 || pixels.size < width * height) return false

        // 1. Dark sunglasses heuristic: eye band dramatically darker than forehead/cheeks.
        val eyeStats = regionStats(pixels, width, (width * 0.20f).toInt(), (width * 0.80f).toInt(),
            (height * 0.34f).toInt(), (height * 0.48f).toInt())
        val cheekStats = regionStats(pixels, width, (width * 0.22f).toInt(), (width * 0.78f).toInt(),
            (height * 0.49f).toInt(), (height * 0.62f).toInt())
        if (cheekStats.meanLuma > 85f && eyeStats.meanLuma < 32f && eyeStats.meanLuma / cheekStats.meanLuma < 0.36f) {
            return true
        }

        // 2. Mask/cloth heuristic: lower face has unusually strong uniform cyan/blue/white/dark block
        //    with very low luminance variation relative to mid-face skin.
        val lowerStats = regionStats(pixels, width, (width * 0.24f).toInt(), (width * 0.76f).toInt(),
            (height * 0.64f).toInt(), (height * 0.88f).toInt())
        val strongBlueTealMask = lowerStats.meanB - lowerStats.meanR > 38f && lowerStats.lumaStd < 22f
        val flatSolidCover = cheekStats.meanLuma > 60f &&
            lowerStats.lumaStd < 7.5f &&
            abs(lowerStats.meanLuma - cheekStats.meanLuma) > 35f &&
            abs(lowerStats.meanR - cheekStats.meanR) > 28f
        return strongBlueTealMask || flatSolidCover
    }

    private data class RegionStats(
        val meanLuma: Float,
        val lumaStd: Float,
        val meanR: Float,
        val meanG: Float,
        val meanB: Float
    )

    private fun regionStats(
        pixels: IntArray,
        stride: Int,
        x0: Int,
        x1: Int,
        y0: Int,
        y1: Int
    ): RegionStats {
        var sumY = 0.0
        var sumYSq = 0.0
        var sumR = 0.0
        var sumG = 0.0
        var sumB = 0.0
        var n = 0
        for (y in y0 until y1) {
            val row = y * stride
            for (x in x0 until x1) {
                val c = pixels[row + x]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                val luma = 0.299 * r + 0.587 * g + 0.114 * b
                sumY += luma
                sumYSq += luma * luma
                sumR += r
                sumG += g
                sumB += b
                n++
            }
        }
        if (n == 0) return RegionStats(0f, 0f, 0f, 0f, 0f)
        val meanY = sumY / n
        val varY = ((sumYSq / n) - meanY * meanY).coerceAtLeast(0.0)
        return RegionStats(
            meanLuma = meanY.toFloat(),
            lumaStd = kotlin.math.sqrt(varY).toFloat(),
            meanR = (sumR / n).toFloat(),
            meanG = (sumG / n).toFloat(),
            meanB = (sumB / n).toFloat()
        )
    }

    /**
     * Computes average Rec.601 luminance (0..255) and Laplacian variance on a 96x96 central
     * region of the aligned face crop (excluding 10% outer border background) for sharper
     * motion-blur rejection while remaining fast on mobile CPUs.
     */
    fun measureLumaAndSharpness(bitmap: Bitmap): Pair<Float, Float> {
        val sampleW = SHARPNESS_SAMPLE_SIZE
        val sampleH = SHARPNESS_SAMPLE_SIZE
        val scaled = if (bitmap.width == sampleW && bitmap.height == sampleH) {
            bitmap
        } else {
            Bitmap.createScaledBitmap(bitmap, sampleW, sampleH, true)
        }
        val pixels = IntArray(sampleW * sampleH)
        scaled.getPixels(pixels, 0, sampleW, 0, 0, sampleW, sampleH)
        if (scaled !== bitmap) scaled.recycle()
        return computeLumaAndSharpnessFromPixels(pixels, sampleW, sampleH)
    }

    /**
     * Pure-pixel 96x96 core-region luminance and Laplacian variance calculation (JVM-testable).
     */
    fun computeLumaAndSharpnessFromPixels(
        pixels: IntArray,
        sampleW: Int,
        sampleH: Int
    ): Pair<Float, Float> {
        val luma = FloatArray(sampleW * sampleH)
        var sum = 0f
        for (i in luma.indices) {
            val c = pixels[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            val y = 0.299f * r + 0.587f * g + 0.114f * b
            luma[i] = y
            sum += y
        }
        val meanLuma = if (luma.isNotEmpty()) sum / luma.size else 0f

        val startX = (sampleW * 0.10f).toInt().coerceAtLeast(1)
        val endX = (sampleW * 0.90f).toInt().coerceAtMost(sampleW - 1)
        val startY = (sampleH * 0.10f).toInt().coerceAtLeast(1)
        val endY = (sampleH * 0.90f).toInt().coerceAtMost(sampleH - 1)

        var lapSum = 0.0
        var lapSqSum = 0.0
        var count = 0
        for (y in startY until endY) {
            val row = y * sampleW
            for (x in startX until endX) {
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
