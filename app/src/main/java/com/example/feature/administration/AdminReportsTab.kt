package com.example.feature.administration

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PersonSearch
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.widthIn
import com.example.core.common.ClockIntegrityTracker
import com.example.core.designsystem.LocalTerminalStatusColors
import com.example.core.localization.AppLanguage
import com.example.core.localization.LocalAppLanguage
import com.example.core.localization.LocalAppStrings
import com.example.core.localization.formatLocalizedDateText
import com.example.core.localization.formatLocalizedTextDigits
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
    val zone = remember(state.config.organizationTimezone) {
        ClockIntegrityTracker.safeZoneId(state.config.organizationTimezone)
    }
    var startDate by remember(state.reportStartDate) { mutableStateOf(state.reportStartDate) }
    var endDate by remember(state.reportEndDate) { mutableStateOf(state.reportEndDate) }
    var showEmployeePicker by remember { mutableStateOf(false) }

    val dateRangeInvalid = remember(startDate, endDate) {
        val s = runCatching { LocalDate.parse(startDate) }.getOrNull()
        val e = runCatching { LocalDate.parse(endDate) }.getOrNull()
        s == null || e == null || s.isAfter(e)
    }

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
                                val today = LocalDate.now(zone)
                                val s = if (type == ReportType.MONTHLY) today.withDayOfMonth(1).toString() else startDate
                                val e = if (type == ReportType.MONTHLY) today.toString() else endDate
                                val empId = if (type == ReportType.EMPLOYEE) state.reportEmployeeId else null
                                viewModel.setReportFilter(type, s, e, empId)
                            },
                            label = { Text(if (isBn) type.labelBn else type.labelEn) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }

                if (state.reportType == ReportType.EMPLOYEE && state.employees.isNotEmpty()) {
                    val selectedEmp = remember(state.employees, state.reportEmployeeId) {
                        state.employees.firstOrNull { it.id == state.reportEmployeeId }
                    }
                    val empLabel = if (selectedEmp == null) {
                        if (isBn) "সব কর্মচারী" else "All Staff"
                    } else {
                        val empName = if (isBn && selectedEmp.fullNameBn.isNotBlank()) selectedEmp.fullNameBn else selectedEmp.fullName
                        "${selectedEmp.employeeCode} • $empName"
                    }
                    OutlinedButton(
                        onClick = { showEmployeePicker = true },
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
                                    text = if (isBn) "নির্বাচিত কর্মচারী" else "Filter Employee",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = empLabel,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    DatePickerButtonField(
                        label = if (isBn) "শুরু" else "From",
                        isoDate = startDate,
                        onDateSelected = { startDate = it },
                        modifier = Modifier.weight(1f)
                    )
                    DatePickerButtonField(
                        label = if (isBn) "শেষ" else "To",
                        isoDate = endDate,
                        onDateSelected = { endDate = it },
                        modifier = Modifier.weight(1f)
                    )
                }
                if (dateRangeInvalid) {
                    Text(
                        text = if (isBn) "শুরুর তারিখ শেষের তারিখের আগে বা সমান হতে হবে।" else "Start date must be on or before end date.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Button(
                    onClick = { viewModel.setReportFilter(state.reportType, startDate, endDate, state.reportEmployeeId) },
                    enabled = !dateRangeInvalid,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Text(if (isBn) "রিপোর্ট দেখুন" else "Run Report")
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
                                    text = if (isBn) "পাঞ্চ: ${formatLocalizedTextDigits(r.status, language)}" else "${r.status} punches",
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Text(
                                text = formatLocalizedDateText(r.date, language),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = if (isBn) {
                                    "সক্রিয় কর্মী: ${formatLocalizedTextDigits(r.employeeName, language)}  •  উপস্থিত: ${formatLocalizedTextDigits(r.department, language)}  •  বিলম্ব: ${formatLocalizedTextDigits(r.metricA, language)}  •  ওটি: ${formatLocalizedTextDigits(r.metricB, language)} মি."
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
                            Column(
                                modifier = Modifier.weight(1f).padding(end = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = "${r.employeeName} (${r.employeeCode})",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${formatLocalizedDateText(r.date, language)} • ${r.department}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    "${formatLocalizedTextDigits(r.metricA, language)}  |  ${formatLocalizedTextDigits(r.metricB, language)}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            StatusBadge(formatLocalizedTextDigits(r.status, language), MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
    }
    }

    if (showEmployeePicker) {
        EmployeePickerDialog(
            employees = state.employees,
            selectedEmployeeId = state.reportEmployeeId,
            includeAllOption = true,
            onSelect = { picked ->
                viewModel.setReportFilter(ReportType.EMPLOYEE, startDate, endDate, picked?.id)
            },
            onDismiss = { showEmployeePicker = false }
        )
    }
}
