package com.example.feature.administration

import android.net.Uri
import com.example.core.biometric.FaceEmbeddingEngine
import com.example.core.biometric.TfliteFaceEmbeddingEngine
import com.example.core.common.ClockIntegrityTracker
import com.example.core.database.AdminPermission
import com.example.core.localization.AppLanguage
import com.example.core.settings.TerminalPreferencesStore
import com.example.data.repository.AttendanceRepository
import com.example.feature.reports.ErpExportFormat
import com.example.feature.reports.ReportExportManager
import com.example.feature.reports.ReportGenerator
import com.example.feature.reports.ReportType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class AdminModelAndReportDelegate(
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<AdminUiState>,
    private val repository: AttendanceRepository,
    private val prefsStore: TerminalPreferencesStore,
    private val embeddingEngine: FaceEmbeddingEngine,
    private val reportExportManager: ReportExportManager,
    private val hasPermission: (AdminPermission) -> Boolean,
    private val recordInteraction: () -> Unit,
    private val onToast: (String) -> Unit
) {
    private val isBn: Boolean
        get() = uiState.value.config.language == AppLanguage.BENGALI

    fun setReportFilter(
        type: ReportType,
        startDate: String,
        endDate: String,
        employeeId: String? = uiState.value.reportEmployeeId
    ) {
        recordInteraction()
        val resolvedEmpId = if (type == ReportType.EMPLOYEE) employeeId else null
        uiState.update {
            it.copy(
                reportType = type,
                reportStartDate = startDate,
                reportEndDate = endDate,
                reportEmployeeId = resolvedEmpId
            )
        }
        refreshReportPreview()
    }

    fun refreshReportPreview() {
        scope.launch(Dispatchers.IO) {
            val s = uiState.value
            val punches = repository.getPunchesBetween(s.reportStartDate, s.reportEndDate)
            val employees = repository.getAllEmployeesSnapshot()
            val zone = ClockIntegrityTracker.safeZoneId(s.config.organizationTimezone)
            val rows = ReportGenerator.buildRows(
                type = s.reportType,
                startDate = s.reportStartDate,
                endDate = s.reportEndDate,
                employees = employees,
                punches = punches,
                zoneId = zone,
                language = s.config.language,
                filterEmployeeId = s.reportEmployeeId
            )
            uiState.update { it.copy(reportRows = rows) }
        }
    }

    fun exportReport(format: String) {
        val actor = uiState.value.currentAdmin ?: return
        if (!hasPermission(AdminPermission.EXPORT_REPORTS)) {
            onToast("Permission denied.")
            return
        }
        scope.launch(Dispatchers.IO) {
            val s = uiState.value
            val headers = ReportGenerator.headersFor(s.reportType, s.config.language)
            val title = s.reportType.labelEn
            val baseName = "attendgate_${s.reportType.name.lowercase()}_${s.reportStartDate}"
            runCatching {
                when (format) {
                    "CSV" -> reportExportManager.writeCsv(baseName, headers, s.reportRows) to "text/csv"
                    "XLS" -> reportExportManager.writeExcel(baseName, title, headers, s.reportRows) to "application/vnd.ms-excel"
                    else -> reportExportManager.writePdf(
                        baseName,
                        title,
                        "Terminal ${s.config.terminalId} • ${s.reportStartDate} to ${s.reportEndDate}",
                        headers,
                        s.reportRows
                    ) to "application/pdf"
                }
            }.onSuccess { (file, mime) ->
                repository.logAudit(
                    "ADMIN", actor.id, actor.fullName,
                    "REPORT_EXPORTED", "REPORT", s.reportType.name,
                    "Exported ${s.reportRows.size} rows as $format"
                )
                withContext(Dispatchers.Main) {
                    reportExportManager.shareFile(file, mime)
                    onToast("Generated ${file.name} (${s.reportRows.size} rows).")
                }
            }.onFailure { err ->
                onToast("Export failed: ${err.message}")
            }
        }
    }

    fun shareErpExport(format: ErpExportFormat) {
        val actor = uiState.value.currentAdmin ?: return
        if (!hasPermission(AdminPermission.EXPORT_REPORTS)) {
            onToast("Permission denied.")
            return
        }
        scope.launch(Dispatchers.IO) {
            val s = uiState.value
            runCatching {
                val punches = repository.getPunchesBetween(s.reportStartDate, s.reportEndDate)
                val employees = repository.getAllEmployeesSnapshot()
                val zone = ClockIntegrityTracker.safeZoneId(s.config.organizationTimezone)
                val bytes = ReportGenerator.buildErpPayload(format, s.reportStartDate, s.reportEndDate, employees, punches, zone)
                val fileName = ReportGenerator.suggestedErpFileName(format, s.reportStartDate, s.reportEndDate)
                Triple(reportExportManager.writeRawBytes(fileName, bytes), punches.size, fileName)
            }.onSuccess { (file, count, fileName) ->
                repository.logAudit(
                    "ADMIN", actor.id, actor.fullName,
                    "ERP_EXPORT_SHARED", "REPORT", format.name,
                    "Shared $fileName ($count raw punches, ${s.reportStartDate}..${s.reportEndDate})"
                )
                withContext(Dispatchers.Main) {
                    reportExportManager.shareFile(file, format.mimeType)
                    onToast("Ready to share $fileName.")
                }
            }.onFailure { err ->
                onToast("ERP export failed: ${err.message}")
            }
        }
    }

    fun saveErpExportToUri(format: ErpExportFormat, destinationUri: Uri) {
        val actor = uiState.value.currentAdmin ?: return
        if (!hasPermission(AdminPermission.EXPORT_REPORTS)) {
            onToast("Permission denied.")
            return
        }
        scope.launch(Dispatchers.IO) {
            val s = uiState.value
            runCatching {
                val punches = repository.getPunchesBetween(s.reportStartDate, s.reportEndDate)
                val employees = repository.getAllEmployeesSnapshot()
                val zone = ClockIntegrityTracker.safeZoneId(s.config.organizationTimezone)
                val bytes = ReportGenerator.buildErpPayload(format, s.reportStartDate, s.reportEndDate, employees, punches, zone)
                reportExportManager.writeBytesToUri(destinationUri, bytes)
                val fileName = ReportGenerator.suggestedErpFileName(format, s.reportStartDate, s.reportEndDate)
                fileName to punches.size
            }.onSuccess { (fileName, count) ->
                repository.logAudit(
                    "ADMIN", actor.id, actor.fullName,
                    "ERP_EXPORT_SAVED", "REPORT", format.name,
                    "Saved $fileName to device ($count raw punches, ${s.reportStartDate}..${s.reportEndDate})"
                )
                onToast("Saved $fileName ($count punches).")
            }.onFailure { err ->
                onToast("Save failed: ${err.message}")
            }
        }
    }

    fun importTfliteModel(uri: Uri, displayName: String) {
        val actor = uiState.value.currentAdmin ?: return
        recordInteraction()
        if (!hasPermission(AdminPermission.CONFIGURE_TERMINAL)) {
            onToast(if (isBn) "অনুমতি নেই।" else "Permission denied.")
            return
        }
        scope.launch(Dispatchers.IO) {
            uiState.update { it.copy(modelActionBusy = true) }
            embeddingEngine.importModelFromUri(uri, displayName, activateImmediately = false)
                .onSuccess { option ->
                    repository.logAudit(
                        "ADMIN", actor.id, actor.fullName,
                        "BIOMETRIC_MODEL_IMPORTED", "MODEL", option.displayName,
                        "Added TFLite model to library (${option.inputWidth}x${option.inputHeight} -> ${option.embeddingDim}d, sha256=${option.sha256.take(12)})"
                    )
                    uiState.update {
                        it.copy(
                            modelActionBusy = false,
                            modelInfo = embeddingEngine.getModelInfo(),
                            availableModels = embeddingEngine.listAvailableModels()
                        )
                    }
                    onToast(
                        if (isBn) {
                            "'${option.displayName}' (${option.embeddingDim}-dim) তালিকায় যুক্ত হয়েছে। ব্যবহার করতে সিলেক্ট করুন।"
                        } else {
                            "Added '${option.displayName}' (${option.embeddingDim}-dim) to library. Tap to activate."
                        }
                    )
                }
                .onFailure { err ->
                    uiState.update { it.copy(modelActionBusy = false) }
                    onToast(err.message ?: if (isBn) "মডেল ইম্পোর্ট ব্যর্থ হয়েছে।" else "Model import failed.")
                }
        }
    }

    fun selectTfliteModel(modelKey: String) {
        val actor = uiState.value.currentAdmin ?: return
        recordInteraction()
        if (!hasPermission(AdminPermission.CONFIGURE_TERMINAL)) {
            onToast(if (isBn) "অনুমতি নেই।" else "Permission denied.")
            return
        }
        scope.launch(Dispatchers.IO) {
            uiState.update { it.copy(modelActionBusy = true) }
            embeddingEngine.selectModel(modelKey)
                .onSuccess { info ->
                    prefsStore.updateConfig {
                        it.copy(
                            selectedModelKey = info.modelKey,
                            installedModelName = info.modelId,
                            installedModelSha256 = info.sha256
                        )
                    }
                    repository.logAudit(
                        "ADMIN", actor.id, actor.fullName,
                        "BIOMETRIC_MODEL_SELECTED", "MODEL", info.modelId,
                        "Activated TFLite model '${info.modelId}' (builtIn=${info.isBuiltIn}, ${info.inputWidth}x${info.inputHeight} -> ${info.embeddingDim}d, sha256=${info.sha256.take(12)})"
                    )
                    uiState.update {
                        it.copy(
                            modelActionBusy = false,
                            modelInfo = info,
                            availableModels = embeddingEngine.listAvailableModels()
                        )
                    }
                    onToast(
                        if (isBn) {
                            "'${info.modelId}' সক্রিয় করা হয়েছে (${info.embeddingDim}-dim)।"
                        } else {
                            "Activated '${info.modelId}' (${info.embeddingDim}-dim)."
                        }
                    )
                }
                .onFailure { err ->
                    uiState.update { it.copy(modelActionBusy = false) }
                    onToast(err.message ?: if (isBn) "মডেল পরিবর্তন ব্যর্থ হয়েছে।" else "Could not switch model.")
                }
        }
    }

    fun removeCustomTfliteModel(modelKey: String) {
        val actor = uiState.value.currentAdmin ?: return
        recordInteraction()
        if (!hasPermission(AdminPermission.CONFIGURE_TERMINAL)) {
            onToast(if (isBn) "অনুমতি নেই।" else "Permission denied.")
            return
        }
        if (modelKey == TfliteFaceEmbeddingEngine.BUNDLED_MODEL_KEY) {
            onToast(
                if (isBn) "বিল্ট-ইন ডিফল্ট মডেল সরানো যাবে না।"
                else "Built-in default model cannot be removed."
            )
            return
        }
        val target = uiState.value.availableModels.firstOrNull { it.key == modelKey }
        val wasActive = target?.isActive == true
        scope.launch(Dispatchers.IO) {
            uiState.update { it.copy(modelActionBusy = true) }
            embeddingEngine.removeCustomModel(modelKey)
                .onSuccess { info ->
                    prefsStore.updateConfig {
                        it.copy(
                            selectedModelKey = info.modelKey,
                            installedModelName = info.modelId,
                            installedModelSha256 = info.sha256
                        )
                    }
                    repository.logAudit(
                        "ADMIN", actor.id, actor.fullName,
                        "BIOMETRIC_MODEL_REMOVED", "MODEL", target?.displayName ?: modelKey,
                        "Removed custom TFLite model (wasActive=$wasActive, activeNow=${info.modelId})"
                    )
                    uiState.update {
                        it.copy(
                            modelActionBusy = false,
                            modelInfo = info,
                            availableModels = embeddingEngine.listAvailableModels()
                        )
                    }
                    onToast(
                        if (wasActive) {
                            if (isBn) "কাস্টম মডেল সরানো হয়েছে। ডিফল্ট FaceNet 512 চালু হয়েছে।"
                            else "Custom model removed. Switched back to built-in FaceNet 512."
                        } else {
                            if (isBn) "কাস্টম মডেল তালিকা থেকে সরানো হয়েছে।"
                            else "Custom model removed from library."
                        }
                    )
                }
                .onFailure { err ->
                    uiState.update { it.copy(modelActionBusy = false) }
                    onToast(err.message ?: if (isBn) "মডেল সরানো যায়নি।" else "Failed to remove model.")
                }
        }
    }
}
