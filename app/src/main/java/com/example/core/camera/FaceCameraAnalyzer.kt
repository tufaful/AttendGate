package com.example.core.camera

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.media.Image
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.example.core.biometric.CanonicalFaceTransform
import com.example.core.biometric.FaceCropAlignment
import com.example.core.biometric.FaceLandmark5
import com.example.core.biometric.FaceLightingNormalizer
import com.example.core.biometric.FaceObservation
import com.example.core.biometric.FaceQualityAnalyzer
import com.example.core.biometric.QualityThresholds
import com.example.core.biometric.SimilarityTransform2D
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.face.FaceLandmark
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * High-throughput CameraX analyzer invoking Google ML Kit Face Detection in ACCURATE mode with:
 * - Off-main-thread bitmap decoding, canonical eye-aligned single-pass cropping, and Laplacian
 *   blur/luma measurement on a dedicated single-thread worker executor.
 * - Zero-allocation early exit for empty, multi-face, held-outcome, or geometrically invalid frames.
 * - Automatic low-light/backlight enhanced fallback detection when primary ML Kit sees no faces.
 * - Deferred release of [detector] and [workerExecutor] until all in-flight tasks complete so rapid
 *   teardown (such as enrollment completion or screen navigation) never throws RejectedExecutionException.
 */
class FaceCameraAnalyzer(
    private val minIntervalMs: Long = 80L,
    private val isFrontCamera: Boolean = true,
    private val adaptiveLightingEnabled: Boolean = true,
    private val prefilterThresholds: (() -> QualityThresholds?)? = null,
    private val shouldExtractCrop: ((trackingId: Int?) -> Boolean)? = null,
    private val deferLightingNormalization: Boolean = false,
    private val extractAntiSpoofContextCrop: Boolean = false,
    private val queueFrontFaceMode: Boolean = false,
    private val onObservation: (FaceObservation) -> Unit,
    private val onAnalyzerError: (String) -> Unit
) : ImageAnalysis.Analyzer {

    private val detector = FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
            .setContourMode(FaceDetectorOptions.CONTOUR_MODE_NONE)
            .setMinFaceSize(0.10f)
            .enableTracking()
            .build()
    )
    private val workerExecutor = Executors.newSingleThreadExecutor()
    private val safeWorkerExecutor = Executor { command ->
        if (finalized.get() || workerExecutor.isShutdown) return@Executor
        try {
            workerExecutor.execute(command)
        } catch (_: RejectedExecutionException) {
            // Safe ignore if teardown raced with a late GMS Task callback.
        }
    }
    private val mainHandler = Handler(Looper.getMainLooper())
    private val busy = AtomicBoolean(false)
    private val inFlightFrames = AtomicInteger(0)
    private val finalized = AtomicBoolean(false)

    @Volatile
    private var released = false

    @Volatile
    private var lastProcessedMs: Long = 0L

    @Volatile
    private var stickyTrackingId: Int? = null

    @OptIn(ExperimentalGetImage::class)
    override fun analyze(imageProxy: ImageProxy) {
        if (released) {
            imageProxy.close()
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (now - lastProcessedMs < minIntervalMs || !busy.compareAndSet(false, true)) {
            imageProxy.close()
            return
        }
        val mediaImage = imageProxy.image
        if (mediaImage == null) {
            busy.set(false)
            imageProxy.close()
            return
        }
        val rotation = imageProxy.imageInfo.rotationDegrees
        val uprightWidth = if (rotation == 90 || rotation == 270) imageProxy.height else imageProxy.width
        val uprightHeight = if (rotation == 90 || rotation == 270) imageProxy.width else imageProxy.height
        val frameLuma = sampleYPlaneLuma(mediaImage)
        val inputImage = try {
            InputImage.fromMediaImage(mediaImage, rotation)
        } catch (_: Throwable) {
            busy.set(false)
            imageProxy.close()
            return
        }

        inFlightFrames.incrementAndGet()
        if (released) {
            finishFrame(imageProxy)
            return
        }
        var handedOffToFallback = false

        try {
            detector.process(inputImage)
                .addOnSuccessListener(safeWorkerExecutor) { faces ->
                    if (released) return@addOnSuccessListener
                    val wallNow = System.currentTimeMillis()
                    if (faces.isEmpty() && adaptiveLightingEnabled && (frameLuma < 85f || frameLuma > 220f)) {
                        val upright = runCatching {
                            rotateUpright(imageProxy.toBitmap(), rotation)
                        }.getOrNull()
                        if (upright != null) {
                            val boosted = runCatching {
                                FaceLightingNormalizer.enhanceFrameForDetection(upright)
                            }.getOrNull()
                            if (boosted != null) {
                                handedOffToFallback = true
                                try {
                                    detector.process(InputImage.fromBitmap(boosted, 0))
                                        .addOnSuccessListener(safeWorkerExecutor) { fallbackFaces ->
                                            if (released) {
                                                upright.recycle()
                                                return@addOnSuccessListener
                                            }
                                            lastProcessedMs = SystemClock.elapsedRealtime()
                                            val fbWallNow = System.currentTimeMillis()
                                            dispatchFaces(
                                                faces = fallbackFaces,
                                                imageProxy = null,
                                                preDecodedUpright = upright,
                                                rotation = rotation,
                                                uprightWidth = uprightWidth,
                                                uprightHeight = uprightHeight,
                                                frameLuma = frameLuma,
                                                wallNow = fbWallNow
                                            )
                                        }
                                        .addOnFailureListener(safeWorkerExecutor) { err ->
                                            upright.recycle()
                                            if (!released) postError(err.message ?: "Face detection error")
                                        }
                                        .addOnCompleteListener(safeWorkerExecutor) {
                                            if (boosted !== upright && !boosted.isRecycled) boosted.recycle()
                                            finishFrame(imageProxy)
                                        }
                                    return@addOnSuccessListener
                                } catch (err: Throwable) {
                                    handedOffToFallback = false
                                    if (boosted !== upright && !boosted.isRecycled) boosted.recycle()
                                    if (!upright.isRecycled) upright.recycle()
                                    if (!released) postError(err.message ?: "Face detection error")
                                }
                            } else {
                                upright.recycle()
                            }
                        }
                    }

                    lastProcessedMs = SystemClock.elapsedRealtime()
                    dispatchFaces(
                        faces = faces,
                        imageProxy = imageProxy,
                        preDecodedUpright = null,
                        rotation = rotation,
                        uprightWidth = uprightWidth,
                        uprightHeight = uprightHeight,
                        frameLuma = frameLuma,
                        wallNow = wallNow
                    )
                }
                .addOnFailureListener(safeWorkerExecutor) { err ->
                    if (!released) postError(err.message ?: "Face detection error")
                }
                .addOnCompleteListener(safeWorkerExecutor) {
                    if (!handedOffToFallback) {
                        finishFrame(imageProxy)
                    }
                }
        } catch (err: Throwable) {
            if (!released) postError(err.message ?: "Face detection error")
            finishFrame(imageProxy)
        }
    }

    private fun finishFrame(imageProxy: ImageProxy) {
        busy.set(false)
        runCatching { imageProxy.close() }
        if (inFlightFrames.decrementAndGet() <= 0 && released) {
            scheduleFinalizeRelease()
        }
    }

    private fun scheduleFinalizeRelease() {
        if (!finalized.compareAndSet(false, true)) return
        runCatching {
            workerExecutor.execute {
                runCatching { detector.close() }
                workerExecutor.shutdown()
            }
        }.onFailure {
            runCatching { detector.close() }
            runCatching { workerExecutor.shutdown() }
        }
    }

    private fun postObservation(observation: FaceObservation) {
        if (released) {
            observation.alignedFaceBitmap?.recycle()
            observation.antiSpoofContextBitmap?.recycle()
            return
        }
        mainHandler.post {
            if (released) {
                observation.alignedFaceBitmap?.recycle()
                observation.antiSpoofContextBitmap?.recycle()
            } else {
                onObservation(observation)
            }
        }
    }

    private fun postError(message: String) {
        if (released) return
        mainHandler.post {
            if (!released) onAnalyzerError(message)
        }
    }

    private fun emitEmptyFace(frameLuma: Float, wallNow: Long) {
        postObservation(
            FaceObservation(
                faceCount = 0,
                normalizedBox = null,
                trackingId = null,
                headEulerAngleX = 0f,
                headEulerAngleY = 0f,
                headEulerAngleZ = 0f,
                leftEyeOpenProb = null,
                rightEyeOpenProb = null,
                meanLuma = frameLuma,
                sharpnessScore = 0f,
                alignedFaceBitmap = null,
                timestampMs = wallNow
            )
        )
    }

    private fun emitMultipleFaces(count: Int, frameLuma: Float, wallNow: Long) {
        postObservation(
            FaceObservation(
                faceCount = count,
                normalizedBox = null,
                trackingId = null,
                headEulerAngleX = 0f,
                headEulerAngleY = 0f,
                headEulerAngleZ = 0f,
                leftEyeOpenProb = null,
                rightEyeOpenProb = null,
                meanLuma = frameLuma,
                sharpnessScore = 0f,
                alignedFaceBitmap = null,
                timestampMs = wallNow
            )
        )
    }

    private fun dispatchFaces(
        faces: List<Face>,
        imageProxy: ImageProxy?,
        preDecodedUpright: Bitmap?,
        rotation: Int,
        uprightWidth: Int,
        uprightHeight: Int,
        frameLuma: Float,
        wallNow: Long
    ) {
        if (faces.isEmpty()) {
            stickyTrackingId = null
            preDecodedUpright?.recycle()
            emitEmptyFace(frameLuma, wallNow)
            return
        }

        val selectedFace = if (faces.size == 1) {
            faces.first()
        } else if (!queueFrontFaceMode) {
            stickyTrackingId = null
            preDecodedUpright?.recycle()
            emitMultipleFaces(faces.size, frameLuma, wallNow)
            return
        } else {
            val candidates = faces.mapIndexed { idx, face ->
                val box = face.boundingBox
                val normLeft = (box.left.toFloat() / uprightWidth).coerceIn(0f, 1f)
                val normTop = (box.top.toFloat() / uprightHeight).coerceIn(0f, 1f)
                val normRight = (box.right.toFloat() / uprightWidth).coerceIn(0f, 1f)
                val normBottom = (box.bottom.toFloat() / uprightHeight).coerceIn(0f, 1f)
                val left = if (isFrontCamera) 1f - normRight else normLeft
                val right = if (isFrontCamera) 1f - normLeft else normRight
                FaceCandidate(
                    index = idx,
                    trackingId = face.trackingId,
                    normLeft = left,
                    normTop = normTop,
                    normRight = right,
                    normBottom = normBottom
                )
            }
            when (val selection = PrimaryFaceSelector.select(candidates, stickyTrackingId)) {
                is PrimaryFaceSelection.Selected -> faces[selection.index]
                PrimaryFaceSelection.AmbiguousSideBySide -> {
                    stickyTrackingId = null
                    preDecodedUpright?.recycle()
                    emitMultipleFaces(faces.size, frameLuma, wallNow)
                    return
                }
                PrimaryFaceSelection.None -> {
                    stickyTrackingId = null
                    preDecodedUpright?.recycle()
                    emitEmptyFace(frameLuma, wallNow)
                    return
                }
            }
        }

        stickyTrackingId = selectedFace.trackingId
        processSingleFace(
            face = selectedFace,
            imageProxy = imageProxy,
            preDecodedUpright = preDecodedUpright,
            rotation = rotation,
            uprightWidth = uprightWidth,
            uprightHeight = uprightHeight,
            fallbackFrameLuma = frameLuma,
            wallNow = wallNow
        )
    }

    private fun processSingleFace(
        face: Face,
        imageProxy: ImageProxy?,
        preDecodedUpright: Bitmap?,
        rotation: Int,
        uprightWidth: Int,
        uprightHeight: Int,
        fallbackFrameLuma: Float,
        wallNow: Long
    ) {
        val box = face.boundingBox
        val normLeft = (box.left.toFloat() / uprightWidth).coerceIn(0f, 1f)
        val normTop = (box.top.toFloat() / uprightHeight).coerceIn(0f, 1f)
        val normRight = (box.right.toFloat() / uprightWidth).coerceIn(0f, 1f)
        val normBottom = (box.bottom.toFloat() / uprightHeight).coerceIn(0f, 1f)
        val normalized = if (isFrontCamera) {
            RectF(1f - normRight, normTop, 1f - normLeft, normBottom)
        } else {
            RectF(normLeft, normTop, normRight, normBottom)
        }

        val thresholds = prefilterThresholds?.invoke()
        if (thresholds != null) {
            val geometricIssue = FaceQualityAnalyzer.evaluateGeometry(
                faceCount = 1,
                normalizedBox = normalized,
                headEulerAngleX = face.headEulerAngleX,
                headEulerAngleY = face.headEulerAngleY,
                headEulerAngleZ = face.headEulerAngleZ,
                thresholds = thresholds
            )
            if (geometricIssue != null) {
                preDecodedUpright?.recycle()
                postObservation(
                    FaceObservation(
                        faceCount = 1,
                        normalizedBox = normalized,
                        trackingId = face.trackingId,
                        headEulerAngleX = face.headEulerAngleX,
                        headEulerAngleY = face.headEulerAngleY,
                        headEulerAngleZ = face.headEulerAngleZ,
                        leftEyeOpenProb = face.leftEyeOpenProbability,
                        rightEyeOpenProb = face.rightEyeOpenProbability,
                        meanLuma = fallbackFrameLuma,
                        sharpnessScore = 0f,
                        alignedFaceBitmap = null,
                        timestampMs = wallNow
                    )
                )
                return
            }
        }

        if (shouldExtractCrop?.invoke(face.trackingId) == false) {
            preDecodedUpright?.recycle()
            postObservation(
                FaceObservation(
                    faceCount = 1,
                    normalizedBox = normalized,
                    trackingId = face.trackingId,
                    headEulerAngleX = face.headEulerAngleX,
                    headEulerAngleY = face.headEulerAngleY,
                    headEulerAngleZ = face.headEulerAngleZ,
                    leftEyeOpenProb = face.leftEyeOpenProbability,
                    rightEyeOpenProb = face.rightEyeOpenProbability,
                    meanLuma = fallbackFrameLuma,
                    sharpnessScore = 0f,
                    alignedFaceBitmap = null,
                    timestampMs = wallNow
                )
            )
            return
        }

        val leftEye = face.getLandmark(FaceLandmark.LEFT_EYE)?.position
        val rightEye = face.getLandmark(FaceLandmark.RIGHT_EYE)?.position
        val noseBase = face.getLandmark(FaceLandmark.NOSE_BASE)?.position
        val mouthLeft = face.getLandmark(FaceLandmark.MOUTH_LEFT)?.position
        val mouthRight = face.getLandmark(FaceLandmark.MOUTH_RIGHT)?.position
        val hasEyes = leftEye != null && rightEye != null
        val hasNose = noseBase != null
        val hasMouth = mouthLeft != null || mouthRight != null
        val landmarks5 = if (leftEye != null && rightEye != null && noseBase != null &&
            mouthLeft != null && mouthRight != null
        ) {
            FaceLandmark5(
                leftEyeX = leftEye.x,
                leftEyeY = leftEye.y,
                rightEyeX = rightEye.x,
                rightEyeY = rightEye.y,
                noseBaseX = noseBase.x,
                noseBaseY = noseBase.y,
                mouthLeftX = mouthLeft.x,
                mouthLeftY = mouthLeft.y,
                mouthRightX = mouthRight.x,
                mouthRightY = mouthRight.y
            )
        } else {
            null
        }

        val fallbackTransform = FaceCropAlignment.computeTransform(
            boxLeft = box.left.toFloat(),
            boxTop = box.top.toFloat(),
            boxRight = box.right.toFloat(),
            boxBottom = box.bottom.toFloat(),
            leftEyeX = leftEye?.x,
            leftEyeY = leftEye?.y,
            rightEyeX = rightEye?.x,
            rightEyeY = rightEye?.y,
            fallbackRollDegrees = face.headEulerAngleZ
        )
        val outSize = fallbackTransform.cropSidePx.toInt().coerceIn(112, 224)
        val sim5 = landmarks5?.let {
            FaceCropAlignment.computeSimilarityTransform5Point(it, outSize = outSize)
        }

        var contextCrop: Bitmap? = null
        val rawCrop = if (preDecodedUpright != null) {
            runCatching {
                val aligned = if (sim5 != null) {
                    extractAlignedFace5Point(preDecodedUpright, sim5, outSize, preRotatedDegrees = 0)
                } else {
                    extractAlignedFace(preDecodedUpright, fallbackTransform, preRotatedDegrees = 0)
                }
                if (extractAntiSpoofContextCrop) {
                    contextCrop = runCatching {
                        extractContextCropBitmap(
                            source = preDecodedUpright,
                            boxLeft = box.left.toFloat(),
                            boxTop = box.top.toFloat(),
                            boxRight = box.right.toFloat(),
                            boxBottom = box.bottom.toFloat(),
                            preRotatedDegrees = 0,
                            scale = 2.7f,
                            outSize = ANTI_SPOOF_CONTEXT_CROP_SIZE
                        )
                    }.getOrNull()
                }
                aligned
            }.getOrNull().also { preDecodedUpright.recycle() }
        } else if (imageProxy != null) {
            val sensorBitmap = runCatching { imageProxy.toBitmap() }.getOrNull()
            if (sensorBitmap != null) {
                runCatching {
                    val aligned = if (sim5 != null) {
                        extractAlignedFace5Point(sensorBitmap, sim5, outSize, preRotatedDegrees = rotation)
                    } else {
                        extractAlignedFace(sensorBitmap, fallbackTransform, preRotatedDegrees = rotation)
                    }
                    if (extractAntiSpoofContextCrop) {
                        contextCrop = runCatching {
                            extractContextCropBitmap(
                                source = sensorBitmap,
                                boxLeft = box.left.toFloat(),
                                boxTop = box.top.toFloat(),
                                boxRight = box.right.toFloat(),
                                boxBottom = box.bottom.toFloat(),
                                preRotatedDegrees = rotation,
                                scale = 2.7f,
                                outSize = ANTI_SPOOF_CONTEXT_CROP_SIZE
                            )
                        }.getOrNull()
                    }
                    aligned
                }.getOrNull().also { sensorBitmap.recycle() }
            } else {
                null
            }
        } else {
            null
        }

        val occlusionDetected = if (thresholds?.checkOcclusion != false) {
            runCatching {
                FaceQualityAnalyzer.detectOcclusion(
                    bitmap = rawCrop,
                    landmarksPresent = face.allLandmarks.isNotEmpty(),
                    hasEyes = hasEyes,
                    hasNose = hasNose,
                    hasMouth = hasMouth,
                    headEulerAngleY = face.headEulerAngleY
                )
            }.getOrDefault(false)
        } else {
            false
        }

        val finalCrop: Bitmap?
        val measuredLuma: Float
        val measuredSharpness: Float
        if (rawCrop != null) {
            val (rawLuma, rawSharpness) = FaceQualityAnalyzer.measureLumaAndSharpness(rawCrop)
            measuredLuma = rawLuma
            measuredSharpness = rawSharpness
            val failedPhotometric = thresholds != null && (
                (thresholds.checkOcclusion && occlusionDetected) ||
                    rawLuma < thresholds.minMeanLuma ||
                    rawLuma > thresholds.maxMeanLuma ||
                    rawSharpness < thresholds.minSharpness
                )
            if (failedPhotometric) {
                rawCrop.recycle()
                contextCrop?.recycle()
                contextCrop = null
                finalCrop = null
            } else if (adaptiveLightingEnabled && !deferLightingNormalization) {
                val litCrop = runCatching { FaceLightingNormalizer.normalizeBitmap(rawCrop) }.getOrNull()
                if (litCrop != null) {
                    rawCrop.recycle()
                    finalCrop = litCrop
                } else {
                    finalCrop = rawCrop
                }
            } else {
                finalCrop = rawCrop
            }
        } else {
            contextCrop?.recycle()
            contextCrop = null
            finalCrop = null
            measuredLuma = fallbackFrameLuma
            measuredSharpness = 0f
        }

        postObservation(
            FaceObservation(
                faceCount = 1,
                normalizedBox = normalized,
                trackingId = face.trackingId,
                headEulerAngleX = face.headEulerAngleX,
                headEulerAngleY = face.headEulerAngleY,
                headEulerAngleZ = face.headEulerAngleZ,
                leftEyeOpenProb = face.leftEyeOpenProbability,
                rightEyeOpenProb = face.rightEyeOpenProbability,
                meanLuma = measuredLuma,
                sharpnessScore = measuredSharpness,
                alignedFaceBitmap = finalCrop,
                timestampMs = wallNow,
                occlusionDetected = occlusionDetected,
                landmarks5 = landmarks5,
                antiSpoofContextBitmap = contextCrop
            )
        )
    }

    private fun rotateUpright(source: Bitmap, rotationDegrees: Int): Bitmap {
        if (rotationDegrees == 0) return source
        val m = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, m, false).also {
            source.recycle()
        }
    }

    private fun extractAlignedFace(
        source: Bitmap,
        transform: CanonicalFaceTransform,
        preRotatedDegrees: Int
    ): Bitmap {
        val side = transform.cropSidePx.coerceAtLeast(32f)
        val outSize = side.toInt().coerceIn(112, 224)
        val scale = outSize.toFloat() / side
        val matrix = Matrix().apply {
            when (preRotatedDegrees) {
                90 -> {
                    postRotate(90f)
                    postTranslate(source.height.toFloat(), 0f)
                }
                180 -> {
                    postRotate(180f)
                    postTranslate(source.width.toFloat(), source.height.toFloat())
                }
                270 -> {
                    postRotate(270f)
                    postTranslate(0f, source.width.toFloat())
                }
            }
            postTranslate(-transform.centerX, -transform.centerY)
            postRotate(transform.straightenDegrees)
            postScale(scale, scale)
            postTranslate(outSize * 0.5f, outSize * 0.5f)
        }
        val output = Bitmap.createBitmap(outSize, outSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        // Neutral mid-gray avoids harsh -1.0 black triangle bias if a crop nears frame boundary.
        canvas.drawColor(Color.rgb(128, 128, 128))
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        canvas.drawBitmap(source, matrix, paint)
        return output
    }

    private fun extractAlignedFace5Point(
        source: Bitmap,
        transform: SimilarityTransform2D,
        outSize: Int,
        preRotatedDegrees: Int
    ): Bitmap {
        val uprightMatrix = Matrix().apply {
            when (preRotatedDegrees) {
                90 -> {
                    postRotate(90f)
                    postTranslate(source.height.toFloat(), 0f)
                }
                180 -> {
                    postRotate(180f)
                    postTranslate(source.width.toFloat(), source.height.toFloat())
                }
                270 -> {
                    postRotate(270f)
                    postTranslate(0f, source.width.toFloat())
                }
            }
        }
        val simMatrix = Matrix().apply { setValues(transform.values) }
        uprightMatrix.postConcat(simMatrix)

        val output = Bitmap.createBitmap(outSize, outSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(Color.rgb(128, 128, 128))
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        canvas.drawBitmap(source, uprightMatrix, paint)
        return output
    }

    private fun sampleYPlaneLuma(image: Image): Float {
        return runCatching {
            val plane = image.planes.firstOrNull() ?: return 128f
            val buffer = plane.buffer.duplicate()
            buffer.rewind()
            val total = buffer.remaining()
            if (total <= 0) return 128f
            val step = (total / 480).coerceAtLeast(1)
            var sum = 0L
            var count = 0
            var pos = 0
            while (pos < total) {
                sum += (buffer.get(pos).toInt() and 0xFF)
                count++
                pos += step
            }
            if (count == 0) 128f else sum.toFloat() / count.toFloat()
        }.getOrDefault(128f)
    }

    private fun extractContextCropBitmap(
        source: Bitmap,
        boxLeft: Float,
        boxTop: Float,
        boxRight: Float,
        boxBottom: Float,
        preRotatedDegrees: Int,
        scale: Float,
        outSize: Int
    ): Bitmap {
        val cropRect = FaceCropAlignment.computePaddedContextSquareCropRect(
            boxLeft = boxLeft,
            boxTop = boxTop,
            boxRight = boxRight,
            boxBottom = boxBottom,
            scale = scale
        )
        val matrix = Matrix().apply {
            when (preRotatedDegrees) {
                90 -> {
                    postRotate(90f)
                    postTranslate(source.height.toFloat(), 0f)
                }
                180 -> {
                    postRotate(180f)
                    postTranslate(source.width.toFloat(), source.height.toFloat())
                }
                270 -> {
                    postRotate(270f)
                    postTranslate(0f, source.width.toFloat())
                }
            }
            postTranslate(-cropRect.left.toFloat(), -cropRect.top.toFloat())
            postScale(
                outSize.toFloat() / cropRect.width.toFloat(),
                outSize.toFloat() / cropRect.height.toFloat()
            )
        }
        val output = Bitmap.createBitmap(outSize, outSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(Color.rgb(128, 128, 128))
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        canvas.drawBitmap(source, matrix, paint)
        return output
    }

    fun release() {
        released = true
        mainHandler.removeCallbacksAndMessages(null)
        if (inFlightFrames.get() <= 0) {
            scheduleFinalizeRelease()
        }
    }

    companion object {
        private const val ANTI_SPOOF_CONTEXT_CROP_SIZE = 128
    }
}
