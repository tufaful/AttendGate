package com.example.feature.administration

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.common.ClockIntegrityTracker
import com.example.core.designsystem.LocalTerminalStatusColors
import com.example.core.localization.AppLanguage
import com.example.core.localization.LocalAppLanguage
import com.example.core.localization.LocalAppStrings
import com.example.core.localization.formatLocalizedActorType
import com.example.core.localization.formatLocalizedDate
import com.example.core.localization.formatLocalizedNumber
import com.example.core.localization.formatLocalizedTime

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AuditTab(state: AdminUiState) {
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    val isBn = language == AppLanguage.BENGALI
    val statusColors = LocalTerminalStatusColors.current
    val focusManager = LocalFocusManager.current
    val zone = remember(state.config.organizationTimezone) {
        ClockIntegrityTracker.safeZoneId(state.config.organizationTimezone)
    }

    var searchQuery by remember { mutableStateOf("") }
    var categoryFilter by remember { mutableIntStateOf(0) } // 0=All, 1=Employees, 2=Punches, 3=Security, 4=Settings

    val retentionDaysLabel = formatLocalizedNumber(state.config.logRetentionDays, language)
    val maxLogsLabel = formatLocalizedNumber(state.config.maxSavedLogs, language)

    val filteredLogs = remember(state.auditLogs, searchQuery, categoryFilter) {
        val q = searchQuery.trim()
        state.auditLogs.filter { a ->
            val matchesCat = when (categoryFilter) {
                1 -> a.targetType == "EMPLOYEE" || a.action.startsWith("EMPLOYEE_") || a.action.startsWith("FACE_") || a.action.startsWith("FINGERPRINT_")
                2 -> a.targetType == "PUNCH_EVENT" || a.targetType == "CORRECTION" || a.action.contains("PUNCH") || a.action.startsWith("CORRECTION_")
                3 -> a.action.contains("LOGIN") || a.action.contains("ADMIN") || a.action.contains("DRIFT") || a.action.contains("AUTH") || a.action.contains("RETENTION") || a.action.contains("CLEANUP") || a.action.contains("BACKUP") || a.action.contains("RESTORE")
                4 -> a.targetType == "TERMINAL" || a.targetType == "SHIFT" || a.action.contains("CONFIG") || a.action.contains("POLICY") || a.action.contains("MODEL") || a.action.contains("SHIFT")
                else -> true
            }
            val friendlyActionBn = formatAuditActionLabel(a.action, true)
            val friendlyActionEn = formatAuditActionLabel(a.action, false)
            val matchesQuery = q.isEmpty() ||
                a.actorName.contains(q, ignoreCase = true) ||
                a.summary.contains(q, ignoreCase = true) ||
                a.action.contains(q, ignoreCase = true) ||
                friendlyActionBn.contains(q, ignoreCase = true) ||
                friendlyActionEn.contains(q, ignoreCase = true)
            matchesCat && matchesQuery
        }
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp)
        ) {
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
                    text = if (isBn) {
                        "সর্বশেষ $retentionDaysLabel দিন / $maxLogsLabel টি"
                    } else {
                        "Max ${state.config.logRetentionDays}d / ${state.config.maxSavedLogs} logs"
                    },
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
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { searchQuery = "" },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    Icons.Filled.Close,
                                    contentDescription = if (isBn) "অনুসন্ধান মুছুন" else "Clear search"
                                )
                            }
                        }
                    },
                    placeholder = {
                        Text(
                            if (isBn) "সম্পাদনকারী, কাজের ধরন বা বিবরণ খুঁজুন…" else "Search actor, action, or details…",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .testTag("audit_log_search_input")
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        0 to (if (isBn) "সব" else "All"),
                        1 to (if (isBn) "কর্মী" else "Employees"),
                        2 to (if (isBn) "পাঞ্চ" else "Punches"),
                        3 to (if (isBn) "নিরাপত্তা" else "Security"),
                        4 to (if (isBn) "সেটিংস" else "Settings")
                    ).forEach { (idx, label) ->
                        FilterChip(
                            selected = categoryFilter == idx,
                            onClick = { categoryFilter = idx },
                            label = { Text(label, maxLines = 1) },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("audit_filter_chip_$idx")
                        )
                    }
                }
                if (filteredLogs.isEmpty()) {
                    ExecutiveEmptyState(
                        icon = Icons.Filled.Search,
                        title = if (isBn) "কোনো মিল পাওয়া যায়নি" else "No matching audit events",
                        subtitle = if (isBn) "অন্য শব্দ দিয়ে খুঁজুন বা ফিল্টার পরিবর্তন করুন।" else "Try a different keyword or filter.",
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(filteredLogs, key = { it.id }) { a ->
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
                                        StatusBadge(
                                            text = formatAuditActionLabel(a.action, isBn),
                                            color = MaterialTheme.colorScheme.primary
                                        )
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
    }
}

private fun formatAuditActionLabel(action: String, isBn: Boolean): String = when (action) {
    "ADMIN_CREATED", "INITIAL_ADMIN_CREATED" -> if (isBn) "অ্যাডমিন তৈরি" else "Admin Created"
    "ADMIN_LOGIN_SUCCESS" -> if (isBn) "অ্যাডমিন লগইন" else "Admin Login"
    "ADMIN_LOGIN_FAILED" -> if (isBn) "ব্যর্থ লগইন চেষ্টা" else "Failed Login"
    "EMPLOYEE_CREATED" -> if (isBn) "কর্মী যোগ" else "Employee Added"
    "EMPLOYEE_UPDATED" -> if (isBn) "কর্মী আপডেট" else "Employee Updated"
    "EMPLOYEE_STATUS_CHANGED" -> if (isBn) "কর্মীর অবস্থা পরিবর্তন" else "Status Changed"
    "EMPLOYEE_DELETED" -> if (isBn) "কর্মী মুছে ফেলা" else "Employee Deleted"
    "FACE_ENROLLED" -> if (isBn) "ফেস নিবন্ধন" else "Face Enrolled"
    "FACE_REVOKED" -> if (isBn) "ফেস বাতিল" else "Face Revoked"
    "FINGERPRINT_ENROLLED" -> if (isBn) "ফিঙ্গারপ্রিন্ট নিবন্ধন" else "Fingerprint Enrolled"
    "FINGERPRINT_REVOKED" -> if (isBn) "ফিঙ্গারপ্রিন্ট বাতিল" else "Fingerprint Removed"
    "FINGERPRINT_UNMATCHED" -> if (isBn) "অচেনা ফিঙ্গারপ্রিন্ট" else "Unmatched Fingerprint"
    "SHIFT_SAVED" -> if (isBn) "শিফট সংরক্ষণ" else "Shift Saved"
    "SHIFT_DELETED" -> if (isBn) "শিফট মুছে ফেলা" else "Shift Deleted"
    "ADMIN_APPROVED_PUNCH" -> if (isBn) "অনুমোদিত পাঞ্চ" else "Approved Punch"
    "CLOCK_DRIFT_FLAGGED" -> if (isBn) "ঘড়ির সময় সতর্কতা" else "Clock Drift Warning"
    "MISSING_IN_FLAGGED" -> if (isBn) "পূর্ববর্তী IN নেই" else "Missing Prior IN"
    "OUT_TIME_UPDATED" -> if (isBn) "OUT সময় আপডেট" else "OUT Time Updated"
    "CORRECTION_REQUESTED" -> if (isBn) "সংশোধন অনুরোধ" else "Correction Requested"
    "CORRECTION_APPROVED" -> if (isBn) "সংশোধন অনুমোদিত" else "Correction Approved"
    "CORRECTION_REJECTED" -> if (isBn) "সংশোধন বাতিল" else "Correction Rejected"
    "CONFIG_UPDATED" -> if (isBn) "সেটিংস পরিবর্তন" else "Settings Updated"
    "PUNCH_POLICY_UPDATED" -> if (isBn) "পাঞ্চ নীতি পরিবর্তন" else "Punch Policy Updated"
    "MODEL_UPDATED", "ANTI_SPOOF_MODEL_UPDATED" -> if (isBn) "মডেল পরিবর্তন" else "Model Updated"
    "RETENTION_PURGE" -> if (isBn) "মেয়াদোত্তীর্ণ ডেটা মুছা" else "Expired Data Purged"
    "LOG_RETENTION_CLEANUP" -> if (isBn) "পুরনো লগ পরিষ্কার" else "Old Logs Cleaned"
    "BACKUP_EXPORTED", "MASTER_BACKUP_EXPORTED" -> if (isBn) "ব্যাকআপ তৈরি" else "Backup Exported"
    "BACKUP_RESTORED", "MASTER_BACKUP_RESTORED" -> if (isBn) "ব্যাকআপ রিস্টোর" else "Backup Restored"
    else -> action.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }
}
