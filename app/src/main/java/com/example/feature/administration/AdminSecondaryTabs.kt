package com.example.feature.administration

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material.icons.filled.Image
import kotlinx.coroutines.launch
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EnhancedEncryption
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.LockReset
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.biometric.ModelNormalizationMode
import com.example.core.common.ClockIntegrityTracker
import com.example.core.database.AdminPermission
import com.example.core.database.AdminRole
import com.example.core.database.ShiftEntity
import com.example.core.database.TerminalPunchMode
import com.example.core.designsystem.LocalTerminalStatusColors
import com.example.core.localization.AppLanguage
import com.example.core.localization.LocalAppLanguage
import com.example.core.localization.LocalAppStrings
import com.example.core.localization.formatLocalizedDate
import com.example.core.localization.formatLocalizedTime
import com.example.domain.usecase.attendance.AttendanceStateMachine
import com.example.feature.reports.ErpExportFormat
import com.example.feature.reports.ReportGenerator
import com.example.feature.reports.ReportType
import java.time.LocalDate

@Composable
fun ReportsTab(state: AdminUiState, viewModel: AdminViewModel) {
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    val isBn = language == AppLanguage.BENGALI
    val statusColors = LocalTerminalStatusColors.current
    var startDate by remember(state.reportStartDate) { mutableStateOf(state.reportStartDate) }
    var endDate by remember(state.reportEndDate) { mutableStateOf(state.reportEndDate) }

    val saveZkDatLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) viewModel.saveErpExportToUri(ErpExportFormat.ZKTECO_DAT, uri)
    }
    val saveErpRawLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) viewModel.saveErpExportToUri(ErpExportFormat.ERP_RAW_CSV, uri)
    }
    val saveErpDailyLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) viewModel.saveErpExportToUri(ErpExportFormat.ERP_DAILY_CSV, uri)
    }

    fun launchSaveErp(format: ErpExportFormat) {
        val suggested = ReportGenerator.suggestedErpFileName(format, state.reportStartDate, state.reportEndDate)
        when (format) {
            ErpExportFormat.ZKTECO_DAT -> saveZkDatLauncher.launch(suggested)
            ErpExportFormat.ERP_RAW_CSV -> saveErpRawLauncher.launch(suggested)
            ErpExportFormat.ERP_DAILY_CSV -> saveErpDailyLauncher.launch(suggested)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ExecutiveSectionCard(
                title = if (isBn) "রিপোর্ট ফিল্টার ও তারিখ" else "Report Filters & Date Range",
                icon = Icons.Filled.Assessment
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ReportType.entries.forEach { type ->
                        FilterChip(
                            selected = state.reportType == type,
                            onClick = {
                                val today = LocalDate.now()
                                val s = if (type == ReportType.MONTHLY) today.withDayOfMonth(1).toString() else startDate
                                val e = if (type == ReportType.MONTHLY) today.toString() else endDate
                                val empId = if (type == ReportType.EMPLOYEE) state.reportEmployeeId else null
                                viewModel.setReportFilter(type, s, e, empId)
                            },
                            label = { Text(if (isBn) type.labelBn else type.labelEn) },
                            modifier = Modifier.heightIn(min = 42.dp)
                        )
                    }
                }

                if (state.reportType == ReportType.EMPLOYEE && state.employees.isNotEmpty()) {
                    Text(
                        text = if (isBn) "নির্বাচিত কর্মচারী" else "Filter Employee",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = state.reportEmployeeId == null,
                            onClick = { viewModel.setReportFilter(ReportType.EMPLOYEE, startDate, endDate, null) },
                            label = { Text(if (isBn) "সবাই" else "All Staff") },
                            modifier = Modifier.heightIn(min = 42.dp)
                        )
                        state.employees.forEach { emp ->
                            val empName = if (isBn && emp.fullNameBn.isNotBlank()) emp.fullNameBn else emp.fullName
                            FilterChip(
                                selected = state.reportEmployeeId == emp.id,
                                onClick = { viewModel.setReportFilter(ReportType.EMPLOYEE, startDate, endDate, emp.id) },
                                label = { Text("${emp.employeeCode} • $empName", maxLines = 1) },
                                modifier = Modifier.heightIn(min = 42.dp)
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = startDate,
                        onValueChange = { startDate = it.take(10) },
                        label = { Text(if (isBn) "শুরু" else "From") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = endDate,
                        onValueChange = { endDate = it.take(10) },
                        label = { Text(if (isBn) "শেষ" else "To") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = { viewModel.setReportFilter(state.reportType, startDate, endDate, state.reportEmployeeId) },
                        modifier = Modifier.heightIn(min = 52.dp)
                    ) {
                        Text(if (isBn) "দেখুন" else "Run")
                    }
                }

                HorizontalDivider(color = statusColors.borderSubtle)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { viewModel.exportReport("CSV") },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("export_csv_button")
                    ) {
                        Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.exportCsv)
                    }
                    OutlinedButton(
                        onClick = { viewModel.exportReport("XLS") },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("export_xls_button")
                    ) {
                        Icon(Icons.Filled.TableChart, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.exportExcel)
                    }
                    OutlinedButton(
                        onClick = { viewModel.exportReport("PDF") },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("export_pdf_button")
                    ) {
                        Icon(Icons.Filled.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.exportPdf)
                    }
                }
            }
        }

        // ERP / Machine-Readable Export Card
        item {
            ExecutiveSectionCard(
                title = if (isBn) "ERP ও মেশিন এক্সপোর্ট" else "ERP & Machine Export",
                subtitle = if (isBn) "সরাসরি ডিভাইসে সেভ বা শেয়ার করুন" else "Save directly to device or share",
                icon = Icons.Filled.TableChart,
                accent = statusColors.verified
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ErpExportFormat.entries.forEach { format ->
                        val tagBase = format.name.lowercase()
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, statusColors.borderSubtle)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
                            ) {
                                Text(
                                    text = if (isBn) format.labelBn else format.labelEn,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                IconButton(
                                    onClick = { launchSaveErp(format) },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("save_${tagBase}_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Save,
                                        contentDescription = if (isBn) "${format.labelBn} ডিভাইসে সেভ করুন" else "Save ${format.labelEn} to device",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                IconButton(
                                    onClick = { viewModel.shareErpExport(format) },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("share_${tagBase}_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Share,
                                        contentDescription = if (isBn) "${format.labelBn} শেয়ার করুন" else "Share ${format.labelEn}",
                                        tint = statusColors.verified,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            Text(
                text = if (isBn) {
                    "ডেটাবেজ রেকর্ড: ${localizedNumber(state.reportRows.size, language)}টি"
                } else {
                    "Showing ${state.reportRows.size} database record(s)"
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }

        if (state.reportRows.isEmpty()) {
            item {
                ExecutiveEmptyState(
                    icon = Icons.Filled.Assessment,
                    title = strings.noPunchesRecorded,
                    subtitle = if (isBn) "নির্বাচিত তারিখের মধ্যে কোনো হাজিরা পাওয়া যায়নি।" else "No attendance logs found for the selected date range."
                )
            }
        } else {
            items(state.reportRows) { r ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, statusColors.borderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (state.reportType == ReportType.DEPARTMENT) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = r.employeeCode,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                StatusBadge(
                                    text = if (isBn) "পাঞ্চ: ${r.status}" else "${r.status} punches",
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Text(
                                text = r.date,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = if (isBn) {
                                    "সক্রিয় কর্মী: ${r.employeeName}  •  উপস্থিত: ${r.department}  •  বিলম্ব: ${r.metricA}  •  OT: ${r.metricB}মি."
                                } else {
                                    "Staff: ${r.employeeName}  •  Present: ${r.department}  •  Late: ${r.metricA}  •  OT: ${r.metricB}m"
                                },
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "${r.employeeName} (${r.employeeCode})",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${r.date} • ${r.department}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text("${r.metricA}  |  ${r.metricB}", style = MaterialTheme.typography.bodySmall)
                            }
                            StatusBadge(r.status, MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ShiftsTab(state: AdminUiState, viewModel: AdminViewModel) {
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    val isBn = language == AppLanguage.BENGALI
    val statusColors = LocalTerminalStatusColors.current
    val canManage = viewModel.hasPermission(AdminPermission.MANAGE_SHIFTS)
    var showCreateDialog by remember { mutableStateOf(false) }
    var editingShift by remember { mutableStateOf<ShiftEntity?>(null) }

    Box(modifier = Modifier.fillMaxSize()) {
        if (state.shifts.isEmpty()) {
            ExecutiveEmptyState(
                icon = Icons.Filled.AccessTime,
                title = strings.noShiftsYet,
                subtitle = if (isBn) "কর্মীদের অফিস সময় নির্ধারণ করতে + বাটনে ট্যাপ করুন।" else "Tap + below to configure working hours, grace periods, and overtime thresholds.",
                modifier = Modifier.fillMaxSize()
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 88.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(state.shifts, key = { it.id }) { s ->
                    val startText = AttendanceStateMachine.formatMinuteOfDay(s.startMinuteOfDay)
                    val endText = AttendanceStateMachine.formatMinuteOfDay(s.endMinuteOfDay)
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
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.size(44.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(Icons.Filled.AccessTime, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(s.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                    if (s.isDefault) StatusBadge(if (isBn) "ডিফল্ট" else "DEFAULT", statusColors.verified)
                                    if (s.isOvernight) StatusBadge(if (isBn) "রাত্রিকালীন" else "OVERNIGHT", statusColors.info)
                                }
                                Text(
                                    text = if (isBn) {
                                        "$startText → $endText • ছাড় ${s.graceMinutes}মি. • OT ${s.overtimeThresholdMinutes}মি. পর"
                                    } else {
                                        "$startText → $endText • Grace ${s.graceMinutes}m • OT after ${s.overtimeThresholdMinutes}m"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (s.breakEnabled) {
                                    Text(
                                        text = if (isBn) "ব্রেক পাঞ্চ চালু (${s.expectedBreakMinutes} মিনিট)" else "Break punch enabled (${s.expectedBreakMinutes} min)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            if (canManage) {
                                IconButton(
                                    onClick = { editingShift = s },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Edit,
                                        contentDescription = if (isBn) "শিফট সম্পাদনা" else "Edit shift",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                                IconButton(
                                    onClick = { viewModel.deleteShift(s) },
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

        if (canManage) {
            FloatingActionButton(
                onClick = { showCreateDialog = true },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
                    .testTag("add_shift_fab")
            ) {
                Icon(Icons.Filled.Add, contentDescription = strings.addShift)
            }
        }
    }

    if (showCreateDialog || editingShift != null) {
        val current = editingShift
        var name by remember(current?.id) { mutableStateOf(current?.name.orEmpty()) }
        var startH by remember(current?.id) { mutableStateOf(((current?.startMinuteOfDay ?: 540) / 60).toString()) }
        var startM by remember(current?.id) { mutableStateOf(((current?.startMinuteOfDay ?: 540) % 60).toString()) }
        var endH by remember(current?.id) { mutableStateOf(((current?.endMinuteOfDay ?: 1080) / 60).toString()) }
        var endM by remember(current?.id) { mutableStateOf(((current?.endMinuteOfDay ?: 1080) % 60).toString()) }
        var grace by remember(current?.id) { mutableStateOf((current?.graceMinutes ?: 15).toString()) }
        var ot by remember(current?.id) { mutableStateOf((current?.overtimeThresholdMinutes ?: 30).toString()) }
        var breakEnabled by remember(current?.id) { mutableStateOf(current?.breakEnabled ?: false) }
        var expectedBreak by remember(current?.id) { mutableStateOf((current?.expectedBreakMinutes ?: 60).toString()) }
        var isDefault by remember(current?.id) { mutableStateOf(current?.isDefault ?: state.shifts.isEmpty()) }

        AlertDialog(
            onDismissRequest = {
                showCreateDialog = false
                editingShift = null
            },
            title = {
                Text(
                    if (current != null) (if (isBn) "শিফট সম্পাদনা" else "Edit Shift") else strings.addShift
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        text = if (isBn) {
                            "শেষের সময় শুরুর সময়ের আগে হলে স্বয়ংক্রিয়ভাবে নাইট শিফট হিসেবে সেট হবে।"
                        } else {
                            "End time earlier than start time automatically configures an overnight cross-midnight shift."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it.take(40) },
                        label = { Text(if (isBn) "শিফটের নাম (যেমন Day Shift)" else "Shift Name (e.g. Day Shift)") },
                        singleLine = true
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = startH, onValueChange = { if (it.all(Char::isDigit) && it.length <= 2) startH = it }, label = { Text(if (isBn) "শুরু ঘণ্টা" else "Start H") }, modifier = Modifier.weight(1f), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                        OutlinedTextField(value = startM, onValueChange = { if (it.all(Char::isDigit) && it.length <= 2) startM = it }, label = { Text(if (isBn) "শুরু মিনিট" else "Start M") }, modifier = Modifier.weight(1f), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = endH, onValueChange = { if (it.all(Char::isDigit) && it.length <= 2) endH = it }, label = { Text(if (isBn) "শেষ ঘণ্টা" else "End H") }, modifier = Modifier.weight(1f), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                        OutlinedTextField(value = endM, onValueChange = { if (it.all(Char::isDigit) && it.length <= 2) endM = it }, label = { Text(if (isBn) "শেষ মিনিট" else "End M") }, modifier = Modifier.weight(1f), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = grace, onValueChange = { if (it.all(Char::isDigit) && it.length <= 3) grace = it }, label = { Text(if (isBn) "ছাড় (মিনিট)" else "Grace (min)") }, modifier = Modifier.weight(1f), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                        OutlinedTextField(value = ot, onValueChange = { if (it.all(Char::isDigit) && it.length <= 3) ot = it }, label = { Text(if (isBn) "OT (মিনিট)" else "OT min") }, modifier = Modifier.weight(1f), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    }
                    ToggleLine(if (isBn) "ব্রেক OUT/IN ট্র্যাক করুন" else "Track Break OUT/IN", breakEnabled) { breakEnabled = it }
                    if (breakEnabled) {
                        OutlinedTextField(
                            value = expectedBreak,
                            onValueChange = { if (it.all(Char::isDigit) && it.length <= 3) expectedBreak = it },
                            label = { Text(if (isBn) "নির্ধারিত ব্রেক সময় (মিনিট)" else "Expected Break Duration (min)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                        )
                    }
                    ToggleLine(if (isBn) "ডিফল্ট শিফট হিসেবে সেট করুন" else "Set as Default Shift", isDefault) { isDefault = it }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.saveShift(
                            existingId = current?.id,
                            name = name,
                            nameBn = current?.nameBn.orEmpty(),
                            startHour = startH.toIntOrNull() ?: 9,
                            startMinute = startM.toIntOrNull() ?: 0,
                            endHour = endH.toIntOrNull() ?: 18,
                            endMinute = endM.toIntOrNull() ?: 0,
                            graceMinutes = grace.toIntOrNull() ?: 15,
                            earlyLeaveGraceMinutes = current?.earlyLeaveGraceMinutes ?: 10,
                            breakEnabled = breakEnabled,
                            expectedBreakMinutes = expectedBreak.toIntOrNull() ?: 60,
                            overtimeThresholdMinutes = ot.toIntOrNull() ?: 30,
                            isDefault = isDefault
                        ) {
                            showCreateDialog = false
                            editingShift = null
                        }
                    },
                    enabled = name.trim().length >= 2
                ) { Text(strings.save) }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showCreateDialog = false
                        editingShift = null
                    }
                ) { Text(strings.cancel) }
            }
        )
    }
}

@Composable
fun SettingsTab(
    state: AdminUiState,
    viewModel: AdminViewModel,
    onStartLockTask: () -> Unit,
    onStopLockTask: () -> Unit
) {
    val strings = LocalAppStrings.current
    val isBn = LocalAppLanguage.current == AppLanguage.BENGALI
    val statusColors = LocalTerminalStatusColors.current
    val cfg = state.config
    val canConfig = viewModel.hasPermission(AdminPermission.CONFIGURE_TERMINAL)
    val canManageAdmins = viewModel.hasPermission(AdminPermission.MANAGE_ADMINS)
    val canBackup = viewModel.hasPermission(AdminPermission.BACKUP_RESTORE)

    var terminalId by remember(cfg.terminalId) { mutableStateOf(cfg.terminalId) }
    var terminalName by remember(cfg.terminalName) { mutableStateOf(cfg.terminalName) }
    var officeLocation by remember(cfg.officeLocation) { mutableStateOf(cfg.officeLocation) }
    var timezone by remember(cfg.organizationTimezone) { mutableStateOf(cfg.organizationTimezone) }
    var matchThreshold by remember(cfg.matchThreshold) { mutableFloatStateOf(cfg.matchThreshold) }
    var cooldownSec by remember(cfg.duplicateCooldownSeconds) { mutableFloatStateOf(cfg.duplicateCooldownSeconds.toFloat()) }
    var minGapText by remember(cfg.minInToOutGapMinutes) { mutableStateOf(cfg.minInToOutGapMinutes.toString()) }
    var minGapError by remember { mutableStateOf<String?>(null) }
    var speechRate by remember(cfg.voiceSpeechRate) { mutableFloatStateOf(cfg.voiceSpeechRate) }
    var showAddAdminDialog by remember { mutableStateOf(false) }
    var showMasterExportDialog by remember { mutableStateOf(false) }
    var pendingMasterExportPassword by remember { mutableStateOf("") }
    var pendingMasterRestoreUri by remember { mutableStateOf<Uri?>(null) }

    val modelPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            viewModel.importTfliteModel(uri, uri.lastPathSegment ?: "face_embedding.tflite")
        }
    }
    val backupPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.restoreBackup(uri)
    }
    val masterSaveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val pw = pendingMasterExportPassword
        pendingMasterExportPassword = ""
        if (uri != null && pw.isNotEmpty()) {
            viewModel.exportMasterBackupToUri(pw, uri) {
                showMasterExportDialog = false
            }
        }
    }
    val masterPickLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            viewModel.clearMasterBackupError()
            pendingMasterRestoreUri = uri
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Terminal Identity
        item {
            ExecutiveSectionCard(
                title = strings.terminalConfig,
                subtitle = if (isBn) "টার্মিনাল পরিচিতি ও ডিফল্ট ভাষা" else "Device identity, timezone & default language",
                icon = Icons.Filled.Settings
            ) {
                OutlinedTextField(value = terminalId, onValueChange = { terminalId = it.uppercase().take(24) }, label = { Text(if (isBn) "টার্মিনাল আইডি" else "Terminal ID") }, singleLine = true, enabled = canConfig, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = terminalName, onValueChange = { terminalName = it.take(48) }, label = { Text(if (isBn) "টার্মিনালের নাম" else "Terminal Name") }, singleLine = true, enabled = canConfig, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = officeLocation, onValueChange = { officeLocation = it.take(64) }, label = { Text(if (isBn) "অফিসের অবস্থান" else "Office Location") }, singleLine = true, enabled = canConfig, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = timezone, onValueChange = { timezone = it.take(40) }, label = { Text(if (isBn) "টাইমজোন (IANA)" else "Organization Timezone (IANA)") }, singleLine = true, enabled = canConfig, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppLanguage.entries.forEach { lang ->
                        FilterChip(
                            selected = cfg.language == lang,
                            onClick = { if (canConfig) viewModel.updateConfig { it.copy(language = lang) } },
                            label = { Text(lang.badge) },
                            modifier = Modifier.heightIn(min = 42.dp)
                        )
                    }
                }
                if (canConfig) {
                    Button(
                        onClick = {
                            viewModel.updateConfig {
                                it.copy(
                                    terminalId = terminalId,
                                    terminalName = terminalName,
                                    officeLocation = officeLocation,
                                    organizationTimezone = ClockIntegrityTracker.safeZoneId(timezone).id,
                                    isRegistered = true
                                )
                            }
                        },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.save)
                    }
                }
            }
        }

        // 2. Face Recognition TFLite Model Selector & Library
        item {
            TfliteModelSelectorSection(
                state = state,
                canConfig = canConfig,
                onImportClick = { modelPicker.launch(arrayOf("application/octet-stream", "*/*")) },
                onSelectModel = viewModel::selectTfliteModel,
                onDeleteCustomModel = viewModel::removeCustomTfliteModel
            )
        }

        // 2b. Terminal Standby Wallpaper & Backdrop
        item {
            val scope = rememberCoroutineScope()
            val wallpaperPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
                if (uri != null) {
                    scope.launch {
                        val imported = viewModel.importEmployeePhoto(uri)
                        if (imported != null) {
                            viewModel.updateConfig { it.copy(wallpaperTheme = "CUSTOM", wallpaperUri = imported) }
                        }
                    }
                }
            }

            ExecutiveSectionCard(
                title = if (isBn) "টার্মিনাল ওয়ালপেপার ও ব্যাকড্রপ" else "Terminal Wallpaper & Backdrop",
                subtitle = if (isBn) "প্রিভিউ ও স্ট্যান্ডবাই স্ক্রিনের ব্যাকগ্রাউন্ড থিম" else "Background theme for standby & preview screen",
                icon = Icons.Filled.Image
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        "AZURE" to (if (isBn) "ডিপ আজুর (নীল)" else "Deep Azure"),
                        "EMERALD" to (if (isBn) "এমেরাল্ড (সবুজ)" else "Emerald Executive"),
                        "SLATE" to (if (isBn) "স্লেট (ধূসর)" else "Carbon Slate"),
                        "AMETHYST" to (if (isBn) "অ্যামিথিস্ট (বেগুনি)" else "Royal Amethyst")
                    ).forEach { (themeKey, themeLabel) ->
                        FilterChip(
                            selected = cfg.wallpaperTheme == themeKey && cfg.wallpaperUri == null,
                            onClick = {
                                if (canConfig) {
                                    viewModel.updateConfig { it.copy(wallpaperTheme = themeKey, wallpaperUri = null) }
                                }
                            },
                            label = { Text(themeLabel) },
                            modifier = Modifier.heightIn(min = 42.dp)
                        )
                    }
                }

                if (canConfig) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { wallpaperPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Filled.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (isBn) "গ্যালারি থেকে ছবি দিন" else "Custom Gallery Image")
                        }
                        if (cfg.wallpaperUri != null) {
                            OutlinedButton(
                                onClick = { viewModel.updateConfig { it.copy(wallpaperTheme = "AZURE", wallpaperUri = null) } },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text(if (isBn) "মুছুন" else "Clear")
                            }
                        }
                    }
                }
            }
        }

        // 2c. Terminal Punch Mode & Anti-Double-Punch Policy
        item {
            val modes = listOf(
                Triple(TerminalPunchMode.AUTO, if (isBn) "অটো" else "Auto", "punch_mode_auto"),
                Triple(TerminalPunchMode.IN_ONLY, if (isBn) "শুধু IN" else "IN Only", "punch_mode_in_only"),
                Triple(TerminalPunchMode.OUT_ONLY, if (isBn) "শুধু OUT" else "OUT Only", "punch_mode_out_only")
            )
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
                icon = Icons.Filled.SwapHoriz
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

                Row(modifier = Modifier.testTag("first_in_last_out_toggle")) {
                    ToggleLine(
                        label = if (isBn) "First-IN / Last-OUT নীতি" else "First-IN / Last-OUT Policy",
                        checked = cfg.firstInLastOutEnabled
                    ) { enabled ->
                        if (canConfig) viewModel.updatePunchPolicy(firstInLastOutEnabled = enabled)
                    }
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

                val gapActive = canConfig && cfg.terminalPunchMode == TerminalPunchMode.AUTO
                Text(
                    text = if (isBn) {
                        "ন্যূনতম IN → OUT বিরতি (বর্তমান: ${cfg.minInToOutGapMinutes} মিনিট)"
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
                            label = { Text("${preset}m") },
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

        // 3. Biometric & Fallback Policy
        item {
            ExecutiveSectionCard(
                title = strings.biometricPolicy,
                icon = Icons.Filled.Face
            ) {
                Text(
                    text = if (isBn) {
                        "ম্যাচ থ্রেশহোল্ড (Cosine): ${"%.2f".format(matchThreshold)} (প্রস্তাবিত ০.৫৫–০.৬২)"
                    } else {
                        "Cosine Match Threshold: ${"%.2f".format(matchThreshold)} (recommended 0.55–0.62)"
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
                Text(
                    text = if (isBn) "মডেল ইনপুট নরমালাইজেশন (.tflite)" else "Model Input Normalization (.tflite)",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        ModelNormalizationMode.MINUS_ONE_TO_ONE to (if (isBn) "[-1, 1] স্ট্যান্ডার্ড" else "[-1, 1] Standard"),
                        ModelNormalizationMode.ZERO_TO_ONE to (if (isBn) "[0, 1] ইউনিট" else "[0, 1] Unit"),
                        ModelNormalizationMode.FACE_NET_WHITENING to (if (isBn) "FaceNet হোয়াইটেনিং" else "FaceNet Whiten")
                    ).forEach { (mode, label) ->
                        FilterChip(
                            selected = cfg.modelNormalizationMode == mode,
                            onClick = {
                                if (canConfig) {
                                    viewModel.updateConfig { it.copy(modelNormalizationMode = mode) }
                                }
                            },
                            enabled = canConfig,
                            label = { Text(label) },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("norm_mode_${mode.name.lowercase()}")
                        )
                    }
                }
                Text(
                    text = if (isBn) "ডুপ্লিকেট কুলডাউন: ${cooldownSec.toInt()} সেকেন্ড" else "Duplicate Cooldown: ${cooldownSec.toInt()}s",
                    style = MaterialTheme.typography.bodySmall
                )
                Slider(
                    value = cooldownSec,
                    onValueChange = { cooldownSec = it },
                    onValueChangeFinished = { if (canConfig) viewModel.updateConfig { it.copy(duplicateCooldownSeconds = cooldownSec.toInt()) } },
                    valueRange = 15f..300f,
                    enabled = canConfig
                )
                ToggleLine(
                    if (isBn) "যেকোনো আলোতে স্বয়ংক্রিয় সমন্বয় (Adaptive Lighting)" else "Adaptive Multi-Lighting Mode",
                    cfg.adaptiveLightingEnabled
                ) { v -> if (canConfig) viewModel.updateConfig { it.copy(adaptiveLightingEnabled = v) } }
                ToggleLine(
                    if (isBn) "লাইভনেস যাচাই চালু রাখুন" else "Require Liveness Verification",
                    cfg.livenessRequired
                ) { v -> if (canConfig) viewModel.updateConfig { it.copy(livenessRequired = v) } }
                ToggleLine(
                    if (isBn) "কড়া চোখের পলক বাধ্যতামূলক (না থাকলে অটো-ডিটেক্ট)" else "Require Natural Blink (off = ZKTeco fast auto-detect)",
                    cfg.requireBlinkForLiveness
                ) { v -> if (canConfig) viewModel.updateConfig { it.copy(requireBlinkForLiveness = v) } }
                Text(
                    text = if (isBn) "পোস্ট-পাঞ্চ কার্ড স্থায়িত্ব: ${cfg.successDisplaySeconds} সেকেন্ড" else "Floating Card Hold: ${cfg.successDisplaySeconds}s",
                    style = MaterialTheme.typography.bodySmall
                )
                Slider(
                    value = cfg.successDisplaySeconds.toFloat(),
                    onValueChange = { v -> if (canConfig) viewModel.updateConfig { it.copy(successDisplaySeconds = v.toInt().coerceIn(1, 6)) } },
                    valueRange = 1f..6f,
                    steps = 4,
                    enabled = canConfig
                )
                ToggleLine(if (isBn) "USB ফিঙ্গারপ্রিন্ট পাঞ্চ চালু রাখুন" else "Allow USB Fingerprint Punch", cfg.allowFingerprintFallback) { v -> if (canConfig) viewModel.updateConfig { it.copy(allowFingerprintFallback = v) } }
                ToggleLine(
                    label = if (isBn) "মোশন-ওয়েক স্ট্যান্ডবাই ড্যাশবোর্ড (কাজ না থাকলে ক্যামেরা বন্ধ)" else "Motion-Wake Standby Dashboard (Close camera when idle)",
                    checked = cfg.standbyDashboardEnabled,
                    modifier = Modifier.testTag("standby_dashboard_toggle")
                ) { v -> if (canConfig) viewModel.updateConfig { it.copy(standbyDashboardEnabled = v) } }
                if (cfg.standbyDashboardEnabled) {
                    Text(
                        text = if (isBn) "স্ট্যান্ডবাইয়ে ফেরার সময় (মুখ না থাকলে)" else "Camera Sleep Timeout (no face)",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(5, 10, 20, 30).forEach { sec ->
                            FilterChip(
                                selected = cfg.cameraIdleTimeoutSeconds == sec,
                                onClick = { if (canConfig) viewModel.updateConfig { it.copy(cameraIdleTimeoutSeconds = sec) } },
                                enabled = canConfig,
                                label = { Text("${sec}s") },
                                modifier = Modifier.heightIn(min = 42.dp)
                            )
                        }
                    }
                }
                ToggleLine(if (isBn) "টার্মিনাল স্ক্রিন সর্বদা চালু রাখুন" else "Keep Terminal Screen Awake", cfg.keepScreenAwake) { v -> if (canConfig) viewModel.updateConfig { it.copy(keepScreenAwake = v) } }
                HorizontalDivider(color = statusColors.borderSubtle)
                OutlinedButton(
                    onClick = viewModel::purgeExpiredEnrollments,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(
                        if (isBn) "মেয়াদোত্তীর্ণ বায়োমেট্রিক মুছুন (>${cfg.biometricRetentionDays} দিন)"
                        else "Purge Expired Biometric Templates (>${cfg.biometricRetentionDays}d)"
                    )
                }
            }
        }

        // 3b. Voice & Audio Feedback
        item {
            val vs = state.voiceStatus
            ExecutiveSectionCard(
                title = if (isBn) "ভয়েস ও অডিও ফিডব্যাক" else "Voice & Audio Feedback",
                icon = Icons.Filled.VolumeUp,
                accent = statusColors.info
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatusBadge(
                        text = if (vs.englishAvailable) "EN Ready" else "EN Missing",
                        color = if (vs.englishAvailable) statusColors.verified else statusColors.warning
                    )
                    StatusBadge(
                        text = if (vs.bengaliAvailable) "বাংলা Ready" else "বাংলা Missing",
                        color = if (vs.bengaliAvailable) statusColors.verified else statusColors.warning
                    )
                }
                Text(
                    text = if (isBn) {
                        "অফলাইন Text-to-Speech ব্যবহার করে শুধু হাজিরার স্ট্যাটাস ঘোষণা করে (কর্মীর নাম গোপন থাকে)।"
                    } else {
                        "Speaks status-only outcomes (employee names stay private) using on-device offline Text-to-Speech."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                ToggleLine(
                    label = if (isBn) "ভয়েস ফিডব্যাক চালু রাখুন" else "Enable Voice Feedback",
                    checked = cfg.voiceFeedbackEnabled
                ) { v -> if (canConfig) viewModel.updateConfig { it.copy(voiceFeedbackEnabled = v) } }
                Text(
                    text = "${if (isBn) "বলার গতি" else "Speech Rate"}: ${"%.1f".format(speechRate)}×",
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
                    label = if (isBn) "ভয়েস না থাকলে বিপ সাউন্ড" else "Acoustic Tone Fallback",
                    checked = cfg.voiceToneFallbackEnabled
                ) { v -> if (canConfig) viewModel.updateConfig { it.copy(voiceToneFallbackEnabled = v) } }
                OutlinedButton(
                    onClick = viewModel::testVoiceFeedback,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("test_voice_button")
                ) {
                    Icon(Icons.Filled.VolumeUp, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (isBn) "ভয়েস টেস্ট করুন" else "Test Voice")
                }
            }
        }

        // 4. Kiosk Mode
        item {
            ExecutiveSectionCard(
                title = strings.kioskSecurity,
                icon = Icons.Filled.Security,
                accent = statusColors.warning
            ) {
                Text(
                    text = if (isBn) {
                        "অ্যান্ড্রয়েড লক টাস্ক মোড টার্মিনালটিকে ফুল-স্ক্রিন পিন করে রাখে।"
                    } else {
                        "Android Lock Task Mode pins this terminal full-screen. Full exit prevention requires Dedicated Device (Device Owner) provisioning."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = if (isBn) "বর্তমান অবস্থা: ${state.deviceHealth?.lockTaskModeLabel ?: "অজানা"}" else "Current state: ${state.deviceHealth?.lockTaskModeLabel ?: "Unknown"}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { onStartLockTask(); viewModel.refreshDeviceHealth() },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.enterLockTask)
                    }
                    OutlinedButton(
                        onClick = { onStopLockTask(); viewModel.refreshDeviceHealth() },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Filled.LockOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.exitLockTask)
                    }
                }
                HorizontalDivider(color = statusColors.borderSubtle)
                Text(
                    text = if (isBn) "অ্যাডমিন সেশন অটো-লগআউট সময়" else "Admin Idle Session Timeout",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(5, 15, 30, 60).forEach { mins ->
                        FilterChip(
                            selected = cfg.adminSessionTimeoutMinutes == mins,
                            onClick = { if (canConfig) viewModel.updateConfig { it.copy(adminSessionTimeoutMinutes = mins) } },
                            enabled = canConfig,
                            label = { Text(if (isBn) "${mins} মি." else "${mins}m") },
                            modifier = Modifier.heightIn(min = 42.dp)
                        )
                    }
                }
            }
        }

        // 5. Backup & Restore + Admin Accounts
        item {
            ExecutiveSectionCard(
                title = if (isBn) "ব্যাকআপ, রিস্টোর ও অ্যাডমিন অ্যাকাউন্ট" else "Backup, Recovery & Administrators",
                icon = Icons.Filled.Backup
            ) {
                if (canBackup) {
                    // Option A: Master Full Backup (Encrypted, Everything)
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.EnhancedEncryption,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = if (isBn) "মাস্টার পূর্ণ ব্যাকআপ (সবকিছু)" else "Master Full Backup (Everything)",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f)
                                )
                                StatusBadge(
                                    text = if (isBn) "এনক্রিপ্টেড" else "AES-256",
                                    color = statusColors.verified
                                )
                            }
                            Text(
                                text = if (isBn) {
                                    "সব ডেটাবেজ টেবিল, ফেস টেমপ্লেট, ফিঙ্গারপ্রিন্ট/পিন/QR, অ্যাডমিন অ্যাকাউন্ট, সেটিংস ও .tflite মডেল পাসওয়ার্ডসহ ব্যাকআপ রাখে — যেকোনো ফোনে রিস্টোরযোগ্য।"
                                } else {
                                    "Backs up all tables, face templates, fingerprint/PIN/QR credentials, admins, terminal settings, and the .tflite model with password encryption for any device."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = {
                                        viewModel.clearMasterBackupError()
                                        showMasterExportDialog = true
                                    },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("master_backup_export_button")
                                ) {
                                    Icon(Icons.Filled.EnhancedEncryption, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (isBn) "মাস্টার ব্যাকআপ" else "Master Backup")
                                }
                                OutlinedButton(
                                    onClick = {
                                        masterPickLauncher.launch(arrayOf("application/octet-stream", "application/json", "*/*"))
                                    },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("master_backup_restore_button")
                                ) {
                                    Icon(Icons.Filled.LockReset, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (isBn) "মাস্টার রিস্টোর" else "Master Restore")
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = statusColors.borderSubtle)

                    // Option B: Standard Portable JSON Backup (Lightweight, no biometrics/secrets)
                    Text(
                        text = if (isBn) "স্ট্যান্ডার্ড পোর্টেবল ব্যাকআপ (JSON)" else "Standard Portable Backup (JSON)",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (isBn) {
                            "SHA-256 যাচাইকৃত হালকা JSON ব্যাকআপ (শুধু শিফট, কর্মচারীর তথ্য ও পাঞ্চ — বায়োমেট্রিক বা পিন ছাড়া)।"
                        } else {
                            "Lightweight SHA-256 verified JSON (shifts, employee profiles & punches only; excludes biometrics, PINs, admins, and settings)."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(onClick = viewModel::exportBackup, modifier = Modifier.heightIn(min = 48.dp)) {
                            Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(strings.exportBackup)
                        }
                        OutlinedButton(onClick = { backupPicker.launch(arrayOf("application/json")) }, modifier = Modifier.heightIn(min = 48.dp)) {
                            Icon(Icons.Filled.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(strings.restoreBackup)
                        }
                    }
                }
                if (canManageAdmins) {
                    HorizontalDivider(color = statusColors.borderSubtle)
                    Text(
                        text = if (isBn) "নিবন্ধিত অ্যাডমিন (${localizedNumber(state.admins.size, LocalAppLanguage.current)})" else "Registered Admins (${state.admins.size})",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    state.admins.forEach { a ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.VerifiedUser, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(15.dp))
                            Text("${a.fullName} (@${a.username}) — ${a.role}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    OutlinedButton(onClick = { showAddAdminDialog = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (isBn) "নতুন অ্যাডমিন যোগ করুন" else "Add Administrator")
                    }
                }
            }
        }

        // 7. Device Health
        item {
            state.deviceHealth?.let { h ->
                ExecutiveSectionCard(
                    title = strings.deviceHealth,
                    icon = Icons.Filled.Smartphone,
                    accent = statusColors.verified
                ) {
                    Text("${if (isBn) "ডিভাইস" else "Device"}: ${h.deviceModel} • ${h.androidVersion}", style = MaterialTheme.typography.bodySmall)
                    Text("RAM: ${h.availableMemoryMb} / ${h.totalMemoryMb} MB", style = MaterialTheme.typography.bodySmall)
                    Text("${if (isBn) "ফ্রি স্টোরেজ" else "Storage"}: ${h.freeStorageMb} MB • ${if (isBn) "ফ্রন্ট ক্যামেরা" else "Front camera"}: ${if (h.hasFrontCamera) (if (isBn) "আছে" else "Yes") else (if (isBn) "নেই" else "No")}", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }

    if (showAddAdminDialog) {
        var name by remember { mutableStateOf("") }
        var user by remember { mutableStateOf("") }
        var pin by remember { mutableStateOf("") }
        var linked by remember { mutableStateOf("") }
        var role by remember { mutableStateOf(AdminRole.HR_ADMIN) }
        AlertDialog(
            onDismissRequest = { showAddAdminDialog = false },
            title = { Text(if (isBn) "নতুন অ্যাডমিন যোগ করুন" else "Add Administrator") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text(strings.adminNameLabel) }, singleLine = true)
                    OutlinedTextField(value = user, onValueChange = { user = it.trim() }, label = { Text(strings.adminUsernameLabel) }, singleLine = true)
                    OutlinedTextField(value = pin, onValueChange = { if (it.all(Char::isDigit) && it.length <= 12) pin = it }, label = { Text(strings.adminPinLabel) }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
                    OutlinedTextField(value = linked, onValueChange = { linked = it.uppercase() }, label = { Text(if (isBn) "লিংকড এমপ্লয়ি আইডি (ঐচ্ছিক)" else "Linked Employee ID (optional)") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        AdminRole.entries.forEach { r ->
                            FilterChip(selected = role == r, onClick = { role = r }, label = { Text(r.name) })
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = { viewModel.createAdditionalAdmin(name, user, pin, role, linked) { showAddAdminDialog = false } }) { Text(strings.save) }
            },
            dismissButton = { TextButton(onClick = { showAddAdminDialog = false }) { Text(strings.cancel) } }
        )
    }

    if (showMasterExportDialog) {
        MasterBackupExportDialog(
            state = state,
            onDismiss = {
                pendingMasterExportPassword = ""
                viewModel.clearMasterBackupError()
                showMasterExportDialog = false
            },
            onSaveToDevice = { password ->
                pendingMasterExportPassword = password
                masterSaveLauncher.launch(viewModel.suggestedMasterBackupFileName())
            },
            onShareFile = { password ->
                viewModel.shareMasterBackup(password) {
                    showMasterExportDialog = false
                }
            }
        )
    }

    pendingMasterRestoreUri?.let { selectedUri ->
        MasterBackupRestoreDialog(
            selectedUri = selectedUri,
            state = state,
            onDismiss = {
                viewModel.clearMasterBackupError()
                pendingMasterRestoreUri = null
            },
            onConfirmRestore = { password, mode, restoreSettingsAndModel ->
                viewModel.restoreMasterBackup(
                    uri = selectedUri,
                    password = password,
                    mode = mode,
                    restoreSettingsAndModel = restoreSettingsAndModel
                ) {
                    pendingMasterRestoreUri = null
                }
            }
        )
    }
}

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
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                StatusBadge(a.action, MaterialTheme.colorScheme.primary)
                                Text(
                                    text = "${formatLocalizedDate(a.timestampUtcMs, zone, language)} ${formatLocalizedTime(a.timestampUtcMs, zone, language, false)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(a.summary, style = MaterialTheme.typography.bodySmall)
                            Text(
                                text = if (isBn) "সম্পাদনকারী: ${a.actorName} (${a.actorType})" else "Actor: ${a.actorName} (${a.actorType})",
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
