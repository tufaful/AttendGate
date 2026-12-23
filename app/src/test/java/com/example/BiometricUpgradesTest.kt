package com.example

import com.example.core.biometric.AntiSpoofAnalyzer
import com.example.core.biometric.AntiSpoofModelCatalog
import com.example.core.biometric.EnrolledTemplate
import com.example.core.biometric.FaceCropAlignment
import com.example.core.biometric.FaceLandmark5
import com.example.core.biometric.FaceMatchResult
import com.example.core.biometric.FaceMatcher
import com.example.core.biometric.FaceQualityAnalyzer
import com.example.core.biometric.PadInputFormat
import com.example.core.biometric.TfliteAntiSpoofEngine
import com.example.core.biometric.TfliteFaceEmbeddingEngine
import com.example.core.camera.AutoLightController
import com.example.core.camera.FlashLightMode
import com.example.core.settings.TerminalConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class BiometricUpgradesTest {

    private fun rgb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

    @Test
    fun `5-point Umeyama alignment recovers known similarity transform and handles mirrored eyes`() {
        val outSize = 160
        // Canonical 5 points scaled/rotated/translated in source frame
        val canonical = listOf(
            0.350f to 0.400f,
            0.650f to 0.400f,
            0.500f to 0.571f,
            0.376f to 0.746f,
            0.624f to 0.746f
        )
        val angleRad = Math.toRadians(12.0)
        val scale = 2.0f
        val tx = 140f
        val ty = 120f
        val c = cos(angleRad).toFloat()
        val s = sin(angleRad).toFloat()
        val srcPts = canonical.map { (nx, ny) ->
            val px = nx * outSize
            val py = ny * outSize
            (scale * (c * px - s * py) + tx) to (scale * (s * px + c * py) + ty)
        }
        val landmarks = FaceLandmark5(
            leftEyeX = srcPts[0].first, leftEyeY = srcPts[0].second,
            rightEyeX = srcPts[1].first, rightEyeY = srcPts[1].second,
            noseBaseX = srcPts[2].first, noseBaseY = srcPts[2].second,
            mouthLeftX = srcPts[3].first, mouthLeftY = srcPts[3].second,
            mouthRightX = srcPts[4].first, mouthRightY = srcPts[4].second
        )
        val xform = FaceCropAlignment.computeSimilarityTransform5Point(landmarks, outSize)
        assertNotNull(xform)
        assertEquals(-12.0f, xform!!.rotationDegrees, 0.3f)
        assertEquals(0.5f, xform.scale, 0.02f)
        assertTrue("Expected near-zero reprojection error, got ${xform.meanReprojectionErrorPx}", xform.meanReprojectionErrorPx < 0.5f)
        val (mappedLeftEyeX, mappedLeftEyeY) = xform.mapPoint(srcPts[0].first, srcPts[0].second)
        assertEquals(0.350f * outSize, mappedLeftEyeX, 0.6f)
        assertEquals(0.400f * outSize, mappedLeftEyeY, 0.6f)

        // Mirrored front-camera order (leftEyeX > rightEyeX) must still align right-side up
        val mirrored = landmarks.copy(
            leftEyeX = landmarks.rightEyeX, leftEyeY = landmarks.rightEyeY,
            rightEyeX = landmarks.leftEyeX, rightEyeY = landmarks.leftEyeY,
            mouthLeftX = landmarks.mouthRightX, mouthLeftY = landmarks.mouthRightY,
            mouthRightX = landmarks.mouthLeftX, mouthRightY = landmarks.mouthLeftY
        )
        val mirroredXform = FaceCropAlignment.computeSimilarityTransform5Point(mirrored, outSize)
        assertNotNull(mirroredXform)
        assertTrue(kotlin.math.abs(mirroredXform!!.rotationDegrees - (-12.0f)) < 0.5f)
    }

    @Test
    fun `5-point Umeyama alignment returns null for degenerate landmarks so 2-point fallback runs`() {
        val collapsed = FaceLandmark5(
            leftEyeX = 100f, leftEyeY = 100f,
            rightEyeX = 102f, rightEyeY = 100f,
            noseBaseX = 101f, noseBaseY = 101f,
            mouthLeftX = 100f, mouthLeftY = 102f,
            mouthRightX = 102f, mouthRightY = 102f
        )
        assertNull(FaceCropAlignment.computeSimilarityTransform5Point(collapsed, 160))

        val inverted = FaceLandmark5(
            leftEyeX = 100f, leftEyeY = 250f,
            rightEyeX = 200f, rightEyeY = 250f,
            noseBaseX = 150f, noseBaseY = 190f,
            mouthLeftX = 115f, mouthLeftY = 120f,
            mouthRightX = 185f, mouthRightY = 120f
        )
        assertNull(FaceCropAlignment.computeSimilarityTransform5Point(inverted, 160))
    }

    @Test
    fun `96x96 core sharpness distinguishes sharp detail from flat blurry image`() {
        val size = FaceQualityAnalyzer.SHARPNESS_SAMPLE_SIZE
        val flat = IntArray(size * size) { rgb(120, 120, 120) }
        val (flatLuma, flatSharp) = FaceQualityAnalyzer.computeLumaAndSharpnessFromPixels(flat, size, size)
        assertEquals(120f, flatLuma, 0.5f)
        assertEquals(0f, flatSharp, 0.01f)

        val sharp = IntArray(size * size) { idx ->
            val x = idx % size
            val y = idx / size
            val v = if (((x / 2) + (y / 2)) % 2 == 0) 60 else 200
            rgb(v, v, v)
        }
        val (_, sharpScore) = FaceQualityAnalyzer.computeLumaAndSharpnessFromPixels(sharp, size, size)
        assertTrue("Expected high sharpness on checkerboard, got $sharpScore", sharpScore > 500f)

        // Outer border-only edges (outside 10%..90% core) should NOT inflate core sharpness
        val borderOnly = IntArray(size * size) { idx ->
            val x = idx % size
            val y = idx / size
            val onBorder = x < 5 || x >= size - 5 || y < 5 || y >= size - 5
            val v = if (onBorder && ((x + y) % 2 == 0)) 250 else 120
            rgb(v, v, v)
        }
        val (_, borderSharp) = FaceQualityAnalyzer.computeLumaAndSharpnessFromPixels(borderOnly, size, size)
        assertTrue("Expected outer border clutter ignored, got $borderSharp", borderSharp < 1f)
    }

    @Test
    fun `pixel occlusion detector flags dark sunglasses and blue mask but accepts clear face`() {
        val w = 64
        val h = 64
        // Normal warm skin-tone face with subtle natural shading
        val clearFace = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            val shade = ((x - 32) / 6) + ((y - 32) / 5)
            rgb(175 + shade, 138 + shade, 112 + shade)
        }
        assertFalse(FaceQualityAnalyzer.isOccludedFromPixels(clearFace, w, h))

        // Dark sunglasses over eye band [34%..48%]
        val sunglasses = clearFace.copyOf()
        for (y in (h * 0.34f).toInt() until (h * 0.48f).toInt()) {
            for (x in (w * 0.18f).toInt() until (w * 0.82f).toInt()) {
                sunglasses[y * w + x] = rgb(12, 12, 14)
            }
        }
        assertTrue(FaceQualityAnalyzer.isOccludedFromPixels(sunglasses, w, h))

        // Uniform surgical blue mask over lower face [64%..88%]
        val blueMask = clearFace.copyOf()
        for (y in (h * 0.64f).toInt() until (h * 0.88f).toInt()) {
            for (x in (w * 0.22f).toInt() until (w * 0.78f).toInt()) {
                blueMask[y * w + x] = rgb(95, 165, 220)
            }
        }
        assertTrue(FaceQualityAnalyzer.isOccludedFromPixels(blueMask, w, h))
    }

    @Test
    fun `anti-spoof analyzer flags moire glare border and flat reprint while passing natural texture`() {
        val w = 96
        val h = 96
        // Smooth natural face gradient with gentle macro-texture
        val natural = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            val luma = (115f + 45f * sin(x * 0.08f) + 28f * cos(y * 0.09f)).toInt().coerceIn(0, 255)
            rgb(luma, (luma * 0.84f).toInt(), (luma * 0.72f).toInt())
        }
        val naturalRes = AntiSpoofAnalyzer.analyzePixels(natural, w, h, sensitivity = 0.55f)
        assertEquals("LIVE_VERIFIED", naturalRes.reason)
        assertTrue("Expected natural face score >= 0.75, got ${naturalRes.liveScore}", naturalRes.liveScore >= 0.75f)

        // Alternating pixel moiré interference typical of re-photographed screen
        val moire = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            val v = if ((x + y) % 2 == 0) 205 else 60
            rgb(v, v, v)
        }
        val moireRes = AntiSpoofAnalyzer.analyzePixels(moire, w, h, sensitivity = 0.55f)
        assertTrue("Expected moire score < 0.55, got ${moireRes.liveScore}", moireRes.liveScore < 0.55f)
        assertEquals("SCREEN_MOIRE_DETECTED", moireRes.reason)

        // Heavy specular screen glare
        val glare = natural.copyOf()
        for (y in 20 until 55) {
            for (x in 20 until 60) {
                glare[y * w + x] = rgb(254, 253, 252)
            }
        }
        val glareRes = AntiSpoofAnalyzer.analyzePixels(glare, w, h, sensitivity = 0.55f)
        assertTrue("Expected glare ratio > 0.08, got ${glareRes.glareRatio}", glareRes.glareRatio > 0.08f)
        assertTrue("Expected glare score penalized below natural", glareRes.liveScore < naturalRes.liveScore)

        // Flat uniform reprint
        val flat = IntArray(w * h) { rgb(135, 128, 120) }
        val flatRes = AntiSpoofAnalyzer.analyzePixels(flat, w, h, sensitivity = 0.55f)
        assertTrue("Expected flat reprint score < 0.55, got ${flatRes.liveScore}", flatRes.liveScore < 0.55f)
    }

    @Test
    fun `fast pre-normalized matching groups multi-pose templates per employee without self-ambiguity`() {
        val emp1Centroid = TfliteFaceEmbeddingEngine.l2Normalize(floatArrayOf(0.95f, 0.15f, 0f, 0f))
        val emp1Left = TfliteFaceEmbeddingEngine.l2Normalize(floatArrayOf(0.92f, 0.25f, 0f, 0f))
        val emp1Right = TfliteFaceEmbeddingEngine.l2Normalize(floatArrayOf(0.93f, 0.20f, 0.08f, 0f))
        val emp1Front = TfliteFaceEmbeddingEngine.l2Normalize(floatArrayOf(0.96f, 0.12f, 0.02f, 0f))
        val emp1Final = TfliteFaceEmbeddingEngine.l2Normalize(floatArrayOf(0.94f, 0.18f, 0.04f, 0f))
        val emp2Centroid = TfliteFaceEmbeddingEngine.l2Normalize(floatArrayOf(0f, 0f, 1f, 0f))

        assertTrue(FaceMatcher.isUnitNormalized(emp1Centroid))
        assertEquals(
            FaceMatcher.cosineSimilarity(emp1Centroid, emp1Left),
            FaceMatcher.dotProductUnit(emp1Centroid, emp1Left),
            0.0005f
        )

        val candidates = listOf(
            EnrolledTemplate("t1", "e1", "E001", emp1Centroid, "sha1", "g1", "CENTROID", "FRONT"),
            EnrolledTemplate("t2", "e1", "E001", emp1Left, "sha1", "g1", "POSE_SUBTEMPLATE", "LEFT"),
            EnrolledTemplate("t3", "e1", "E001", emp1Right, "sha1", "g1", "POSE_SUBTEMPLATE", "RIGHT"),
            EnrolledTemplate("t4", "e1", "E001", emp1Front, "sha1", "g1", "POSE_SUBTEMPLATE", "FRONT"),
            EnrolledTemplate("t5", "e1", "E001", emp1Final, "sha1", "g1", "POSE_SUBTEMPLATE", "FINAL"),
            EnrolledTemplate("t6", "e2", "E002", emp2Centroid, "sha1", "g2", "CENTROID", "LEGACY")
        )

        // Probe closely matching e1's LEFT sub-template must match e1 cleanly (never Ambiguous against e1's own templates)
        val probe = TfliteFaceEmbeddingEngine.l2Normalize(floatArrayOf(0.91f, 0.27f, 0f, 0f))
        val match = FaceMatcher.match(probe, "sha1", candidates, threshold = 0.58f, ambiguityMargin = 0.08f)
        assertTrue("Expected Matched, got $match", match is FaceMatchResult.Matched)
        val matched = match as FaceMatchResult.Matched
        assertEquals("e1", matched.employeeId)
        assertEquals("t2", matched.matchedTemplateId)
        assertEquals("LEFT", matched.matchedPoseLabel)
        assertTrue(matched.marginToSecond > 0.80f)
    }

    @Test
    fun `embedding averaging, EMA blending, and default-off adaptive config work as specified`() {
        assertFalse("Adaptive template auto-update must default to OFF", TerminalConfig().adaptiveTemplateUpdateEnabled)

        val a = TfliteFaceEmbeddingEngine.l2Normalize(floatArrayOf(1f, 0f, 0f, 0f))
        val b = TfliteFaceEmbeddingEngine.l2Normalize(floatArrayOf(0f, 1f, 0f, 0f))
        val avg = FaceMatcher.averageAndNormalizeEmbeddings(a, b)
        val invSqrt2 = (1.0 / sqrt(2.0)).toFloat()
        assertEquals(invSqrt2, avg[0], 0.001f)
        assertEquals(invSqrt2, avg[1], 0.001f)
        assertTrue(FaceMatcher.isUnitNormalized(avg))

        val ema = FaceMatcher.emaBlendAndNormalize(a, b, alpha = 0.10f)
        assertTrue("EMA 10% update must stay heavily anchored to existing vector", ema[0] > 0.98f)
        assertTrue("EMA 10% update should move slightly toward new vector", ema[1] > 0.10f && ema[1] < 0.13f)
        assertTrue(FaceMatcher.isUnitNormalized(ema))
    }

    @Test
    fun `GPU runtime skips emulators and software renderers while allowing real mobile GPUs`() {
        assertTrue(
            com.example.core.biometric.LiteRtGpuRuntime.isLikelyEmulatorOrTestHost(
                fingerprint = "google/sdk_gphone64_x86_64/emu64xa:14/UE1A/123:userdebug/dev-keys",
                hardware = "ranchu",
                model = "sdk_gphone64_x86_64",
                product = "sdk_gphone64_x86_64",
                manufacturer = "Google",
                brand = "google"
            )
        )
        assertFalse(
            com.example.core.biometric.LiteRtGpuRuntime.isLikelyEmulatorOrTestHost(
                fingerprint = "samsung/dm1qxxx/dm1q:14/UP1A/S911BXXU:user/release-keys",
                hardware = "qcom",
                model = "SM-S911B",
                product = "dm1qxxx",
                manufacturer = "samsung",
                brand = "samsung"
            )
        )
        assertTrue(com.example.core.biometric.LiteRtGpuRuntime.isSoftwareRenderer("SwiftShader Device"))
        assertTrue(com.example.core.biometric.LiteRtGpuRuntime.isSoftwareRenderer("Android Emulator OpenGL ES Translator"))
        assertTrue(com.example.core.biometric.LiteRtGpuRuntime.isSoftwareRenderer(null))
        assertFalse(com.example.core.biometric.LiteRtGpuRuntime.isSoftwareRenderer("Adreno (TM) 740"))
        assertFalse(com.example.core.biometric.LiteRtGpuRuntime.isSoftwareRenderer("Mali-G715-Immortalis MC11"))
    }

    @Test
    fun `AutoLightController defaults to AUTO and enforces hysteresis front offset and manual overrides`() {
        val defaultCfg = TerminalConfig()
        assertEquals(FlashLightMode.AUTO, defaultCfg.defaultLightMode)
        assertEquals(65f, defaultCfg.autoLightThresholdLuma, 0.01f)
        assertEquals(FlashLightMode.ON, FlashLightMode.AUTO.next())
        assertEquals(FlashLightMode.OFF, FlashLightMode.ON.next())
        assertEquals(FlashLightMode.AUTO, FlashLightMode.OFF.next())

        val ctrl = AutoLightController()
        // Low light must persist for 600ms before turning ON
        assertFalse(ctrl.evaluate(FlashLightMode.AUTO, rawLuma = 45f, timestampMs = 0L, isFrontCamera = true))
        assertFalse(ctrl.evaluate(FlashLightMode.AUTO, rawLuma = 45f, timestampMs = 599L, isFrontCamera = true))
        assertTrue(ctrl.evaluate(FlashLightMode.AUTO, rawLuma = 45f, timestampMs = 600L, isFrontCamera = true))

        // Inside deadband (65..135) must stay ON with no flicker
        assertTrue(ctrl.evaluate(FlashLightMode.AUTO, rawLuma = 120f, timestampMs = 1_000L, isFrontCamera = true))
        assertTrue(ctrl.evaluate(FlashLightMode.AUTO, rawLuma = 120f, timestampMs = 5_000L, isFrontCamera = true))

        // Front ring offset (+15 => offThreshold 150f): 142f stays ON even after long hold
        ctrl.reset()
        ctrl.evaluate(FlashLightMode.AUTO, 40f, 0L, isFrontCamera = true)
        assertTrue(ctrl.evaluate(FlashLightMode.AUTO, 40f, 700L, isFrontCamera = true))
        for (i in 0..10) {
            assertTrue(ctrl.evaluate(FlashLightMode.AUTO, 142f, 1_000L + i * 500L, isFrontCamera = true))
        }

        // Bright scene above 150f turns OFF only after 1500ms hold
        for (i in 0..4) {
            ctrl.evaluate(FlashLightMode.AUTO, 190f, 7_000L + i * 50L, isFrontCamera = true)
        }
        assertTrue(ctrl.evaluate(FlashLightMode.AUTO, 190f, 8_400L, isFrontCamera = true))
        assertFalse(ctrl.evaluate(FlashLightMode.AUTO, 190f, 9_000L, isFrontCamera = true))

        // Manual overrides bypass hysteresis instantly
        assertTrue(ctrl.evaluate(FlashLightMode.ON, rawLuma = 240f, timestampMs = 9_100L))
        assertFalse(ctrl.evaluate(FlashLightMode.OFF, rawLuma = 10f, timestampMs = 9_200L))
        assertFalse(ctrl.isAutoBoostActive)
    }

    @Test
    fun `computeContextCropRect scales 2_7x and shifts cleanly inside frame bounds`() {
        // Centered 100x100 face in 640x480 frame -> 270x270 centered crop
        val centered = FaceCropAlignment.computeContextCropRect(
            boxLeft = 270f, boxTop = 190f, boxRight = 370f, boxBottom = 290f,
            imageWidth = 640, imageHeight = 480, scale = 2.7f
        )
        assertEquals(270f, centered.width.toFloat(), 2f)
        assertEquals(270f, centered.height.toFloat(), 2f)
        assertTrue(centered.left >= 0 && centered.right < 640)
        assertTrue(centered.top >= 0 && centered.bottom < 480)

        // Edge face shifts inward instead of clipping out of bounds
        val edge = FaceCropAlignment.computeContextCropRect(
            boxLeft = 0f, boxTop = 0f, boxRight = 100f, boxBottom = 100f,
            imageWidth = 640, imageHeight = 480, scale = 2.7f
        )
        assertEquals(0, edge.left)
        assertEquals(0, edge.top)
        assertEquals(270f, edge.width.toFloat(), 2f)
        assertEquals(270f, edge.height.toFloat(), 2f)

        // Full-frame face clamps to image dimensions safely
        val full = FaceCropAlignment.computeContextCropRect(
            boxLeft = 0f, boxTop = 0f, boxRight = 640f, boxBottom = 480f,
            imageWidth = 640, imageHeight = 480, scale = 2.7f
        )
        assertEquals(0, full.left)
        assertEquals(0, full.top)
        assertEquals(639, full.right)
        assertEquals(479, full.bottom)
    }

    @Test
    fun `parsePadTensorSpec accepts NHWC and NCHW with 1 to 3 classes and rejects invalid shapes`() {
        val nchw = AntiSpoofModelCatalog.parsePadTensorSpec(intArrayOf(1, 3, 80, 80), intArrayOf(1, 3))
        assertTrue(nchw.isNchw)
        assertEquals(80, nchw.inputWidth)
        assertEquals(80, nchw.inputHeight)
        assertEquals(3, nchw.outputClasses)

        val nhwc = AntiSpoofModelCatalog.parsePadTensorSpec(intArrayOf(1, 128, 96, 3), intArrayOf(1, 2))
        assertFalse(nhwc.isNchw)
        assertEquals(96, nhwc.inputWidth)
        assertEquals(128, nhwc.inputHeight)
        assertEquals(2, nhwc.outputClasses)

        val binary = AntiSpoofModelCatalog.parsePadTensorSpec(intArrayOf(1, 64, 64, 3), intArrayOf(1, 1))
        assertEquals(1, binary.outputClasses)

        val rejects = listOf(
            intArrayOf(2, 3, 80, 80) to intArrayOf(1, 3),
            intArrayOf(1, 4, 80, 80) to intArrayOf(1, 3),
            intArrayOf(1, 3, 80, 80) to intArrayOf(1, 4),
            intArrayOf(1, 16, 16, 3) to intArrayOf(1, 2)
        )
        for ((inS, outS) in rejects) {
            val failed = runCatching { AntiSpoofModelCatalog.parsePadTensorSpec(inS, outS) }.isFailure
            assertTrue("Expected rejection for ${inS.contentToString()} -> ${outS.contentToString()}", failed)
        }
    }

    @Test
    fun `encodePixelsToFloatArray supports BGR_0_255 NCHW and RGB normalizations in NHWC`() {
        // 2 pixels: (R=10, G=20, B=30), (R=200, G=150, B=100)
        val pixels = intArrayOf(rgb(10, 20, 30), rgb(200, 150, 100))

        // NCHW planar BGR [0..255]: [B0, B1, G0, G1, R0, R1]
        val bgrNchw = TfliteAntiSpoofEngine.encodePixelsToFloatArray(
            pixels, width = 2, height = 1, isNchw = true, format = PadInputFormat.BGR_0_255
        )
        assertEquals(6, bgrNchw.size)
        assertEquals(30f, bgrNchw[0], 0.001f)
        assertEquals(100f, bgrNchw[1], 0.001f)
        assertEquals(20f, bgrNchw[2], 0.001f)
        assertEquals(150f, bgrNchw[3], 0.001f)
        assertEquals(10f, bgrNchw[4], 0.001f)
        assertEquals(200f, bgrNchw[5], 0.001f)

        // NHWC interleaved RGB [0..1]
        val rgb01 = TfliteAntiSpoofEngine.encodePixelsToFloatArray(
            pixels, width = 2, height = 1, isNchw = false, format = PadInputFormat.RGB_0_1
        )
        assertEquals(10f / 255f, rgb01[0], 0.001f)
        assertEquals(20f / 255f, rgb01[1], 0.001f)
        assertEquals(30f / 255f, rgb01[2], 0.001f)
        assertEquals(200f / 255f, rgb01[3], 0.001f)

        // NHWC RGB [-1..1]
        val rgbSigned = TfliteAntiSpoofEngine.encodePixelsToFloatArray(
            intArrayOf(rgb(0, 128, 255)), width = 1, height = 1, isNchw = false, format = PadInputFormat.RGB_MINUS_ONE_TO_ONE
        )
        assertEquals(-1f, rgbSigned[0], 0.01f)
        assertEquals(0f, rgbSigned[1], 0.01f)
        assertEquals(1f, rgbSigned[2], 0.01f)
    }
}
