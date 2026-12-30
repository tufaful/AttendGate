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
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Timer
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
    isBn: Boolean,
    collapsible: Boolean,
    expanded: Boolean,
    onToggleExpand: () -> Unit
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
    val modeLabel = when (cfg.terminalPunchMode) {
        TerminalPunchMode.AUTO -> if (isBn) "অটো" else "Auto"
        TerminalPunchMode.IN_ONLY -> if (isBn) "শুধু IN" else "IN Only"
        TerminalPunchMode.OUT_ONLY -> if (isBn) "শুধু OUT" else "OUT Only"
    }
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
        subtitle = if (isBn) "প্রবেশ/প্রস্থান মোড ও ন্যূনতম পাঞ্চ বিরতি" else "Terminal direction, First-IN/Last-OUT & minimum gap",
        icon = Icons.Filled.SwapHoriz,
        summaryBadge = modeLabel,
        collapsible = collapsible,
        expanded = expanded,
        onToggleExpand = onToggleExpand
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

        ToggleLine(
            label = if (isBn) "First-IN / Last-OUT নীতি" else "First-IN / Last-OUT Policy",
            checked = cfg.firstInLastOutEnabled,
            modifier = Modifier.testTag("first_in_last_out_toggle")
        ) { enabled ->
            if (canConfig) viewModel.updatePunchPolicy(firstInLastOutEnabled = enabled)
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

        ToggleLine(
            label = if (isBn) "স্মার্ট কিউ মোড (সবার সামনের জনকে স্ক্যান)" else "Smart Queue Mode (Scan Front Person Only)",
            checked = cfg.queueFrontFaceModeEnabled,
            modifier = Modifier.testTag("queue_front_face_mode_toggle")
        ) { enabled ->
            if (canConfig) viewModel.updateConfig { it.copy(queueFrontFaceModeEnabled = enabled) }
        }
        Text(
            text = if (isBn) {
                "চালু থাকলে লাইনে একাধিক মানুষ দাঁড়ালেও সবচেয়ে কাছের ও মাঝখানের জনকে স্ক্যান করবে এবং পেছনের সবাইকে উপেক্ষা করবে (বন্ধ থাকলে কঠোর একক-মুখ মোড চলবে)।"
            } else {
                "When enabled, automatically scans the closest centered person and ignores people waiting behind in a queue. Turn off to enforce strict single-face mode."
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
internal fun CheckinGuardCard(
    state: AdminUiState,
    viewModel: AdminViewModel,
    canConfig: Boolean,
    isBn: Boolean,
    collapsible: Boolean,
    expanded: Boolean,
    onToggleExpand: () -> Unit
) {
    val language = LocalAppLanguage.current
    val cfg = state.config
    var cooldownSec by remember(cfg.duplicateCooldownSeconds) {
        mutableFloatStateOf(cfg.duplicateCooldownSeconds.toFloat())
    }

    ExecutiveSectionCard(
        title = if (isBn) "ডুপ্লিকেট বিরতি ও বিকল্প পাঞ্চ" else "Duplicate Cooldown & Fallback Punch",
        subtitle = if (isBn) "একই ব্যক্তির দ্রুত ডুপ্লিকেট পাঞ্চ রোধ ও USB ফিঙ্গারপ্রিন্ট" else "Cooldown window & optional USB fingerprint support",
        icon = Icons.Filled.Timer,
        summaryBadge = if (isBn) "${formatLocalizedNumber(cfg.duplicateCooldownSeconds, language)} সে." else "${cfg.duplicateCooldownSeconds}s",
        collapsible = collapsible,
        expanded = expanded,
        onToggleExpand = onToggleExpand
    ) {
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
            onValueChangeFinished = {
                if (canConfig) {
                    viewModel.updateConfig { it.copy(duplicateCooldownSeconds = cooldownSec.toInt()) }
                }
            },
            valueRange = 15f..300f,
            enabled = canConfig
        )
        ToggleLine(
            label = if (isBn) "USB ফিঙ্গারপ্রিন্ট পাঞ্চ চালু রাখুন" else "Allow USB Fingerprint Punch",
            checked = cfg.allowFingerprintFallback
        ) { v ->
            if (canConfig) viewModel.updateConfig { it.copy(allowFingerprintFallback = v) }
        }
    }
}

@Composable
internal fun CameraLightingCard(
    state: AdminUiState,
    viewModel: AdminViewModel,
    canConfig: Boolean,
    isBn: Boolean,
    collapsible: Boolean,
    expanded: Boolean,
    onToggleExpand: () -> Unit
) {
    val language = LocalAppLanguage.current
    val cfg = state.config
    var autoLightLuma by remember(cfg.autoLightThresholdLuma) {
        mutableFloatStateOf(cfg.autoLightThresholdLuma)
    }

    val lightModes = listOf(
        Triple(FlashLightMode.AUTO, if (isBn) "অটো" else "Auto", "default_light_mode_auto"),
        Triple(FlashLightMode.ON, if (isBn) "চালু" else "On", "default_light_mode_on"),
        Triple(FlashLightMode.OFF, if (isBn) "বন্ধ" else "Off", "default_light_mode_off")
    )
    val lightSummary = when (cfg.defaultLightMode) {
        FlashLightMode.AUTO -> if (isBn) "অটো ফ্ল্যাশ" else "Auto"
        FlashLightMode.ON -> if (isBn) "চালু" else "On"
        FlashLightMode.OFF -> if (isBn) "বন্ধ" else "Off"
    }

    ExecutiveSectionCard(
        title = if (isBn) "ক্যামেরা আলো ও ফ্ল্যাশ" else "Camera Lighting & Fill-Light",
        subtitle = if (isBn) "কম আলোতে অটো-লাইট ও স্বয়ংক্রিয় উজ্জ্বলতা" else "Adaptive multi-lighting & automatic fill-light",
        icon = Icons.Filled.FlashlightOn,
        summaryBadge = lightSummary,
        collapsible = collapsible,
        expanded = expanded,
        onToggleExpand = onToggleExpand
    ) {
        ToggleLine(
            label = if (isBn) "যেকোনো আলোতে স্বয়ংক্রিয় সমন্বয় (Adaptive Lighting)" else "Adaptive Multi-Lighting Mode",
            checked = cfg.adaptiveLightingEnabled
        ) { v -> if (canConfig) viewModel.updateConfig { it.copy(adaptiveLightingEnabled = v) } }

        Text(
            text = if (isBn) "ডিফল্ট ফ্ল্যাশ / ফিল-লাইট মোড" else "Default Flash / Fill-Light Mode",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold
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
    }
}

@Composable
internal fun FaceVerificationPolicyCard(
    state: AdminUiState,
    viewModel: AdminViewModel,
    canConfig: Boolean,
    isBn: Boolean,
    collapsible: Boolean,
    expanded: Boolean,
    onToggleExpand: () -> Unit
) {
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    val statusColors = LocalTerminalStatusColors.current
    val cfg = state.config
    var matchThreshold by remember(cfg.matchThreshold) { mutableFloatStateOf(cfg.matchThreshold) }

    ExecutiveSectionCard(
        title = strings.biometricPolicy,
        subtitle = if (isBn) "মুখ মেলানোর নির্ভুলতা, লাইভনেস ও সুরক্ষা যাচাই" else "Match threshold, liveness & occlusion checks",
        icon = Icons.Filled.Face,
        accent = if (cfg.livenessRequired) statusColors.verified else statusColors.warning,
        summaryBadge = if (cfg.livenessRequired) (if (isBn) "লাইভনেস চালু" else "Liveness On") else (if (isBn) "সাধারণ" else "Standard"),
        collapsible = collapsible,
        expanded = expanded,
        onToggleExpand = onToggleExpand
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

        ToggleLine(
            label = if (isBn) "লাইভনেস যাচাই চালু রাখুন" else "Require Liveness Verification",
            checked = cfg.livenessRequired
        ) { v -> if (canConfig) viewModel.updateConfig { it.copy(livenessRequired = v) } }

        ToggleLine(
            label = if (isBn) "কড়া চোখের পলক বাধ্যতামূলক (না থাকলে অটো-ডিটেক্ট)" else "Require Natural Blink (off = fast auto-detect)",
            checked = cfg.requireBlinkForLiveness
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
    }
}

@Composable
internal fun VoiceFeedbackSettingsCard(
    state: AdminUiState,
    viewModel: AdminViewModel,
    canConfig: Boolean,
    isBn: Boolean,
    collapsible: Boolean,
    expanded: Boolean,
    onToggleExpand: () -> Unit
) {
    val statusColors = LocalTerminalStatusColors.current
    val language = LocalAppLanguage.current
    val cfg = state.config
    val vs = state.voiceStatus
    var speechRate by remember(cfg.voiceSpeechRate) { mutableFloatStateOf(cfg.voiceSpeechRate) }

    ExecutiveSectionCard(
        title = if (isBn) "ভয়েস ও অডিও ফিডব্যাক" else "Voice & Audio Feedback",
        subtitle = if (isBn) "পাঞ্চের পর অফলাইন ভয়েস ও বিপ সাউন্ড" else "Offline spoken cues & beep fallback",
        icon = Icons.AutoMirrored.Filled.VolumeUp,
        accent = if (cfg.voiceFeedbackEnabled) statusColors.info else MaterialTheme.colorScheme.onSurfaceVariant,
        summaryBadge = if (cfg.voiceFeedbackEnabled) {
            if (isBn) "চালু • ${formatLocalizedDecimal(cfg.voiceSpeechRate, 1, language)}×" else "On • ${formatLocalizedDecimal(cfg.voiceSpeechRate, 1, language)}×"
        } else {
            if (isBn) "বন্ধ" else "Off"
        },
        collapsible = collapsible,
        expanded = expanded,
        onToggleExpand = onToggleExpand
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatusBadge(
                text = if (isBn) {
                    if (vs.englishAvailable) "ইংরেজি প্রস্তুত" else "ইংরেজি নেই"
                } else {
                    if (vs.englishAvailable) "EN Ready" else "EN Missing"
                },
                color = if (vs.englishAvailable) statusColors.verified else statusColors.warning
            )
            StatusBadge(
                text = if (isBn) {
                    if (vs.bengaliAvailable) "বাংলা প্রস্তুত" else "বাংলা নেই"
                } else {
                    if (vs.bengaliAvailable) "বাংলা Ready" else "বাংলা Missing"
                },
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
