package com.example.feature.administration

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.LocalTerminalStatusColors
import com.example.core.localization.LocalAppLanguage
import com.example.core.localization.formatLocalizedDecimal
import com.example.core.localization.formatLocalizedNumber

@Composable
internal fun AntiSpoofingSettingsCard(
    state: AdminUiState,
    viewModel: AdminViewModel,
    canConfig: Boolean,
    isBn: Boolean,
    onImportAntiSpoofModel: () -> Unit,
    onRemoveAntiSpoofModel: () -> Unit
) {
    val statusColors = LocalTerminalStatusColors.current
    val language = LocalAppLanguage.current
    val cfg = state.config
    val padInfo = state.antiSpoofModelInfo
    var sensitivity by remember(cfg.antiSpoofingSensitivity) {
        mutableFloatStateOf(cfg.antiSpoofingSensitivity)
    }

    ExecutiveSectionCard(
        title = if (isBn) "অ্যান্টি-স্পুফিং (প্যাসিভ লাইভনেস)" else "Anti-Spoofing (Passive Liveness)",
        subtitle = if (isBn) {
            "ছবি, প্রিন্ট বা মোবাইল স্ক্রিন দিয়ে ভুয়া পাঞ্চ প্রতিরোধ"
        } else {
            "Blocks printed photo & phone screen spoofing attempts"
        },
        icon = Icons.Filled.Security,
        accent = statusColors.verified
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
                "সংবেদনশীলতা: ${formatLocalizedDecimal(sensitivity, 2, language)} (প্রস্তাবিত ০.৫৫)"
            } else {
                "Detection Sensitivity: ${formatLocalizedDecimal(sensitivity, 2, language)} (recommended 0.55)"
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
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StatusBadge(
                text = if (padInfo.isCustomModelLoaded) {
                    if (isBn) "হাইব্রিড (মডেল + সিগন্যাল)" else "Hybrid (TFLite + Signal)"
                } else {
                    if (isBn) "বিল্ট-ইন স্ক্রিনিং" else "Built-in Signal Screening"
                },
                color = if (padInfo.isCustomModelLoaded) statusColors.verified else statusColors.info
            )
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

        if (padInfo.isCustomModelLoaded) {
            val sizeKb = (padInfo.fileSizeBytes / 1024L).coerceAtLeast(1L)
            Text(
                text = if (isBn) {
                    "সক্রিয় PAD মডেল: ${padInfo.modelName} (${formatLocalizedNumber(padInfo.inputWidth, language)}×${formatLocalizedNumber(padInfo.inputHeight, language)}, ${formatLocalizedNumber(sizeKb, language)} KB)"
                } else {
                    "Active PAD model: ${padInfo.modelName} (${padInfo.inputWidth}×${padInfo.inputHeight}, $sizeKb KB)"
                },
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium
            )
        } else {
            Text(
                text = if (isBn) {
                    "ঐচ্ছিক: মিনিফাসনেট/সাইলেন্ট-ফেস (.tflite) মডেল যুক্ত করলে নিউরাল ও সিগন্যাল যাচাই একসাথে (হাইব্রিড) চলবে।"
                } else {
                    "Optional: import a MiniFASNet/Silent-Face (.tflite) PAD model ([1,H,W,3] → [1,1..3]) for hybrid neural + signal screening."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        padInfo.errorReason?.takeIf { it.isNotBlank() }?.let { err ->
            Text(
                text = err,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }

        if (canConfig) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onImportAntiSpoofModel,
                    enabled = !state.antiSpoofActionBusy,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("import_antispoof_model_button")
                ) {
                    if (state.antiSpoofActionBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Icon(Icons.Filled.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (isBn) {
                            if (padInfo.isCustomModelLoaded) "মডেল বদলান" else ".tflite মডেল যুক্ত করুন"
                        } else {
                            if (padInfo.isCustomModelLoaded) "Replace PAD" else "Import PAD .tflite"
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (padInfo.isCustomModelLoaded) {
                    OutlinedButton(
                        onClick = onRemoveAntiSpoofModel,
                        enabled = !state.antiSpoofActionBusy,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("remove_antispoof_model_button")
                    ) {
                        Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (isBn) "সরান" else "Remove", maxLines = 1)
                    }
                }
            }
        }
    }
}
