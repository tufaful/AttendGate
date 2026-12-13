package com.example.feature.administration

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.core.audio.VoiceCue
import com.example.core.audio.VoiceEngineStatus
import com.example.core.audio.VoiceFeedbackController
import com.example.core.biometric.BiometricModelOption
import com.example.core.biometric.FaceEmbeddingEngine
import com.example.core.biometric.ModelInfo
import com.example.core.biometric.TfliteFaceEmbeddingEngine
import com.example.core.common.ClockIntegrityTracker
import com.example.core.common.SystemTimeProvider
import com.example.core.common.TimeProvider
import com.example.core.database.AdminPermission
import com.example.core.database.AdminRole
import com.example.core.database.AdminUserEntity
import com.example.core.database.AttendanceCorrectionEntity
import com.example.core.database.AuditLogEntity
import com.example.core.database.EmployeeEntity
import com.example.core.database.EmploymentStatus
import com.example.core.database.FaceEnrollmentEntity
import com.example.core.database.PunchEventEntity
import com.example.core.database.PunchEventType
import com.example.core.database.ShiftEntity
import com.example.core.database.TerminalPunchMode
import com.example.core.localization.AppLanguage
import com.example.core.security.DeviceHealthMonitor
import com.example.core.security.DeviceHealthSnapshot
import com.example.core.settings.TerminalConfig
import com.example.core.settings.TerminalPreferencesStore
import com.example.data.repository.AdminAuthResult
import com.example.data.repository.AttendanceRepository
import com.example.data.repository.DuplicateFaceOwnerConflict
import android.util.Base64
import com.example.core.security.CryptoUtils
import com.example.feature.reports.ErpExportFormat
import com.example.feature.reports.MasterBackupCrypto
import com.example.feature.reports.MasterBackupException
import com.example.feature.reports.MasterBackupManager
import com.example.feature.reports.MasterBinaryAsset
import com.example.feature.reports.MasterRestoreMode
import com.example.feature.reports.ReportExportManager
import com.example.feature.reports.ReportGenerator
import com.example.feature.reports.ReportRow
import com.example.feature.reports.ReportType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.UUID

enum class AdminSection {
    OVERVIEW,
    EMPLOYEES,
    ATTENDANCE,
    REPORTS,
    SHIFTS,
    SETTINGS,
    AUDIT
}

data class AdminUiState(
    val activeAdminCount: Int = -1,
    val currentAdmin: AdminUserEntity? = null,
    val authError: String? = null,
    val authBusy: Boolean = false,
    val selectedSection: AdminSection = AdminSection.OVERVIEW,
    val config: TerminalConfig = TerminalConfig(),
    val employees: List<EmployeeEntity> = emptyList(),
    val enrolledEmployeeIds: Set<String> = emptySet(),
    val activeEnrollmentShaByEmployee: Map<String, String> = emptyMap(),
    val shifts: List<ShiftEntity> = emptyList(),
    val recentPunches: List<PunchEventEntity> = emptyList(),
    val corrections: List<AttendanceCorrectionEntity> = emptyList(),
    val admins: List<AdminUserEntity> = emptyList(),
    val auditLogs: List<AuditLogEntity> = emptyList(),
    val modelInfo: ModelInfo = ModelInfo(isAvailable = false),
    val availableModels: List<BiometricModelOption> = emptyList(),
    val modelActionBusy: Boolean = false,
    val voiceStatus: VoiceEngineStatus = VoiceEngineStatus(),
    val deviceHealth: DeviceHealthSnapshot? = null,
    val reportType: ReportType = ReportType.DAILY,
    val reportStartDate: String = LocalDate.now().toString(),
    val reportEndDate: String = LocalDate.now().toString(),
    val reportEmployeeId: String? = null,
    val reportRows: List<ReportRow> = emptyList(),
    val snackbarMessage: String? = null,
    val masterBackupBusy: Boolean = false,
    val masterBackupError: String? = null,
    val isUsbConnected: Boolean = false,
    val usbDeviceName: String? = null,
    val lastUsbCapturedTemplate: String? = null,
    val lastUsbCaptureSeq: Long = 0L,
    val selectedEmployeeForAttendance: EmployeeEntity? = null,
    val selectedEmployeeAttendance: List<PunchEventEntity> = emptyList()
) {
    fun conflictingEnrollmentCount(targetModelSha256: String): Int {
        if (targetModelSha256.isBlank()) return activeEnrollmentShaByEmployee.size
        return activeEnrollmentShaByEmployee.values.count { it != targetModelSha256 }
    }

    fun matchingEnrollmentCount(targetModelSha256: String): Int {
        if (targetModelSha256.isBlank()) return 0
        return activeEnrollmentShaByEmployee.values.count { it == targetModelSha256 }
    }
}

class AdminViewModel(
    private val repository: AttendanceRepository,
    private val prefsStore: TerminalPreferencesStore,
    private val embeddingEngine: FaceEmbeddingEngine,
    private val reportExportManager: ReportExportManager,
    private val masterBackupManager: MasterBackupManager,
    private val deviceHealthMonitor: DeviceHealthMonitor,
    private val voiceFeedbackController: VoiceFeedbackController,
    private val usbDeviceManager: com.example.core.biometric.UsbFingerprintDeviceManager,
    private val timeProvider: TimeProvider = SystemTimeProvider()
) : ViewModel() {

    @Volatile
    private var lastAdminInteractionElapsedMs: Long = timeProvider.elapsedRealtimeMillis()

    private val isBn: Boolean
        get() = _uiState.value.config.language == AppLanguage.BENGALI

    private val _uiState = MutableStateFlow(
        AdminUiState(
            modelInfo = embeddingEngine.getModelInfo(),
            availableModels = embeddingEngine.listAvailableModels()
        )
    )
    val uiState: StateFlow<AdminUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch { repository.activeAdminCountFlow.collect { c -> _uiState.update { it.copy(activeAdminCount = c) } } }
        viewModelScope.launch { prefsStore.configFlow.collect { cfg -> _uiState.update { it.copy(config = cfg) } } }
        viewModelScope.launch { repository.allEmployeesFlow.collect { list -> _uiState.update { it.copy(employees = list) } } }
        viewModelScope.launch {
            repository.activeEnrollmentsFlow.collect { list ->
                val shaByEmployee = list.associate { e -> e.employeeId to e.modelSha256 }
                _uiState.update {
                    it.copy(
                        enrolledEmployeeIds = shaByEmployee.keys,
                        activeEnrollmentShaByEmployee = shaByEmployee
                    )
                }
            }
        }
        viewModelScope.launch {
            usbDeviceManager.isDeviceConnected.collect { c -> _uiState.update { it.copy(isUsbConnected = c) } }
        }
        viewModelScope.launch {
            usbDeviceManager.deviceName.collect { n -> _uiState.update { it.copy(usbDeviceName = n) } }
        }
        viewModelScope.launch {
            usbDeviceManager.capturedTemplates.collect { hash ->
                _uiState.update {
                    it.copy(
                        lastUsbCapturedTemplate = hash,
                        lastUsbCaptureSeq = it.lastUsbCaptureSeq + 1L
                    )
                }
            }
        }
        viewModelScope.launch { repository.allShiftsFlow.collect { list -> _uiState.update { it.copy(shifts = list) } } }
        viewModelScope.launch { repository.recentPunchesFlow.collect { list -> _uiState.update { it.copy(recentPunches = list) } } }
        viewModelScope.launch { repository.correctionsFlow.collect { list -> _uiState.update { it.copy(corrections = list) } } }
        viewModelScope.launch { repository.allAdminsFlow.collect { list -> _uiState.update { it.copy(admins = list) } } }
        viewModelScope.launch { repository.auditLogsFlow.collect { list -> _uiState.update { it.copy(auditLogs = list) } } }
        viewModelScope.launch { voiceFeedbackController.status.collect { vs -> _uiState.update { it.copy(voiceStatus = vs) } } }
        refreshDeviceHealth()
        refreshReportPreview()
    }

    fun recordAdminInteraction() {
        lastAdminInteractionElapsedMs = timeProvider.elapsedRealtimeMillis()
    }

    fun isSessionTimedOut(): Boolean {
        val state = _uiState.value
        if (state.currentAdmin == null) return false
        val timeoutMs = state.config.adminSessionTimeoutMinutes.coerceIn(1, 120) * 60_000L
        return (timeProvider.elapsedRealtimeMillis() - lastAdminInteractionElapsedMs) >= timeoutMs
    }

    fun hasPermission(permission: AdminPermission): Boolean {
        val admin = _uiState.value.currentAdmin ?: return false
        return repository.hasPermission(admin, permission)
    }

    fun clearSnackbar() = _uiState.update { it.copy(snackbarMessage = null) }
    fun clearAuthError() = _uiState.update { it.copy(authError = null) }
    fun clearMasterBackupError() = _uiState.update { it.copy(masterBackupError = null) }

    fun selectSection(section: AdminSection) {
        recordAdminInteraction()
        _uiState.update { it.copy(selectedSection = section) }
        if (section == AdminSection.REPORTS) refreshReportPreview()
        if (section == AdminSection.SETTINGS || section == AdminSection.OVERVIEW) refreshDeviceHealth()
    }

    fun selectEmployeeForAttendance(employee: EmployeeEntity?) {
        recordAdminInteraction()
        _uiState.update { it.copy(selectedEmployeeForAttendance = employee, selectedEmployeeAttendance = emptyList()) }
        if (employee != null) {
            viewModelScope.launch(Dispatchers.IO) {
                repository.observeAllForEmployee(employee.id).collect { list ->
                    _uiState.update { it.copy(selectedEmployeeAttendance = list) }
                }
            }
        }
    }

    fun toggleLanguage() {
        recordAdminInteraction()
        val current = _uiState.value.config.language
        val next = if (current == AppLanguage.ENGLISH) AppLanguage.BENGALI else AppLanguage.ENGLISH
        viewModelScope.launch {
            prefsStore.updateConfig { it.copy(language = next) }
            voiceFeedbackController.refreshLanguageStatus()
        }
    }

    fun refreshDeviceHealth() {
        voiceFeedbackController.refreshLanguageStatus()
        val snap = runCatching { deviceHealthMonitor.capture() }.getOrNull()
        _uiState.update {
            it.copy(
                deviceHealth = snap,
                modelInfo = embeddingEngine.getModelInfo(),
                availableModels = embeddingEngine.listAvailableModels()
            )
        }
    }

    fun testVoiceFeedback() {
        voiceFeedbackController.refreshLanguageStatus()
        voiceFeedbackController.speak(VoiceCue.CHECK_IN, _uiState.value.config, force = true)
    }

    fun bootstrapSuperAdmin(fullName: String, username: String, pin: String, confirmPin: String, linkedCode: String, onSuccess: () -> Unit) {
        if (pin != confirmPin) {
            _uiState.update {
                it.copy(authError = if (isBn) "পিন দুটি মেলেনি।" else "PIN entries do not match.")
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(authBusy = true, authError = null) }
            repository.createInitialSuperAdmin(fullName, username, pin, linkedCode)
                .onSuccess { admin ->
                    recordAdminInteraction()
                    _uiState.update { it.copy(authBusy = false, currentAdmin = admin, selectedSection = AdminSection.OVERVIEW) }
                    onSuccess()
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            authBusy = false,
                            authError = err.message ?: if (isBn) "অ্যাডমিন তৈরি করা যায়নি।" else "Failed to create admin."
                        )
                    }
                }
        }
    }

    fun loginAdmin(username: String, pin: String, onSuccess: () -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(authBusy = true, authError = null) }
            when (val res = repository.authenticateAdmin(username, pin)) {
                is AdminAuthResult.Success -> {
                    recordAdminInteraction()
                    _uiState.update { it.copy(authBusy = false, currentAdmin = res.admin, selectedSection = AdminSection.OVERVIEW) }
                    onSuccess()
                }
                is AdminAuthResult.Invalid -> {
                    _uiState.update {
                        it.copy(
                            authBusy = false,
                            authError = if (isBn) {
                                "ইউজারনেম বা পিন সঠিক নয়। আরও ${res.remainingAttempts} বার চেষ্টা বাকি।"
                            } else {
                                "Invalid credentials. ${res.remainingAttempts} attempts left."
                            }
                        )
                    }
                }
                is AdminAuthResult.Locked -> {
                    _uiState.update {
                        it.copy(
                            authBusy = false,
                            authError = if (isBn) {
                                "অ্যাকাউন্ট সাময়িকভাবে লক হয়েছে। ${res.retryAfterSeconds} সেকেন্ড পর চেষ্টা করুন।"
                            } else {
                                "Account locked. Retry in ${res.retryAfterSeconds}s."
                            }
                        )
                    }
                }
            }
        }
    }

    fun logoutAdmin(timedOut: Boolean = false) {
        val admin = _uiState.value.currentAdmin
        if (admin != null) {
            val action = if (timedOut) "ADMIN_SESSION_TIMEOUT" else "ADMIN_LOGOUT"
            val summary = if (timedOut) "Administrator session timed out due to inactivity" else "Exited administrator console"
            viewModelScope.launch {
                repository.logAudit("ADMIN", admin.id, admin.fullName, action, "ADMIN_USER", admin.id, summary)
            }
        }
        _uiState.update { it.copy(currentAdmin = null, authError = null) }
    }

    suspend fun importEmployeePhoto(uri: Uri): String? = withContext(Dispatchers.IO) {
        recordAdminInteraction()
        masterBackupManager.importEmployeePhoto(uri)
    }

    fun saveEmployee(
        existingId: String?,
        code: String,
        fullName: String,
        fullNameBn: String,
        department: String,
        designation: String,
        joiningDate: String,
        shiftId: String?,
        status: EmploymentStatus,
        fingerprintEnabled: Boolean,
        photoUri: String?,
        clearPhoto: Boolean = false,
        onDone: () -> Unit
    ) {
        val actor = _uiState.value.currentAdmin ?: return
        recordAdminInteraction()
        val prevPhoto = existingId?.let { id -> _uiState.value.employees.firstOrNull { it.id == id }?.photoUri }
        viewModelScope.launch {
            repository.saveEmployee(
                actor = actor,
                existingId = existingId,
                employeeCode = code,
                fullName = fullName,
                fullNameBn = fullNameBn,
                departmentName = department,
                designationTitle = designation,
                joiningDate = joiningDate,
                shiftId = shiftId,
                status = status,
                fingerprintEnabled = fingerprintEnabled,
                photoUri = photoUri,
                clearPhoto = clearPhoto
            ).onSuccess { saved ->
                if (prevPhoto != null && (clearPhoto || (photoUri != null && photoUri != prevPhoto))) {
                    withContext(Dispatchers.IO) { masterBackupManager.deleteInternalPhotoIfOwned(prevPhoto) }
                }
                toast(
                    if (isBn) "${saved.employeeCode} কর্মীর তথ্য সংরক্ষিত হয়েছে।"
                    else "Saved employee ${saved.employeeCode}."
                )
                onDone()
            }.onFailure { err ->
                toast(err.message ?: if (isBn) "কর্মীর তথ্য সংরক্ষণ করা যায়নি।" else "Could not save employee.")
            }
        }
    }

    fun toggleEmployeeStatus(employee: EmployeeEntity) {
        val actor = _uiState.value.currentAdmin ?: return
        recordAdminInteraction()
        viewModelScope.launch {
            repository.toggleEmployeeActive(actor, employee)
                .onSuccess {
                    toast(
                        if (isBn) "${employee.employeeCode}-এর অবস্থা আপডেট হয়েছে।"
                        else "Updated status for ${employee.employeeCode}."
                    )
                }
                .onFailure { toast(it.message ?: if (isBn) "কার্যক্রম ব্যর্থ।" else "Action failed.") }
        }
    }

    fun deleteEmployee(employee: EmployeeEntity) {
        val actor = _uiState.value.currentAdmin ?: return
        recordAdminInteraction()
        viewModelScope.launch {
            repository.deleteEmployee(actor, employee)
                .onSuccess {
                    withContext(Dispatchers.IO) { masterBackupManager.deleteInternalPhotoIfOwned(employee.photoUri) }
                    toast(
                        if (isBn) "${employee.employeeCode} ও তার বায়োমেট্রিক তথ্য মুছে ফেলা হয়েছে।"
                        else "Deleted ${employee.employeeCode} and purged biometric templates."
                    )
                }
                .onFailure { toast(it.message ?: if (isBn) "মুছে ফেলা ব্যর্থ।" else "Delete failed.") }
        }
    }

    fun revokeEmployeeFace(employee: EmployeeEntity, reason: String) {
        val actor = _uiState.value.currentAdmin ?: return
        recordAdminInteraction()
        viewModelScope.launch {
            repository.revokeEmployeeFace(actor, employee, reason)
                .onSuccess {
                    toast(
                        if (isBn) "${employee.employeeCode}-এর ফেস টেমপ্লেট বাতিল হয়েছে।"
                        else "Revoked face template for ${employee.employeeCode}."
                    )
                }
                .onFailure { toast(it.message ?: if (isBn) "বাতিল করা যায়নি।" else "Revocation failed.") }
        }
    }

    fun enrollEmployeeFingerprint(employee: EmployeeEntity, templateHash: String, onDone: () -> Unit) {
        val actor = _uiState.value.currentAdmin ?: return
        recordAdminInteraction()
        viewModelScope.launch {
            repository.enrollEmployeeFingerprint(actor, employee, templateHash)
                .onSuccess {
                    toast(
                        if (isBn) "${employee.employeeCode}-এর ফিঙ্গারপ্রিন্ট নিবন্ধিত হয়েছে।"
                        else "Enrolled fingerprint for ${employee.employeeCode}."
                    )
                    onDone()
                }
                .onFailure {
                    toast(it.message ?: if (isBn) "ফিঙ্গারপ্রিন্ট নিবন্ধন ব্যর্থ।" else "Failed to enroll fingerprint.")
                }
        }
    }

    fun revokeEmployeeFingerprint(employee: EmployeeEntity, onDone: () -> Unit) {
        val actor = _uiState.value.currentAdmin ?: return
        recordAdminInteraction()
        viewModelScope.launch {
            repository.revokeEmployeeFingerprint(actor, employee)
                .onSuccess {
                    toast(
                        if (isBn) "${employee.employeeCode}-এর ফিঙ্গারপ্রিন্ট মুছে ফেলা হয়েছে।"
                        else "Removed fingerprint for ${employee.employeeCode}."
                    )
                    onDone()
                }
                .onFailure {
                    toast(it.message ?: if (isBn) "ফিঙ্গারপ্রিন্ট মুছে ফেলা ব্যর্থ।" else "Failed to remove fingerprint.")
                }
        }
    }

    fun observeEnrollmentHistory(employeeId: String): Flow<List<FaceEnrollmentEntity>> =
        repository.observeEnrollmentHistory(employeeId)

    suspend fun findDuplicateFaceOwner(
        targetEmployeeId: String,
        probe: FloatArray,
        modelSha256: String
    ): DuplicateFaceOwnerConflict? = repository.findDuplicateFaceOwner(
        targetEmployeeId = targetEmployeeId,
        probeEmbedding = probe,
        modelSha256 = modelSha256
    )

    suspend fun completeFaceEnrollment(
        employee: EmployeeEntity,
        centroid: FloatArray,
        modelId: String,
        modelSha256: String,
        sampleCount: Int,
        consistencyScore: Float
    ): Result<FaceEnrollmentEntity> {
        recordAdminInteraction()
        val actor = _uiState.value.currentAdmin ?: return Result.failure(SecurityException("Not authenticated"))
        return repository.enrollEmployeeFace(
            actor = actor,
            employee = employee,
            centroidEmbedding = centroid,
            modelId = modelId,
            modelSha256 = modelSha256,
            sampleCount = sampleCount,
            consistencyScore = consistencyScore,
            consentGranted = true
        )
    }

    fun saveShift(
        existingId: String?,
        name: String,
        nameBn: String,
        startHour: Int,
        startMinute: Int,
        endHour: Int,
        endMinute: Int,
        graceMinutes: Int,
        earlyLeaveGraceMinutes: Int,
        breakEnabled: Boolean,
        expectedBreakMinutes: Int,
        overtimeThresholdMinutes: Int,
        isDefault: Boolean,
        onDone: () -> Unit
    ) {
        val actor = _uiState.value.currentAdmin ?: return
        val startTotal = startHour.coerceIn(0, 23) * 60 + startMinute.coerceIn(0, 59)
        val endTotal = endHour.coerceIn(0, 23) * 60 + endMinute.coerceIn(0, 59)
        val shift = ShiftEntity(
            id = existingId ?: UUID.randomUUID().toString(),
            name = name,
            nameBn = nameBn,
            startMinuteOfDay = startTotal,
            endMinuteOfDay = endTotal,
            isOvernight = endTotal <= startTotal,
            graceMinutes = graceMinutes.coerceIn(0, 120),
            earlyLeaveGraceMinutes = earlyLeaveGraceMinutes.coerceIn(0, 120),
            breakEnabled = breakEnabled,
            expectedBreakMinutes = expectedBreakMinutes.coerceIn(0, 240),
            overtimeThresholdMinutes = overtimeThresholdMinutes.coerceIn(0, 240),
            isDefault = isDefault,
            createdAtUtcMs = System.currentTimeMillis()
        )
        viewModelScope.launch {
            repository.saveShift(actor, shift)
                .onSuccess {
                    toast("Shift '${shift.name}' saved.")
                    onDone()
                }
                .onFailure { toast(it.message ?: "Failed to save shift.") }
        }
    }

    fun deleteShift(shift: ShiftEntity) {
        val actor = _uiState.value.currentAdmin ?: return
        viewModelScope.launch {
            repository.deleteShift(actor, shift)
                .onSuccess { toast("Deleted shift '${shift.name}'.") }
                .onFailure { toast(it.message ?: "Failed to delete shift.") }
        }
    }

    fun requestCorrection(
        employee: EmployeeEntity,
        dateLocal: String,
        eventType: PunchEventType,
        hour: Int,
        minute: Int,
        reason: String,
        onDone: () -> Unit
    ) {
        val actor = _uiState.value.currentAdmin ?: return
        viewModelScope.launch {
            val zone = ClockIntegrityTracker.safeZoneId(_uiState.value.config.organizationTimezone)
            val parsedDate = runCatching { LocalDate.parse(dateLocal) }.getOrElse { LocalDate.now(zone) }
            val utcMs = parsedDate.atTime(hour.coerceIn(0, 23), minute.coerceIn(0, 59)).atZone(zone).toInstant().toEpochMilli()
            repository.requestCorrection(actor, employee, parsedDate.toString(), eventType, utcMs, reason)
                .onSuccess {
                    toast("Correction request submitted.")
                    onDone()
                }
                .onFailure { toast(it.message ?: "Request failed.") }
        }
    }

    fun reviewCorrection(correction: AttendanceCorrectionEntity, approve: Boolean, note: String) {
        val actor = _uiState.value.currentAdmin ?: return
        viewModelScope.launch {
            repository.reviewCorrection(actor, correction, approve, note)
                .onSuccess {
                    toast(if (approve) "Correction approved & linked adjustment appended." else "Correction rejected.")
                }
                .onFailure { toast(it.message ?: "Review failed.") }
        }
    }

    fun setReportFilter(
        type: ReportType,
        startDate: String,
        endDate: String,
        employeeId: String? = _uiState.value.reportEmployeeId
    ) {
        recordAdminInteraction()
        val resolvedEmpId = if (type == ReportType.EMPLOYEE) employeeId else null
        _uiState.update {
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
        viewModelScope.launch(Dispatchers.IO) {
            val s = _uiState.value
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
            _uiState.update { it.copy(reportRows = rows) }
        }
    }

    fun exportReport(format: String) {
        val actor = _uiState.value.currentAdmin ?: return
        if (!hasPermission(AdminPermission.EXPORT_REPORTS)) {
            toast("Permission denied.")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val s = _uiState.value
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
                repository.logAudit("ADMIN", actor.id, actor.fullName, "REPORT_EXPORTED", "REPORT", s.reportType.name, "Exported ${s.reportRows.size} rows as $format")
                withContext(Dispatchers.Main) {
                    reportExportManager.shareFile(file, mime)
                    toast("Generated ${file.name} (${s.reportRows.size} rows).")
                }
            }.onFailure { err ->
                toast("Export failed: ${err.message}")
            }
        }
    }

    fun shareErpExport(format: ErpExportFormat) {
        val actor = _uiState.value.currentAdmin ?: return
        if (!hasPermission(AdminPermission.EXPORT_REPORTS)) {
            toast("Permission denied.")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val s = _uiState.value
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
                    toast("Ready to share $fileName.")
                }
            }.onFailure { err ->
                toast("ERP export failed: ${err.message}")
            }
        }
    }

    fun saveErpExportToUri(format: ErpExportFormat, destinationUri: Uri) {
        val actor = _uiState.value.currentAdmin ?: return
        if (!hasPermission(AdminPermission.EXPORT_REPORTS)) {
            toast("Permission denied.")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val s = _uiState.value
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
                toast("Saved $fileName ($count punches).")
            }.onFailure { err ->
                toast("Save failed: ${err.message}")
            }
        }
    }

    fun updatePunchPolicy(
        mode: TerminalPunchMode = _uiState.value.config.terminalPunchMode,
        minInToOutGapMinutes: Int = _uiState.value.config.minInToOutGapMinutes,
        firstInLastOutEnabled: Boolean = _uiState.value.config.firstInLastOutEnabled
    ) {
        val actor = _uiState.value.currentAdmin ?: return
        if (!hasPermission(AdminPermission.CONFIGURE_TERMINAL)) {
            toast("Permission denied: CONFIGURE_TERMINAL required.")
            return
        }
        val clampedGap = minInToOutGapMinutes.coerceIn(0, 720)
        viewModelScope.launch {
            prefsStore.updateConfig {
                it.copy(
                    terminalPunchMode = mode,
                    minInToOutGapMinutes = clampedGap,
                    firstInLastOutEnabled = firstInLastOutEnabled
                )
            }
            repository.logAudit(
                "ADMIN", actor.id, actor.fullName,
                "PUNCH_POLICY_UPDATED", "TERMINAL", _uiState.value.config.terminalId,
                "Mode=${mode.name}, MinOutGap=${clampedGap}m, FirstInLastOut=$firstInLastOutEnabled"
            )
            toast("Punch policy saved.")
        }
    }

    fun updateConfig(transform: (TerminalConfig) -> TerminalConfig) {
        val actor = _uiState.value.currentAdmin ?: return
        recordAdminInteraction()
        if (!hasPermission(AdminPermission.CONFIGURE_TERMINAL)) {
            toast(if (isBn) "অনুমতি নেই: CONFIGURE_TERMINAL প্রয়োজন।" else "Permission denied: CONFIGURE_TERMINAL required.")
            return
        }
        val prevLang = _uiState.value.config.language
        viewModelScope.launch {
            prefsStore.updateConfig(transform)
            val updatedLang = prefsStore.getConfig().language
            if (updatedLang != prevLang) {
                voiceFeedbackController.refreshLanguageStatus()
            }
            repository.logAudit("ADMIN", actor.id, actor.fullName, "CONFIG_UPDATED", "TERMINAL", _uiState.value.config.terminalId, "Updated terminal configuration")
            toast(if (isBn) "কনফিগারেশন সংরক্ষিত হয়েছে।" else "Configuration saved.")
        }
    }

    fun importTfliteModel(uri: Uri, displayName: String) {
        val actor = _uiState.value.currentAdmin ?: return
        recordAdminInteraction()
        if (!hasPermission(AdminPermission.CONFIGURE_TERMINAL)) {
            toast(if (isBn) "অনুমতি নেই।" else "Permission denied.")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(modelActionBusy = true) }
            embeddingEngine.importModelFromUri(uri, displayName, activateImmediately = false)
                .onSuccess { option ->
                    repository.logAudit(
                        "ADMIN",
                        actor.id,
                        actor.fullName,
                        "BIOMETRIC_MODEL_IMPORTED",
                        "MODEL",
                        option.displayName,
                        "Added TFLite model to library (${option.inputWidth}x${option.inputHeight} -> ${option.embeddingDim}d, sha256=${option.sha256.take(12)})"
                    )
                    _uiState.update {
                        it.copy(
                            modelActionBusy = false,
                            modelInfo = embeddingEngine.getModelInfo(),
                            availableModels = embeddingEngine.listAvailableModels()
                        )
                    }
                    toast(
                        if (isBn) {
                            "'${option.displayName}' (${option.embeddingDim}-dim) তালিকায় যুক্ত হয়েছে। ব্যবহার করতে সিলেক্ট করুন।"
                        } else {
                            "Added '${option.displayName}' (${option.embeddingDim}-dim) to library. Tap to activate."
                        }
                    )
                }
                .onFailure { err ->
                    _uiState.update { it.copy(modelActionBusy = false) }
                    toast(err.message ?: if (isBn) "মডেল ইম্পোর্ট ব্যর্থ হয়েছে।" else "Model import failed.")
                }
        }
    }

    fun selectTfliteModel(modelKey: String) {
        val actor = _uiState.value.currentAdmin ?: return
        recordAdminInteraction()
        if (!hasPermission(AdminPermission.CONFIGURE_TERMINAL)) {
            toast(if (isBn) "অনুমতি নেই।" else "Permission denied.")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(modelActionBusy = true) }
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
                        "ADMIN",
                        actor.id,
                        actor.fullName,
                        "BIOMETRIC_MODEL_SELECTED",
                        "MODEL",
                        info.modelId,
                        "Activated TFLite model '${info.modelId}' (builtIn=${info.isBuiltIn}, ${info.inputWidth}x${info.inputHeight} -> ${info.embeddingDim}d, sha256=${info.sha256.take(12)})"
                    )
                    _uiState.update {
                        it.copy(
                            modelActionBusy = false,
                            modelInfo = info,
                            availableModels = embeddingEngine.listAvailableModels()
                        )
                    }
                    toast(
                        if (isBn) {
                            "'${info.modelId}' সক্রিয় করা হয়েছে (${info.embeddingDim}-dim)।"
                        } else {
                            "Activated '${info.modelId}' (${info.embeddingDim}-dim)."
                        }
                    )
                }
                .onFailure { err ->
                    _uiState.update { it.copy(modelActionBusy = false) }
                    toast(err.message ?: if (isBn) "মডেল পরিবর্তন ব্যর্থ হয়েছে।" else "Could not switch model.")
                }
        }
    }

    fun removeCustomTfliteModel(modelKey: String) {
        val actor = _uiState.value.currentAdmin ?: return
        recordAdminInteraction()
        if (!hasPermission(AdminPermission.CONFIGURE_TERMINAL)) {
            toast(if (isBn) "অনুমতি নেই।" else "Permission denied.")
            return
        }
        if (modelKey == TfliteFaceEmbeddingEngine.BUNDLED_MODEL_KEY) {
            toast(
                if (isBn) "বিল্ট-ইন ডিফল্ট মডেল সরানো যাবে না।"
                else "Built-in default model cannot be removed."
            )
            return
        }
        val target = _uiState.value.availableModels.firstOrNull { it.key == modelKey }
        val wasActive = target?.isActive == true
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(modelActionBusy = true) }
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
                        "ADMIN",
                        actor.id,
                        actor.fullName,
                        "BIOMETRIC_MODEL_REMOVED",
                        "MODEL",
                        target?.displayName ?: modelKey,
                        "Removed custom TFLite model (wasActive=$wasActive, activeNow=${info.modelId})"
                    )
                    _uiState.update {
                        it.copy(
                            modelActionBusy = false,
                            modelInfo = info,
                            availableModels = embeddingEngine.listAvailableModels()
                        )
                    }
                    toast(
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
                    _uiState.update { it.copy(modelActionBusy = false) }
                    toast(err.message ?: if (isBn) "মডেল সরানো যায়নি।" else "Failed to remove model.")
                }
        }
    }

    fun removeImportedModel() {
        val current = _uiState.value.modelInfo
        if (!current.isBuiltIn && current.modelKey.isNotBlank()) {
            removeCustomTfliteModel(current.modelKey)
        }
    }

    fun exportBackup() {
        val actor = _uiState.value.currentAdmin ?: return
        if (!hasPermission(AdminPermission.BACKUP_RESTORE)) {
            toast("Permission denied.")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val file = reportExportManager.writeBackup(
                    terminalId = _uiState.value.config.terminalId,
                    shifts = repository.getAllShiftsSnapshot(),
                    employees = repository.getAllEmployeesSnapshot(),
                    punches = repository.getAllPunchesForBackup()
                )
                repository.logAudit("ADMIN", actor.id, actor.fullName, "BACKUP_EXPORTED", "DATABASE", file.name, "Exported SHA-256 verified portable JSON backup")
                file
            }.onSuccess { file ->
                withContext(Dispatchers.Main) {
                    reportExportManager.shareFile(file, "application/json")
                    toast("Backup saved: ${file.name}")
                }
            }.onFailure { err ->
                toast("Backup failed: ${err.message}")
            }
        }
    }

    fun restoreBackup(uri: Uri) {
        val actor = _uiState.value.currentAdmin ?: return
        viewModelScope.launch(Dispatchers.IO) {
            reportExportManager.parseAndVerifyBackup(uri)
                .onSuccess { payload ->
                    val employees = payload.employees.map {
                        EmployeeEntity(
                            id = it.id,
                            employeeCode = it.employeeCode,
                            fullName = it.fullName,
                            fullNameBn = it.fullNameBn,
                            departmentName = it.departmentName,
                            designationTitle = it.designationTitle,
                            joiningDate = it.joiningDate,
                            status = it.status,
                            shiftId = it.shiftId,
                            qrSecretEncrypted = "",
                            createdAtUtcMs = it.createdAtUtcMs,
                            updatedAtUtcMs = it.updatedAtUtcMs
                        )
                    }
                    repository.restoreFromBackup(actor, payload.shifts, employees, payload.punches)
                        .onSuccess { (s, e, p) ->
                            toast("Restored $s shifts, $e employees, $p punches (verified SHA-256).")
                        }
                        .onFailure { toast(it.message ?: "Restore failed.") }
                }
                .onFailure { err ->
                    toast(err.message ?: "Invalid backup file.")
                }
        }
    }

    fun suggestedMasterBackupFileName(): String =
        masterBackupManager.suggestedMasterFileName(_uiState.value.config.terminalId)

    fun exportMasterBackupToUri(password: String, destinationUri: Uri, onDone: () -> Unit) {
        val actor = _uiState.value.currentAdmin ?: return
        if (!hasPermission(AdminPermission.BACKUP_RESTORE)) {
            toast("Permission denied.")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(masterBackupBusy = true, masterBackupError = null) }
            runCatching {
                val bundle = buildEncryptedMasterPayload(actor)
                val encryptedBytes = MasterBackupCrypto.sealToJsonBytes(
                    bundle = bundle,
                    sourceTerminalId = _uiState.value.config.terminalId,
                    password = password
                )
                masterBackupManager.writeBytesToUri(destinationUri, encryptedBytes)
                val fileName = masterBackupManager.suggestedMasterFileName(_uiState.value.config.terminalId)
                repository.logAudit(
                    "ADMIN", actor.id, actor.fullName,
                    "MASTER_BACKUP_SAVED", "DATABASE", fileName,
                    "Saved encrypted Master Backup (${bundle.employees.size} employees, ${bundle.faceEnrollments.size} face templates, ${bundle.punchEvents.size} punches, model=${bundle.tfliteModel != null})"
                )
                Triple(fileName, encryptedBytes.size, bundle)
            }.onSuccess { (fileName, byteSize, bundle) ->
                val isBn = _uiState.value.config.language == AppLanguage.BENGALI
                val sizeKb = (byteSize / 1024).coerceAtLeast(1)
                _uiState.update { it.copy(masterBackupBusy = false, masterBackupError = null) }
                withContext(Dispatchers.Main) {
                    onDone()
                    toast(
                        if (isBn) {
                            "মাস্টার ব্যাকআপ সংরক্ষিত হয়েছে (${bundle.employees.size} কর্মী, ${bundle.faceEnrollments.size} ফেস, ${bundle.punchEvents.size} পাঞ্চ • $sizeKb KB)"
                        } else {
                            "Master Backup saved ($fileName • ${bundle.employees.size} staff, ${bundle.faceEnrollments.size} faces, ${bundle.punchEvents.size} punches • $sizeKb KB)"
                        }
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        masterBackupBusy = false,
                        masterBackupError = err.message ?: "Master Backup failed."
                    )
                }
            }
        }
    }

    fun shareMasterBackup(password: String, onDone: () -> Unit) {
        val actor = _uiState.value.currentAdmin ?: return
        if (!hasPermission(AdminPermission.BACKUP_RESTORE)) {
            toast("Permission denied.")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(masterBackupBusy = true, masterBackupError = null) }
            runCatching {
                val bundle = buildEncryptedMasterPayload(actor)
                val encryptedBytes = MasterBackupCrypto.sealToJsonBytes(
                    bundle = bundle,
                    sourceTerminalId = _uiState.value.config.terminalId,
                    password = password
                )
                val fileName = masterBackupManager.suggestedMasterFileName(_uiState.value.config.terminalId)
                val file = masterBackupManager.writeMasterBackupFile(fileName, encryptedBytes)
                repository.logAudit(
                    "ADMIN", actor.id, actor.fullName,
                    "MASTER_BACKUP_SHARED", "DATABASE", file.name,
                    "Exported encrypted Master Backup (${bundle.employees.size} employees, ${bundle.faceEnrollments.size} face templates, ${bundle.punchEvents.size} punches, model=${bundle.tfliteModel != null})"
                )
                file to bundle
            }.onSuccess { (file, bundle) ->
                val isBn = _uiState.value.config.language == AppLanguage.BENGALI
                _uiState.update { it.copy(masterBackupBusy = false, masterBackupError = null) }
                withContext(Dispatchers.Main) {
                    onDone()
                    reportExportManager.shareFile(file, "application/octet-stream")
                    toast(
                        if (isBn) {
                            "মাস্টার ব্যাকআপ প্রস্তুত (${bundle.employees.size} কর্মী, ${bundle.faceEnrollments.size} ফেস, ${bundle.punchEvents.size} পাঞ্চ)।"
                        } else {
                            "Master Backup ready: ${file.name}"
                        }
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        masterBackupBusy = false,
                        masterBackupError = err.message ?: "Master Backup failed."
                    )
                }
            }
        }
    }

    fun restoreMasterBackup(
        uri: Uri,
        password: String,
        mode: MasterRestoreMode,
        restoreSettingsAndModel: Boolean,
        onDone: () -> Unit
    ) {
        val actor = _uiState.value.currentAdmin ?: return
        if (!hasPermission(AdminPermission.BACKUP_RESTORE)) {
            toast("Permission denied.")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(masterBackupBusy = true, masterBackupError = null) }
            runCatching {
                val rawBytes = masterBackupManager.readBytesFromUri(uri)
                val bundle = MasterBackupCrypto.openFromJsonBytes(rawBytes, password)
                val shouldApplySettings = mode == MasterRestoreMode.REPLACE_ALL || restoreSettingsAndModel

                var modelRestored = false
                if (shouldApplySettings && bundle.tfliteModel != null) {
                    val modelBytes = Base64.decode(bundle.tfliteModel.bytesBase64, Base64.NO_WRAP)
                    val importedOption = embeddingEngine.importModelFromBytes(
                        bytes = modelBytes,
                        displayName = bundle.tfliteModel.fileName,
                        activateImmediately = true
                    ).getOrThrow()
                    modelRestored = importedOption.isActive
                }

                val remappedPhotos = masterBackupManager.restoreInternalPhotoAssets(
                    assets = bundle.employeePhotos,
                    clearExisting = mode == MasterRestoreMode.REPLACE_ALL
                )

                val summary = repository.restoreMasterBackupBundle(
                    actor = actor,
                    bundle = bundle,
                    mode = mode,
                    restoreSettings = shouldApplySettings,
                    modelRestored = modelRestored,
                    remappedPhotoUris = remappedPhotos
                ).getOrThrow()

                summary
            }.onSuccess { summary ->
                val latestModelInfo = embeddingEngine.getModelInfo()
                val latestModels = embeddingEngine.listAvailableModels()
                val snap = runCatching { deviceHealthMonitor.capture() }.getOrNull()
                refreshReportPreview()
                val isBn = _uiState.value.config.language == AppLanguage.BENGALI
                _uiState.update {
                    it.copy(
                        masterBackupBusy = false,
                        masterBackupError = null,
                        modelInfo = latestModelInfo,
                        availableModels = latestModels,
                        deviceHealth = snap
                    )
                }
                withContext(Dispatchers.Main) {
                    onDone()
                    toast(
                        if (isBn) {
                            "মাস্টার রিস্টোর সম্পন্ন: ${summary.employeesRestored} কর্মী, ${summary.faceTemplatesRestored} ফেস, ${summary.punchesRestored} পাঞ্চ, ${summary.shiftsRestored} শিফট, ${summary.adminsRestored} অ্যাডমিন।"
                        } else {
                            "Master Restore complete: ${summary.employeesRestored} staff, ${summary.faceTemplatesRestored} faces, ${summary.punchesRestored} punches, ${summary.shiftsRestored} shifts, ${summary.adminsRestored} admins."
                        }
                    )
                }
            }.onFailure { err ->
                val isBn = _uiState.value.config.language == AppLanguage.BENGALI
                val friendly = when (err) {
                    is MasterBackupException -> if (isBn) {
                        when (err.code) {
                            com.example.feature.reports.MasterBackupError.WRONG_PASSWORD_OR_TAMPERED ->
                                "পাসওয়ার্ড ভুল অথবা ব্যাকআপ ফাইলটি পরিবর্তিত হয়েছে।"
                            com.example.feature.reports.MasterBackupError.INVALID_FORMAT ->
                                "সঠিক AttendGate মাস্টার ব্যাকআপ (.agmaster) ফাইল নয়।"
                            com.example.feature.reports.MasterBackupError.WEAK_PASSWORD ->
                                "পাসওয়ার্ড কমপক্ষে ৮ অক্ষরের হতে হবে।"
                            com.example.feature.reports.MasterBackupError.ARCHIVE_TOO_LARGE ->
                                "ব্যাকআপ ফাইলের আকার সীমার বাইরে।"
                        }
                    } else {
                        err.message ?: "Master Restore failed."
                    }
                    else -> err.message ?: if (isBn) "রিস্টোর ব্যর্থ হয়েছে।" else "Master Restore failed."
                }
                _uiState.update {
                    it.copy(
                        masterBackupBusy = false,
                        masterBackupError = friendly
                    )
                }
            }
        }
    }

    private suspend fun buildEncryptedMasterPayload(actor: AdminUserEntity): com.example.feature.reports.MasterBackupBundle {
        val modelBytes = embeddingEngine.exportImportedModelBytes()
        val modelAsset = if (modelBytes != null) {
            val info = embeddingEngine.getModelInfo()
            MasterBinaryAsset(
                fileName = info.modelId.ifBlank { "face_embedding.tflite" },
                sha256 = CryptoUtils.sha256Hex(modelBytes),
                bytesBase64 = Base64.encodeToString(modelBytes, Base64.NO_WRAP)
            )
        } else {
            null
        }
        return repository.buildMasterBackupBundle(
            actor = actor,
            tfliteModelAsset = modelAsset,
            collectPhotos = { photoMap -> masterBackupManager.collectInternalPhotoAssets(photoMap) }
        ).getOrThrow()
    }

    fun purgeExpiredEnrollments() {
        val actor = _uiState.value.currentAdmin ?: return
        viewModelScope.launch {
            val count = repository.purgeExpiredEnrollments(actor)
            toast("Purged $count expired biometric template(s).")
        }
    }

    fun createAdditionalAdmin(fullName: String, username: String, pin: String, role: AdminRole, linkedCode: String, onDone: () -> Unit) {
        val actor = _uiState.value.currentAdmin ?: return
        viewModelScope.launch {
            repository.createAdditionalAdmin(actor, fullName, username, pin, role, linkedCode)
                .onSuccess {
                    toast("Created ${role.name} '${it.username}'.")
                    onDone()
                }
                .onFailure { toast(it.message ?: "Could not create admin.") }
        }
    }

    private fun toast(message: String) {
        _uiState.update { it.copy(snackbarMessage = message) }
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    AdminViewModel(
                        repository = container.attendanceRepository,
                        prefsStore = container.preferencesStore,
                        embeddingEngine = container.faceEmbeddingEngine,
                        reportExportManager = container.reportExportManager,
                        masterBackupManager = container.masterBackupManager,
                        deviceHealthMonitor = container.deviceHealthMonitor,
                        voiceFeedbackController = container.voiceFeedbackController,
                        usbDeviceManager = container.usbFingerprintDeviceManager,
                        timeProvider = container.timeProvider
                    ) as T
            }
    }
}
