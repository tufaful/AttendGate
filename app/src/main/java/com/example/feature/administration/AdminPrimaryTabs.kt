package com.example.feature.administration

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.FactCheck
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.PendingActions
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.R
import com.example.core.common.ClockIntegrityTracker
import com.example.core.database.AdminPermission
import com.example.core.database.CorrectionStatus
import com.example.core.database.EmployeeEntity
import com.example.core.database.EmploymentStatus
import com.example.core.database.ShiftEntity
import com.example.core.database.TerminalPunchMode
import com.example.core.designsystem.LocalTerminalStatusColors
import com.example.core.localization.AppLanguage
import com.example.core.localization.LocalAppLanguage
import com.example.core.localization.LocalAppStrings
import com.example.core.localization.formatLocalizedDate
import java.time.LocalDate

private enum class EmployeeFilter {
    ALL,
    FACE_ENROLLED,
    FINGERPRINT_SET,
    INACTIVE
}

@Composable
fun OverviewTab(state: AdminUiState, viewModel: AdminViewModel) {
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    val isBn = language == AppLanguage.BENGALI
    val statusColors = LocalTerminalStatusColors.current
    val zone = remember(state.config.organizationTimezone) {
        ClockIntegrityTracker.safeZoneId(state.config.organizationTimezone)
    }
    val today = remember(zone) { LocalDate.now(zone).toString() }
    val todayDateLabel = remember(zone, language) {
        formatLocalizedDate(System.currentTimeMillis(), zone, language)
    }
    val todayPunches = remember(state.recentPunches, today) {
        state.recentPunches.filter { it.attendanceDateLocal == today }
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

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Executive Hero Terminal Banner
        item {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, statusColors.border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                    Color.Transparent
                                )
                            )
                        )
                        .padding(16.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = state.config.terminalName.ifBlank { strings.appName },
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${state.config.terminalId} • $todayDateLabel",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            val modeLabel = when (state.config.terminalPunchMode) {
                                TerminalPunchMode.IN_ONLY -> if (isBn) "প্রবেশ" else "IN ONLY"
                                TerminalPunchMode.OUT_ONLY -> if (isBn) "প্রস্থান" else "OUT ONLY"
                                TerminalPunchMode.AUTO -> if (isBn) "অটো মোড" else "AUTO MODE"
                            }
                            StatusBadge(modeLabel, MaterialTheme.colorScheme.primary)
                        }

                        // Biometric Enrollment Coverage Bars
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            CoverageProgressRow(
                                label = if (isBn) "ফেস এনরোলমেন্ট" else "Face Enrollment",
                                countText = "${localizedNumber(enrolledFaceCount, language)} / ${localizedNumber(activeCount, language)}",
                                progress = faceCoverage,
                                color = MaterialTheme.colorScheme.primary
                            )
                            CoverageProgressRow(
                                label = if (isBn) "ফিঙ্গারপ্রিন্ট এনরোলমেন্ট" else "Fingerprint Enrollment",
                                countText = "${localizedNumber(enrolledFpCount, language)} / ${localizedNumber(activeCount, language)}",
                                progress = fpCoverage,
                                color = statusColors.verified
                            )
                        }
                    }
                }
            }
        }

        // 2x2 Visual KPI Grid
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                KpiCard(
                    title = if (isBn) "সক্রিয় কর্মী" else "Active Staff",
                    value = localizedNumber(activeCount, language),
                    icon = Icons.Filled.Groups,
                    accent = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                KpiCard(
                    title = if (isBn) "নিবন্ধিত মুখ" else "Enrolled Faces",
                    value = localizedNumber(enrolledFaceCount, language),
                    icon = Icons.Filled.Face,
                    accent = statusColors.verified,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                KpiCard(
                    title = if (isBn) "আজকের পাঞ্চ" else "Today's Punches",
                    value = localizedNumber(todayPunches.size, language),
                    icon = Icons.Filled.FactCheck,
                    accent = statusColors.info,
                    modifier = Modifier.weight(1f)
                )
                KpiCard(
                    title = if (isBn) "অপেক্ষমান সংশোধন" else "Pending Review",
                    value = localizedNumber(pendingCorrections, language),
                    icon = Icons.Filled.PendingActions,
                    accent = statusColors.warning,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Terminal Readiness & System Health
        item {
            ExecutiveSectionCard(
                title = if (isBn) "টার্মিনাল প্রস্তুত অবস্থা" else "Terminal Readiness",
                subtitle = if (isBn) "অফলাইন ডেটাবেজ, মডেল ও হার্ডওয়্যার" else "Offline database, model & hardware checks",
                icon = Icons.Filled.HealthAndSafety,
                accent = statusColors.verified
            ) {
                ReadinessRow(
                    label = if (isBn) "ফেস রিকগনিশন মডেল" else "Biometric TFLite Model",
                    ok = state.modelInfo.isAvailable,
                    value = if (state.modelInfo.isAvailable) {
                        "${state.modelInfo.modelId} (${state.modelInfo.embeddingDim}d)"
                    } else {
                        strings.modelStatusMissing
                    }
                )
                ReadinessRow(
                    label = if (isBn) "USB ফিঙ্গারপ্রিন্ট স্ক্যানার" else "USB Fingerprint Scanner",
                    ok = state.isUsbConnected,
                    value = if (state.isUsbConnected) {
                        state.usbDeviceName ?: (if (isBn) "সংযুক্ত" else "Connected")
                    } else {
                        if (isBn) "অপেক্ষমান (OTG)" else "Standby (OTG)"
                    }
                )
                ReadinessRow(
                    label = if (isBn) "লোকাল রুম ডেটাবেজ" else "Local Room Database",
                    ok = true,
                    value = if (isBn) {
                        "সক্রিয় • ${localizedNumber(state.recentPunches.size, language)} লগ"
                    } else {
                        "Active • ${state.recentPunches.size} recent logs"
                    }
                )
                ReadinessRow(
                    label = if (isBn) "অপেক্ষমান সংশোধন" else "Pending Corrections",
                    ok = pendingCorrections == 0,
                    value = if (isBn) {
                        "${localizedNumber(pendingCorrections, language)}টি পর্যালোচনার অপেক্ষায়"
                    } else {
                        "$pendingCorrections awaiting review"
                    }
                )
                state.deviceHealth?.let { h ->
                    ReadinessRow(
                        label = if (isBn) "ব্যাটারি ও স্টোরেজ" else "Battery & Storage",
                        ok = h.batteryPercent !in 0..19 && h.freeStorageMb > 250,
                        value = "${if (h.batteryPercent >= 0) "${h.batteryPercent}%" else "N/A"}${if (h.isCharging) " ⚡" else ""} • ${h.freeStorageMb} MB"
                    )
                }

                HorizontalDivider(color = statusColors.borderSubtle)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { viewModel.selectSection(AdminSection.EMPLOYEES) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Filled.Groups, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.navEmployees, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = { viewModel.selectSection(AdminSection.SETTINGS) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Filled.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.navSettings, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun CoverageProgressRow(
    label: String,
    countText: String,
    progress: Float,
    color: Color
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = countText,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = color
            )
        }
        LinearProgressIndicator(
            progress = { progress },
            color = color,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            strokeCap = StrokeCap.Round,
            modifier = Modifier
                .fillMaxWidth()
                .height(7.dp)
                .clip(RoundedCornerShape(4.dp))
        )
    }
}

@Composable
private fun KpiCard(
    title: String,
    value: String,
    icon: ImageVector,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, LocalTerminalStatusColors.current.borderSubtle),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = accent.copy(alpha = 0.16f),
                    modifier = Modifier.size(34.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                    }
                }
                Text(
                    text = value,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = accent
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ReadinessRow(label: String, ok: Boolean, value: String) {
    val statusColors = LocalTerminalStatusColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp)
        ) {
            Icon(
                imageVector = if (ok) Icons.Filled.CheckCircle else Icons.Filled.WarningAmber,
                contentDescription = null,
                tint = if (ok) statusColors.verified else statusColors.warning,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall,
            color = if (ok) statusColors.verifiedOnContainer else statusColors.warningOnContainer,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun EmployeesTab(
    state: AdminUiState,
    viewModel: AdminViewModel,
    onOpenEnrollment: (EmployeeEntity) -> Unit,
    onSelectEmployee: (EmployeeEntity) -> Unit
) {
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    val isBn = language == AppLanguage.BENGALI
    val statusColors = LocalTerminalStatusColors.current
    val canManage = viewModel.hasPermission(AdminPermission.MANAGE_EMPLOYEES)
    val canEnroll = viewModel.hasPermission(AdminPermission.ENROLL_BIOMETRICS)
    val canRevoke = viewModel.hasPermission(AdminPermission.REVOKE_BIOMETRICS)

    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(EmployeeFilter.ALL) }
    var editingEmployee by remember { mutableStateOf<EmployeeEntity?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var fingerprintEnrollEmployee by remember { mutableStateOf<EmployeeEntity?>(null) }
    var revokingEmployee by remember { mutableStateOf<EmployeeEntity?>(null) }
    var deletingEmployee by remember { mutableStateOf<EmployeeEntity?>(null) }

    val filtered = remember(state.employees, state.enrolledEmployeeIds, query, filter) {
        val q = query.trim().lowercase()
        state.employees.filter { emp ->
            val matchesQuery = q.isEmpty() ||
                emp.fullName.lowercase().contains(q) ||
                emp.fullNameBn.contains(q) ||
                emp.employeeCode.lowercase().contains(q) ||
                emp.departmentName.lowercase().contains(q)
            val matchesFilter = when (filter) {
                EmployeeFilter.ALL -> true
                EmployeeFilter.FACE_ENROLLED -> emp.id in state.enrolledEmployeeIds
                EmployeeFilter.FINGERPRINT_SET -> !emp.fingerprintTemplateHash.isNullOrBlank() && emp.fingerprintEnabled
                EmployeeFilter.INACTIVE -> emp.status != EmploymentStatus.ACTIVE.name
            }
            matchesQuery && matchesFilter
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                placeholder = {
                    Text(if (isBn) "নাম, আইডি বা বিভাগ খুঁজুন…" else "Search name, ID, department…")
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 6.dp)
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    EmployeeFilter.ALL to (if (isBn) "সবাই (${localizedNumber(state.employees.size, language)})" else "All (${state.employees.size})"),
                    EmployeeFilter.FACE_ENROLLED to (if (isBn) "ফেস নিবন্ধিত" else "Face Enrolled"),
                    EmployeeFilter.FINGERPRINT_SET to (if (isBn) "ফিঙ্গারপ্রিন্ট" else "Fingerprint"),
                    EmployeeFilter.INACTIVE to (if (isBn) "নিষ্ক্রিয়" else "Inactive")
                ).forEach { (f, label) ->
                    FilterChip(
                        selected = filter == f,
                        onClick = { filter = f },
                        label = { Text(label) },
                        modifier = Modifier.heightIn(min = 42.dp)
                    )
                }
            }

            if (filtered.isEmpty()) {
                ExecutiveEmptyState(
                    icon = Icons.Filled.Groups,
                    title = strings.noEmployeesYet,
                    subtitle = if (isBn) "নিচের + বাটনে ট্যাপ করে নতুন কর্মী যোগ করুন।" else "Tap the + button below to add your first employee.",
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 92.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(filtered, key = { it.id }) { emp ->
                        val isEnrolled = emp.id in state.enrolledEmployeeIds
                        val isActive = emp.status == EmploymentStatus.ACTIVE.name
                        val hasFp = !emp.fingerprintTemplateHash.isNullOrEmpty() && emp.fingerprintEnabled
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, statusColors.borderSubtle),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .clickable { onSelectEmployee(emp) }
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .size(50.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                            .border(
                                                1.5.dp,
                                                if (isEnrolled) statusColors.verified else statusColors.border,
                                                CircleShape
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (!emp.photoUri.isNullOrBlank()) {
                                            AsyncImage(
                                                model = emp.photoUri,
                                                contentDescription = stringResource(R.string.cd_employee_photo),
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Filled.Person,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        val primaryName = if (isBn && emp.fullNameBn.isNotBlank()) emp.fullNameBn else emp.fullName
                                        val secondaryName = if (isBn && emp.fullNameBn.isNotBlank()) emp.fullName else emp.fullNameBn
                                        Text(
                                            text = if (secondaryName.isNotBlank()) "$primaryName ($secondaryName)" else primaryName,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${emp.employeeCode} • ${emp.departmentName.ifBlank { "—" }} • ${emp.designationTitle.ifBlank { "—" }}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            modifier = Modifier
                                                .padding(top = 6.dp)
                                                .horizontalScroll(rememberScrollState())
                                        ) {
                                            StatusBadge(
                                                text = if (isActive) strings.active else strings.inactive,
                                                color = if (isActive) statusColors.verified else statusColors.danger
                                            )
                                            StatusBadge(
                                                text = if (isEnrolled) strings.enrolled else strings.notEnrolled,
                                                color = if (isEnrolled) MaterialTheme.colorScheme.primary else statusColors.warning
                                            )
                                            if (hasFp) {
                                                StatusBadge(if (isBn) "ফিঙ্গার" else "FP", statusColors.verified)
                                            }
                                        }
                                    }
                                }

                                HorizontalDivider(color = statusColors.borderSubtle)

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (canEnroll) {
                                        OutlinedButton(
                                            onClick = { onOpenEnrollment(emp) },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                            modifier = Modifier.heightIn(min = 48.dp)
                                        ) {
                                            Icon(Icons.Filled.Face, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(5.dp))
                                            Text(
                                                text = if (isEnrolled) strings.reEnrollFace else strings.enrollFace,
                                                style = MaterialTheme.typography.labelSmall,
                                                maxLines = 1
                                            )
                                        }
                                        OutlinedButton(
                                            onClick = { fingerprintEnrollEmployee = emp },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                            modifier = Modifier.heightIn(min = 48.dp)
                                        ) {
                                            Icon(Icons.Filled.Fingerprint, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(5.dp))
                                            Text(
                                                text = if (hasFp) (if (isBn) "ফিঙ্গার (সেট)" else "Fingerprint (Set)") else (if (isBn) "ফিঙ্গারপ্রিন্ট" else "Fingerprint"),
                                                style = MaterialTheme.typography.labelSmall,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                    Spacer(Modifier.weight(1f))
                                    if (canRevoke && isEnrolled) {
                                        IconButton(
                                            onClick = { revokingEmployee = emp },
                                            modifier = Modifier.size(48.dp)
                                        ) {
                                            Icon(Icons.Filled.Block, contentDescription = strings.revokeEnrollment, tint = statusColors.warning)
                                        }
                                    }
                                    if (canManage) {
                                        IconButton(
                                            onClick = { editingEmployee = emp },
                                            modifier = Modifier.size(48.dp)
                                        ) {
                                            Icon(Icons.Filled.Edit, contentDescription = strings.editEmployee, tint = MaterialTheme.colorScheme.primary)
                                        }
                                        IconButton(
                                            onClick = { deletingEmployee = emp },
                                            modifier = Modifier.size(48.dp)
                                        ) {
                                            Icon(Icons.Filled.Delete, contentDescription = strings.delete, tint = statusColors.danger)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (canManage) {
            FloatingActionButton(
                onClick = { showAddDialog = true },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
                    .testTag("add_employee_fab")
            ) {
                Icon(Icons.Filled.Add, contentDescription = strings.addEmployee)
            }
        }
    }

    if (showAddDialog || editingEmployee != null) {
        EmployeeFormDialog(
            existing = editingEmployee,
            shifts = state.shifts,
            onPickPhoto = { uri -> viewModel.importEmployeePhoto(uri) },
            onDismiss = {
                showAddDialog = false
                editingEmployee = null
            },
            onSave = { code, name, nameBn, dept, desig, joinDate, shiftId, status, fpEn, photo, clearPhoto ->
                viewModel.saveEmployee(
                    existingId = editingEmployee?.id,
                    code = code,
                    fullName = name,
                    fullNameBn = nameBn,
                    department = dept,
                    designation = desig,
                    joiningDate = joinDate,
                    shiftId = shiftId,
                    status = status,
                    fingerprintEnabled = fpEn,
                    photoUri = photo,
                    clearPhoto = clearPhoto
                ) {
                    showAddDialog = false
                    editingEmployee = null
                }
            }
        )
    }

    fingerprintEnrollEmployee?.let { emp ->
        FingerprintEnrollDialog(
            employee = emp,
            isUsbConnected = state.isUsbConnected,
            usbDeviceName = state.usbDeviceName,
            lastUsbCapturedTemplate = state.lastUsbCapturedTemplate,
            lastUsbCaptureSeq = state.lastUsbCaptureSeq,
            canRevoke = canRevoke,
            onEnroll = { hash ->
                viewModel.enrollEmployeeFingerprint(emp, hash) {
                    fingerprintEnrollEmployee = null
                }
            },
            onRevoke = {
                viewModel.revokeEmployeeFingerprint(emp) {
                    fingerprintEnrollEmployee = null
                }
            },
            onDismiss = { fingerprintEnrollEmployee = null }
        )
    }

    revokingEmployee?.let { emp ->
        var reason by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { revokingEmployee = null },
            title = { Text("${strings.revokeEnrollment} — ${emp.employeeCode}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (isBn) {
                            "${emp.fullName}-এর সক্রিয় ফেস টেমপ্লেট বাতিল করবে। পূর্বের হাজিরার রেকর্ড অক্ষত থাকবে।"
                        } else {
                            "Revokes the active encrypted face template for ${emp.fullName}. Historical punch records stay intact."
                        }
                    )
                    OutlinedTextField(
                        value = reason,
                        onValueChange = { reason = it.take(120) },
                        label = { Text(strings.reasonLabel) },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.revokeEmployeeFace(emp, reason)
                    revokingEmployee = null
                }) { Text(strings.confirm) }
            },
            dismissButton = {
                TextButton(onClick = { revokingEmployee = null }) { Text(strings.cancel) }
            }
        )
    }

    deletingEmployee?.let { emp ->
        AlertDialog(
            onDismissRequest = { deletingEmployee = null },
            title = { Text("${strings.delete} ${emp.employeeCode}?") },
            text = {
                Text(
                    if (isBn) {
                        "কর্মীর প্রোফাইল এবং এনক্রিপ্ট করা বায়োমেট্রিক টেমপ্লেট স্থায়ীভাবে মুছে ফেলবে।"
                    } else {
                        "Deletes employee profile and purges all encrypted face templates permanently."
                    }
                )
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        viewModel.deleteEmployee(emp)
                        deletingEmployee = null
                    }
                ) { Text(strings.delete) }
            },
            dismissButton = {
                TextButton(onClick = { deletingEmployee = null }) { Text(strings.cancel) }
            }
        )
    }
}

@Composable
private fun EmployeeFormDialog(
    existing: EmployeeEntity?,
    shifts: List<ShiftEntity>,
    onPickPhoto: suspend (android.net.Uri) -> String?,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String, String, String, String?, EmploymentStatus, Boolean, String?, Boolean) -> Unit
) {
    val strings = LocalAppStrings.current
    val isBn = LocalAppLanguage.current == AppLanguage.BENGALI
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf(existing?.employeeCode.orEmpty()) }
    var fullName by remember { mutableStateOf(existing?.fullName.orEmpty()) }
    var fullNameBn by remember { mutableStateOf(existing?.fullNameBn.orEmpty()) }
    var department by remember { mutableStateOf(existing?.departmentName.orEmpty()) }
    var designation by remember { mutableStateOf(existing?.designationTitle.orEmpty()) }
    var joiningDate by remember { mutableStateOf(existing?.joiningDate ?: LocalDate.now().toString()) }
    var selectedShiftId by remember { mutableStateOf(existing?.shiftId) }
    var isActive by remember { mutableStateOf((existing?.status ?: EmploymentStatus.ACTIVE.name) == EmploymentStatus.ACTIVE.name) }
    var fingerprintEnabled by remember { mutableStateOf(existing?.fingerprintEnabled ?: true) }
    var photoUri by remember { mutableStateOf(existing?.photoUri) }
    var clearPhoto by remember { mutableStateOf(false) }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                val imported = onPickPhoto(uri)
                if (imported != null) {
                    photoUri = imported
                    clearPhoto = false
                }
            }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, LocalTerminalStatusColors.current.border),
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .padding(12.dp)
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = if (existing == null) strings.addEmployee else strings.editEmployee,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState())
                ) {
                    OutlinedButton(
                        onClick = {
                            photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (photoUri != null && !clearPhoto) (if (isBn) "ছবি পরিবর্তন" else "Change Photo")
                            else (if (isBn) "প্রোফাইল ছবি" else "Pick Avatar Photo")
                        )
                    }
                    if (photoUri != null && !clearPhoto) {
                        StatusBadge(if (isBn) "সংরক্ষিত" else "Saved", MaterialTheme.colorScheme.primary)
                        TextButton(
                            onClick = {
                                photoUri = null
                                clearPhoto = true
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text(if (isBn) "মুছুন" else "Clear", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.uppercase().take(24) },
                    label = { Text(if (isBn) "এমপ্লয়ি আইডি * (যেমন EMP-101)" else "Employee ID * (e.g. EMP-101)") },
                    leadingIcon = { Icon(Icons.Filled.Badge, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("emp_code_input")
                )
                OutlinedTextField(
                    value = fullName,
                    onValueChange = { fullName = it.take(80) },
                    label = { Text(if (isBn) "পূর্ণ নাম (ইংরেজি) *" else "Full Name (English) *") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("emp_name_input")
                )
                OutlinedTextField(
                    value = fullNameBn,
                    onValueChange = { fullNameBn = it.take(80) },
                    label = { Text(if (isBn) "পূর্ণ নাম (বাংলা - ঐচ্ছিক)" else "Full Name (Bengali - optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = department,
                        onValueChange = { department = it.take(50) },
                        label = { Text(if (isBn) "বিভাগ" else "Department") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = designation,
                        onValueChange = { designation = it.take(50) },
                        label = { Text(if (isBn) "পদবি" else "Designation") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = joiningDate,
                    onValueChange = { joiningDate = it.take(10) },
                    label = { Text(if (isBn) "যোগদানের তারিখ (yyyy-MM-dd)" else "Joining Date (yyyy-MM-dd)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (shifts.isNotEmpty()) {
                    Text(if (isBn) "নির্ধারিত শিফট" else "Assigned Shift", style = MaterialTheme.typography.labelLarge)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    ) {
                        FilterChip(
                            selected = selectedShiftId == null,
                            onClick = { selectedShiftId = null },
                            label = { Text(if (isBn) "ডিফল্ট" else "Default") }
                        )
                        shifts.forEach { s ->
                            FilterChip(
                                selected = selectedShiftId == s.id,
                                onClick = { selectedShiftId = s.id },
                                label = { Text(s.name, maxLines = 1) }
                            )
                        }
                    }
                }
                ToggleLine(if (isBn) "চাকরি সক্রিয় (Active)" else "Employment Active", isActive) { isActive = it }
                ToggleLine(if (isBn) "USB ফিঙ্গারপ্রিন্ট পাঞ্চ চালু" else "Allow USB Fingerprint Punch", fingerprintEnabled) { fingerprintEnabled = it }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text(strings.cancel) }
                    Button(
                        onClick = {
                            onSave(
                                code, fullName, fullNameBn, department, designation, joiningDate,
                                selectedShiftId, if (isActive) EmploymentStatus.ACTIVE else EmploymentStatus.INACTIVE,
                                fingerprintEnabled, photoUri, clearPhoto
                            )
                        },
                        enabled = code.trim().length >= 2 && fullName.trim().length >= 2,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("emp_save_button")
                    ) { Text(strings.save) }
                }
            }
        }
    }
}

@Composable
private fun FingerprintEnrollDialog(
    employee: EmployeeEntity,
    isUsbConnected: Boolean,
    usbDeviceName: String?,
    lastUsbCapturedTemplate: String?,
    lastUsbCaptureSeq: Long,
    canRevoke: Boolean,
    onEnroll: (templateHash: String) -> Unit,
    onRevoke: () -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    val isBn = LocalAppLanguage.current == AppLanguage.BENGALI
    val statusColors = LocalTerminalStatusColors.current
    var templateInput by remember(employee.id) { mutableStateOf(employee.fingerprintTemplateHash.orEmpty()) }
    var capturedFromUsb by remember(employee.id) { mutableStateOf(false) }
    val baselineSeq = remember(employee.id) { lastUsbCaptureSeq }

    LaunchedEffect(lastUsbCaptureSeq) {
        if (lastUsbCaptureSeq > baselineSeq && !lastUsbCapturedTemplate.isNullOrBlank()) {
            templateInput = lastUsbCapturedTemplate
            capturedFromUsb = true
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, statusColors.border)
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Filled.Fingerprint, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text(
                        text = if (isBn) "ফিঙ্গারপ্রিন্ট বায়োমেট্রিক নিবন্ধন" else "Enroll Fingerprint Biometric",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    text = "${employee.fullName} (${employee.employeeCode})",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )

                Surface(
                    color = if (isUsbConnected) statusColors.verifiedContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (isUsbConnected) Icons.Filled.VerifiedUser else Icons.Filled.Usb,
                            contentDescription = null,
                            tint = if (isUsbConnected) statusColors.verified else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = if (isUsbConnected) {
                                usbDeviceName ?: (if (isBn) "USB ফিঙ্গারপ্রিন্ট স্ক্যানার সংযুক্ত — এখন আঙুল রাখুন" else "USB Scanner Connected — press finger to capture")
                            } else {
                                if (isBn) "USB স্ক্যানারের জন্য অপেক্ষা করা হচ্ছে (OTG)…" else "Waiting for USB Scanner (OTG)…"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isUsbConnected) statusColors.verifiedOnContainer else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                if (capturedFromUsb) {
                    StatusBadge(
                        text = if (isBn) "USB স্ক্যানার থেকে স্বয়ংক্রিয়ভাবে গৃহীত" else "Captured live from USB scanner",
                        color = statusColors.verified
                    )
                }

                OutlinedTextField(
                    value = templateInput,
                    onValueChange = {
                        templateInput = it
                        capturedFromUsb = false
                    },
                    label = { Text(if (isBn) "বায়োমেট্রিক টেমপ্লেট / হ্যাশ" else "Biometric Template / Hash") },
                    placeholder = {
                        Text(
                            if (isBn) "স্ক্যানারে আঙুল রাখুন বা টেমপ্লেট আইডি লিখুন"
                            else "Place finger on USB scanner or enter template ID"
                        )
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    text = if (isBn) {
                        "USB OTG স্ক্যানার সংযুক্ত করে কর্মীর আঙুল রাখলে টেমপ্লেট স্বয়ংক্রিয়ভাবে এখানে চলে আসবে।"
                    } else {
                        "Connect a USB OTG fingerprint reader and press the employee's finger to capture automatically."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!employee.fingerprintTemplateHash.isNullOrBlank() && canRevoke) {
                        TextButton(onClick = onRevoke, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(if (isBn) "মুছুন" else "Remove", color = statusColors.danger)
                        }
                    } else {
                        Spacer(Modifier.width(1.dp))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text(strings.cancel) }
                        Button(
                            onClick = { onEnroll(templateInput.trim()) },
                            enabled = templateInput.isNotBlank(),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Filled.Fingerprint, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (isBn) "সেভ করুন" else "Save Biometric")
                        }
                    }
                }
            }
        }
    }
}
