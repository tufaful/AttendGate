package com.example.feature.administration

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.unit.dp
import com.example.core.common.ClockIntegrityTracker
import com.example.core.database.AdminPermission
import com.example.core.database.CorrectionStatus
import com.example.core.database.EmploymentStatus
import com.example.core.database.PunchEventType
import com.example.core.database.TerminalPunchMode
import com.example.core.designsystem.LocalTerminalStatusColors
import com.example.core.localization.AppLanguage
import com.example.core.localization.LocalAppLanguage
import com.example.core.localization.LocalAppStrings
import com.example.core.localization.formatLocalizedDate
import com.example.core.localization.formatLocalizedDayShort
import com.example.core.localization.formatLocalizedNumber
import com.example.core.localization.formatLocalizedTextDigits
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun OverviewTab(state: AdminUiState, viewModel: AdminViewModel) {
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    val isBn = language == AppLanguage.BENGALI
    val statusColors = LocalTerminalStatusColors.current
    val canConfigure = viewModel.hasPermission(AdminPermission.CONFIGURE_TERMINAL)

    val zone = remember(state.config.organizationTimezone) {
        ClockIntegrityTracker.safeZoneId(state.config.organizationTimezone)
    }
    val todayDate = remember(zone) { LocalDate.now(zone) }
    val today = remember(todayDate) { todayDate.toString() }
    val todayDateLabel = remember(zone, language) {
        formatLocalizedDate(System.currentTimeMillis(), zone, language)
    }

    var selectedDateKey by remember(today) { mutableStateOf(today) }
    var activityFilter by remember { mutableStateOf(OverviewActivityFilter.ALL) }
    var showModeMenu by remember { mutableStateOf(false) }

    val todayPunches = remember(state.recentPunches, today) {
        state.recentPunches.filter { it.attendanceDateLocal == today }
    }
    val todayInCount = remember(todayPunches) {
        todayPunches.count { it.eventType == PunchEventType.IN.name || it.eventType == PunchEventType.BREAK_IN.name }
    }
    val todayOutCount = remember(todayPunches) {
        todayPunches.count { it.eventType == PunchEventType.OUT.name || it.eventType == PunchEventType.BREAK_OUT.name }
    }
    val activeEmployees = remember(state.employees) {
        state.employees.filter { it.status == EmploymentStatus.ACTIVE.name }
    }
    val activeCount = activeEmployees.size
    val enrolledFaceCount = state.enrolledEmployeeIds.size
    val enrolledFpCount = remember(activeEmployees) {
        activeEmployees.count { !it.fingerprintTemplateHash.isNullOrBlank() && it.fingerprintEnabled }
    }
    val pendingCorrections = remember(state.corrections) {
        state.corrections.count { it.status == CorrectionStatus.PENDING.name }
    }
    val faceCoverage = if (activeCount > 0) (enrolledFaceCount.toFloat() / activeCount).coerceIn(0f, 1f) else 0f
    val fpCoverage = if (activeCount > 0) (enrolledFpCount.toFloat() / activeCount).coerceIn(0f, 1f) else 0f
    val facePctText = "${localizedNumber((faceCoverage * 100).toInt(), language)}%"
    val fpPctText = "${localizedNumber((fpCoverage * 100).toInt(), language)}%"

    val employeesById = remember(state.employees) {
        state.employees.associateBy { it.id }
    }

    val weeklyBuckets = remember(state.recentPunches, todayDate, language) {
        val grouped = state.recentPunches.groupBy { it.attendanceDateLocal }
        val locale = if (isBn) Locale.forLanguageTag("bn") else Locale.ENGLISH
        val dateFmt = DateTimeFormatter.ofPattern("d MMM", locale)
        (6 downTo 0).map { daysAgo ->
            val d = todayDate.minusDays(daysAgo.toLong())
            val key = d.toString()
            val list = grouped[key].orEmpty()
            DailyPunchBucket(
                dateKey = key,
                shortLabel = formatLocalizedDayShort(d.dayOfWeek, language),
                fullDateLabel = formatLocalizedTextDigits(d.format(dateFmt), language),
                totalCount = list.size,
                inCount = list.count { it.eventType == PunchEventType.IN.name || it.eventType == PunchEventType.BREAK_IN.name },
                outCount = list.count { it.eventType == PunchEventType.OUT.name || it.eventType == PunchEventType.BREAK_OUT.name },
                lateCount = list.count { it.isLate },
                overtimeCount = list.count { it.overtimeMinutes > 0 },
                isToday = daysAgo == 0
            )
        }
    }

    val filteredRecentPunches = remember(state.recentPunches, activityFilter) {
        state.recentPunches
            .filter { p ->
                when (activityFilter) {
                    OverviewActivityFilter.ALL -> true
                    OverviewActivityFilter.IN -> p.eventType == PunchEventType.IN.name || p.eventType == PunchEventType.BREAK_IN.name
                    OverviewActivityFilter.OUT -> p.eventType == PunchEventType.OUT.name || p.eventType == PunchEventType.BREAK_OUT.name
                    OverviewActivityFilter.LATE -> p.isLate
                }
            }
            .take(6)
    }

    val modeLabel = when (state.config.terminalPunchMode) {
        TerminalPunchMode.IN_ONLY -> if (isBn) "প্রবেশ মোড" else "IN ONLY"
        TerminalPunchMode.OUT_ONLY -> if (isBn) "প্রস্থান মোড" else "OUT ONLY"
        TerminalPunchMode.AUTO -> if (isBn) "অটো মোড" else "AUTO MODE"
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
        // Header strip with live mode selector & refresh action
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = state.config.terminalName.ifBlank { strings.appName },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${state.config.terminalId} • $todayDateLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Box {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .let { base ->
                                    if (canConfigure) base.clickable { showModeMenu = true } else base
                                }
                                .testTag("overview_mode_chip")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(
                                    start = 10.dp,
                                    end = if (canConfigure) 4.dp else 10.dp,
                                    top = 6.dp,
                                    bottom = 6.dp
                                )
                            ) {
                                Text(
                                    text = modeLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                if (canConfigure) {
                                    Icon(
                                        imageVector = Icons.Filled.ArrowDropDown,
                                        contentDescription = if (isBn) "মোড পরিবর্তন" else "Switch mode",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                        DropdownMenu(
                            expanded = showModeMenu,
                            onDismissRequest = { showModeMenu = false }
                        ) {
                            listOf(
                                TerminalPunchMode.AUTO to (if (isBn) "অটো মোড" else "AUTO MODE"),
                                TerminalPunchMode.IN_ONLY to (if (isBn) "শুধু প্রবেশ (IN)" else "IN ONLY"),
                                TerminalPunchMode.OUT_ONLY to (if (isBn) "শুধু প্রস্থান (OUT)" else "OUT ONLY")
                            ).forEach { (mode, label) ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = label,
                                            fontWeight = if (state.config.terminalPunchMode == mode) FontWeight.Bold else FontWeight.Normal,
                                            color = if (state.config.terminalPunchMode == mode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                        )
                                    },
                                    onClick = {
                                        showModeMenu = false
                                        viewModel.updatePunchPolicy(mode = mode)
                                    },
                                    modifier = Modifier.testTag("overview_mode_option_${mode.name.lowercase()}")
                                )
                            }
                        }
                    }
                    IconButton(
                        onClick = { viewModel.refreshDeviceHealth() },
                        modifier = Modifier.testTag("overview_refresh_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = if (isBn) "তথ্য রিফ্রেশ করুন" else "Refresh status",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Interactive 2x2 KPI strip — every metric navigates directly to its section
        item {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(0.5.dp, statusColors.borderSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min)
                    ) {
                        InteractiveKpiMetricCell(
                            value = localizedNumber(activeCount, language),
                            label = if (isBn) "সক্রিয় কর্মী" else "Active Staff",
                            subtext = if (isBn) "মোট ${localizedNumber(state.employees.size, language)} জন" else "${state.employees.size} total records",
                            valueColor = MaterialTheme.colorScheme.onSurface,
                            testTag = "overview_kpi_staff",
                            onClick = { viewModel.selectSection(AdminSection.EMPLOYEES) },
                            modifier = Modifier.weight(1f)
                        )
                        VerticalDivider(
                            color = statusColors.borderSubtle,
                            modifier = Modifier.fillMaxHeight()
                        )
                        InteractiveKpiMetricCell(
                            value = localizedNumber(enrolledFaceCount, language),
                            label = if (isBn) "নিবন্ধিত মুখ" else "Enrolled Faces",
                            subtext = if (isBn) "কভারেজ $facePctText" else "$facePctText coverage",
                            valueColor = MaterialTheme.colorScheme.primary,
                            testTag = "overview_kpi_enrolled",
                            onClick = { viewModel.selectSection(AdminSection.EMPLOYEES) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    HorizontalDivider(color = statusColors.borderSubtle)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min)
                    ) {
                        InteractiveKpiMetricCell(
                            value = localizedNumber(todayPunches.size, language),
                            label = if (isBn) "আজকের পাঞ্চ" else "Today's Punches",
                            subtext = if (isBn) {
                                "${localizedNumber(todayInCount, language)} প্রবেশ • ${localizedNumber(todayOutCount, language)} প্রস্থান"
                            } else {
                                "$todayInCount in • $todayOutCount out"
                            },
                            valueColor = statusColors.verified,
                            testTag = "overview_kpi_today",
                            onClick = { viewModel.selectSection(AdminSection.ATTENDANCE) },
                            modifier = Modifier.weight(1f)
                        )
                        VerticalDivider(
                            color = statusColors.borderSubtle,
                            modifier = Modifier.fillMaxHeight()
                        )
                        InteractiveKpiMetricCell(
                            value = localizedNumber(pendingCorrections, language),
                            label = if (isBn) "অপেক্ষমান সংশোধন" else "Pending Review",
                            subtext = if (pendingCorrections > 0) {
                                if (isBn) "পর্যালোচনা করুন" else "Tap to review"
                            } else {
                                if (isBn) "সব নিষ্পন্ন" else "All caught up"
                            },
                            valueColor = if (pendingCorrections > 0) statusColors.warning else MaterialTheme.colorScheme.onSurface,
                            testTag = "overview_kpi_pending",
                            onClick = { viewModel.selectSection(AdminSection.ATTENDANCE) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // Interactive 7-day punch activity chart + tappable coverage bars
        item {
            ExecutiveSectionCard(
                title = if (isBn) "গত ৭ দিনের পাঞ্চ" else "7-Day Punch Activity",
                subtitle = if (isBn) "যেকোনো বারে ট্যাপ করে দিনের বিস্তারিত দেখুন" else "Tap any bar to inspect daily breakdown",
                icon = Icons.Filled.BarChart
            ) {
                InteractiveWeeklyPunchChart(
                    buckets = weeklyBuckets,
                    selectedDateKey = selectedDateKey,
                    language = language,
                    onSelectDay = { selectedDateKey = it },
                    modifier = Modifier.fillMaxWidth()
                )
                HorizontalDivider(color = statusColors.borderSubtle)
                ClickableCoverageRow(
                    label = if (isBn) "ফেস এনরোলমেন্ট" else "Face Enrollment",
                    countText = "${localizedNumber(enrolledFaceCount, language)} / ${localizedNumber(activeCount, language)}",
                    percentText = facePctText,
                    progress = faceCoverage,
                    color = MaterialTheme.colorScheme.primary,
                    onClick = { viewModel.selectSection(AdminSection.EMPLOYEES) }
                )
                ClickableCoverageRow(
                    label = if (isBn) "ফিঙ্গারপ্রিন্ট এনরোলমেন্ট" else "Fingerprint Enrollment",
                    countText = "${localizedNumber(enrolledFpCount, language)} / ${localizedNumber(activeCount, language)}",
                    percentText = fpPctText,
                    progress = fpCoverage,
                    color = statusColors.verified,
                    onClick = { viewModel.selectSection(AdminSection.EMPLOYEES) }
                )
            }
        }

        // Live interactive recent punch feed
        item {
            ExecutiveSectionCard(
                title = if (isBn) "সাম্প্রতিক পাঞ্চ" else "Recent Activity",
                subtitle = if (isBn) "ট্যাপ করে কর্মীর হাজিরা বিবরণ দেখুন" else "Tap a record to view employee attendance",
                icon = Icons.Filled.History
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        OverviewActivityFilter.ALL to (if (isBn) "সব" else "All"),
                        OverviewActivityFilter.IN to (if (isBn) "প্রবেশ" else "IN"),
                        OverviewActivityFilter.OUT to (if (isBn) "প্রস্থান" else "OUT"),
                        OverviewActivityFilter.LATE to (if (isBn) "বিলম্ব" else "Late")
                    ).forEach { (filter, label) ->
                        FilterChip(
                            selected = activityFilter == filter,
                            onClick = { activityFilter = filter },
                            label = { Text(label) },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("overview_activity_filter_${filter.name.lowercase()}")
                        )
                    }
                }

                if (filteredRecentPunches.isEmpty()) {
                    Text(
                        text = if (isBn) {
                            "এই ফিল্টারে কোনো সাম্প্রতিক পাঞ্চ নেই।"
                        } else {
                            "No recent punches match this filter."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                } else {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        filteredRecentPunches.forEachIndexed { index, punch ->
                            RecentPunchActivityRow(
                                punch = punch,
                                zoneId = zone,
                                language = language,
                                onClick = {
                                    val emp = employeesById[punch.employeeId]
                                    if (emp != null) {
                                        viewModel.selectEmployeeForAttendance(emp)
                                    } else {
                                        viewModel.selectSection(AdminSection.ATTENDANCE)
                                    }
                                }
                            )
                            if (index < filteredRecentPunches.lastIndex) {
                                HorizontalDivider(color = statusColors.borderSubtle)
                            }
                        }
                    }
                }

                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                    TextButton(
                        onClick = { viewModel.selectSection(AdminSection.ATTENDANCE) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(if (isBn) "সব পাঞ্চ দেখুন" else "View All Attendance")
                    }
                }
            }
        }

        // Interactive terminal readiness & quick navigation
        item {
            ExecutiveSectionCard(
                title = if (isBn) "টার্মিনাল প্রস্তুত অবস্থা" else "Terminal Readiness",
                subtitle = if (isBn) "সারিতে ট্যাপ করে সেটিংস খুলুন বা রিফ্রেশ করুন" else "Tap any item to configure or re-check",
                icon = Icons.Filled.HealthAndSafety
            ) {
                InteractiveReadinessRow(
                    label = if (isBn) "ফেস রিকগনিশন মডেল" else "Biometric TFLite Model",
                    ok = state.modelInfo.isAvailable,
                    value = if (state.modelInfo.isAvailable) {
                        "${state.modelInfo.modelId} (${state.modelInfo.embeddingDim}d)"
                    } else {
                        strings.modelStatusMissing
                    },
                    onClick = { viewModel.selectSection(AdminSection.SETTINGS) }
                )
                HorizontalDivider(color = statusColors.borderSubtle)
                InteractiveReadinessRow(
                    label = if (isBn) "অ্যান্টি-স্পুফিং মডেল" else "Anti-Spoofing Model",
                    ok = state.antiSpoofModelInfo.isModelLoaded,
                    value = if (state.antiSpoofModelInfo.isModelLoaded) {
                        state.antiSpoofModelInfo.modelName.ifBlank { state.antiSpoofModelInfo.modelKey.ifBlank { if (isBn) "সক্রিয়" else "Active" } }
                    } else {
                        if (isBn) "হিউরিস্টিক" else "Heuristic"
                    },
                    onClick = { viewModel.selectSection(AdminSection.SETTINGS) }
                )
                HorizontalDivider(color = statusColors.borderSubtle)
                InteractiveReadinessRow(
                    label = if (isBn) "USB ফিঙ্গারপ্রিন্ট স্ক্যানার" else "USB Fingerprint Scanner",
                    ok = state.isUsbConnected,
                    value = if (state.isUsbConnected) {
                        state.usbDeviceName ?: (if (isBn) "সংযুক্ত" else "Connected")
                    } else {
                        if (isBn) "অপেক্ষমান (OTG)" else "Standby (OTG)"
                    },
                    onClick = { viewModel.refreshDeviceHealth() }
                )
                HorizontalDivider(color = statusColors.borderSubtle)
                InteractiveReadinessRow(
                    label = if (isBn) "লোকাল রুম ডেটাবেজ" else "Local Room Database",
                    ok = true,
                    value = if (isBn) {
                        "সক্রিয় • ${localizedNumber(state.recentPunches.size, language)} লগ"
                    } else {
                        "Active • ${state.recentPunches.size} logs"
                    },
                    onClick = { viewModel.selectSection(AdminSection.ATTENDANCE) }
                )
                HorizontalDivider(color = statusColors.borderSubtle)
                InteractiveReadinessRow(
                    label = if (isBn) "অপেক্ষমান সংশোধন" else "Pending Corrections",
                    ok = pendingCorrections == 0,
                    value = if (isBn) {
                        "${localizedNumber(pendingCorrections, language)}টি"
                    } else {
                        "$pendingCorrections pending"
                    },
                    onClick = { viewModel.selectSection(AdminSection.ATTENDANCE) }
                )
                state.deviceHealth?.let { h ->
                    val batteryText = if (h.batteryPercent >= 0) {
                        "${formatLocalizedNumber(h.batteryPercent, language)}%"
                    } else {
                        if (isBn) "পাওয়া যায়নি" else "N/A"
                    }
                    val storageText = if (h.freeStorageMb >= 0) {
                        if (isBn) "${formatLocalizedNumber(h.freeStorageMb, language)} এমবি" else "${h.freeStorageMb} MB"
                    } else {
                        if (isBn) "পাওয়া যায়নি" else "N/A"
                    }
                    HorizontalDivider(color = statusColors.borderSubtle)
                    InteractiveReadinessRow(
                        label = if (isBn) "ব্যাটারি ও স্টোরেজ" else "Battery & Storage",
                        ok = h.batteryPercent !in 0..19 && h.freeStorageMb > 250,
                        value = "$batteryText${if (h.isCharging) (if (isBn) " • চার্জিং" else " • Charging") else ""} • $storageText",
                        onClick = { viewModel.refreshDeviceHealth() }
                    )
                }

                Spacer(Modifier.height(4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { viewModel.selectSection(AdminSection.EMPLOYEES) },
                        shape = MaterialTheme.shapes.medium,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Filled.Groups, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = strings.navEmployees,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    OutlinedButton(
                        onClick = { viewModel.selectSection(AdminSection.REPORTS) },
                        shape = MaterialTheme.shapes.medium,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Filled.Assessment, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = strings.navReports,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    OutlinedButton(
                        onClick = { viewModel.selectSection(AdminSection.SETTINGS) },
                        shape = MaterialTheme.shapes.medium,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Filled.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = strings.navSettings,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
        }
    }
}
