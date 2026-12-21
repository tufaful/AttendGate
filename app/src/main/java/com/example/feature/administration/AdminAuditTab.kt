package com.example.feature.administration

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.core.common.ClockIntegrityTracker
import com.example.core.designsystem.LocalTerminalStatusColors
import com.example.core.localization.AppLanguage
import com.example.core.localization.LocalAppLanguage
import com.example.core.localization.LocalAppStrings
import com.example.core.localization.formatLocalizedActorType
import com.example.core.localization.formatLocalizedDate
import com.example.core.localization.formatLocalizedTime

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AuditTab(state: AdminUiState) {
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    val isBn = language == AppLanguage.BENGALI
    val statusColors = LocalTerminalStatusColors.current
    val zone = remember(state.config.organizationTimezone) {
        ClockIntegrityTracker.safeZoneId(state.config.organizationTimezone)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StatusBadge(
                text = if (isBn) "অডিট ট্রেইল (${localizedNumber(state.auditLogs.size, language)})" else "Audit Trail (${state.auditLogs.size})",
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = if (isBn) "অপরিবর্তনীয় নিরাপত্তা লগ" else "Immutable Security Log",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (state.auditLogs.isEmpty()) {
            ExecutiveEmptyState(
                icon = Icons.Filled.History,
                title = strings.noAuditEntries,
                subtitle = if (isBn) "অ্যাডমিন ও টার্মিনালের সকল কার্যক্রমের রেকর্ড এখানে সংরক্ষিত হবে।" else "Administrative and security events will be recorded here automatically.",
                modifier = Modifier.fillMaxSize()
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(state.auditLogs, key = { it.id }) { a ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, statusColors.borderSubtle),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                StatusBadge(a.action, MaterialTheme.colorScheme.primary)
                                Text(
                                    text = "${formatLocalizedDate(a.timestampUtcMs, zone, language)} ${formatLocalizedTime(a.timestampUtcMs, zone, language, false)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.align(Alignment.CenterVertically)
                                )
                            }
                            Text(a.summary, style = MaterialTheme.typography.bodySmall)
                            val actorTypeLabel = formatLocalizedActorType(a.actorType, language)
                            Text(
                                text = if (isBn) "সম্পাদনকারী: ${a.actorName} ($actorTypeLabel)" else "Actor: ${a.actorName} ($actorTypeLabel)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}
