package com.example.feature.terminal

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.RectF
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.CenterFocusWeak
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Update
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.core.biometric.QualityIssue
import com.example.core.camera.CameraPreviewSurface
import com.example.core.camera.FaceCameraAnalyzer
import com.example.core.common.ClockIntegrityTracker
import com.example.core.database.PunchEventType
import com.example.core.database.TerminalPunchMode
import com.example.core.database.TerminalState
import com.example.core.database.VerificationMethod
import com.example.core.designsystem.LocalTerminalStatusColors
import com.example.domain.usecase.attendance.DuplicateReason
import com.example.core.localization.AppLanguage
import com.example.core.localization.LocalAppLanguage
import com.example.core.localization.LocalAppStrings
import com.example.core.localization.formatLocalizedDate
import com.example.core.localization.formatLocalizedTime
import com.example.core.localization.toBengaliDigits
import java.time.ZoneId

@Composable
fun TerminalScreen(
    viewModel: TerminalViewModel,
    onOpenAdmin: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    val statusColors = LocalTerminalStatusColors.current
    val context = LocalContext.current
    val zoneId = remember(state.config.organizationTimezone) {
        ClockIntegrityTracker.safeZoneId(state.config.organizationTimezone)
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.onCameraPermissionChanged(granted)
    }

    var autoPromptedPermissionOnWake by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.refreshModelStatus()
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        viewModel.onCameraPermissionChanged(granted)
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
        state.config.adaptiveLightingEnabled
    ) {
        if (!cameraShouldRender) {
            null
        } else {
            FaceCameraAnalyzer(
                isFrontCamera = state.config.useFrontCamera,
                adaptiveLightingEnabled = state.config.adaptiveLightingEnabled,
                onObservation = viewModel::onFaceObservation,
                onAnalyzerError = viewModel::onCameraError
            )
        }
    }
    DisposableEffect(faceAnalyzer) {
        onDispose { faceAnalyzer?.release() }
    }

    val accentColor by animateColorAsState(
        targetValue = when (state.terminalState) {
            TerminalState.READY, TerminalState.FACE_DETECTED -> MaterialTheme.colorScheme.primary
            TerminalState.IMAGE_QUALITY_CHECK -> statusColors.warning
            TerminalState.LIVENESS_CHECK, TerminalState.IDENTIFYING, TerminalState.PUNCH_PROCESSING -> statusColors.info
            TerminalState.EMPLOYEE_FOUND, TerminalState.PUNCH_SUCCESS -> statusColors.verified
            TerminalState.DUPLICATE_PUNCH -> statusColors.warning
            TerminalState.UNKNOWN_FACE, TerminalState.LIVENESS_FAILED, TerminalState.DEVICE_ERROR -> statusColors.danger
            TerminalState.INITIALIZING -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        label = "terminal_accent"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF040810))
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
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
                        onRequestCamera = { permissionLauncher.launch(Manifest.permission.CAMERA) },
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

                // Non-blocking floating bottom HUD banner (works across live camera and standby dashboard)
                androidx.compose.animation.AnimatedVisibility(
                    visible = state.activeBanner != null,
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
                    when (val banner = state.activeBanner) {
                        is TerminalResultBanner.Success -> FloatingSuccessBanner(
                            banner = banner,
                            zoneId = zoneId,
                            onDismiss = viewModel::dismissBannerNow
                        )
                        is TerminalResultBanner.Duplicate -> FloatingDuplicateBanner(
                            banner = banner,
                            onDismiss = viewModel::dismissBannerNow
                        )
                        is TerminalResultBanner.Failure -> FloatingFailureBanner(
                            banner = banner,
                            onDismiss = viewModel::dismissBannerNow
                        )
                        null -> Unit
                    }
                }
            }
        }
    }
}

@Composable
private fun TerminalTopBar(
    nowUtcMs: Long,
    zoneId: ZoneId,
    punchMode: TerminalPunchMode,
    voiceEnabled: Boolean,
    isUsbConnected: Boolean,
    usbDeviceName: String?,
    language: AppLanguage,
    showHeaderClock: Boolean,
    onToggleLanguage: () -> Unit,
    onOpenAdmin: () -> Unit
) {
    val strings = LocalAppStrings.current
    val statusColors = LocalTerminalStatusColors.current
    val isBn = language == AppLanguage.BENGALI
    val timeText = formatLocalizedTime(nowUtcMs, zoneId, language, withSeconds = true)
    val dateText = formatLocalizedDate(nowUtcMs, zoneId, language)

    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        border = BorderStroke(0.5.dp, statusColors.borderSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_attendgate_foreground_1797046058509),
                    contentDescription = stringResource(R.string.cd_app_logo),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                )
                Spacer(Modifier.width(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = strings.appName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!voiceEnabled) {
                            Icon(
                                imageVector = Icons.Filled.VolumeOff,
                                contentDescription = if (isBn) "ভয়েস বন্ধ" else "Voice muted",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .size(13.dp)
                                    .testTag("voice_muted_indicator")
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        val (modeLabel, modeIcon, modeColor) = when (punchMode) {
                            TerminalPunchMode.IN_ONLY -> Triple(
                                if (isBn) "প্রবেশ" else "IN ONLY",
                                Icons.AutoMirrored.Filled.Login,
                                statusColors.verified
                            )
                            TerminalPunchMode.OUT_ONLY -> Triple(
                                if (isBn) "প্রস্থান" else "OUT ONLY",
                                Icons.AutoMirrored.Filled.Logout,
                                statusColors.warning
                            )
                            TerminalPunchMode.AUTO -> Triple(
                                if (isBn) "অটো" else "AUTO",
                                Icons.Filled.SwapHoriz,
                                MaterialTheme.colorScheme.primary
                            )
                        }
                        Surface(
                            color = modeColor.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(4.dp),
                            border = BorderStroke(0.8.dp, modeColor.copy(alpha = 0.5f)),
                            modifier = Modifier.testTag("terminal_mode_badge")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                            ) {
                                Icon(
                                    imageVector = modeIcon,
                                    contentDescription = modeLabel,
                                    tint = modeColor,
                                    modifier = Modifier.size(10.dp)
                                )
                                Spacer(Modifier.width(2.dp))
                                Text(
                                    text = modeLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = modeColor,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1
                                )
                            }
                        }

                        val usbColor = if (isUsbConnected) statusColors.verified else MaterialTheme.colorScheme.onSurfaceVariant
                        val usbText = if (isUsbConnected) {
                            usbDeviceName?.take(10) ?: if (isBn) "ফিঙ্গার রেডি" else "USB Ready"
                        } else {
                            if (isBn) "USB নেই" else "No USB"
                        }
                        Surface(
                            color = if (isUsbConnected) statusColors.verified.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(4.dp),
                            border = BorderStroke(0.8.dp, usbColor.copy(alpha = 0.45f)),
                            modifier = Modifier.testTag("usb_scanner_badge")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Fingerprint,
                                    contentDescription = usbText,
                                    tint = usbColor,
                                    modifier = Modifier.size(11.dp)
                                )
                                Spacer(Modifier.width(2.dp))
                                Text(
                                    text = usbText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = usbColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            if (showHeaderClock) {
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = timeText,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.testTag("live_digital_clock")
                    )
                    Text(
                        text = dateText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, statusColors.border),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onToggleLanguage)
                    .testTag("language_toggle_button")
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.padding(horizontal = 10.dp)
                ) {
                    Text(
                        text = if (language == AppLanguage.ENGLISH) "বাংলা" else "EN",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            IconButton(
                onClick = onOpenAdmin,
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .border(1.dp, statusColors.border, RoundedCornerShape(10.dp))
                    .testTag("admin_lock_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.AdminPanelSettings,
                    contentDescription = stringResource(R.string.cd_admin_lock),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun TerminalWallpaperBackground(
    wallpaperTheme: String,
    wallpaperUri: String?,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier) {
        if (wallpaperTheme == "CUSTOM" && !wallpaperUri.isNullOrBlank()) {
            AsyncImage(
                model = wallpaperUri,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f))
            )
        } else {
            val gradientColors = when (wallpaperTheme) {
                "EMERALD" -> listOf(Color(0xFF06281B), Color(0xFF0F4C3A), Color(0xFF1B4D3E))
                "SLATE" -> listOf(Color(0xFF111827), Color(0xFF1F2937), Color(0xFF374151))
                "AMETHYST" -> listOf(Color(0xFF1E1B4B), Color(0xFF312E81), Color(0xFF4C1D95))
                else -> listOf(Color(0xFF0D1B2A), Color(0xFF1B263B), Color(0xFF415A77))
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(gradientColors))
            )
        }
    }
}

@Composable
private fun MinimalStandbyDashboard(
    nowUtcMs: Long,
    zoneId: ZoneId,
    language: AppLanguage,
    sensorCapabilities: StandbySensorCapabilities,
    hasBanner: Boolean,
    wallpaperTheme: String,
    wallpaperUri: String?,
    onTapToScan: () -> Unit,
    modifier: Modifier = Modifier
) {
    val statusColors = LocalTerminalStatusColors.current
    val isBn = language == AppLanguage.BENGALI
    val timeText = formatLocalizedTime(nowUtcMs, zoneId, language, withSeconds = true)
    val dateText = formatLocalizedDate(nowUtcMs, zoneId, language)

    val pulseTransition = rememberInfiniteTransition(label = "standby_pulse")
    val ringScale by pulseTransition.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.07f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "standby_ring_scale"
    )
    val ringAlpha by pulseTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.78f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "standby_ring_alpha"
    )

    val sensorStatusText = when {
        sensorCapabilities.hasMotionSensor && sensorCapabilities.hasProximitySensor -> {
            if (isBn) "মোশন ও প্রক্সিমিটি সেন্সর সক্রিয়" else "Motion & Proximity Sensors Active"
        }
        sensorCapabilities.hasMotionSensor -> {
            if (isBn) "মোশন ওয়েক সক্রিয়" else "Motion Wake Active"
        }
        sensorCapabilities.hasProximitySensor -> {
            if (isBn) "প্রক্সিমিটি ওয়েক সক্রিয়" else "Proximity Wake Active"
        }
        else -> {
            if (isBn) "ট্যাপ-টু-স্ক্যান প্রস্তুত" else "Tap-to-Scan Ready"
        }
    }

    val promptText = if (sensorCapabilities.hasAnyHardwareSensor) {
        if (isBn) "ক্যামেরা চালু করতে ট্যাপ করুন বা কাছে আসুন" else "Tap anywhere or move near to scan"
    } else {
        if (isBn) "ক্যামেরা চালু করতে স্ক্রিনে ট্যাপ করুন" else "Tap anywhere on screen to scan"
    }

    val primaryColor = MaterialTheme.colorScheme.primary

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clickable(onClick = onTapToScan)
            .testTag("standby_dashboard")
    ) {
        TerminalWallpaperBackground(
            wallpaperTheme = wallpaperTheme,
            wallpaperUri = wallpaperUri,
            modifier = Modifier.fillMaxSize()
        )
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primaryColor.copy(alpha = 0.14f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = size.minDimension * 0.56f
                ),
                radius = size.minDimension * 0.56f,
                center = center
            )
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .widthIn(max = 520.dp)
                .padding(horizontal = 28.dp)
                .padding(bottom = if (hasBanner) 84.dp else 16.dp)
        ) {
            Text(
                text = timeText,
                style = MaterialTheme.typography.displayLarge.copy(
                    fontSize = 56.sp,
                    fontFeatureSettings = "tnum",
                    letterSpacing = 1.5.sp
                ),
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.testTag("standby_live_clock")
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = dateText,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            Spacer(Modifier.height(40.dp))

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(116.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(110.dp)
                        .graphicsLayer {
                            scaleX = ringScale
                            scaleY = ringScale
                            alpha = ringAlpha
                        }
                        .clip(CircleShape)
                        .border(1.5.dp, primaryColor.copy(alpha = 0.55f), CircleShape)
                )
                Surface(
                    shape = CircleShape,
                    color = Color(0xFF0B1524),
                    border = BorderStroke(1.5.dp, primaryColor.copy(alpha = 0.85f)),
                    shadowElevation = 6.dp,
                    modifier = Modifier.size(84.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.CenterFocusWeak,
                            contentDescription = promptText,
                            tint = primaryColor,
                            modifier = Modifier.size(38.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(22.dp))

            Text(
                text = promptText,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                textAlign = TextAlign.Center,
                modifier = Modifier.testTag("standby_wake_prompt")
            )

            Spacer(Modifier.height(14.dp))

            Surface(
                color = Color(0xFF0B1422),
                shape = RoundedCornerShape(100.dp),
                border = BorderStroke(
                    1.dp,
                    if (sensorCapabilities.hasAnyHardwareSensor) statusColors.verified.copy(alpha = 0.55f)
                    else statusColors.border
                )
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    Icon(
                        imageVector = if (sensorCapabilities.hasAnyHardwareSensor) {
                            Icons.Filled.Sensors
                        } else {
                            Icons.Filled.TouchApp
                        },
                        contentDescription = null,
                        tint = if (sensorCapabilities.hasAnyHardwareSensor) statusColors.verified else primaryColor,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = sensorStatusText,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (sensorCapabilities.hasAnyHardwareSensor) statusColors.verified else Color.White.copy(alpha = 0.85f)
                    )
                }
            }
        }
    }
}

@Composable
private fun BiometricViewportCard(
    state: TerminalUiState,
    accentColor: Color,
    analyzer: FaceCameraAnalyzer?,
    onRequestCamera: () -> Unit,
    onCameraBound: () -> Unit,
    onCameraError: (String) -> Unit,
    onToggleLens: () -> Unit,
    onToggleLightBoost: () -> Unit,
    onSleepCamera: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    val statusColors = LocalTerminalStatusColors.current
    val infiniteTransition = rememberInfiniteTransition(label = "scan_beam")
    val scanProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "beam_y"
    )

    val (stateLabel, guidanceText) = resolveStateCopy(state, strings)
    val fillLightActive = state.lightBoostEnabled && state.config.useFrontCamera && state.hasCameraPermission

    Surface(
        shape = RectangleShape,
        color = Color(0xFF040810),
        border = if (fillLightActive) {
            BorderStroke(10.dp, Color.White.copy(alpha = 0.92f))
        } else {
            null
        },
        modifier = modifier
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (state.hasCameraPermission) {
                CameraPreviewSurface(
                    useFrontCamera = state.config.useFrontCamera,
                    analyzer = analyzer,
                    contentDesc = stringResource(R.string.cd_camera_preview),
                    onCameraBound = onCameraBound,
                    onCameraError = onCameraError,
                    observedLuma = state.observedSceneLuma,
                    faceBoxNormalized = state.detectedBox,
                    adaptiveExposureEnabled = state.config.adaptiveLightingEnabled,
                    lightBoostEnabled = state.lightBoostEnabled,
                    modifier = Modifier.fillMaxSize()
                )
                // Subtle vignette so text HUD stays high-contrast on bright backgrounds
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color(0xAA070D17),
                                    Color.Transparent,
                                    Color.Transparent,
                                    Color(0xCC070D17)
                                )
                            )
                        )
                )
                FaceReticleOverlay(
                    accentColor = accentColor,
                    scanProgress = scanProgress,
                    animateBeam = state.terminalState in setOf(
                        TerminalState.READY,
                        TerminalState.FACE_DETECTED,
                        TerminalState.LIVENESS_CHECK,
                        TerminalState.IDENTIFYING
                    ),
                    livenessProgress = if (state.terminalState == TerminalState.LIVENESS_CHECK) state.livenessProgress else 0f,
                    detectedBox = state.detectedBox,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                // Real camera permission state
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.VideocamOff,
                        contentDescription = null,
                        tint = statusColors.warning,
                        modifier = Modifier.size(52.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = strings.errCameraPermission,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = onRequestCamera,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("grant_camera_button")
                    ) {
                        Text(strings.grantCameraPermission)
                    }
                }
            }

            // Top HUD chip + lens flip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(100.dp),
                    color = Color(0xCC0B1322),
                    border = BorderStroke(1.dp, accentColor)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(accentColor)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stateLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                            modifier = Modifier.testTag("terminal_state_badge")
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (state.config.standbyDashboardEnabled) {
                        state.standbyCountdownSeconds?.let { sec ->
                            val label = if (language == AppLanguage.BENGALI) {
                                "${toBengaliDigits(sec.toString())} সে."
                            } else {
                                "${sec}s"
                            }
                            Surface(
                                shape = RoundedCornerShape(100.dp),
                                color = Color(0xCC0B1322),
                                border = BorderStroke(1.dp, statusColors.borderSubtle),
                                modifier = Modifier.testTag("standby_countdown_chip")
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White.copy(alpha = 0.85f),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                        IconButton(
                            onClick = onSleepCamera,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(Color(0x990B1322))
                                .testTag("sleep_camera_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Bedtime,
                                contentDescription = if (language == AppLanguage.BENGALI) {
                                    "স্ট্যান্ডবাই ড্যাশবোর্ডে ফিরুন"
                                } else {
                                    "Return to Standby Dashboard"
                                },
                                tint = Color.White
                            )
                        }
                    }
                    if (state.hasCameraPermission) {
                        IconButton(
                            onClick = onToggleLightBoost,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(
                                    if (state.lightBoostEnabled) statusColors.warning.copy(alpha = 0.90f)
                                    else Color(0x990B1322)
                                )
                                .testTag("toggle_light_boost_button")
                        ) {
                            Icon(
                                imageVector = if (state.lightBoostEnabled) Icons.Filled.LightMode else Icons.Outlined.LightMode,
                                contentDescription = if (language == AppLanguage.BENGALI) "আলো বাড়ান" else "Toggle Light Boost",
                                tint = if (state.lightBoostEnabled) Color(0xFF0B1322) else Color.White
                            )
                        }
                        IconButton(
                            onClick = onToggleLens,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(Color(0x990B1322))
                                .testTag("toggle_camera_lens_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Cameraswitch,
                                contentDescription = stringResource(R.string.cd_toggle_camera),
                                tint = Color.White
                            )
                        }
                    }
                }
            }

            // Bottom live instruction bar (shown when no floating result card is active)
            if (state.activeBanner == null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (!state.modelInfo.isAvailable && state.hasCameraPermission) {
                        Surface(
                            color = statusColors.warningContainer.copy(alpha = 0.92f),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, statusColors.warning.copy(alpha = 0.6f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Filled.WarningAmber,
                                    contentDescription = null,
                                    tint = statusColors.warning,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = strings.errModelUnavailable,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = statusColors.warningOnContainer,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    Text(
                        text = guidanceText,
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                }
            }

        }
    }
}

@Composable
private fun FaceReticleOverlay(
    accentColor: Color,
    scanProgress: Float,
    animateBeam: Boolean,
    livenessProgress: Float,
    detectedBox: RectF?,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val frameW = (size.width * 0.62f).coerceAtMost(size.height * 0.68f)
        val frameH = frameW * 1.18f
        val left = (size.width - frameW) / 2f
        val top = (size.height - frameH) / 2f
        val cornerLen = frameW * 0.19f
        val strokePx = 4.5.dp.toPx()

        // Optional live face tracker bounding indicator
        if (detectedBox != null) {
            drawRoundRect(
                color = accentColor.copy(alpha = 0.28f),
                topLeft = Offset(detectedBox.left * size.width, detectedBox.top * size.height),
                size = Size(detectedBox.width() * size.width, detectedBox.height() * size.height),
                cornerRadius = CornerRadius(14.dp.toPx()),
                style = Stroke(width = 1.5.dp.toPx())
            )
        }

        // Top-left bracket
        drawLine(accentColor, Offset(left, top + cornerLen), Offset(left, top), strokePx, StrokeCap.Round)
        drawLine(accentColor, Offset(left, top), Offset(left + cornerLen, top), strokePx, StrokeCap.Round)
        // Top-right bracket
        drawLine(accentColor, Offset(left + frameW - cornerLen, top), Offset(left + frameW, top), strokePx, StrokeCap.Round)
        drawLine(accentColor, Offset(left + frameW, top), Offset(left + frameW, top + cornerLen), strokePx, StrokeCap.Round)
        // Bottom-left bracket
        drawLine(accentColor, Offset(left, top + frameH - cornerLen), Offset(left, top + frameH), strokePx, StrokeCap.Round)
        drawLine(accentColor, Offset(left, top + frameH), Offset(left + cornerLen, top + frameH), strokePx, StrokeCap.Round)
        // Bottom-right bracket
        drawLine(accentColor, Offset(left + frameW - cornerLen, top + frameH), Offset(left + frameW, top + frameH), strokePx, StrokeCap.Round)
        drawLine(accentColor, Offset(left + frameW, top + frameH), Offset(left + frameW, top + frameH - cornerLen), strokePx, StrokeCap.Round)

        // Sweeping horizontal biometric beam
        if (animateBeam) {
            val beamY = top + 12f + (frameH - 24f) * scanProgress
            drawLine(
                brush = Brush.horizontalGradient(
                    listOf(Color.Transparent, accentColor, Color.White.copy(alpha = 0.85f), accentColor, Color.Transparent),
                    startX = left,
                    endX = left + frameW
                ),
                start = Offset(left + 8f, beamY),
                end = Offset(left + frameW - 8f, beamY),
                strokeWidth = 2.5.dp.toPx()
            )
        }

        // Liveness challenge arc progress
        if (livenessProgress > 0f) {
            val arcMargin = 10.dp.toPx()
            drawArc(
                color = accentColor,
                startAngle = -90f,
                sweepAngle = 360f * livenessProgress.coerceIn(0f, 1f),
                useCenter = false,
                topLeft = Offset(left - arcMargin, top - arcMargin),
                size = Size(frameW + arcMargin * 2, frameH + arcMargin * 2),
                style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
            )
        }
    }
}

@Composable
private fun FloatingSuccessBanner(
    banner: TerminalResultBanner.Success,
    zoneId: ZoneId,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    val statusColors = LocalTerminalStatusColors.current
    val event = banner.event
    val isBn = language == AppLanguage.BENGALI
    val isIn = event.eventType == PunchEventType.IN.name || event.eventType == PunchEventType.BREAK_IN.name
    val badgeColor = if (isIn) statusColors.verified else statusColors.warning
    val displayName = if (isBn && event.employeeNameBnSnapshot.isNotBlank()) {
        event.employeeNameBnSnapshot
    } else {
        event.employeeNameSnapshot
    }
    val typeLabel = when (event.eventType) {
        PunchEventType.IN.name -> strings.checkIn
        PunchEventType.OUT.name -> strings.checkOut
        PunchEventType.BREAK_OUT.name -> strings.breakOut
        else -> strings.breakIn
    }
    val methodLabel = when (event.verificationMethod) {
        VerificationMethod.FACE.name -> strings.methodFace
        VerificationMethod.FINGERPRINT.name -> strings.methodFingerprint
        VerificationMethod.PIN.name -> strings.methodPin
        VerificationMethod.QR.name -> strings.methodQr
        else -> strings.methodAdminApproval
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color(0xEB091719),
        border = BorderStroke(1.5.dp, badgeColor.copy(alpha = 0.85f)),
        shadowElevation = 10.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onDismiss)
            .testTag("floating_punch_success_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(60.dp)
                        .clip(CircleShape)
                        .background(badgeColor.copy(alpha = 0.16f))
                        .border(2.dp, badgeColor, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (!event.employeePhotoUriSnapshot.isNullOrBlank()) {
                        AsyncImage(
                            model = event.employeePhotoUriSnapshot,
                            contentDescription = stringResource(R.string.cd_employee_photo),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = badgeColor,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${event.employeeCodeSnapshot}  •  ${event.departmentSnapshot}",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val methodIcon = if (event.verificationMethod == VerificationMethod.FINGERPRINT.name) {
                            Icons.Filled.Fingerprint
                        } else {
                            Icons.Filled.VerifiedUser
                        }
                        MetaPill(methodIcon, methodLabel, MaterialTheme.colorScheme.primary)
                        if (event.isLate) {
                            MetaPill(Icons.Filled.WarningAmber, "+${event.lateMinutes}m Late", statusColors.warning)
                        } else if (event.overtimeMinutes > 0) {
                            MetaPill(Icons.Filled.Storage, "+${event.overtimeMinutes}m OT", statusColors.verified)
                        }
                    }
                }

                Column(horizontalAlignment = Alignment.End) {
                    Surface(
                        color = badgeColor,
                        shape = RoundedCornerShape(100.dp)
                    ) {
                        Text(
                            text = typeLabel,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF070D17),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = formatLocalizedTime(event.captureTimestampUtcMs, zoneId, language, withSeconds = true),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = badgeColor
                    )
                }
            }

            if (banner.replacedPreviousOutUtcMs != null) {
                val prevText = formatLocalizedTime(banner.replacedPreviousOutUtcMs, zoneId, language, withSeconds = false)
                val newText = formatLocalizedTime(event.captureTimestampUtcMs, zoneId, language, withSeconds = false)
                Surface(
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("out_time_updated_banner")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Icon(Icons.Filled.Update, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                        Text(
                            text = if (isBn) {
                                "আউট টাইম আপডেট হয়েছে ($prevText → $newText)"
                            } else {
                                "OUT time updated ($prevText → $newText)"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            if (banner.missingPreviousIn) {
                Surface(
                    color = statusColors.warning.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, statusColors.warning.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("missing_previous_in_banner")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Icon(Icons.Filled.WarningAmber, contentDescription = null, tint = statusColors.warning, modifier = Modifier.size(14.dp))
                        Text(
                            text = if (isBn) "পূর্বের প্রবেশ (IN) পাওয়া যায়নি — ফ্ল্যাগড" else "No prior IN found — flagged",
                            style = MaterialTheme.typography.labelSmall,
                            color = statusColors.warningOnContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            if (banner.missingPreviousOut) {
                Text(
                    text = if (isBn) {
                        "পূর্বের সেশনের OUT অনুপস্থিত — নতুন IN হিসেবে সংরক্ষিত।"
                    } else {
                        "Previous session missing OUT — logged as new IN."
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = statusColors.warningOnContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun FloatingDuplicateBanner(
    banner: TerminalResultBanner.Duplicate,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    val statusColors = LocalTerminalStatusColors.current
    val isBn = LocalAppLanguage.current == AppLanguage.BENGALI
    val displayName = if (isBn && banner.employeeNameBn.isNotBlank()) {
        banner.employeeNameBn
    } else {
        banner.employeeName
    }
    val detailText = when (banner.reason) {
        DuplicateReason.ALREADY_CHECKED_IN -> if (isBn) {
            "আজকের প্রবেশ (IN) ইতিমধ্যেই রেকর্ড করা হয়েছে।"
        } else {
            "Already checked IN for today."
        }
        DuplicateReason.ALREADY_CHECKED_OUT -> if (isBn) {
            "আজকের প্রস্থান (OUT) ইতিমধ্যেই রেকর্ড করা হয়েছে।"
        } else {
            "Already checked OUT for today."
        }
        DuplicateReason.MIN_OUT_GAP -> {
            val waitLabel = formatWaitDuration(banner.retryAfterSeconds ?: 60, isBn)
            if (isBn) {
                "প্রস্থানের ন্যূনতম বিরতি বাকি ($waitLabel)।"
            } else {
                "Minimum OUT gap remaining ($waitLabel)."
            }
        }
        else -> {
            val suffix = banner.retryAfterSeconds?.let { " (${formatWaitDuration(it, isBn)})" }.orEmpty()
            "${strings.errDuplicatePunch}$suffix"
        }
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color(0xEB221706),
        border = BorderStroke(1.5.dp, statusColors.warning.copy(alpha = 0.9f)),
        shadowElevation = 10.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onDismiss)
            .testTag("floating_punch_duplicate_card")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(statusColors.warning.copy(alpha = 0.18f))
                    .border(1.5.dp, statusColors.warning, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.WarningAmber,
                    contentDescription = null,
                    tint = statusColors.warning,
                    modifier = Modifier.size(24.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = strings.stateDuplicatePunch,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = statusColors.warning
                )
                Text(
                    text = "$displayName (${banner.employeeCode})",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = detailText,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.85f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun FloatingFailureBanner(
    banner: TerminalResultBanner.Failure,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    val statusColors = LocalTerminalStatusColors.current
    val isBn = LocalAppLanguage.current == AppLanguage.BENGALI
    val headline = when {
        banner.code == "FINGERPRINT_MISMATCH" -> if (isBn) "ফিঙ্গারপ্রিন্ট মেলেনি" else "FINGERPRINT NOT RECOGNIZED"
        banner.code == "FINGERPRINT_DISABLED" -> if (isBn) "ফিঙ্গারপ্রিন্ট বন্ধ" else "FINGERPRINT DISABLED"
        banner.state == TerminalState.LIVENESS_FAILED -> strings.stateLivenessFailed
        banner.state == TerminalState.DEVICE_ERROR -> strings.stateDeviceError
        else -> strings.stateUnknownFace
    }
    val message = when (banner.code) {
        "LIVENESS_FAILED" -> strings.errLivenessFailed
        "MODEL_UNAVAILABLE" -> strings.errModelUnavailable
        "NO_ENROLLMENTS" -> strings.errEnrollmentUnavailable
        "UNKNOWN_FACE" -> strings.errUnknownFace
        "FINGERPRINT_MISMATCH" -> if (isBn) "নিবন্ধিত ফিঙ্গারপ্রিন্টের সাথে মেলেনি — আবার চেষ্টা করুন।" else "Fingerprint not enrolled or did not match."
        "FINGERPRINT_DISABLED" -> if (isBn) "সেটিংস থেকে ফিঙ্গারপ্রিন্ট পাঞ্চ চালু করুন।" else "Fingerprint punch is disabled in Settings."
        "AMBIGUOUS_MATCH" -> if (isBn) "একাধিক কর্মীর মুখ কাছাকাছি মিলে গেছে — নিরাপত্তার জন্য বাতিল।" else "Ambiguous close match between enrolled profiles."
        "MODEL_MISMATCH" -> if (isBn) "মডেল বা ডাইমেনশন বদলেছে — কর্মীর মুখ পুনঃনিবন্ধন (Re-Enroll) করুন।" else "Recognition model changed — please re-enroll employee face."
        else -> banner.detail.ifBlank { strings.errUnknownFace }
    }

    val diagnosticLine = remember(banner.code, banner.bestScore, banner.secondScore, banner.thresholdUsed, isBn) {
        val pct = { v: Float ->
            val p = (v.coerceIn(0f, 1f) * 100f).toInt().toString()
            if (isBn) "${toBengaliDigits(p)}%" else "$p%"
        }
        when {
            banner.code == "AMBIGUOUS_MATCH" && banner.bestScore != null && banner.secondScore != null -> {
                if (isBn) "১ম মিল: ${pct(banner.bestScore)}  •  ২য় মিল: ${pct(banner.secondScore)}"
                else "Top: ${pct(banner.bestScore)}  •  2nd: ${pct(banner.secondScore)}"
            }
            banner.code == "UNKNOWN_FACE" && banner.bestScore != null && banner.thresholdUsed != null -> {
                if (isBn) "সেরা মিল: ${pct(banner.bestScore)} (প্রয়োজন: ${pct(banner.thresholdUsed)})"
                else "Best match: ${pct(banner.bestScore)} (threshold: ${pct(banner.thresholdUsed)})"
            }
            else -> null
        }
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color(0xEB260A10),
        border = BorderStroke(1.5.dp, statusColors.danger.copy(alpha = 0.88f)),
        shadowElevation = 10.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onDismiss)
            .testTag("floating_punch_failure_card")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(statusColors.danger.copy(alpha = 0.18f))
                    .border(1.5.dp, statusColors.danger, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (banner.code.startsWith("FINGERPRINT")) Icons.Filled.Fingerprint else Icons.Filled.ErrorOutline,
                    contentDescription = null,
                    tint = statusColors.danger,
                    modifier = Modifier.size(24.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = headline,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = statusColors.danger
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.88f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (diagnosticLine != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = diagnosticLine,
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColors.warning,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("failure_diagnostic_score")
                    )
                }
            }
        }
    }
}

private fun formatWaitDuration(totalSeconds: Int, isBn: Boolean): String {
    val safe = totalSeconds.coerceAtLeast(1)
    fun digits(v: Int): String = if (isBn) toBengaliDigits(v.toString()) else v.toString()
    val hours = safe / 3600
    val minutes = (safe % 3600) / 60
    val seconds = safe % 60
    return when {
        hours > 0 && minutes > 0 -> if (isBn) "${digits(hours)} ঘণ্টা ${digits(minutes)} মিনিট" else "${hours}h ${minutes}m"
        hours > 0 -> if (isBn) "${digits(hours)} ঘণ্টা" else "${hours}h"
        minutes > 0 -> if (isBn) "${digits(minutes)} মিনিট" else "${minutes} min"
        else -> if (isBn) "${digits(seconds)} সেকেন্ড" else "${seconds}s"
    }
}

@Composable
private fun MetaPill(icon: ImageVector, label: String, color: Color) {
    Surface(
        color = color.copy(alpha = 0.16f),
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, color.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(5.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, color = Color.White)
        }
    }
}



private fun resolveStateCopy(
    state: TerminalUiState,
    strings: com.example.core.localization.AppStrings
): Pair<String, String> {
    if (state.terminalState == TerminalState.IMAGE_QUALITY_CHECK && state.qualityIssue != null) {
        val hint = when (state.qualityIssue) {
            QualityIssue.MULTIPLE_FACES -> strings.errMultipleFaces
            QualityIssue.TOO_FAR -> strings.errMoveCloser
            QualityIssue.TOO_CLOSE -> strings.errMoveBack
            QualityIssue.OFF_CENTER -> strings.errCenterFace
            QualityIssue.BAD_POSE -> strings.errLookStraight
            QualityIssue.LOW_LIGHT, QualityIssue.OVEREXPOSED, QualityIssue.BLURRY -> strings.errImproveLighting
            QualityIssue.NO_FACE -> strings.stateReadyHint
        }
        return strings.stateQualityCheck to hint
    }
    return when (state.terminalState) {
        TerminalState.INITIALIZING -> strings.stateInitializing to strings.stateInitializingHint
        TerminalState.READY -> strings.stateReady to strings.stateReadyHint
        TerminalState.FACE_DETECTED -> strings.stateFaceDetected to strings.stateFaceDetectedHint
        TerminalState.IMAGE_QUALITY_CHECK -> strings.stateQualityCheck to strings.stateQualityCheckHint
        TerminalState.LIVENESS_CHECK -> strings.stateLivenessCheck to strings.stateLivenessCheckHint
        TerminalState.IDENTIFYING -> strings.stateIdentifying to strings.stateIdentifyingHint
        TerminalState.EMPLOYEE_FOUND -> strings.stateEmployeeFound to strings.stateEmployeeFoundHint
        TerminalState.PUNCH_PROCESSING -> strings.statePunchProcessing to strings.statePunchProcessingHint
        TerminalState.PUNCH_SUCCESS -> strings.statePunchSuccess to ""
        TerminalState.UNKNOWN_FACE -> strings.stateUnknownFace to strings.errUnknownFace
        TerminalState.LIVENESS_FAILED -> strings.stateLivenessFailed to strings.errLivenessFailed
        TerminalState.DUPLICATE_PUNCH -> strings.stateDuplicatePunch to strings.errDuplicatePunch
        TerminalState.DEVICE_ERROR -> strings.stateDeviceError to (state.deviceErrorDetail?.ifBlank { strings.errCameraPermission } ?: strings.errCameraPermission)
    }
}
