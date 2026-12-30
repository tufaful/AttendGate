package com.example.feature.administration

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.biometric.AntiSpoofModelOption
import com.example.core.biometric.PadInputFormat
import com.example.core.designsystem.LocalTerminalStatusColors
import com.example.core.localization.AppLanguage
import com.example.core.localization.LocalAppLanguage
import com.example.core.localization.LocalAppStrings
import com.example.core.localization.formatLocalizedDecimal
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AntiSpoofingSettingsCard(
    state: AdminUiState,
    viewModel: AdminViewModel,
    canConfig: Boolean,
    isBn: Boolean,
    onImportAntiSpoofModel: () -> Unit,
    onSelectAntiSpoofModel: (String) -> Unit,
    onDeleteAntiSpoofModel: (String) -> Unit,
    onUpdateModelConfig: (String, PadInputFormat, Float) -> Unit,
    collapsible: Boolean = false,
    expanded: Boolean = true,
    onToggleExpand: () -> Unit = {}
) {
    val strings = LocalAppStrings.current
    val statusColors = LocalTerminalStatusColors.current
    val language = LocalAppLanguage.current
    val cfg = state.config
    val padInfo = state.antiSpoofModelInfo
    var sensitivity by remember(cfg.antiSpoofingSensitivity) {
        mutableFloatStateOf(cfg.antiSpoofingSensitivity)
    }
    var pendingDeleteModel by remember { mutableStateOf<AntiSpoofModelOption?>(null) }
    var pendingConfigModel by remember { mutableStateOf<AntiSpoofModelOption?>(null) }

    val statusSummary = if (!cfg.antiSpoofingEnabled) {
        if (isBn) "বন্ধ" else "Off"
    } else if (padInfo.isModelLoaded) {
        if (isBn) "হাইব্রিড চালু" else "Hybrid On"
    } else {
        if (isBn) "সিগন্যাল" else "Signal"
    }

    ExecutiveSectionCard(
        title = if (isBn) "অ্যান্টি-স্পুফিং মডেল লাইব্রেরি (PAD)" else "Anti-Spoofing Model Library (PAD)",
        subtitle = if (isBn) {
            "বিল্ট-ইন MiniFASNetV2 ও কাস্টম .tflite মডেল নির্বাচন করুন"
        } else {
            "Select between permanent built-in MiniFASNetV2 & custom PAD models"
        },
        icon = Icons.Filled.Security,
        accent = if (cfg.antiSpoofingEnabled && padInfo.isModelLoaded) statusColors.verified else statusColors.warning,
        summaryBadge = statusSummary,
        collapsible = collapsible,
        expanded = expanded,
        onToggleExpand = onToggleExpand
    ) {
        ToggleLine(
            label = if (isBn) "প্যাসিভ অ্যান্টি-স্পুফিং চালু রাখুন" else "Enable Passive Anti-Spoofing",
            checked = cfg.antiSpoofingEnabled,
            modifier = Modifier.testTag("anti_spoofing_toggle")
        ) { enabled ->
            if (canConfig) viewModel.updateConfig { it.copy(antiSpoofingEnabled = enabled) }
        }

        Text(
            text = if (isBn) {
                "সংবেদনশীলতা: ${formatLocalizedDecimal(sensitivity, 2, language)} (প্রস্তাবিত ০.৪৮)"
            } else {
                "Detection Sensitivity: ${formatLocalizedDecimal(sensitivity, 2, language)} (recommended 0.48)"
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (cfg.antiSpoofingEnabled) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
        )
        Slider(
            value = sensitivity,
            onValueChange = { sensitivity = it },
            onValueChangeFinished = {
                if (canConfig) {
                    viewModel.updateConfig {
                        it.copy(antiSpoofingSensitivity = sensitivity.coerceIn(0.25f, 0.90f))
                    }
                }
            },
            valueRange = 0.25f..0.90f,
            enabled = canConfig && cfg.antiSpoofingEnabled,
            modifier = Modifier.testTag("anti_spoofing_sensitivity_slider")
        )

        HorizontalDivider(color = statusColors.borderSubtle)

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                StatusBadge(
                    text = if (padInfo.isModelLoaded) {
                        if (isBn) "হাইব্রিড সক্রিয়" else "Hybrid Active"
                    } else {
                        if (isBn) "শুধু সিগন্যাল" else "Signal Only"
                    },
                    color = if (padInfo.isModelLoaded) statusColors.verified else statusColors.warning
                )
                if (state.availableAntiSpoofModels.isNotEmpty()) {
                    StatusBadge(
                        text = if (isBn) {
                            "${localizedNumber(state.availableAntiSpoofModels.size, language)}টি মডেল"
                        } else {
                            "${state.availableAntiSpoofModels.size} ${if (state.availableAntiSpoofModels.size == 1) "Model" else "Models"}"
                        },
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                StatusBadge(
                    text = when (padInfo.activeBackend) {
                        "GPU" -> "GPU"
                        "CPU_FALLBACK" -> "CPU Fallback"
                        "CPU" -> "CPU"
                        else -> if (isBn) "সিগন্যাল" else "Signal"
                    },
                    color = if (padInfo.activeBackend == "GPU") statusColors.verified else statusColors.info
                )
            }
            if (state.antiSpoofActionBusy) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        if (state.availableAntiSpoofModels.isEmpty()) {
            Text(
                text = if (isBn) {
                    "কোনো অ্যান্টি-স্পুফিং মডেল লোড হয়নি। শুধু বিল্ট-ইন স্ক্রিনিং চালু আছে।"
                } else {
                    "No PAD model loaded. Physical signal screening remains active."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                state.availableAntiSpoofModels.forEach { option ->
                    AntiSpoofModelItemCard(
                        option = option,
                        canConfig = canConfig,
                        busy = state.antiSpoofActionBusy,
                        language = language,
                        onSelectClick = {
                            if (!option.isActive && canConfig && !state.antiSpoofActionBusy) {
                                onSelectAntiSpoofModel(option.key)
                            }
                        },
                        onConfigureClick = {
                            if (!option.isBuiltIn && canConfig && !state.antiSpoofActionBusy) {
                                pendingConfigModel = option
                            }
                        },
                        onDeleteClick = {
                            if (!option.isBuiltIn && canConfig && !state.antiSpoofActionBusy) {
                                pendingDeleteModel = option
                            }
                        }
                    )
                }
            }
        }

        padInfo.errorReason?.takeIf { it.isNotBlank() }?.let { err ->
            Text(
                text = err,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }

        if (canConfig) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onImportAntiSpoofModel,
                    enabled = !state.antiSpoofActionBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("import_antispoof_model_button")
                ) {
                    Icon(Icons.Filled.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (isBn) "অতিরিক্ত PAD .tflite মডেল যোগ করুন"
                        else "Add Custom PAD .tflite Model",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = if (isBn) {
                        "বিল্ট-ইন MiniFASNet V2 (Apache 2.0) অ্যাপের সাথেই স্থায়ীভাবে বান্ডেল করা (সরানো যাবে না)। নতুন .tflite মডেল ([1,H,W,3] বা [1,3,H,W] → [1,1..3]) যোগ করে ট্যাপে সক্রিয় করা যাবে।"
                    } else {
                        "Built-in MiniFASNet V2 (Apache 2.0) stays permanently locked inside the app. Custom .tflite models ([1,H,W,3] or [1,3,H,W] → [1,1..3]) appear above and activate on selection."
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    pendingConfigModel?.let { target ->
        var selectedFormat by remember(target.key) { mutableStateOf(target.inputFormat) }
        var selectedCrop by remember(target.key) { mutableFloatStateOf(target.cropScale) }
        AlertDialog(
            onDismissRequest = { pendingConfigModel = null },
            icon = { Icon(Icons.Filled.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            title = {
                Text(if (isBn) "PAD প্রি-প্রসেসিং" else "PAD Preprocessing")
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = target.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (isBn) "রঙ ও রেঞ্জ ফরম্যাট" else "Color & Value Range",
                        style = MaterialTheme.typography.labelMedium
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            PadInputFormat.BGR_0_255 to "BGR [0–255]",
                            PadInputFormat.RGB_0_1 to "RGB [0–1]",
                            PadInputFormat.RGB_MINUS_ONE_TO_ONE to "RGB [-1–1]"
                        ).forEach { (fmt, label) ->
                            FilterChip(
                                selected = selectedFormat == fmt,
                                onClick = { selectedFormat = fmt },
                                label = { Text(label) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }
                    Text(
                        text = if (isBn) "ফেস ক্রপ স্কেল" else "Face Crop Scale",
                        style = MaterialTheme.typography.labelMedium
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            1.2f to (if (isBn) "১.২× (টাইট)" else "1.2× (Tight)"),
                            2.7f to (if (isBn) "২.৭× (কনটেক্সট)" else "2.7× (Context)")
                        ).forEach { (scale, label) ->
                            FilterChip(
                                selected = kotlin.math.abs(selectedCrop - scale) < 0.25f,
                                onClick = { selectedCrop = scale },
                                label = { Text(label) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val key = target.key
                        val fmt = selectedFormat
                        val crop = selectedCrop
                        pendingConfigModel = null
                        onUpdateModelConfig(key, fmt, crop)
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(strings.save)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingConfigModel = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(strings.cancel)
                }
            }
        )
    }

    pendingDeleteModel?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteModel = null },
            icon = {
                Icon(
                    imageVector = Icons.Filled.Delete,
                    contentDescription = null,
                    tint = statusColors.danger
                )
            },
            title = {
                Text(if (isBn) "কাস্টম PAD মডেল সরান?" else "Remove Custom PAD Model?")
            },
            text = {
                Text(
                    text = if (target.isActive) {
                        if (isBn) {
                            "'${target.displayName}' বর্তমানে সক্রিয় আছে। এটি সরালে স্বয়ংক্রিয়ভাবে বিল্ট-ইন MiniFASNet V2 মডেলে ফিরে যাবে।"
                        } else {
                            "'${target.displayName}' is currently active. Removing it will automatically revert to the built-in MiniFASNet V2 model."
                        }
                    } else {
                        if (isBn) {
                            "'${target.displayName}' কাস্টম PAD মডেল তালিকা থেকে স্থায়ীভাবে মুছে ফেলা হবে।"
                        } else {
                            "'${target.displayName}' will be permanently removed from your PAD model library."
                        }
                    },
                    style = MaterialTheme.typography.bodySmall
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val key = target.key
                        pendingDeleteModel = null
                        onDeleteAntiSpoofModel(key)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = statusColors.danger,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("confirm_delete_antispoof_model_button")
                ) {
                    Text(strings.delete)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingDeleteModel = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(strings.cancel)
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AntiSpoofModelItemCard(
    option: AntiSpoofModelOption,
    canConfig: Boolean,
    busy: Boolean,
    language: AppLanguage,
    onSelectClick: () -> Unit,
    onConfigureClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    val isBn = language == AppLanguage.BENGALI
    val statusColors = LocalTerminalStatusColors.current

    val borderColor by animateColorAsState(
        targetValue = if (option.isActive) statusColors.verified else statusColors.borderSubtle,
        animationSpec = spring(),
        label = "pad_card_border"
    )
    val containerColor by animateColorAsState(
        targetValue = if (option.isActive) {
            statusColors.verified.copy(alpha = 0.08f)
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        animationSpec = spring(),
        label = "pad_card_bg"
    )

    val layoutLabel = if (option.isNchw) "NCHW" else "NHWC"
    val formatLabel = when (option.inputFormat) {
        PadInputFormat.BGR_0_255 -> "BGR 0–255"
        PadInputFormat.RGB_0_1 -> "RGB 0–1"
        PadInputFormat.RGB_MINUS_ONE_TO_ONE -> "RGB -1..1"
    }

    val cardShape = RoundedCornerShape(14.dp)
    Surface(
        shape = cardShape,
        color = containerColor,
        border = BorderStroke(if (option.isActive) 1.5.dp else 1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .clickable(
                enabled = canConfig && !busy && !option.isActive,
                role = Role.RadioButton,
                onClick = onSelectClick
            )
            .testTag("antispoof_option_${option.key}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 6.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(
                selected = option.isActive,
                onClick = if (canConfig && !busy && !option.isActive) onSelectClick else null,
                enabled = canConfig && !busy,
                colors = RadioButtonDefaults.colors(
                    selectedColor = statusColors.verified,
                    unselectedColor = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                modifier = Modifier.size(48.dp)
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = if (option.isBuiltIn && isBn) {
                        "${option.displayName} (ডিফল্ট)"
                    } else if (option.isBuiltIn) {
                        "${option.displayName} (Default)"
                    } else {
                        option.displayName
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (option.isActive) {
                        StatusBadge(
                            text = if (isBn) "সক্রিয়" else "ACTIVE",
                            color = statusColors.verified
                        )
                    }
                    if (option.isBuiltIn) {
                        StatusBadge(
                            text = if (isBn) "বিল্ট-ইন" else "BUILT-IN",
                            color = statusColors.info
                        )
                    } else {
                        StatusBadge(
                            text = if (isBn) "কাস্টম" else "CUSTOM",
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                Text(
                    text = "${option.inputWidth}×${option.inputHeight} • $layoutLabel • ${option.outputClasses} cls • ${formatPadModelSize(option.fileSizeBytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "$formatLabel • ${String.format(Locale.US, "%.1f", option.cropScale)}× crop • SHA: ${option.sha256.take(12)}…",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (option.isBuiltIn) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Lock,
                        contentDescription = if (isBn) "বিল্ট-ইন PAD মডেল সুরক্ষিত" else "Built-in PAD model locked",
                        tint = statusColors.info.copy(alpha = 0.8f),
                        modifier = Modifier.size(18.dp)
                    )
                }
            } else if (canConfig) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onConfigureClick,
                        enabled = !busy,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("configure_antispoof_${option.key}")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Tune,
                            contentDescription = if (isBn) "ফরম্যাট সেটিংস" else "Configure preprocessing",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = onDeleteClick,
                        enabled = !busy,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("delete_antispoof_${option.key}")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Delete,
                            contentDescription = if (isBn) "${option.displayName} সরান" else "Remove ${option.displayName}",
                            tint = statusColors.danger,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

private fun formatPadModelSize(bytes: Long): String {
    if (bytes <= 0L) return "—"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1.0) {
        String.format(Locale.US, "%.2f MB", mb)
    } else {
        val kb = (bytes / 1024L).coerceAtLeast(1L)
        "$kb KB"
    }
}
