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
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.example.core.biometric.BiometricModelOption
import com.example.core.designsystem.LocalTerminalStatusColors
import com.example.core.localization.AppLanguage
import com.example.core.localization.LocalAppLanguage
import com.example.core.localization.LocalAppStrings
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TfliteModelSelectorSection(
    state: AdminUiState,
    canConfig: Boolean,
    onImportClick: () -> Unit,
    onSelectModel: (String) -> Unit,
    onDeleteCustomModel: (String) -> Unit
) {
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    val isBn = language == AppLanguage.BENGALI
    val statusColors = LocalTerminalStatusColors.current

    var pendingSwitchModel by remember { mutableStateOf<BiometricModelOption?>(null) }
    var pendingDeleteModel by remember { mutableStateOf<BiometricModelOption?>(null) }

    ExecutiveSectionCard(
        title = if (isBn) "ফেস রিকগনিশন মডেল (TFLite)" else "Face Recognition Model (TFLite)",
        subtitle = if (isBn) {
            "বিল্ট-ইন ডিফল্ট ও কাস্টম মডেল নির্বাচন করুন"
        } else {
            "Select between permanent built-in & custom models"
        },
        icon = Icons.Filled.Memory,
        accent = if (state.modelInfo.isAvailable) statusColors.verified else statusColors.warning
    ) {
        // Summary header row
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
                if (state.modelInfo.isAvailable) {
                    StatusBadge(strings.modelStatusInstalled, statusColors.verified)
                } else {
                    StatusBadge(strings.modelStatusMissing, statusColors.warning)
                }
                if (state.availableModels.isNotEmpty()) {
                    StatusBadge(
                        text = if (isBn) {
                            "${localizedNumber(state.availableModels.size, language)}টি মডেল"
                        } else {
                            "${state.availableModels.size} ${if (state.availableModels.size == 1) "Model" else "Models"}"
                        },
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            if (state.modelActionBusy) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        if (state.availableModels.isEmpty()) {
            Text(
                text = if (isBn) {
                    "কোনো যাচাইকৃত .tflite মডেল পাওয়া যায়নি। নিচের বাটন থেকে বৈধ মডেল যোগ করুন।"
                } else {
                    "No validated .tflite model found. Import a licensed MobileFaceNet, ArcFace, or FaceNet model ([1,H,W,3] → [1,D])."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                state.availableModels.forEach { option ->
                    val matchingFaces = state.matchingEnrollmentCount(option.sha256)
                    ModelSelectorItemCard(
                        option = option,
                        matchingFaceCount = matchingFaces,
                        canConfig = canConfig,
                        busy = state.modelActionBusy,
                        language = language,
                        onSelectClick = {
                            if (!option.isActive && canConfig && !state.modelActionBusy) {
                                val conflicting = state.conflictingEnrollmentCount(option.sha256)
                                if (conflicting > 0) {
                                    pendingSwitchModel = option
                                } else {
                                    onSelectModel(option.key)
                                }
                            }
                        },
                        onDeleteClick = {
                            if (!option.isBuiltIn && canConfig && !state.modelActionBusy) {
                                pendingDeleteModel = option
                            }
                        }
                    )
                }
            }
        }

        if (canConfig) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onImportClick,
                    enabled = !state.modelActionBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("import_tflite_model_button")
                ) {
                    Icon(Icons.Filled.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (isBn) "অতিরিক্ত .tflite মডেল যোগ করুন"
                        else "Add Custom .tflite Model"
                    )
                }
                Text(
                    text = if (isBn) {
                        "বিল্ট-ইন FaceNet 512 মডেল সফটওয়্যারে স্থায়ীভাবে সংরক্ষিত (সরানো যাবে না)। নতুন মডেল যোগ করলে তালিকায় যুক্ত হবে এবং ট্যাপ করে সক্রিয় করা যাবে।"
                    } else {
                        "Built-in FaceNet 512 stays permanently locked in the app. Added .tflite models appear in the list above and activate when you select them."
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    // Safety warning dialog when switching models with existing incompatible face enrollments
    pendingSwitchModel?.let { target ->
        val conflictingCount = state.conflictingEnrollmentCount(target.sha256)
        val matchingCount = state.matchingEnrollmentCount(target.sha256)
        AlertDialog(
            onDismissRequest = { pendingSwitchModel = null },
            icon = {
                Icon(
                    imageVector = Icons.Filled.Warning,
                    contentDescription = null,
                    tint = statusColors.warning
                )
            },
            title = {
                Text(
                    if (isBn) "মডেল পরিবর্তন নিশ্চিত করুন" else "Confirm Model Switch"
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (isBn) {
                            "আপনি '${target.displayName}' (${target.inputWidth}×${target.inputHeight} • ${target.embeddingDim}-dim) সক্রিয় করতে যাচ্ছেন।"
                        } else {
                            "You are about to activate '${target.displayName}' (${target.inputWidth}×${target.inputHeight} • ${target.embeddingDim}-dim)."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = if (isBn) {
                            "বর্তমানে ${localizedNumber(conflictingCount, language)} জন কর্মীর ফেস অন্য মডেল দিয়ে নিবন্ধিত আছে। মডেল পরিবর্তন করলে এই কর্মীদের ফেস নতুন মডেলের সাথে মিলবে না এবং তাদের পুনরায় ফেস নিবন্ধন করতে হবে (অথবা পরে আবার পূর্বের মডেলে ফিরে যেতে পারবেন)।"
                        } else {
                            "$conflictingCount enrolled employee(s) currently have face templates created by a different model. Switching means those templates will not match until re-enrolled (or until you switch back)."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (matchingCount > 0) {
                        Text(
                            text = if (isBn) {
                                "এই মডেলের সাথে মিলে যাওয়া নিবন্ধিত কর্মী: ${localizedNumber(matchingCount, language)} জন।"
                            } else {
                                "Employees already matching this model: $matchingCount."
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = statusColors.verified
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val key = target.key
                        pendingSwitchModel = null
                        onSelectModel(key)
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("confirm_switch_model_button")
                ) {
                    Icon(Icons.Filled.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (isBn) "মডেল পরিবর্তন করুন" else "Switch Model")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingSwitchModel = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(strings.cancel)
                }
            }
        )
    }

    // Confirmation dialog before deleting a custom imported model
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
                Text(if (isBn) "কাস্টম মডেল সরান?" else "Remove Custom Model?")
            },
            text = {
                Text(
                    text = if (target.isActive) {
                        if (isBn) {
                            "'${target.displayName}' বর্তমানে সক্রিয় আছে। এটি সরালে ডিভাইস স্বয়ংক্রিয়ভাবে স্থায়ী বিল্ট-ইন FaceNet 512 মডেলে ফিরে যাবে।"
                        } else {
                            "'${target.displayName}' is currently active. Removing it will automatically switch the terminal back to the built-in FaceNet 512 model."
                        }
                    } else {
                        if (isBn) {
                            "'${target.displayName}' কাস্টম মডেল তালিকা থেকে স্থায়ীভাবে মুছে ফেলা হবে।"
                        } else {
                            "'${target.displayName}' will be permanently removed from your custom model library."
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
                        onDeleteCustomModel(key)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = statusColors.danger,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("confirm_delete_model_button")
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
private fun ModelSelectorItemCard(
    option: BiometricModelOption,
    matchingFaceCount: Int,
    canConfig: Boolean,
    busy: Boolean,
    language: AppLanguage,
    onSelectClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    val isBn = language == AppLanguage.BENGALI
    val statusColors = LocalTerminalStatusColors.current

    val borderColor by animateColorAsState(
        targetValue = if (option.isActive) statusColors.verified else statusColors.borderSubtle,
        animationSpec = spring(),
        label = "model_card_border"
    )
    val containerColor by animateColorAsState(
        targetValue = if (option.isActive) {
            statusColors.verified.copy(alpha = 0.08f)
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        animationSpec = spring(),
        label = "model_card_bg"
    )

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
            .testTag("model_option_${option.key}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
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
                    .padding(end = 6.dp),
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
                    if (matchingFaceCount > 0) {
                        StatusBadge(
                            text = if (isBn) {
                                "${localizedNumber(matchingFaceCount, language)} ফেস"
                            } else {
                                "$matchingFaceCount faces"
                            },
                            color = statusColors.verified
                        )
                    }
                }

                Text(
                    text = "${option.inputWidth}×${option.inputHeight} • ${option.embeddingDim}-dim • ${formatModelSize(option.fileSizeBytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Text(
                    text = "SHA-256: ${option.sha256.take(20)}…",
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
                        contentDescription = if (isBn) "বিল্ট-ইন মডেল সুরক্ষিত" else "Built-in model locked",
                        tint = statusColors.info.copy(alpha = 0.8f),
                        modifier = Modifier.size(18.dp)
                    )
                }
            } else if (canConfig) {
                IconButton(
                    onClick = onDeleteClick,
                    enabled = !busy,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("delete_model_${option.key}")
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

private fun formatModelSize(bytes: Long): String {
    if (bytes <= 0L) return "—"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1.0) {
        String.format(Locale.US, "%.1f MB", mb)
    } else {
        val kb = (bytes / 1024L).coerceAtLeast(1L)
        "$kb KB"
    }
}
