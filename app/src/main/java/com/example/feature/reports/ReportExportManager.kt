package com.example.feature.reports

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.core.database.EmployeeEntity
import com.example.core.database.EmploymentStatus
import com.example.core.database.PunchEventEntity
import com.example.core.database.PunchEventType
import com.example.core.database.ShiftEntity
import com.example.core.database.VerificationMethod
import com.example.core.database.VerificationStatus
import com.example.core.localization.AppLanguage
import com.example.core.localization.formatLocalizedTime
import com.example.core.security.CryptoUtils
import com.example.domain.usecase.attendance.DailyAttendanceAggregator
import com.example.domain.usecase.attendance.DailyAttendanceStatus
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class ReportType(val labelEn: String, val labelBn: String) {
    DAILY("Daily Report", "দৈনিক রিপোর্ট"),
    MONTHLY("Monthly Report", "মাসিক রিপোর্ট"),
    EMPLOYEE("Employee Report", "কর্মচারী রিপোর্ট"),
    DEPARTMENT("Department Report", "বিভাগীয় রিপোর্ট"),
    LATE("Late Report", "বিলম্ব রিপোর্ট"),
    ABSENCE("Absence Report", "অনুপস্থিতি রিপোর্ট"),
    OVERTIME("Overtime Report", "ওভারটাইম রিপোর্ট"),
    EXCEPTIONS("Attendance Exceptions", "ব্যতিক্রম রিপোর্ট")
}

enum class ErpExportFormat(
    val labelEn: String,
    val labelBn: String,
    val extension: String,
    val mimeType: String,
    val filePrefix: String
) {
    ZKTECO_DAT("ZKTeco 1_attlog.dat", "ZKTeco 1_attlog.dat", "dat", "text/plain", "1_attlog"),
    ERP_RAW_CSV("ERP Raw CSV", "ERP কাঁচা CSV", "csv", "text/csv", "erp_punches"),
    ERP_DAILY_CSV("ERP Daily CSV", "ERP দৈনিক CSV", "csv", "text/csv", "erp_daily_summary")
}

data class ReportRow(
    val date: String,
    val employeeCode: String,
    val employeeName: String,
    val department: String,
    val metricA: String,
    val metricB: String,
    val status: String
)

data class PortableEmployeeBackup(
    val id: String,
    val employeeCode: String,
    val fullName: String,
    val fullNameBn: String,
    val departmentName: String,
    val designationTitle: String,
    val joiningDate: String,
    val status: String,
    val shiftId: String?,
    val createdAtUtcMs: Long,
    val updatedAtUtcMs: Long
)

data class PortableBackupPayload(
    val schemaVersion: Int = 1,
    val exportedAtUtc: String,
    val terminalId: String,
    val shifts: List<ShiftEntity>,
    val employees: List<PortableEmployeeBackup>,
    val punches: List<PunchEventEntity>
)

data class SignedBackupEnvelope(
    val sha256: String,
    val payloadJson: String
)

object ReportGenerator {
    fun headersFor(type: ReportType, lang: AppLanguage): List<String> = when (lang) {
        AppLanguage.BENGALI -> when (type) {
            ReportType.ABSENCE -> listOf("তারিখ", "আইডি", "নাম", "বিভাগ", "শিফট", "পদ্ধতি", "অবস্থা")
            ReportType.DEPARTMENT -> listOf("সময়কাল", "বিভাগ", "মোট কর্মী", "উপস্থিত", "বিলম্ব", "ওভারটাইম (মি.)", "পাঞ্চ")
            else -> listOf("তারিখ", "আইডি", "নাম", "বিভাগ", "ধরন / সময়", "বিলম্ব / OT", "অবস্থা")
        }
        AppLanguage.ENGLISH -> when (type) {
            ReportType.ABSENCE -> listOf("Date", "Emp ID", "Name", "Department", "Shift", "Note", "Status")
            ReportType.DEPARTMENT -> listOf("Range", "Department", "Active Staff", "Present", "Late", "Overtime (m)", "Punches")
            else -> listOf("Date", "Emp ID", "Name", "Department", "Event / Time", "Late / OT", "Status")
        }
    }

    fun buildRows(
        type: ReportType,
        startDate: String,
        endDate: String,
        employees: List<EmployeeEntity>,
        punches: List<PunchEventEntity>,
        zoneId: ZoneId,
        language: AppLanguage,
        filterEmployeeId: String? = null
    ): List<ReportRow> {
        val activeEmployees = employees.filter { it.status == EmploymentStatus.ACTIVE.name }
        val filteredPunches = if (filterEmployeeId != null) {
            punches.filter { it.employeeId == filterEmployeeId }
        } else {
            punches
        }
        fun displayName(en: String, bn: String) =
            if (language == AppLanguage.BENGALI && bn.isNotBlank()) bn else en

        val effectiveIndex = DailyAttendanceAggregator.index(filteredPunches)

        return when (type) {
            ReportType.DAILY, ReportType.MONTHLY, ReportType.EMPLOYEE -> filteredPunches.map { p ->
                val time = formatLocalizedTime(p.captureTimestampUtcMs, zoneId, language, withSeconds = false)
                val isSuperseded = effectiveIndex.isSuperseded(p.eventUuid)
                ReportRow(
                    date = p.attendanceDateLocal,
                    employeeCode = p.employeeCodeSnapshot,
                    employeeName = displayName(p.employeeNameSnapshot, p.employeeNameBnSnapshot),
                    department = p.departmentSnapshot,
                    metricA = "${p.eventType} @ $time (${p.verificationMethod})",
                    metricB = buildString {
                        if (isSuperseded) {
                            append(if (language == AppLanguage.BENGALI) "পূর্বের রেকর্ড (প্রতিস্থাপিত)" else "Superseded by newer punch")
                        } else {
                            if (p.isLate) append("Late ${p.lateMinutes}m ")
                            if (p.isEarlyLeave) append("Early ${p.earlyLeaveMinutes}m ")
                            if (p.overtimeMinutes > 0) append("OT ${p.overtimeMinutes}m")
                            if (isEmpty()) append("—")
                        }
                    }.trim(),
                    status = when {
                        isSuperseded -> if (language == AppLanguage.BENGALI) "প্রতিস্থাপিত" else "SUPERSEDED"
                        p.verificationStatus == VerificationStatus.ADMIN_APPROVED.name -> "ADMIN_APPROVED"
                        else -> if (language == AppLanguage.BENGALI) "সংরক্ষিত" else "LOCAL"
                    }
                )
            }
            ReportType.DEPARTMENT -> {
                val allIndex = DailyAttendanceAggregator.index(punches)
                val grouped = activeEmployees.groupBy { it.departmentName }
                grouped.entries.sortedBy { it.key }.map { (dept, members) ->
                    val ids = members.map { it.id }.toSet()
                    val deptPunches = punches.filter { it.employeeId in ids }
                    val deptSummaries = allIndex.summaries.filter { it.employeeId in ids }
                    val presentIds = deptSummaries.map { it.employeeId }.toSet()
                    val lateCount = deptSummaries.count { it.isLate }
                    val otSum = deptSummaries.sumOf { it.overtimeMinutes }
                    ReportRow(
                        date = "$startDate..$endDate",
                        employeeCode = dept,
                        employeeName = members.size.toString(),
                        department = presentIds.size.toString(),
                        metricA = lateCount.toString(),
                        metricB = otSum.toString(),
                        status = deptPunches.size.toString()
                    )
                }
            }
            ReportType.LATE -> effectiveIndex.summaries.filter { it.isLate && it.firstIn != null }.map { s ->
                val p = s.firstIn!!
                val time = formatLocalizedTime(p.captureTimestampUtcMs, zoneId, language, withSeconds = false)
                ReportRow(
                    date = s.attendanceDate,
                    employeeCode = s.employeeCode,
                    employeeName = displayName(s.employeeName, s.employeeNameBn),
                    department = s.department,
                    metricA = "IN @ $time",
                    metricB = "+${s.lateMinutes} min",
                    status = s.shiftName.ifBlank { "Default" }
                )
            }
            ReportType.OVERTIME -> effectiveIndex.summaries.filter { it.overtimeMinutes > 0 && it.lastOut != null }.map { s ->
                val p = s.lastOut!!
                val time = formatLocalizedTime(p.captureTimestampUtcMs, zoneId, language, withSeconds = false)
                ReportRow(
                    date = s.attendanceDate,
                    employeeCode = s.employeeCode,
                    employeeName = displayName(s.employeeName, s.employeeNameBn),
                    department = s.department,
                    metricA = "OUT @ $time",
                    metricB = "+${s.overtimeMinutes} min OT",
                    status = s.shiftName.ifBlank { "Default" }
                )
            }
            ReportType.ABSENCE -> {
                val presentIds = punches.map { it.employeeId }.toSet()
                activeEmployees.filter { it.id !in presentIds }.map { e ->
                    ReportRow(
                        date = if (startDate == endDate) startDate else "$startDate..$endDate",
                        employeeCode = e.employeeCode,
                        employeeName = displayName(e.fullName, e.fullNameBn),
                        department = e.departmentName,
                        metricA = e.designationTitle,
                        metricB = "No IN punch",
                        status = "ABSENT"
                    )
                }
            }
            ReportType.EXCEPTIONS -> {
                val rows = mutableListOf<ReportRow>()
                for (summary in effectiveIndex.summaries) {
                    if (summary.status == DailyAttendanceStatus.MISSING_OUT || summary.status == DailyAttendanceStatus.MISSING_IN) {
                        val inLabel = if (summary.firstIn != null) "1" else "0"
                        val outLabel = if (summary.lastOut != null) "1" else "0"
                        rows += ReportRow(
                            date = summary.attendanceDate,
                            employeeCode = summary.employeeCode,
                            employeeName = displayName(summary.employeeName, summary.employeeNameBn),
                            department = summary.department,
                            metricA = "IN:$inLabel / OUT:$outLabel (${summary.rawPunchCount} raw)",
                            metricB = if (summary.status == DailyAttendanceStatus.MISSING_OUT) "Missing OUT" else "Missing IN",
                            status = "INCOMPLETE"
                        )
                    }
                }
                filteredPunches
                    .filter { it.clockDriftFlagged }
                    .forEach { flagged ->
                        rows += ReportRow(
                            date = flagged.attendanceDateLocal,
                            employeeCode = flagged.employeeCodeSnapshot,
                            employeeName = displayName(flagged.employeeNameSnapshot, flagged.employeeNameBnSnapshot),
                            department = flagged.departmentSnapshot,
                            metricA = flagged.eventType,
                            metricB = "Drift ${flagged.clockDriftSeconds}s",
                            status = "CLOCK_DRIFT"
                        )
                    }
                rows
            }
        }
    }

    /** Protects spreadsheet tools against CSV/Excel formula injection. */
    fun sanitizeCell(raw: String): String {
        val trimmed = raw.replace("\r", " ").replace("\n", " ")
        return if (trimmed.isNotEmpty() && trimmed[0] in charArrayOf('=', '+', '-', '@', '\t')) {
            "'$trimmed"
        } else {
            trimmed
        }
    }

    fun toCsvBytes(headers: List<String>, rows: List<ReportRow>): ByteArray {
        fun esc(s: String): String = "\"${sanitizeCell(s).replace("\"", "\"\"")}\""
        val sb = StringBuilder()
        sb.append('\uFEFF') // UTF-8 BOM for proper Bengali rendering in Excel
        sb.appendLine(headers.joinToString(",") { esc(it) })
        for (r in rows) {
            sb.appendLine(
                listOf(r.date, r.employeeCode, r.employeeName, r.department, r.metricA, r.metricB, r.status)
                    .joinToString(",") { esc(it) }
            )
        }
        return sb.toString().toByteArray(Charsets.UTF_8)
    }

    fun toExcelSpreadsheetMlBytes(title: String, headers: List<String>, rows: List<ReportRow>): ByteArray {
        fun xmlEsc(raw: String): String = sanitizeCell(raw)
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")

        val sb = StringBuilder()
        sb.appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        sb.appendLine("""<?mso-application progid="Excel.Sheet"?>""")
        sb.appendLine("""<Workbook xmlns="urn:schemas-microsoft-com:office:spreadsheet" xmlns:ss="urn:schemas-microsoft-com:office:spreadsheet">""")
        sb.appendLine("""<Styles><Style ss:ID="Header"><Font ss:Bold="1"/><Interior ss:Color="#D9E8F5" ss:Pattern="Solid"/></Style></Styles>""")
        sb.appendLine("""<Worksheet ss:Name="${xmlEsc(title.take(28))}"><Table>""")
        sb.append("<Row>")
        headers.forEach { sb.append("""<Cell ss:StyleID="Header"><Data ss:Type="String">${xmlEsc(it)}</Data></Cell>""") }
        sb.appendLine("</Row>")
        for (r in rows) {
            sb.append("<Row>")
            listOf(r.date, r.employeeCode, r.employeeName, r.department, r.metricA, r.metricB, r.status).forEach { cell ->
                sb.append("""<Cell><Data ss:Type="String">${xmlEsc(cell)}</Data></Cell>""")
            }
            sb.appendLine("</Row>")
        }
        sb.appendLine("</Table></Worksheet></Workbook>")
        return sb.toString().toByteArray(Charsets.UTF_8)
    }

    private val isoDateTimeSpaceFmt: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US)
    private val isoDateFmt: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US)
    private val isoTimeFmt: DateTimeFormatter =
        DateTimeFormatter.ofPattern("HH:mm:ss", Locale.US)

    private fun csvEsc(raw: String): String = "\"${sanitizeCell(raw).replace("\"", "\"\"")}\""

    /**
     * Generates an exact ZKTeco USB `1_attlog.dat` tab-separated raw punch file (ASCII digits, no header, CRLF).
     * Line schema: `<employee_code>\t<yyyy-MM-dd HH:mm:ss>\t<device_id>\t<in_out_state>\t<verify_mode>\t0`
     */
    fun toZktecoAttLogBytes(
        punches: List<PunchEventEntity>,
        zoneId: ZoneId,
        deviceId: Int = 1
    ): ByteArray {
        val sb = StringBuilder()
        val ordered = punches.sortedWith(compareBy<PunchEventEntity> { it.captureTimestampUtcMs }.thenBy { it.employeeCodeSnapshot })
        for (p in ordered) {
            val code = p.employeeCodeSnapshot.replace('\t', ' ').replace('\r', ' ').replace('\n', ' ').trim()
            val localTs = Instant.ofEpochMilli(p.captureTimestampUtcMs).atZone(zoneId).format(isoDateTimeSpaceFmt)
            val inOutState = when (p.eventType) {
                PunchEventType.IN.name -> 0
                PunchEventType.OUT.name -> 1
                PunchEventType.BREAK_OUT.name -> 2
                PunchEventType.BREAK_IN.name -> 3
                else -> 0
            }
            val verifyMode = when (p.verificationMethod) {
                VerificationMethod.FACE.name -> 15
                VerificationMethod.FINGERPRINT.name -> 1
                VerificationMethod.PIN.name -> 2
                VerificationMethod.QR.name -> 4
                else -> 1
            }
            sb.append('\t').append(code).append('\t')
                .append(localTs).append('\t')
                .append(deviceId).append('\t')
                .append(inOutState).append('\t')
                .append(verifyMode).append('\t')
                .append('0').append("\r\n")
        }
        return sb.toString().toByteArray(Charsets.UTF_8)
    }

    /**
     * Generates a machine-readable, locale-independent CSV of raw punches with UTF-8 BOM and `is_effective`
     * flag so ERP pipelines can ingest full audit trails or filter directly to effective First-IN / Last-OUT rows.
     */
    fun toErpRawPunchesCsvBytes(punches: List<PunchEventEntity>, zoneId: ZoneId): ByteArray {
        val headers = listOf(
            "event_uuid",
            "idempotency_key",
            "employee_code",
            "employee_name",
            "department",
            "shift_name",
            "attendance_date",
            "punch_date_local",
            "punch_time_local",
            "timestamp_utc",
            "event_type",
            "is_effective",
            "verification_method",
            "verification_status",
            "terminal_id",
            "is_late",
            "late_minutes",
            "is_early_leave",
            "early_leave_minutes",
            "overtime_minutes",
            "clock_drift_flagged"
        )
        val effectiveIndex = DailyAttendanceAggregator.index(punches)
        val ordered = punches.sortedWith(compareBy<PunchEventEntity> { it.captureTimestampUtcMs }.thenBy { it.employeeCodeSnapshot })
        val sb = StringBuilder()
        sb.append('\uFEFF')
        sb.appendLine(headers.joinToString(","))
        for (p in ordered) {
            val instant = Instant.ofEpochMilli(p.captureTimestampUtcMs)
            val zdt = instant.atZone(zoneId)
            val row = listOf(
                p.eventUuid,
                p.idempotencyKey,
                p.employeeCodeSnapshot,
                p.employeeNameSnapshot,
                p.departmentSnapshot,
                p.shiftNameSnapshot ?: "",
                p.attendanceDateLocal,
                zdt.format(isoDateFmt),
                zdt.format(isoTimeFmt),
                instant.toString(),
                p.eventType,
                effectiveIndex.isEffective(p).toString(),
                p.verificationMethod,
                p.verificationStatus,
                p.terminalId,
                p.isLate.toString(),
                p.lateMinutes.toString(),
                p.isEarlyLeave.toString(),
                p.earlyLeaveMinutes.toString(),
                p.overtimeMinutes.toString(),
                p.clockDriftFlagged.toString()
            )
            sb.appendLine(row.joinToString(",") { csvEsc(it) })
        }
        return sb.toString().toByteArray(Charsets.UTF_8)
    }

    /**
     * Generates a payroll/ERP-ready daily First-IN / Last-OUT summary CSV (one row per employee per date).
     */
    fun toErpDailySummaryCsvBytes(
        startDate: String,
        endDate: String,
        employees: List<EmployeeEntity>,
        punches: List<PunchEventEntity>,
        zoneId: ZoneId
    ): ByteArray {
        val headers = listOf(
            "attendance_date",
            "employee_code",
            "employee_name",
            "department",
            "shift_name",
            "first_in_time",
            "last_out_time",
            "worked_minutes",
            "worked_hours",
            "late_minutes",
            "early_leave_minutes",
            "overtime_minutes",
            "raw_punch_count",
            "out_update_count",
            "attendance_status",
            "in_terminal_id",
            "out_terminal_id"
        )
        val grid = DailyAttendanceAggregator.buildDailyGrid(startDate, endDate, employees, punches)
        val sb = StringBuilder()
        sb.append('\uFEFF')
        sb.appendLine(headers.joinToString(","))
        for (s in grid) {
            val firstInStr = s.firstIn?.let { Instant.ofEpochMilli(it.captureTimestampUtcMs).atZone(zoneId).format(isoTimeFmt) } ?: ""
            val lastOutStr = s.lastOut?.let { Instant.ofEpochMilli(it.captureTimestampUtcMs).atZone(zoneId).format(isoTimeFmt) } ?: ""
            val workedHours = String.format(Locale.US, "%.2f", s.workedMinutes / 60.0)
            val row = listOf(
                s.attendanceDate,
                s.employeeCode,
                s.employeeName,
                s.department,
                s.shiftName,
                firstInStr,
                lastOutStr,
                s.workedMinutes.toString(),
                workedHours,
                s.lateMinutes.toString(),
                s.earlyLeaveMinutes.toString(),
                s.overtimeMinutes.toString(),
                s.rawPunchCount.toString(),
                s.outUpdateCount.toString(),
                s.status.name,
                s.inTerminalId,
                s.outTerminalId
            )
            sb.appendLine(row.joinToString(",") { csvEsc(it) })
        }
        return sb.toString().toByteArray(Charsets.UTF_8)
    }

    fun buildErpPayload(
        format: ErpExportFormat,
        startDate: String,
        endDate: String,
        employees: List<EmployeeEntity>,
        punches: List<PunchEventEntity>,
        zoneId: ZoneId
    ): ByteArray = when (format) {
        ErpExportFormat.ZKTECO_DAT -> toZktecoAttLogBytes(punches, zoneId)
        ErpExportFormat.ERP_RAW_CSV -> toErpRawPunchesCsvBytes(punches, zoneId)
        ErpExportFormat.ERP_DAILY_CSV -> toErpDailySummaryCsvBytes(startDate, endDate, employees, punches, zoneId)
    }

    fun suggestedErpFileName(format: ErpExportFormat, startDate: String, endDate: String): String {
        if (format == ErpExportFormat.ZKTECO_DAT) return "1_attlog.dat"
        val s = startDate.replace("-", "").take(8)
        val e = endDate.replace("-", "").take(8)
        return "${format.filePrefix}_${s}_${e}.${format.extension}"
    }
}

class ReportExportManager(private val context: Context) {
    private val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val payloadAdapter = moshi.adapter(PortableBackupPayload::class.java)
    private val envelopeAdapter = moshi.adapter(SignedBackupEnvelope::class.java)

    private fun reportsDir(): File = File(context.cacheDir, "reports").apply { if (!exists()) mkdirs() }
    private fun backupsDir(): File = File(context.filesDir, "backups").apply { if (!exists()) mkdirs() }

    fun writeCsv(fileBaseName: String, headers: List<String>, rows: List<ReportRow>): File {
        val file = File(reportsDir(), "${safeFileName(fileBaseName)}.csv")
        file.writeBytes(ReportGenerator.toCsvBytes(headers, rows))
        return file
    }

    fun writeExcel(fileBaseName: String, title: String, headers: List<String>, rows: List<ReportRow>): File {
        val file = File(reportsDir(), "${safeFileName(fileBaseName)}.xls")
        file.writeBytes(ReportGenerator.toExcelSpreadsheetMlBytes(title, headers, rows))
        return file
    }

    fun writeRawBytes(fileName: String, bytes: ByteArray): File {
        val cleaned = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(72)
        val file = File(reportsDir(), cleaned)
        file.writeBytes(bytes)
        return file
    }

    fun writeBytesToUri(uri: Uri, bytes: ByteArray) {
        context.contentResolver.openOutputStream(uri)?.use { out ->
            out.write(bytes)
            out.flush()
        } ?: error("Unable to open destination file for writing.")
    }

    fun writePdf(
        fileBaseName: String,
        title: String,
        subtitle: String,
        headers: List<String>,
        rows: List<ReportRow>
    ): File {
        val file = File(reportsDir(), "${safeFileName(fileBaseName)}.pdf")
        val doc = PdfDocument()
        val pageWidth = 842 // A4 landscape
        val pageHeight = 595
        val colX = floatArrayOf(28f, 118f, 198f, 342f, 444f, 616f, 720f)
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0B1220")
            textSize = 16f
            isFakeBoldText = true
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#475569")
            textSize = 9.5f
        }
        val headerBg = Paint().apply { color = Color.parseColor("#0F172A") }
        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 9f
            isFakeBoldText = true
        }
        val rowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 8.5f
        }
        val stripePaint = Paint().apply { color = Color.parseColor("#F1F5F9") }

        val rowsPerPage = 24
        val totalPages = ((rows.size.coerceAtLeast(1) - 1) / rowsPerPage) + 1
        for (pageIndex in 0 until totalPages) {
            val page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageIndex + 1).create())
            val canvas = page.canvas
            canvas.drawColor(Color.WHITE)
            canvas.drawText("AttendGate — $title", 28f, 36f, titlePaint)
            canvas.drawText("$subtitle   •   Page ${pageIndex + 1}/$totalPages", 28f, 52f, subPaint)
            canvas.drawRect(24f, 64f, pageWidth - 24f, 84f, headerBg)
            headers.take(colX.size).forEachIndexed { idx, label ->
                canvas.drawText(label.take(22), colX[idx], 77f, headerPaint)
            }
            val slice = rows.drop(pageIndex * rowsPerPage).take(rowsPerPage)
            var y = 102f
            slice.forEachIndexed { i, r ->
                if (i % 2 == 1) canvas.drawRect(24f, y - 12f, pageWidth - 24f, y + 6f, stripePaint)
                val vals = listOf(r.date, r.employeeCode, r.employeeName, r.department, r.metricA, r.metricB, r.status)
                vals.forEachIndexed { idx, v ->
                    val maxLen = if (idx == 4) 28 else if (idx == 2) 22 else 16
                    canvas.drawText(v.take(maxLen), colX[idx], y, rowPaint)
                }
                y += 19f
            }
            doc.finishPage(page)
        }
        file.outputStream().use { doc.writeTo(it) }
        doc.close()
        return file
    }

    /**
     * Exports a portable SHA-256 verified JSON backup excluding sensitive biometric templates,
     * PIN hashes, and device-bound QR secrets so backups never leak authentication credentials.
     */
    fun writeBackup(
        terminalId: String,
        shifts: List<ShiftEntity>,
        employees: List<EmployeeEntity>,
        punches: List<PunchEventEntity>
    ): File {
        val payload = PortableBackupPayload(
            exportedAtUtc = Instant.now().toString(),
            terminalId = terminalId,
            shifts = shifts,
            employees = employees.map {
                PortableEmployeeBackup(
                    id = it.id,
                    employeeCode = it.employeeCode,
                    fullName = it.fullName,
                    fullNameBn = it.fullNameBn,
                    departmentName = it.departmentName,
                    designationTitle = it.designationTitle,
                    joiningDate = it.joiningDate,
                    status = it.status,
                    shiftId = it.shiftId,
                    createdAtUtcMs = it.createdAtUtcMs,
                    updatedAtUtcMs = it.updatedAtUtcMs
                )
            },
            punches = punches
        )
        val payloadJson = payloadAdapter.toJson(payload)
        val sha = CryptoUtils.sha256Hex(payloadJson.toByteArray(Charsets.UTF_8))
        val envelopeJson = envelopeAdapter.toJson(SignedBackupEnvelope(sha256 = sha, payloadJson = payloadJson))
        val stamp = System.currentTimeMillis()
        val file = File(backupsDir(), "attendgate_backup_${safeFileName(terminalId)}_$stamp.json")
        file.writeText(envelopeJson, Charsets.UTF_8)
        return file
    }

    fun parseAndVerifyBackup(uri: Uri): Result<PortableBackupPayload> = runCatching {
        val raw = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
            it.readText()
        } ?: error("Unable to open backup file.")
        val envelope = envelopeAdapter.fromJson(raw) ?: error("Invalid backup envelope format.")
        val computed = CryptoUtils.sha256Hex(envelope.payloadJson.toByteArray(Charsets.UTF_8))
        require(computed.equals(envelope.sha256, ignoreCase = true)) {
            "Backup SHA-256 integrity verification failed. File may be corrupted or modified."
        }
        payloadAdapter.fromJson(envelope.payloadJson) ?: error("Unable to parse backup payload.")
    }

    fun shareFile(file: File, mimeType: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, file.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun safeFileName(raw: String): String =
        raw.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(48)
}
