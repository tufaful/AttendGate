package com.example.core.biometric

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.sqrt

data class AntiSpoofSignals(
    val liveScore: Float,
    val moireEnergy: Float,
    val glareRatio: Float,
    val borderEdgeStrength: Float,
    val textureStd: Float,
    val reason: String
)

/**
 * Signal-based built-in passive anti-spoofing screening (no hardcoded ML weights).
 * Evaluates four physical presentation-attack indicators on the aligned face crop:
 * 1. High-frequency moiré / alternating subpixel grid energy typical of phone/laptop screens.
 * 2. Specular screen/photo glare (clipped saturated highlights with flat color).
 * 3. Sharp unnatural inner-frame rectangular borders (printed photo / bezel edge).
 * 4. Flat or low-microtexture variance characteristic of defocused reprints.
 */
object AntiSpoofAnalyzer {
    private const val SAMPLE_SIZE = 96

    fun analyzeBitmap(bitmap: Bitmap, sensitivity: Float = 0.55f): AntiSpoofSignals {
        if (bitmap.isRecycled || bitmap.width < 32 || bitmap.height < 32) {
            return AntiSpoofSignals(
                liveScore = 0.65f,
                moireEnergy = 0f,
                glareRatio = 0f,
                borderEdgeStrength = 0f,
                textureStd = 0f,
                reason = "INSUFFICIENT_IMAGE"
            )
        }
        val scaled = if (bitmap.width == SAMPLE_SIZE && bitmap.height == SAMPLE_SIZE) {
            bitmap
        } else {
            Bitmap.createScaledBitmap(bitmap, SAMPLE_SIZE, SAMPLE_SIZE, true)
        }
        val pixels = IntArray(SAMPLE_SIZE * SAMPLE_SIZE)
        scaled.getPixels(pixels, 0, SAMPLE_SIZE, 0, 0, SAMPLE_SIZE, SAMPLE_SIZE)
        if (scaled !== bitmap) scaled.recycle()
        return analyzePixels(pixels, SAMPLE_SIZE, SAMPLE_SIZE, sensitivity)
    }

    /**
     * Pure-pixel anti-spoof screening safe for direct JVM unit testing.
     */
    fun analyzePixels(
        pixels: IntArray,
        width: Int,
        height: Int,
        sensitivity: Float = 0.55f
    ): AntiSpoofSignals {
        if (width < 24 || height < 24 || pixels.size < width * height) {
            return AntiSpoofSignals(0.65f, 0f, 0f, 0f, 0f, "INSUFFICIENT_IMAGE")
        }

        val luma = FloatArray(width * height)
        var glareCount = 0
        var sumLuma = 0.0
        var sumLumaSq = 0.0
        val innerX0 = (width * 0.14f).toInt()
        val innerX1 = (width * 0.86f).toInt()
        val innerY0 = (height * 0.14f).toInt()
        val innerY1 = (height * 0.86f).toInt()
        var innerCount = 0

        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                val c = pixels[row + x]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                val yVal = 0.299f * r + 0.587f * g + 0.114f * b
                luma[row + x] = yVal
                if (x in innerX0 until innerX1 && y in innerY0 until innerY1) {
                    sumLuma += yVal
                    sumLumaSq += yVal * yVal
                    // Specular display glare / glossy photo reflection
                    val maxCh = maxOf(r, g, b)
                    val minCh = minOf(r, g, b)
                    if (maxCh >= 248 && (maxCh - minCh) <= 14) {
                        glareCount++
                    }
                    innerCount++
                }
            }
        }

        val meanLuma = if (innerCount > 0) sumLuma / innerCount else 0.0
        val lumaVar = if (innerCount > 0) ((sumLumaSq / innerCount) - meanLuma * meanLuma).coerceAtLeast(0.0) else 0.0
        val textureStd = sqrt(lumaVar).toFloat()
        val glareRatio = if (innerCount > 0) glareCount.toFloat() / innerCount else 0f

        // High-frequency alternating gradient reversal energy (detects pixel grid / moiré interference)
        var reversalSum = 0.0
        var moireSamples = 0
        for (y in innerY0 + 1 until innerY1 - 1) {
            val row = y * width
            for (x in innerX0 + 1 until innerX1 - 1) {
                val c = luma[row + x]
                val dx1 = c - luma[row + x - 1]
                val dx2 = luma[row + x + 1] - c
                val dy1 = c - luma[row - width + x]
                val dy2 = luma[row + width + x] - c
                // Screen moiré produces rapid sign-flipping high-frequency spikes.
                val hFlip = if (dx1 * dx2 < 0f) abs(dx1 - dx2) else 0f
                val vFlip = if (dy1 * dy2 < 0f) abs(dy1 - dy2) else 0f
                reversalSum += (hFlip + vFlip) * 0.5f
                moireSamples++
            }
        }
        val moireEnergy = if (moireSamples > 0) (reversalSum / moireSamples).toFloat() else 0f

        // Strong straight border cue around inner edge (phone bezel / printed card border)
        val borderEdgeStrength = measureStraightBorderStrength(luma, width, height)

        // Compute penalty based on physically grounded signal thresholds
        var penalty = 0f
        var primaryReason = "LIVE_VERIFIED"

        if (moireEnergy > 24f) {
            val p = ((moireEnergy - 24f) / 36f).coerceIn(0f, 0.55f)
            penalty += p
            if (p > 0.18f) primaryReason = "SCREEN_MOIRE_DETECTED"
        }
        if (glareRatio > 0.08f) {
            val p = ((glareRatio - 0.08f) / 0.20f).coerceIn(0f, 0.45f)
            penalty += p
            if (p > 0.18f) primaryReason = "SPECULAR_GLARE_DETECTED"
        }
        if (borderEdgeStrength > 34f) {
            val p = ((borderEdgeStrength - 34f) / 38f).coerceIn(0f, 0.40f)
            penalty += p
            if (p > 0.18f) primaryReason = "RECTANGULAR_BORDER_DETECTED"
        }
        if (textureStd < 13f) {
            val p = ((13f - textureStd) / 13f).coerceIn(0f, 0.55f)
            penalty += p
            if (p > 0.20f) primaryReason = "FLAT_TEXTURE_REPRINT"
        }

        // Sensitivity scales penalty gently around default 0.55f
        val sensScale = (sensitivity / 0.55f).coerceIn(0.55f, 1.55f)
        val liveScore = (1.0f - penalty * sensScale).coerceIn(0f, 1f)
        return AntiSpoofSignals(
            liveScore = liveScore,
            moireEnergy = moireEnergy,
            glareRatio = glareRatio,
            borderEdgeStrength = borderEdgeStrength,
            textureStd = textureStd,
            reason = if (liveScore >= thresholdForSensitivity(sensitivity)) "LIVE_VERIFIED" else primaryReason
        )
    }

    fun thresholdForSensitivity(sensitivity: Float): Float =
        sensitivity.coerceIn(0.25f, 0.90f)

    private fun measureStraightBorderStrength(luma: FloatArray, width: Int, height: Int): Float {
        // Sample along 4 strips near the outer margin [3%..10%] looking for persistent high step edges
        val xBands = intArrayOf((width * 0.05f).toInt(), (width * 0.08f).toInt(), (width * 0.92f).toInt(), (width * 0.95f).toInt())
        val yBands = intArrayOf((height * 0.05f).toInt(), (height * 0.08f).toInt(), (height * 0.92f).toInt(), (height * 0.95f).toInt())
        var maxLineEdge = 0f

        for (x in xBands) {
            var lineSum = 0f
            var count = 0
            for (y in (height * 0.18f).toInt() until (height * 0.82f).toInt()) {
                val left = luma[y * width + (x - 1).coerceAtLeast(0)]
                val right = luma[y * width + (x + 1).coerceAtMost(width - 1)]
                lineSum += abs(right - left)
                count++
            }
            if (count > 0) maxLineEdge = maxOf(maxLineEdge, lineSum / count)
        }
        for (y in yBands) {
            var lineSum = 0f
            var count = 0
            for (x in (width * 0.18f).toInt() until (width * 0.82f).toInt()) {
                val top = luma[(y - 1).coerceAtLeast(0) * width + x]
                val bot = luma[(y + 1).coerceAtMost(height - 1) * width + x]
                lineSum += abs(bot - top)
                count++
            }
            if (count > 0) maxLineEdge = maxOf(maxLineEdge, lineSum / count)
        }
        return maxLineEdge
    }
}
