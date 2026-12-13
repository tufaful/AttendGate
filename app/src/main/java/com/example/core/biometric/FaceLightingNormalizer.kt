package com.example.core.biometric

import android.graphics.Bitmap
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Environment-agnostic photometric normalizer for biometric face images.
 *
 * Designed to keep both ML Kit detection and TFLite face embeddings stable across dark rooms,
 * harsh direct sunlight, strong backlighting, and uneven side shadows:
 * 1. Computes central facial luminance percentiles (p05, median, p95) ignoring outer background corners.
 * 2. Applies luminance-preserving adaptive gamma correction toward mid-tone (~126) and soft
 *    regional shadow/highlight balancing via a 3x3 illumination grid.
 * 3. Preserves RGB hue ratios so skin tones stay natural without clipping.
 */
object FaceLightingNormalizer {

    fun normalizeBitmap(source: Bitmap): Bitmap {
        val w = source.width
        val h = source.height
        if (w <= 0 || h <= 0) return source
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)
        normalizePixels(pixels, w, h)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out
    }

    /**
     * Fast brightness/contrast lift for upright camera frames when primary ML Kit detection
     * misses a face in dark or strongly backlit rooms.
     */
    fun enhanceFrameForDetection(source: Bitmap): Bitmap {
        val w = source.width
        val h = source.height
        if (w <= 0 || h <= 0) return source
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)

        val hist = IntArray(256)
        var sampled = 0
        val step = 2
        for (y in 0 until h step step) {
            val row = y * w
            for (x in 0 until w step step) {
                val c = pixels[row + x]
                val yLuma = (((c shr 16) and 0xFF) * 77 + ((c shr 8) and 0xFF) * 150 + (c and 0xFF) * 29) shr 8
                hist[yLuma.coerceIn(0, 255)]++
                sampled++
            }
        }
        if (sampled == 0) return source
        val p02 = percentileFromHist(hist, sampled, 0.02f).toFloat()
        val p50 = percentileFromHist(hist, sampled, 0.50f).toFloat()
        val p98 = percentileFromHist(hist, sampled, 0.98f).toFloat()
        val range = (p98 - p02).coerceAtLeast(18f)
        val gamma = computeGamma(p50, targetLuma = 128f, minGamma = 0.38f, maxGamma = 1.65f)

        val lut = FloatArray(256) { v ->
            val stretched = ((v - p02) / range).coerceIn(0f, 1f)
            (stretched.toDouble().pow(gamma.toDouble()).toFloat() * 255f).coerceIn(0f, 255f)
        }
        for (i in pixels.indices) {
            val c = pixels[i]
            val a = c ushr 24
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            val oldY = ((r * 77 + g * 150 + b * 29) shr 8).coerceIn(1, 255)
            val newY = lut[oldY]
            val ratio = (newY / oldY.toFloat()).coerceIn(0.25f, 4.2f)
            val nr = (r * ratio).roundToInt().coerceIn(0, 255)
            val ng = (g * ratio).roundToInt().coerceIn(0, 255)
            val nb = (b * ratio).roundToInt().coerceIn(0, 255)
            pixels[i] = (a shl 24) or (nr shl 16) or (ng shl 8) or nb
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out
    }

    fun normalizePixels(pixels: IntArray, width: Int, height: Int) {
        if (pixels.isEmpty() || width < 4 || height < 4) return

        val luma = FloatArray(pixels.size)
        val hist = IntArray(256)
        var centerCount = 0
        val xMin = (width * 0.15f).toInt()
        val xMax = (width * 0.85f).toInt().coerceAtLeast(xMin + 1)
        val yMin = (height * 0.15f).toInt()
        val yMax = (height * 0.85f).toInt().coerceAtLeast(yMin + 1)

        val gridSum = DoubleArray(9)
        val gridCount = IntArray(9)

        for (y in 0 until height) {
            val row = y * width
            val gy = ((y * 3) / height).coerceIn(0, 2)
            for (x in 0 until width) {
                val c = pixels[row + x]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                val yVal = (0.299f * r + 0.587f * g + 0.114f * b).coerceIn(0f, 255f)
                luma[row + x] = yVal
                if (x in xMin until xMax && y in yMin until yMax) {
                    hist[yVal.roundToInt().coerceIn(0, 255)]++
                    centerCount++
                }
                val gx = ((x * 3) / width).coerceIn(0, 2)
                val gIdx = gy * 3 + gx
                gridSum[gIdx] += yVal.toDouble()
                gridCount[gIdx]++
            }
        }
        if (centerCount == 0) return

        val p05 = percentileFromHist(hist, centerCount, 0.05f).toFloat()
        val p50 = percentileFromHist(hist, centerCount, 0.50f).toFloat()
        val p95 = percentileFromHist(hist, centerCount, 0.95f).toFloat()

        // Skip boosting near-flat black lens frames to avoid amplifying pure sensor noise.
        if (p95 - p05 < 5f && p50 < 8f) return

        val globalMean = p50.coerceIn(8f, 248f)
        val cellOffset = FloatArray(9) { idx ->
            val cellMean = if (gridCount[idx] > 0) (gridSum[idx] / gridCount[idx]).toFloat() else globalMean
            // Softly equalize uneven side/top lighting without erasing natural shading cues.
            ((globalMean - cellMean) * 0.35f).coerceIn(-34f, 34f)
        }

        val range = (p95 - p05).coerceAtLeast(24f)
        val stretchLow = (p05 - range * 0.05f).coerceAtLeast(0f)
        val stretchRange = ((p95 + range * 0.05f).coerceAtMost(255f) - stretchLow).coerceAtLeast(28f)
        val gamma = computeGamma(p50, targetLuma = 126f, minGamma = 0.44f, maxGamma = 2.15f)

        for (y in 0 until height) {
            val row = y * width
            val yf = (y.toFloat() / (height - 1).coerceAtLeast(1)) * 2f // 0..2 grid space
            val y0 = yf.toInt().coerceIn(0, 1)
            val ty = (yf - y0).coerceIn(0f, 1f)
            for (x in 0 until width) {
                val idx = row + x
                val xf = (x.toFloat() / (width - 1).coerceAtLeast(1)) * 2f
                val x0 = xf.toInt().coerceIn(0, 1)
                val tx = (xf - x0).coerceIn(0f, 1f)

                val c00 = cellOffset[y0 * 3 + x0]
                val c10 = cellOffset[y0 * 3 + (x0 + 1)]
                val c01 = cellOffset[(y0 + 1) * 3 + x0]
                val c11 = cellOffset[(y0 + 1) * 3 + (x0 + 1)]
                val localBias = (c00 * (1f - tx) + c10 * tx) * (1f - ty) +
                    (c01 * (1f - tx) + c11 * tx) * ty

                val origY = luma[idx]
                val balancedY = (origY + localBias).coerceIn(0f, 255f)
                val unit = ((balancedY - stretchLow) / stretchRange).coerceIn(0f, 1f)
                val mappedY = (unit.toDouble().pow(gamma.toDouble()).toFloat() * 239f + 8f).coerceIn(4f, 251f)

                val c = pixels[idx]
                val a = c ushr 24
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF

                if (origY < 4f) {
                    val v = mappedY.roundToInt().coerceIn(0, 255)
                    pixels[idx] = (a shl 24) or (v shl 16) or (v shl 8) or v
                } else {
                    val ratio = (mappedY / origY).coerceIn(0.30f, 3.6f)
                    val nr = (r * ratio).roundToInt().coerceIn(0, 255)
                    val ng = (g * ratio).roundToInt().coerceIn(0, 255)
                    val nb = (b * ratio).roundToInt().coerceIn(0, 255)
                    pixels[idx] = (a shl 24) or (nr shl 16) or (ng shl 8) or nb
                }
            }
        }
    }

    private fun percentileFromHist(hist: IntArray, total: Int, fraction: Float): Int {
        val target = (total * fraction).roundToInt().coerceIn(1, total)
        var acc = 0
        for (bin in hist.indices) {
            acc += hist[bin]
            if (acc >= target) return bin
        }
        return 128
    }

    private fun computeGamma(medianLuma: Float, targetLuma: Float, minGamma: Float, maxGamma: Float): Float {
        val normMed = (medianLuma / 255f).coerceIn(0.06f, 0.94f)
        val normTarget = (targetLuma / 255f).coerceIn(0.25f, 0.75f)
        val raw = (ln(normTarget.toDouble()) / ln(normMed.toDouble())).toFloat()
        return raw.coerceIn(minGamma, maxGamma)
    }
}
