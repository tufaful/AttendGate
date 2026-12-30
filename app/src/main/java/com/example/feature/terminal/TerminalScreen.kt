package com.example.feature.terminal

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.audio.PunchHapticFeedback
import com.example.core.camera.FaceCameraAnalyzer
import com.example.core.common.ClockIntegrityTracker
import com.example.core.database.PunchEventType
import com.example.core.database.TerminalState
import com.example.core.designsystem.LocalTerminalStatusColors
import com.example.core.localization.LocalAppLanguage

@Composable
fun TerminalScreen(
    viewModel: TerminalViewModel,
    onOpenAdmin: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val language = LocalAppLanguage.current
    val statusColors = LocalTerminalStatusColors.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val zoneId = remember(state.config.organizationTimezone) {
        ClockIntegrityTracker.safeZoneId(state.config.organizationTimezone)
    }

    var permissionDeniedOnce by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        permissionDeniedOnce = !granted
        viewModel.onCameraPermissionChanged(granted)
    }

    var autoPromptedPermissionOnWake by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.refreshModelStatus()
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        viewModel.onCameraPermissionChanged(granted)
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                    PackageManager.PERMISSION_GRANTED
                viewModel.onCameraPermissionChanged(granted)
                if (granted) permissionDeniedOnce = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val cameraShouldRender = state.isCameraActive || !state.config.standbyDashboardEnabled

    LaunchedEffect(cameraShouldRender, state.hasCameraPermission) {
        if (cameraShouldRender) {
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
            if (granted != state.hasCameraPermission) {
                viewModel.onCameraPermissionChanged(granted)
            }
            if (!granted && !autoPromptedPermissionOnWake) {
                autoPromptedPermissionOnWake = true
                permissionLauncher.launch(Manifest.permission.CAMERA)
            }
        } else {
            autoPromptedPermissionOnWake = false
        }
    }

    StandbySensorEffect(
        standbyListening = state.config.standbyDashboardEnabled && !state.isCameraActive,
        onCapabilitiesDetected = viewModel::updateSensorCapabilities,
        onWakeTriggered = viewModel::wakeCamera
    )

    DisposableEffect(Unit) {
        onDispose { viewModel.onTerminalScreenDisposed() }
    }

    val faceAnalyzer = remember(
        cameraShouldRender,
        state.config.useFrontCamera,
        state.config.adaptiveLightingEnabled,
        state.config.queueFrontFaceModeEnabled
    ) {
        if (!cameraShouldRender) {
            null
        } else {
            FaceCameraAnalyzer(
                minIntervalMs = 50L,
                isFrontCamera = state.config.useFrontCamera,
                adaptiveLightingEnabled = state.config.adaptiveLightingEnabled,
                prefilterThresholds = viewModel::currentQualityThresholds,
                shouldExtractCrop = viewModel::shouldExtractCropForFrame,
                deferLightingNormalization = true,
                extractAntiSpoofContextCrop = true,
                queueFrontFaceMode = state.config.queueFrontFaceModeEnabled,
                onObservation = viewModel::onFaceObservation,
                onAnalyzerError = viewModel::onCameraError
            )
        }
    }
    DisposableEffect(faceAnalyzer) {
        onDispose { faceAnalyzer?.release() }
    }

    val activeSuccessBanner = state.activeBanner as? TerminalResultBanner.Success
    val isOutSuccess = activeSuccessBanner?.event?.eventType?.let {
        it == PunchEventType.OUT.name || it == PunchEventType.BREAK_OUT.name
    } == true

    LaunchedEffect(state.activeBanner?.createdAtMs) {
        when (state.activeBanner) {
            is TerminalResultBanner.Duplicate -> PunchHapticFeedback.trigger(context, isDuplicate = true)
            is TerminalResultBanner.Failure -> PunchHapticFeedback.trigger(context, isDuplicate = false)
            else -> Unit // No vibration on success
        }
    }

    val accentColor by animateColorAsState(
        targetValue = when {
            isOutSuccess -> statusColors.warning
            state.terminalState == TerminalState.READY || state.terminalState == TerminalState.FACE_DETECTED -> MaterialTheme.colorScheme.primary
            state.terminalState == TerminalState.IMAGE_QUALITY_CHECK -> statusColors.warning
            state.terminalState == TerminalState.LIVENESS_CHECK || state.terminalState == TerminalState.IDENTIFYING || state.terminalState == TerminalState.PUNCH_PROCESSING -> statusColors.info
            state.terminalState == TerminalState.EMPLOYEE_FOUND || state.terminalState == TerminalState.PUNCH_SUCCESS -> statusColors.verified
            state.terminalState == TerminalState.DUPLICATE_PUNCH -> statusColors.warning
            state.terminalState == TerminalState.UNKNOWN_FACE || state.terminalState == TerminalState.LIVENESS_FAILED || state.terminalState == TerminalState.DEVICE_ERROR -> statusColors.danger
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        label = "terminal_accent"
    )

    val fullScreenBanner = state.activeBanner.takeIf {
        it is TerminalResultBanner.Success || it is TerminalResultBanner.Duplicate
    }
    val failureBanner = state.activeBanner as? TerminalResultBanner.Failure
    var lastFullScreenBanner by remember { mutableStateOf<TerminalResultBanner?>(null) }
    var lastFailureBanner by remember { mutableStateOf<TerminalResultBanner.Failure?>(null) }
    if (fullScreenBanner != null) lastFullScreenBanner = fullScreenBanner
    if (failureBanner != null) lastFailureBanner = failureBanner

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            TerminalTopBar(
                nowUtcMs = state.nowUtcMs,
                zoneId = zoneId,
                punchMode = state.config.terminalPunchMode,
                voiceEnabled = state.config.voiceFeedbackEnabled,
                isUsbConnected = state.isUsbDeviceConnected,
                usbDeviceName = state.usbDeviceName,
                language = language,
                showHeaderClock = cameraShouldRender,
                onToggleLanguage = viewModel::toggleLanguage,
                onOpenAdmin = onOpenAdmin
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                if (cameraShouldRender) {
                    BiometricViewportCard(
                        state = state,
                        accentColor = accentColor,
                        analyzer = faceAnalyzer,
                        showOpenSettings = permissionDeniedOnce,
                        onRequestCamera = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                        onOpenAppSettings = {
                            val intent = Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", context.packageName, null)
                            )
                            context.startActivity(intent)
                        },
                        onCameraBound = viewModel::onCameraBound,
                        onCameraError = viewModel::onCameraError,
                        onToggleLens = viewModel::toggleCameraLens,
                        onToggleLightBoost = viewModel::toggleLightBoost,
                        onSleepCamera = { viewModel.sleepCameraToDashboard(force = true) },
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    MinimalStandbyDashboard(
                        nowUtcMs = state.nowUtcMs,
                        zoneId = zoneId,
                        language = language,
                        sensorCapabilities = state.sensorCapabilities,
                        hasBanner = state.activeBanner != null,
                        wallpaperTheme = state.config.wallpaperTheme,
                        wallpaperUri = state.config.wallpaperUri,
                        onTapToScan = { viewModel.wakeCamera(StandbyWakeSource.TAP) },
                        modifier = Modifier.fillMaxSize()
                    )
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = failureBanner != null,
                    enter = slideInVertically(
                        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                        initialOffsetY = { it / 2 }
                    ) + fadeIn(tween(160)),
                    exit = slideOutVertically(
                        animationSpec = tween(160),
                        targetOffsetY = { it / 2 }
                    ) + fadeOut(tween(150)),
                    modifier = Modifier
                        .widthIn(max = 560.dp)
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 16.dp, vertical = 16.dp)
                ) {
                    val banner = failureBanner ?: lastFailureBanner
                    if (banner != null) {
                        FloatingFailureBanner(
                            banner = banner,
                            onDismiss = viewModel::dismissBannerNow
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = fullScreenBanner != null,
            enter = fadeIn(tween(180)) + scaleIn(
                initialScale = 0.94f,
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow)
            ),
            exit = fadeOut(tween(150)) + scaleOut(
                targetScale = 0.97f,
                animationSpec = tween(150)
            ),
            modifier = Modifier.fillMaxSize()
        ) {
            when (val banner = fullScreenBanner ?: lastFullScreenBanner) {
                is TerminalResultBanner.Success -> FullScreenSuccessOverlay(
                    banner = banner,
                    zoneId = zoneId,
                    onDismiss = viewModel::dismissBannerNow
                )
                is TerminalResultBanner.Duplicate -> FullScreenDuplicateOverlay(
                    banner = banner,
                    zoneId = zoneId,
                    onDismiss = viewModel::dismissBannerNow
                )
                else -> Unit
            }
        }
    }
}
