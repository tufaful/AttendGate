package com.example.feature.reports

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.core.database.EmployeeEntity
import com.example.core.database.PunchEventEntity
import com.example.core.database.ShiftEntity
import com.example.core.security.CryptoUtils
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant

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
        val rawBytes = context.contentResolver.openInputStream(uri)?.use { stream ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val read = stream.read(buf)
                if (read == -1) break
                total += read
                require(total <= MAX_PORTABLE_BACKUP_BYTES) {
                    "Backup file exceeds the 32 MB safety limit."
                }
                out.write(buf, 0, read)
            }
            out.toByteArray()
        } ?: error("Unable to open backup file.")
        val raw = String(rawBytes, Charsets.UTF_8)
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

    private companion object {
        const val MAX_PORTABLE_BACKUP_BYTES = 32 * 1024 * 1024
    }
}
