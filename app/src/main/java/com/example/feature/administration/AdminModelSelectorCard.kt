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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ModelSelectorItemCard(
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
