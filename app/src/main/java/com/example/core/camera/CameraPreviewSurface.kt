package com.example.core.camera

import android.graphics.RectF
import android.os.SystemClock
import android.util.Size
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

@Composable
fun CameraPreviewSurface(
    useFrontCamera: Boolean,
    analyzer: ImageAnalysis.Analyzer?,
    contentDesc: String,
    onCameraBound: () -> Unit,
    onCameraError: (String) -> Unit,
    modifier: Modifier = Modifier,
    observedLuma: Float? = null,
    faceBoxNormalized: RectF? = null,
    adaptiveExposureEnabled: Boolean = true,
    autoFocusEnabled: Boolean = true,
    lightBoostEnabled: Boolean = false
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }
    val executor = remember { Executors.newSingleThreadExecutor() }
    val safeAnalysisExecutor = remember(executor) {
        Executor { command ->
            if (!executor.isShutdown) {
                try {
                    executor.execute(command)
                } catch (_: RejectedExecutionException) {
                    // Ignore late CameraX callback arriving while ImageAnalysis is unbinding.
                }
            }
        }
    }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var currentExposureIdx by remember { mutableIntStateOf(0) }
    var lastExposureAdjustMs by remember { mutableLongStateOf(0L) }
    var lastMeteringMs by remember { mutableLongStateOf(0L) }
    var lastMeteringTarget by remember { mutableStateOf<FaceMeteringTarget?>(null) }

    DisposableEffect(lifecycleOwner, useFrontCamera, analyzer) {
        val providerFuture = ProcessCameraProvider.getInstance(context)
        var cameraProvider: ProcessCameraProvider? = null
        var boundImageAnalysis: ImageAnalysis? = null
        var isDisposed = false
        val listener = Runnable {
            if (isDisposed) return@Runnable
            runCatching {
                val provider = providerFuture.get()
                if (isDisposed) {
                    provider.unbindAll()
                    return@Runnable
                }
                cameraProvider = provider
                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }
                val desiredSelector = if (useFrontCamera && provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) {
                    CameraSelector.DEFAULT_FRONT_CAMERA
                } else if (provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) {
                    CameraSelector.DEFAULT_BACK_CAMERA
                } else {
                    error("No usable camera lens available on this device.")
                }

                provider.unbindAll()
                val camera = if (analyzer != null) {
                    val resolutionSelector = ResolutionSelector.Builder()
                        .setResolutionStrategy(
                            ResolutionStrategy(
                                Size(640, 480),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                            )
                        )
                        .build()
                    val imageAnalysis = ImageAnalysis.Builder()
                        .setResolutionSelector(resolutionSelector)
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                        .also { it.setAnalyzer(safeAnalysisExecutor, analyzer) }
                    boundImageAnalysis = imageAnalysis
                    provider.bindToLifecycle(lifecycleOwner, desiredSelector, preview, imageAnalysis)
                } else {
                    boundImageAnalysis = null
                    provider.bindToLifecycle(lifecycleOwner, desiredSelector, preview)
                }
                boundCamera = camera
                currentExposureIdx = camera.cameraInfo.exposureState.exposureCompensationIndex
                onCameraBound()
            }.onFailure { err ->
                if (!isDisposed) {
                    onCameraError(err.message ?: "Unable to start camera preview.")
                }
            }
        }
        providerFuture.addListener(listener, ContextCompat.getMainExecutor(context))

        onDispose {
            isDisposed = true
            boundCamera = null
            lastMeteringTarget = null
            lastMeteringMs = 0L
            runCatching { boundImageAnalysis?.clearAnalyzer() }
            boundImageAnalysis = null
            runCatching { cameraProvider?.unbindAll() }
        }
    }

    // Rear LED torch control when light boost is toggled
    LaunchedEffect(boundCamera, useFrontCamera, lightBoostEnabled) {
        val cam = boundCamera ?: return@LaunchedEffect
        if (cam.cameraInfo.hasFlashUnit()) {
            runCatching { cam.cameraControl.enableTorch(!useFrontCamera && lightBoostEnabled) }
        }
    }

    // Adaptive auto-exposure compensation for dark hallways or harsh sunlight
    LaunchedEffect(boundCamera, observedLuma, adaptiveExposureEnabled, lightBoostEnabled) {
        val cam = boundCamera ?: return@LaunchedEffect
        val exposureState = cam.cameraInfo.exposureState
        if (!exposureState.isExposureCompensationSupported) return@LaunchedEffect
        val range = exposureState.exposureCompensationRange

        if (!adaptiveExposureEnabled && !lightBoostEnabled) {
            if (currentExposureIdx != 0 && range.contains(0)) {
                currentExposureIdx = 0
                runCatching { cam.cameraControl.setExposureCompensationIndex(0) }
            }
            return@LaunchedEffect
        }

        val now = SystemClock.elapsedRealtime()
        if (now - lastExposureAdjustMs < 950L) return@LaunchedEffect

        val luma = observedLuma ?: return@LaunchedEffect
        val maxBoost = (range.upper * 0.75f).roundToInt().coerceAtLeast(1).coerceAtMost(range.upper)
        val minCut = (range.lower * 0.6f).roundToInt().coerceAtMost(0).coerceAtLeast(range.lower)

        val desiredIdx = when {
            lightBoostEnabled && luma < 120f -> (currentExposureIdx + 1).coerceAtMost(maxBoost)
            luma < 45f -> (currentExposureIdx + 1).coerceAtMost(maxBoost)
            luma in 45f..70f && currentExposureIdx < 0 -> currentExposureIdx + 1
            luma > 220f -> (currentExposureIdx - 1).coerceAtLeast(minCut)
            luma in 115f..170f && currentExposureIdx > 0 -> currentExposureIdx - 1
            else -> currentExposureIdx
        }.coerceIn(range.lower, range.upper)

        if (desiredIdx != currentExposureIdx) {
            lastExposureAdjustMs = now
            currentExposureIdx = desiredIdx
            runCatching { cam.cameraControl.setExposureCompensationIndex(desiredIdx) }
        }
    }

    // Smart face-centered AF/AE/AWB metering:
    // - Locks AF onto the active face on arrival (decoupled from adaptiveExposureEnabled)
    // - Applies deadband + cooldown so slight jitters never cause lens hunting mid-scan
    // - Falls back gracefully to AE/AWB on fixed-focus cameras that do not support FLAG_AF
    LaunchedEffect(boundCamera, faceBoxNormalized, adaptiveExposureEnabled, autoFocusEnabled) {
        if (!autoFocusEnabled && !adaptiveExposureEnabled) return@LaunchedEffect
        val cam = boundCamera ?: return@LaunchedEffect
        val box = faceBoxNormalized ?: return@LaunchedEffect
        val w = previewView.width
        val h = previewView.height
        if (w <= 0 || h <= 0) return@LaunchedEffect

        val target = FaceFocusMeteringPolicy.toTarget(box.left, box.top, box.right, box.bottom)
        val now = SystemClock.elapsedRealtime()
        val elapsed = if (lastMeteringMs == 0L) Long.MAX_VALUE else now - lastMeteringMs
        if (!FaceFocusMeteringPolicy.shouldTrigger(target, lastMeteringTarget, elapsed)) {
            return@LaunchedEffect
        }

        val pt = previewView.meteringPointFactory.createPoint(
            target.centerX * w,
            target.centerY * h,
            target.pointSize
        )
        val desiredFlags = FaceFocusMeteringPolicy.computeFlags(
            autoFocusFlag = FocusMeteringAction.FLAG_AF,
            autoExposureFlag = FocusMeteringAction.FLAG_AE,
            autoWhiteBalanceFlag = FocusMeteringAction.FLAG_AWB,
            includeAf = autoFocusEnabled,
            includeAeAwb = adaptiveExposureEnabled
        )
        if (desiredFlags == 0) return@LaunchedEffect

        val primaryAction = FocusMeteringAction.Builder(pt, desiredFlags)
            .setAutoCancelDuration(3, TimeUnit.SECONDS)
            .build()

        val actionToRun = if (cam.cameraInfo.isFocusMeteringSupported(primaryAction)) {
            primaryAction
        } else if (adaptiveExposureEnabled) {
            val fallbackAction = FocusMeteringAction.Builder(
                pt,
                FocusMeteringAction.FLAG_AE or FocusMeteringAction.FLAG_AWB
            )
                .setAutoCancelDuration(3, TimeUnit.SECONDS)
                .build()
            if (cam.cameraInfo.isFocusMeteringSupported(fallbackAction)) fallbackAction else null
        } else {
            null
        } ?: return@LaunchedEffect

        lastMeteringMs = now
        lastMeteringTarget = target
        runCatching { cam.cameraControl.startFocusAndMetering(actionToRun) }
    }

    // Release face focus/metering lock shortly after the person leaves so continuous AF resumes for the next user
    val hasFace = faceBoxNormalized != null
    LaunchedEffect(boundCamera, hasFace) {
        if (hasFace) return@LaunchedEffect
        val cam = boundCamera ?: return@LaunchedEffect
        if (lastMeteringTarget == null) return@LaunchedEffect
        delay(FaceFocusMeteringPolicy.CLEAR_DELAY_MS)
        lastMeteringTarget = null
        lastMeteringMs = 0L
        runCatching { cam.cameraControl.cancelFocusAndMetering() }
    }

    DisposableEffect(Unit) {
        onDispose { executor.shutdown() }
    }

    AndroidView(
        factory = { previewView },
        modifier = modifier.semantics { contentDescription = contentDesc }
    )
}
