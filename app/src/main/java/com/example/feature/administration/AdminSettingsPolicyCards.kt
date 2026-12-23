package com.example.feature.administration

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.core.biometric.HardwareAccelerationMode
import com.example.core.biometric.ModelNormalizationMode
import com.example.core.camera.AutoLightController
import com.example.core.camera.FlashLightMode
import com.example.core.database.TerminalPunchMode
import com.example.core.designsystem.LocalTerminalStatusColors
import com.example.core.localization.LocalAppLanguage
import com.example.core.localization.LocalAppStrings
import com.example.core.localization.formatLocalizedDecimal
import com.example.core.localization.formatLocalizedNumber

@Composable
internal fun PunchModePolicyCard(
    state: AdminUiState,
    viewModel: AdminViewModel,
    canConfig: Boolean,
    isBn: Boolean
) {
    val statusColors = LocalTerminalStatusColors.current
    val language = LocalAppLanguage.current
    val cfg = state.config
    var minGapText by remember(cfg.minInToOutGapMinutes) { mutableStateOf(cfg.minInToOutGapMinutes.toString()) }
    var minGapError by remember { mutableStateOf<String?>(null) }

    val modes = listOf(
        Triple(TerminalPunchMode.AUTO, if (isBn) "অটো" else "Auto", "punch_mode_auto"),
        Triple(TerminalPunchMode.IN_ONLY, if (isBn) "শুধু IN" else "IN Only", "punch_mode_in_only"),
        Triple(TerminalPunchMode.OUT_ONLY, if (isBn) "শুধু OUT" else "OUT Only", "punch_mode_out_only")
    )
    val modeHelp = when (cfg.terminalPunchMode) {
        TerminalPunchMode.AUTO -> if (isBn) {
            "একই মেশিনে স্বয়ংক্রিয়ভাবে প্রবেশ (IN) ও প্রস্থান (OUT) নির্ধারণ হয়। মিনিমাম গ্যাপের আগে দ্বিতীয় পাঞ্চ ব্লক থাকবে।"
        } else {
            "Automatically determines IN and OUT on one terminal. Blocks accidental early OUT punches until the minimum gap elapses."
        }
        TerminalPunchMode.IN_ONLY -> if (isBn) {
            "এই মেশিনে শুধু প্রবেশ (IN) রেকর্ড হবে। একই শিফট/তারিখে দ্বিতীয়বার পাঞ্চ করলে ডুপ্লিকেট হিসেবে ব্লক হবে।"
        } else {
            "Locks this terminal strictly to Check-IN. Repeat punches on the same shift date are rejected as duplicates."
        }
        TerminalPunchMode.OUT_ONLY -> if (isBn) {
            "এই মেশিনে শুধু প্রস্থান (OUT) রেকর্ড হবে। স্থানীয়ভাবে আগের IN না পেলেও সতর্কতা ফ্ল্যাগসহ OUT সংরক্ষিত হবে।"
        } else {
            "Locks this terminal strictly to Check-OUT. If no prior local IN exists (e.g., offline entry gate), OUT is still recorded and flagged."
        }
    }

    ExecutiveSectionCard(
        title = if (isBn) "পাঞ্চ মোড ও ডাবল-পাঞ্চ সুরক্ষা" else "Punch Mode & Anti-Double-Punch",
        icon = Icons.Filled.SwapHoriz
    ) {
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            modes.forEachIndexed { idx, (mode, label, tag) ->
                SegmentedButton(
                    selected = cfg.terminalPunchMode == mode,
                    onClick = { if (canConfig) viewModel.updatePunchPolicy(mode = mode) },
                    enabled = canConfig,
                    shape = SegmentedButtonDefaults.itemShape(index = idx, count = modes.size),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag(tag)
                ) {
                    Text(label, maxLines = 1)
                }
            }
        }
        Text(
            text = modeHelp,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        HorizontalDivider(color = statusColors.borderSubtle)

        Row(modifier = Modifier.testTag("first_in_last_out_toggle")) {
            ToggleLine(
                label = if (isBn) "First-IN / Last-OUT নীতি" else "First-IN / Last-OUT Policy",
                checked = cfg.firstInLastOutEnabled
            ) { enabled ->
                if (canConfig) viewModel.updatePunchPolicy(firstInLastOutEnabled = enabled)
            }
        }
        Text(
            text = if (isBn) {
                "চালু থাকলে প্রতিদিনের প্রথম IN স্থায়ী থাকবে, আর ভুল করে আগে OUT হয়ে গেলে শর্ট কুলডাউনের পর আবার পাঞ্চ করেই সর্বশেষ OUT আপডেট করা যাবে।"
            } else {
                "When enabled, the first IN of each shift stays permanent and re-punching after an OUT updates the effective Last-OUT while preserving raw audit logs."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        HorizontalDivider(color = statusColors.borderSubtle)

        val gapActive = canConfig && cfg.terminalPunchMode == TerminalPunchMode.AUTO
        Text(
            text = if (isBn) {
                "ন্যূনতম IN → OUT বিরতি (বর্তমান: ${formatLocalizedNumber(cfg.minInToOutGapMinutes, language)} মিনিট)"
            } else {
                "Minimum IN → OUT Gap (current: ${cfg.minInToOutGapMinutes} min)"
            },
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (cfg.terminalPunchMode == TerminalPunchMode.AUTO) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
        )
        if (cfg.terminalPunchMode != TerminalPunchMode.AUTO) {
            Text(
                text = if (isBn) {
                    "এই সেটিংসটি শুধু অটো (Auto) মোডে প্রযোজ্য।"
                } else {
                    "Applies only when terminal punch mode is set to Auto."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(0, 15, 30, 60, 120, 240).forEach { preset ->
                FilterChip(
                    selected = cfg.minInToOutGapMinutes == preset,
                    onClick = {
                        minGapText = preset.toString()
                        minGapError = null
                        viewModel.updatePunchPolicy(minInToOutGapMinutes = preset)
                    },
                    enabled = gapActive,
                    label = {
                        Text(
                            if (isBn) "${formatLocalizedNumber(preset, language)} মি." else "${preset}m"
                        )
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("min_gap_preset_${preset}m")
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedTextField(
                value = minGapText,
                onValueChange = { raw ->
                    minGapText = raw.filter { it.isDigit() }.take(3)
                    minGapError = null
                },
                label = { Text(if (isBn) "কাস্টম মিনিট (0–720)" else "Custom minutes (0–720)") },
                singleLine = true,
                enabled = gapActive,
                isError = minGapError != null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier
                    .weight(1f)
                    .testTag("min_out_gap_input")
            )
            Button(
                onClick = {
                    val parsed = minGapText.toIntOrNull()
                    if (parsed == null || parsed !in 0..720) {
                        minGapError = if (isBn) "০ থেকে ৭২০ এর মধ্যে সংখ্যা দিন" else "Enter 0 to 720"
                    } else {
                        minGapError = null
                        viewModel.updatePunchPolicy(minInToOutGapMinutes = parsed)
                    }
                },
                enabled = gapActive,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("save_min_out_gap_button")
            ) {
                Text(if (isBn) "সেভ" else "Apply")
            }
        }
        if (minGapError != null) {
            Text(
                text = minGapError!!,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
    }
}

@Composable
internal fun BiometricPolicyCard(
    state: AdminUiState,
    viewModel: AdminViewModel,
    canConfig: Boolean,
    isBn: Boolean
) {
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    val statusColors = LocalTerminalStatusColors.current
    val cfg = state.config
    var matchThreshold by remember(cfg.matchThreshold) { mutableFloatStateOf(cfg.matchThreshold) }
    var cooldownSec by remember(cfg.duplicateCooldownSeconds) { mutableFloatStateOf(cfg.duplicateCooldownSeconds.toFloat()) }
    var autoLightLuma by remember(cfg.autoLightThresholdLuma) { mutableFloatStateOf(cfg.autoLightThresholdLuma) }
    var holdSeconds by remember(cfg.successDisplaySeconds) { mutableFloatStateOf(cfg.successDisplaySeconds.toFloat()) }
    var showPurgeConfirm by remember { mutableStateOf(false) }

    ExecutiveSectionCard(
        title = strings.biometricPolicy,
        icon = Icons.Filled.Face
    ) {
        Text(
            text = if (isBn) {
                "ম্যাচ থ্রেশহোল্ড (Cosine): ${formatLocalizedDecimal(matchThreshold, 2, language)} (প্রস্তাবিত ০.৫৫–০.৬২)"
            } else {
                "Cosine Match Threshold: ${formatLocalizedDecimal(matchThreshold, 2, language)} (recommended 0.55–0.62)"
            },
            style = MaterialTheme.typography.bodySmall
        )
        Slider(
            value = matchThreshold,
            onValueChange = { matchThreshold = it },
            onValueChangeFinished = { if (canConfig) viewModel.updateConfig { it.copy(matchThreshold = matchThreshold) } },
            valueRange = 0.42f..0.90f,
            enabled = canConfig
        )
        Text(
            text = if (isBn) "মডেল ইনপুট নরমালাইজেশন (.tflite)" else "Model Input Normalization (.tflite)",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(
                ModelNormalizationMode.MINUS_ONE_TO_ONE to (if (isBn) "[-1, 1] স্ট্যান্ডার্ড" else "[-1, 1] Standard"),
                ModelNormalizationMode.ZERO_TO_ONE to (if (isBn) "[0, 1] ইউনিট" else "[0, 1] Unit"),
                ModelNormalizationMode.FACE_NET_WHITENING to (if (isBn) "FaceNet হোয়াইটেনিং" else "FaceNet Whiten")
            ).forEach { (mode, label) ->
                FilterChip(
                    selected = cfg.modelNormalizationMode == mode,
                    onClick = {
                        if (canConfig) {
                            viewModel.updateConfig { it.copy(modelNormalizationMode = mode) }
                        }
                    },
                    enabled = canConfig,
                    label = { Text(label) },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("norm_mode_${mode.name.lowercase()}")
                )
            }
        }
        Text(
            text = if (isBn) {
                "ডুপ্লিকেট কুলডাউন: ${formatLocalizedNumber(cooldownSec.toInt(), language)} সেকেন্ড"
            } else {
                "Duplicate Cooldown: ${cooldownSec.toInt()}s"
            },
            style = MaterialTheme.typography.bodySmall
        )
        Slider(
            value = cooldownSec,
            onValueChange = { cooldownSec = it },
            onValueChangeFinished = { if (canConfig) viewModel.updateConfig { it.copy(duplicateCooldownSeconds = cooldownSec.toInt()) } },
            valueRange = 15f..300f,
            enabled = canConfig
        )
        ToggleLine(
            if (isBn) "যেকোনো আলোতে স্বয়ংক্রিয় সমন্বয় (Adaptive Lighting)" else "Adaptive Multi-Lighting Mode",
            cfg.adaptiveLightingEnabled
        ) { v -> if (canConfig) viewModel.updateConfig { it.copy(adaptiveLightingEnabled = v) } }
        Text(
            text = if (isBn) "ডিফল্ট ফ্ল্যাশ / ফিল-লাইট মোড" else "Default Flash / Fill-Light Mode",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold
        )
        val lightModes = listOf(
            Triple(FlashLightMode.AUTO, if (isBn) "অটো" else "Auto", "default_light_mode_auto"),
            Triple(FlashLightMode.ON, if (isBn) "চালু" else "On", "default_light_mode_on"),
            Triple(FlashLightMode.OFF, if (isBn) "বন্ধ" else "Off", "default_light_mode_off")
        )
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            lightModes.forEachIndexed { idx, (mode, label, tag) ->
                SegmentedButton(
                    selected = cfg.defaultLightMode == mode,
                    onClick = { if (canConfig) viewModel.updateConfig { it.copy(defaultLightMode = mode) } },
                    enabled = canConfig,
                    shape = SegmentedButtonDefaults.itemShape(index = idx, count = lightModes.size),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag(tag)
                ) {
                    Text(label, maxLines = 1)
                }
            }
        }
        Text(
            text = if (isBn) {
                "অটো লাইট চালু হওয়ার আলো সীমা (Luma): ${formatLocalizedNumber(autoLightLuma.toInt(), language)} (প্রস্তাবিত ৬৫)"
            } else {
                "Auto-Light Trigger Threshold (Luma): ${autoLightLuma.toInt()} (recommended 65)"
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (cfg.defaultLightMode == FlashLightMode.AUTO) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
        )
        Slider(
            value = autoLightLuma,
            onValueChange = { autoLightLuma = it },
            onValueChangeFinished = {
                if (canConfig) {
                    viewModel.updateConfig {
                        it.copy(
                            autoLightThresholdLuma = autoLightLuma.coerceIn(
                                AutoLightController.MIN_THRESHOLD_LUMA,
                                AutoLightController.MAX_THRESHOLD_LUMA
                            )
                        )
                    }
                }
            },
            valueRange = AutoLightController.MIN_THRESHOLD_LUMA..AutoLightController.MAX_THRESHOLD_LUMA,
            enabled = canConfig,
            modifier = Modifier.testTag("auto_light_threshold_slider")
        )
        ToggleLine(
            if (isBn) "লাইভনেস যাচাই চালু রাখুন" else "Require Liveness Verification",
            cfg.livenessRequired
        ) { v -> if (canConfig) viewModel.updateConfig { it.copy(livenessRequired = v) } }
        ToggleLine(
            if (isBn) "কড়া চোখের পলক বাধ্যতামূলক (না থাকলে অটো-ডিটেক্ট)" else "Require Natural Blink (off = ZKTeco fast auto-detect)",
            cfg.requireBlinkForLiveness
        ) { v -> if (canConfig) viewModel.updateConfig { it.copy(requireBlinkForLiveness = v) } }
        ToggleLine(
            label = if (isBn) "মাস্ক/রোদচশমা (Occlusion) শনাক্তকরণ" else "Occlusion Detection (Mask / Dark Glasses)",
            checked = cfg.occlusionDetectionEnabled,
            modifier = Modifier.testTag("occlusion_detection_toggle")
        ) { v -> if (canConfig) viewModel.updateConfig { it.copy(occlusionDetectionEnabled = v) } }
        ToggleLine(
            label = if (isBn) "সীমান্তবর্তী স্কোরে ২-ফ্রেম যাচাই (Double-Frame)" else "Borderline Double-Frame Confirmation",
            checked = cfg.borderlineDoubleFrameEnabled,
            modifier = Modifier.testTag("borderline_double_frame_toggle")
        ) { v -> if (canConfig) viewModel.updateConfig { it.copy(borderlineDoubleFrameEnabled = v) } }
        HorizontalDivider(color = statusColors.borderSubtle)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (isBn) "হার্ডওয়্যার অ্যাক্সিলারেশন" else "Hardware Acceleration",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold
            )
            StatusBadge(
                text = when (state.modelInfo.activeBackend) {
                    "GPU" -> if (isBn) "সক্রিয়: GPU" else "Active: GPU"
                    "CPU_FALLBACK" -> if (isBn) "CPU (ফলব্যাক)" else "Active: CPU Fallback"
                    else -> if (isBn) "সক্রিয়: CPU" else "Active: CPU"
                },
                color = if (state.modelInfo.activeBackend == "GPU") statusColors.verified else statusColors.info
            )
        }
        val hwOptions = listOf(
            Triple(HardwareAccelerationMode.AUTO_GPU_FALLBACK, if (isBn) "অটো (GPU/CPU)" else "Auto GPU/CPU", "hw_accel_auto_gpu"),
            Triple(HardwareAccelerationMode.CPU_ONLY, if (isBn) "শুধু CPU" else "CPU Only", "hw_accel_cpu_only")
        )
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            hwOptions.forEachIndexed { idx, (mode, label, tag) ->
                SegmentedButton(
                    selected = cfg.hardwareAccelerationMode == mode,
                    onClick = { if (canConfig) viewModel.updateConfig { it.copy(hardwareAccelerationMode = mode) } },
                    enabled = canConfig,
                    shape = SegmentedButtonDefaults.itemShape(index = idx, count = hwOptions.size),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag(tag)
                ) {
                    Text(label, maxLines = 1)
                }
            }
        }
        HorizontalDivider(color = statusColors.borderSubtle)
        ToggleLine(
            label = if (isBn) "অ্যাডাপ্টিভ টেমপ্লেট অটো-আপডেট (ডিফল্ট বন্ধ)" else "Adaptive Template Auto-Update (Default OFF)",
            checked = cfg.adaptiveTemplateUpdateEnabled,
            modifier = Modifier.testTag("adaptive_template_update_toggle")
        ) { v -> if (canConfig) viewModel.updateConfig { it.copy(adaptiveTemplateUpdateEnabled = v) } }
        Text(
            text = if (isBn) {
                "চালু থাকলে শুধু ৮৫%+ মিল, ১৪%+ পার্থক্য, লাইভনেস ও অ্যান্টি-স্পুফ পাস করলে এবং ২৪ ঘণ্টা পরপর সেন্ট্রয়েড টেমপ্লেট ১০% EMA আপডেট হবে (অডিট লগসহ)।"
            } else {
                "Opt-in only: updates the centroid template (10% EMA) only when liveness & anti-spoof pass with ≥85% confidence, ≥14% margin, and ≥24h cooldown. Always audit-logged."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = if (isBn) {
                "পোস্ট-পাঞ্চ কার্ড স্থায়িত্ব: ${formatLocalizedNumber(holdSeconds.toInt(), language)} সেকেন্ড"
            } else {
                "Floating Card Hold: ${holdSeconds.toInt()}s"
            },
            style = MaterialTheme.typography.bodySmall
        )
        Slider(
            value = holdSeconds,
            onValueChange = { holdSeconds = it },
            onValueChangeFinished = {
                if (canConfig) {
                    viewModel.updateConfig { it.copy(successDisplaySeconds = holdSeconds.toInt().coerceIn(1, 6)) }
                }
            },
            valueRange = 1f..6f,
            steps = 4,
            enabled = canConfig
        )
        ToggleLine(if (isBn) "USB ফিঙ্গারপ্রিন্ট পাঞ্চ চালু রাখুন" else "Allow USB Fingerprint Punch", cfg.allowFingerprintFallback) { v -> if (canConfig) viewModel.updateConfig { it.copy(allowFingerprintFallback = v) } }
        ToggleLine(
            label = if (isBn) "মোশন-ওয়েক স্ট্যান্ডবাই ড্যাশবোর্ড (কাজ না থাকলে ক্যামেরা বন্ধ)" else "Motion-Wake Standby Dashboard (Close camera when idle)",
            checked = cfg.standbyDashboardEnabled,
            modifier = Modifier.testTag("standby_dashboard_toggle")
        ) { v -> if (canConfig) viewModel.updateConfig { it.copy(standbyDashboardEnabled = v) } }
        if (cfg.standbyDashboardEnabled) {
            Text(
                text = if (isBn) "স্ট্যান্ডবাইয়ে ফেরার সময় (মুখ না থাকলে)" else "Camera Sleep Timeout (no face)",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(5, 10, 20, 30).forEach { sec ->
                    FilterChip(
                        selected = cfg.cameraIdleTimeoutSeconds == sec,
                        onClick = { if (canConfig) viewModel.updateConfig { it.copy(cameraIdleTimeoutSeconds = sec) } },
                        enabled = canConfig,
                        label = {
                            Text(if (isBn) "${formatLocalizedNumber(sec, language)} সে." else "${sec}s")
                        },
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                }
            }
        }
        ToggleLine(if (isBn) "টার্মিনাল স্ক্রিন সর্বদা চালু রাখুন" else "Keep Terminal Screen Awake", cfg.keepScreenAwake) { v -> if (canConfig) viewModel.updateConfig { it.copy(keepScreenAwake = v) } }
        HorizontalDivider(color = statusColors.borderSubtle)
        val retentionDigits = formatLocalizedNumber(cfg.biometricRetentionDays, language)
        OutlinedButton(
            onClick = { showPurgeConfirm = true },
            modifier = Modifier.heightIn(min = 48.dp)
        ) {
            Text(
                if (isBn) "মেয়াদোত্তীর্ণ বায়োমেট্রিক মুছুন (>$retentionDigits দিন)"
                else "Purge Expired Biometric Templates (>${cfg.biometricRetentionDays}d)"
            )
        }
    }

    if (showPurgeConfirm) {
        ConfirmActionDialog(
            title = strings.purgeExpiredConfirmTitle,
            body = strings.purgeExpiredConfirmBody,
            confirmLabel = strings.delete,
            accentColor = statusColors.danger,
            confirmContentColor = MaterialTheme.colorScheme.onError,
            onConfirm = {
                viewModel.purgeExpiredEnrollments()
                showPurgeConfirm = false
            },
            onDismiss = { showPurgeConfirm = false }
        )
    }
}

@Composable
internal fun VoiceFeedbackSettingsCard(
    state: AdminUiState,
    viewModel: AdminViewModel,
    canConfig: Boolean,
    isBn: Boolean
) {
    val statusColors = LocalTerminalStatusColors.current
    val language = LocalAppLanguage.current
    val cfg = state.config
    val vs = state.voiceStatus
    var speechRate by remember(cfg.voiceSpeechRate) { mutableFloatStateOf(cfg.voiceSpeechRate) }

    ExecutiveSectionCard(
        title = if (isBn) "ভয়েস ও অডিও ফিডব্যাক" else "Voice & Audio Feedback",
        icon = Icons.AutoMirrored.Filled.VolumeUp,
        accent = statusColors.info
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatusBadge(
                text = if (vs.englishAvailable) "EN Ready" else "EN Missing",
                color = if (vs.englishAvailable) statusColors.verified else statusColors.warning
            )
            StatusBadge(
                text = if (vs.bengaliAvailable) "বাংলা Ready" else "বাংলা Missing",
                color = if (vs.bengaliAvailable) statusColors.verified else statusColors.warning
            )
        }
        Text(
            text = if (isBn) {
                "গোপনীয়তা বজায় রাখতে অফলাইন ভয়েসে শুধু সংক্ষিপ্ত বার্তা বলে: \"ধন্যবাদ।\", \"ডুপ্লিকেট পাঞ্চ।\", \"আবার চেষ্টা করুন।\"।"
            } else {
                "Uses privacy-first offline short cues only: \"Thank you.\", \"Duplicate punch.\", and \"Please try again.\""
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        ToggleLine(
            label = if (isBn) "ভয়েস ফিডব্যাক চালু রাখুন" else "Enable Voice Feedback",
            checked = cfg.voiceFeedbackEnabled
        ) { v -> if (canConfig) viewModel.updateConfig { it.copy(voiceFeedbackEnabled = v) } }
        Text(
            text = "${if (isBn) "বলার গতি" else "Speech Rate"}: ${formatLocalizedDecimal(speechRate, 1, language)}×",
            style = MaterialTheme.typography.bodySmall
        )
        Slider(
            value = speechRate,
            onValueChange = { speechRate = it },
            onValueChangeFinished = { if (canConfig) viewModel.updateConfig { it.copy(voiceSpeechRate = speechRate) } },
            valueRange = 0.8f..1.3f,
            enabled = canConfig && cfg.voiceFeedbackEnabled
        )
        ToggleLine(
            label = if (isBn) "বিপ সাউন্ড (ভয়েস বন্ধ বা অনুপস্থিত থাকলেও)" else "Beep Tone (when voice is off/unavailable)",
            checked = cfg.voiceToneFallbackEnabled
        ) { v -> if (canConfig) viewModel.updateConfig { it.copy(voiceToneFallbackEnabled = v) } }
        OutlinedButton(
            onClick = viewModel::testVoiceFeedback,
            modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag("test_voice_button")
        ) {
            Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (isBn) "ভয়েস টেস্ট করুন" else "Test Voice")
        }
    }
}
