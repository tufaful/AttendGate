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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FactCheck
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PendingActions
import androidx.compose.material.icons.filled.PersonSearch
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.common.ClockIntegrityTracker
import com.example.core.database.AdminPermission
import com.example.core.database.CorrectionStatus
import com.example.core.database.PunchEventType
import com.example.core.database.VerificationStatus
import com.example.core.designsystem.LocalTerminalStatusColors
import com.example.core.localization.AppLanguage
import com.example.core.localization.LocalAppLanguage
import com.example.core.localization.LocalAppStrings
import com.example.core.localization.formatLocalizedCorrectionStatus
import com.example.core.localization.formatLocalizedDateText
import com.example.core.localization.formatLocalizedMinutesBadge
import com.example.core.localization.formatLocalizedNumber
import com.example.core.localization.formatLocalizedPunchType
import com.example.core.localization.formatLocalizedTime
import com.example.core.localization.formatLocalizedVerificationMethod
import java.time.LocalDate

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AttendanceTab(state: AdminUiState, viewModel: AdminViewModel) {
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    val isBn = language == AppLanguage.BENGALI
    val statusColors = LocalTerminalStatusColors.current
    val zone = remember(state.config.organizationTimezone) {
        ClockIntegrityTracker.safeZoneId(state.config.organizationTimezone)
    }
    var subTab by remember { mutableIntStateOf(0) } // 0 = Punches, 1 = Corrections
    var showCorrectionDialog by remember { mutableStateOf(false) }
    var punchSearchQuery by remember { mutableStateOf("") }
    var punchFilter by remember { mutableIntStateOf(0) } // 0 = All, 1 = IN, 2 = OUT, 3 = Late
    val focusManager = LocalFocusManager.current

    val filteredPunches = remember(state.recentPunches, punchSearchQuery, punchFilter) {
        val q = punchSearchQuery.trim()
        state.recentPunches.filter { p ->
            val matchesFilter = when (punchFilter) {
                1 -> p.eventType == PunchEventType.IN.name || p.eventType == PunchEventType.BREAK_IN.name
                2 -> p.eventType == PunchEventType.OUT.name || p.eventType == PunchEventType.BREAK_OUT.name
                3 -> p.isLate
                else -> true
            }
            val matchesQuery = q.isEmpty() ||
                p.employeeNameSnapshot.contains(q, ignoreCase = true) ||
                p.employeeNameBnSnapshot.contains(q, ignoreCase = true) ||
                p.employeeCodeSnapshot.contains(q, ignoreCase = true) ||
                p.departmentSnapshot.contains(q, ignoreCase = true) ||
                p.attendanceDateLocal.contains(q, ignoreCase = true)
            matchesFilter && matchesQuery
        }
    }

    val pendingCount = remember(state.corrections) {
        state.corrections.count { it.status == CorrectionStatus.PENDING.name }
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
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.weight(1f)) {
                SegmentedButton(
                    selected = subTab == 0,
                    onClick = { subTab = 0 },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(
                        text = if (isBn) "পাঞ্চ লগ (${localizedNumber(state.recentPunches.size, language)})" else "Punches (${state.recentPunches.size})",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                SegmentedButton(
                    selected = subTab == 1,
                    onClick = { subTab = 1 },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(
                        text = "${strings.correctionsQueue} (${localizedNumber(pendingCount, language)})",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (viewModel.hasPermission(AdminPermission.REQUEST_CORRECTION) && state.employees.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                ) {
                    IconButton(
                        onClick = { showCorrectionDialog = true },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = strings.manualCorrection,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        if (subTab == 0) {
            if (state.recentPunches.isEmpty()) {
                ExecutiveEmptyState(
                    icon = Icons.AutoMirrored.Filled.FactCheck,
                    title = strings.noPunchesRecorded,
                    subtitle = if (isBn) "টার্মিনাল থেকে কর্মীরা পাঞ্চ করলে এখানে রেকর্ড দেখা যাবে।" else "Recorded employee punches from the kiosk terminal will appear here.",
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                OutlinedTextField(
                    value = punchSearchQuery,
                    onValueChange = { punchSearchQuery = it },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (punchSearchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { punchSearchQuery = "" },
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
                            if (isBn) "নাম, আইডি, বিভাগ বা তারিখ খুঁজুন…" else "Search name, ID, department, date…",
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
                        .testTag("punch_log_search_input")
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        0 to (if (isBn) "সব (${localizedNumber(state.recentPunches.size, language)})" else "All (${state.recentPunches.size})"),
                        1 to (if (isBn) "প্রবেশ (IN)" else "IN"),
                        2 to (if (isBn) "প্রস্থান (OUT)" else "OUT"),
                        3 to (if (isBn) "দেরি" else "Late")
                    ).forEach { (idx, label) ->
                        FilterChip(
                            selected = punchFilter == idx,
                            onClick = { punchFilter = idx },
                            label = { Text(label, maxLines = 1) },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("punch_filter_chip_$idx")
                        )
                    }
                }
                if (filteredPunches.isEmpty()) {
                    ExecutiveEmptyState(
                        icon = Icons.Filled.Search,
                        title = if (isBn) "মিল পাওয়া যায়নি" else "No matching punches",
                        subtitle = if (isBn) "অন্য নাম/আইডি দিয়ে খুঁজুন বা ফিল্টার পরিবর্তন করুন।" else "Try another search term or switch the filter.",
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(filteredPunches, key = { it.eventUuid }) { p ->
                        val isIn = p.eventType == PunchEventType.IN.name || p.eventType == PunchEventType.BREAK_IN.name
                        val typeLabel = formatLocalizedPunchType(p.eventType, strings)
                        val methodLabel = formatLocalizedVerificationMethod(p.verificationMethod, strings)
                        val empDisplayName = if (isBn && p.employeeNameBnSnapshot.isNotBlank()) {
                            p.employeeNameBnSnapshot
                        } else {
                            p.employeeNameSnapshot
                        }
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, statusColors.borderSubtle),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = "$empDisplayName (${p.employeeCodeSnapshot})",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${formatLocalizedDateText(p.attendanceDateLocal, language)}  •  ${formatLocalizedTime(p.captureTimestampUtcMs, zone, language)}  •  $methodLabel",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    val hasBadges = p.verificationStatus == VerificationStatus.ADMIN_APPROVED.name ||
                                        p.isLate || p.overtimeMinutes > 0 || p.clockDriftFlagged || p.correctionReferenceId != null
                                    if (hasBadges) {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            modifier = Modifier.horizontalScroll(rememberScrollState())
                                        ) {
                                            if (p.verificationStatus == VerificationStatus.ADMIN_APPROVED.name) {
                                                StatusBadge(if (isBn) "অ্যাডমিন অনুমোদিত" else "ADMIN APPROVED", statusColors.info)
                                            }
                                            if (p.isLate) {
                                                StatusBadge(
                                                    formatLocalizedMinutesBadge("LATE", "বিলম্ব", p.lateMinutes, language),
                                                    statusColors.warning
                                                )
                                            }
                                            if (p.overtimeMinutes > 0) {
                                                StatusBadge(
                                                    formatLocalizedMinutesBadge("OT", "ওটি", p.overtimeMinutes, language),
                                                    statusColors.verified
                                                )
                                            }
                                            if (p.clockDriftFlagged) {
                                                val driftDigits = formatLocalizedNumber(p.clockDriftSeconds, language)
                                                StatusBadge(
                                                    if (isBn) "ঘড়ির পার্থক্য $driftDigits সে." else "DRIFT ${driftDigits}s",
                                                    statusColors.danger
                                                )
                                            }
                                            if (p.correctionReferenceId != null) StatusBadge(if (isBn) "সংশোধন" else "CORRECTION", statusColors.info)
                                        }
                                    }
                                    p.approvalReason?.let { reasonText ->
                                        val localizedReason = when {
                                            isBn && reasonText == "Approved" -> "অনুমোদিত"
                                            isBn && reasonText == "Rejected" -> "প্রত্যাখ্যাত"
                                            else -> reasonText
                                        }
                                        Text(
                                            text = if (isBn) "অনুমোদন (${p.approvedByAdminName}): $localizedReason" else "Approved by ${p.approvedByAdminName}: $localizedReason",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                StatusBadge(typeLabel, if (isIn) statusColors.verified else statusColors.warning)
                            }
                        }
                    }
                }
                }
            }
        } else {
            val canApprove = viewModel.hasPermission(AdminPermission.APPROVE_CORRECTION)
            if (state.corrections.isEmpty()) {
                ExecutiveEmptyState(
                    icon = Icons.Filled.PendingActions,
                    title = if (isBn) "কোনো সংশোধন অনুরোধ নেই" else "No correction requests",
                    subtitle = if (isBn) "ম্যানুয়াল হাজিরা সংশোধনের অনুরোধ করলে তা এখানে দেখা যাবে।" else "Manual attendance correction requests awaiting review will appear here.",
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(state.corrections, key = { it.id }) { c ->
                        val timeText = formatLocalizedTime(c.requestedTimestampUtcMs, zone, language, false)
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, statusColors.borderSubtle),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${c.employeeName} (${c.employeeCode})",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f)
                                    )
                                    StatusBadge(
                                        text = formatLocalizedCorrectionStatus(c.status, language),
                                        color = when (c.status) {
                                            CorrectionStatus.APPROVED.name -> statusColors.verified
                                            CorrectionStatus.REJECTED.name -> statusColors.danger
                                            else -> statusColors.warning
                                        }
                                    )
                                }
                                val requestedTypeLabel = formatLocalizedPunchType(c.requestedEventType, strings)
                                val dateText = formatLocalizedDateText(c.attendanceDateLocal, language)
                                Text(
                                    text = if (isBn) {
                                        "অনুরোধ: $requestedTypeLabel • $dateText ($timeText)"
                                    } else {
                                        "Requested: $requestedTypeLabel on $dateText at $timeText"
                                    },
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Text(
                                    text = if (isBn) {
                                        "কারণ: ${c.reason} (${c.requestedByAdminName})"
                                    } else {
                                        "Reason: ${c.reason} (by ${c.requestedByAdminName})"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (c.status == CorrectionStatus.PENDING.name && canApprove) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(
                                            onClick = { viewModel.reviewCorrection(c, true, if (isBn) "অনুমোদিত" else "Approved") },
                                            modifier = Modifier.heightIn(min = 48.dp)
                                        ) {
                                            Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(strings.approve)
                                        }
                                        OutlinedButton(
                                            onClick = { viewModel.reviewCorrection(c, false, if (isBn) "প্রত্যাখ্যাত" else "Rejected") },
                                            modifier = Modifier.heightIn(min = 48.dp)
                                        ) {
                                            Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(strings.reject)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    }

    if (showCorrectionDialog) {
        var selectedEmp by remember { mutableStateOf<com.example.core.database.EmployeeEntity?>(null) }
        var showEmpPicker by remember { mutableStateOf(false) }
        var dateStr by remember { mutableStateOf(LocalDate.now(zone).toString()) }
        var type by remember { mutableStateOf(PunchEventType.OUT) }
        var hour by remember { mutableIntStateOf(18) }
        var minute by remember { mutableIntStateOf(0) }
        var reason by remember { mutableStateOf("") }
        val currentEmp = selectedEmp
        val selectedEmpLabel = if (currentEmp == null) {
            if (isBn) "কর্মচারী নির্বাচন করতে ট্যাপ করুন" else "Tap to choose an employee"
        } else {
            val empName = if (isBn && currentEmp.fullNameBn.isNotBlank()) currentEmp.fullNameBn else currentEmp.fullName
            "${currentEmp.employeeCode} • $empName"
        }
        val isReasonShort = reason.trim().length < 4
        val canSubmitCorrection = currentEmp != null && !isReasonShort

        AlertDialog(
            onDismissRequest = { showCorrectionDialog = false },
            title = { Text(strings.manualCorrection) },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = if (isBn) {
                            "মূল পাঞ্চ রেকর্ড অপরিবর্তিত থাকে; অনুমোদিত সংশোধন একটি আলাদা অডিট লগ হিসেবে যুক্ত হয়।"
                        } else {
                            "Raw punch events remain immutable; approved corrections append an auditable adjustment event."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = { showEmpPicker = true },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.PersonSearch,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (isBn) "নির্বাচিত কর্মচারী" else "Selected Employee",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = selectedEmpLabel,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (currentEmp != null) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (currentEmp != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    Text(
                        text = if (isBn) "পাঞ্চের ধরন" else "Punch Type",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            PunchEventType.IN,
                            PunchEventType.OUT,
                            PunchEventType.BREAK_OUT,
                            PunchEventType.BREAK_IN
                        ).forEach { t ->
                            FilterChip(
                                selected = type == t,
                                onClick = { type = t },
                                label = { Text(formatLocalizedPunchType(t.name, strings)) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }
                    DatePickerButtonField(
                        label = if (isBn) "তারিখ" else "Date",
                        isoDate = dateStr,
                        onDateSelected = { dateStr = it },
                        modifier = Modifier.fillMaxWidth()
                    )
                    TimePickerButtonField(
                        label = if (isBn) "পাঞ্চের সময়" else "Punch Time",
                        hour = hour,
                        minute = minute,
                        onTimeSelected = { h, m ->
                            hour = h
                            minute = m
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = reason,
                        onValueChange = { reason = it.take(160) },
                        label = { Text(strings.reasonLabel) },
                        supportingText = if (isReasonShort) {
                            {
                                Text(
                                    if (isBn) "কমপক্ষে ৪ অক্ষরের কারণ লিখুন।"
                                    else "Enter a reason (at least 4 characters)."
                                )
                            }
                        } else null,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        currentEmp?.let { emp ->
                            viewModel.requestCorrection(
                                emp, dateStr, type, hour, minute, reason.trim()
                            ) { showCorrectionDialog = false }
                        }
                    },
                    enabled = canSubmitCorrection,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text(strings.submit) }
            },
            dismissButton = {
                TextButton(
                    onClick = { showCorrectionDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text(strings.cancel) }
            }
        )

        if (showEmpPicker) {
            EmployeePickerDialog(
                employees = state.employees,
                selectedEmployeeId = selectedEmp?.id,
                includeAllOption = false,
                onSelect = { picked -> if (picked != null) selectedEmp = picked },
                onDismiss = { showEmpPicker = false }
            )
        }
    }
}
