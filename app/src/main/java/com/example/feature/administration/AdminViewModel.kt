package com.example.feature.administration

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.core.audio.VoiceCue
import com.example.core.audio.VoiceFeedbackController
import com.example.core.biometric.AntiSpoofEngine
import com.example.core.biometric.AntiSpoofModelInfo
import com.example.core.biometric.FaceEmbeddingEngine
import com.example.core.biometric.PadInputFormat
import com.example.core.biometric.UsbFingerprintDeviceManager
import com.example.core.common.ClockIntegrityTracker
import com.example.core.common.SystemTimeProvider
import com.example.core.common.TimeProvider
import com.example.core.database.AdminPermission
import com.example.core.database.AdminRole
import com.example.core.database.AttendanceCorrectionEntity
import com.example.core.database.EmployeeEntity
import com.example.core.database.EmploymentStatus
import com.example.core.database.FaceEnrollmentEntity
import com.example.core.database.FaceTemplatePoseLabel
import com.example.core.database.PunchEventType
import com.example.core.database.ShiftEntity
import com.example.core.database.TerminalPunchMode
import com.example.core.localization.AppLanguage
import com.example.core.security.DeviceHealthMonitor
import com.example.core.settings.TerminalConfig
import com.example.core.settings.TerminalPreferencesStore
import com.example.data.repository.AdminAuthResult
import com.example.data.repository.AttendanceRepository
import com.example.data.repository.DuplicateFaceOwnerConflict
import com.example.feature.reports.ErpExportFormat
import com.example.feature.reports.MasterBackupManager
import com.example.feature.reports.MasterRestoreMode
import com.example.feature.reports.ReportExportManager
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

class AdminViewModel(
    private val repository: AttendanceRepository,
    private val prefsStore: TerminalPreferencesStore,
    private val embeddingEngine: FaceEmbeddingEngine,
    private val reportExportManager: ReportExportManager,
    private val masterBackupManager: MasterBackupManager,
    private val deviceHealthMonitor: DeviceHealthMonitor,
    private val voiceFeedbackController: VoiceFeedbackController,
    private val usbDeviceManager: UsbFingerprintDeviceManager,
    private val timeProvider: TimeProvider = SystemTimeProvider(),
    private val antiSpoofEngine: AntiSpoofEngine? = null
) : ViewModel() {

    @Volatile
    private var lastAdminInteractionElapsedMs: Long = timeProvider.elapsedRealtimeMillis()

    private val isBn: Boolean
        get() = _uiState.value.config.language == AppLanguage.BENGALI

    private val _uiState = MutableStateFlow(
        AdminUiState(
            modelInfo = embeddingEngine.getModelInfo(),
            availableModels = embeddingEngine.listAvailableModels(),
            antiSpoofModelInfo = antiSpoofEngine?.getModelInfo() ?: AntiSpoofModelInfo(),
            availableAntiSpoofModels = antiSpoofEngine?.listAvailableModels().orEmpty()
        )
    )
    val uiState: StateFlow<AdminUiState> = _uiState.asStateFlow()

    private val modelAndReportDelegate = AdminModelAndReportDelegate(
        scope = viewModelScope,
        uiState = _uiState,
        repository = repository,
        prefsStore = prefsStore,
        embeddingEngine = embeddingEngine,
        reportExportManager = reportExportManager,
        hasPermission = ::hasPermission,
        recordInteraction = ::recordAdminInteraction,
        onToast = ::toast
    )

    private val backupDelegate = AdminBackupDelegate(
        scope = viewModelScope,
        uiState = _uiState,
        repository = repository,
        embeddingEngine = embeddingEngine,
        reportExportManager = reportExportManager,
        masterBackupManager = masterBackupManager,
        deviceHealthMonitor = deviceHealthMonitor,
        hasPermission = ::hasPermission,
        onRefreshReportPreview = modelAndReportDelegate::refreshReportPreview,
        onToast = ::toast
    )

    init {
        viewModelScope.launch { repository.activeAdminCountFlow.collect { c -> _uiState.update { it.copy(activeAdminCount = c) } } }
        viewModelScope.launch { prefsStore.configFlow.collect { cfg -> _uiState.update { it.copy(config = cfg) } } }
        viewModelScope.launch { repository.allEmployeesFlow.collect { list -> _uiState.update { it.copy(employees = list) } } }
        viewModelScope.launch {
            repository.activeEnrollmentsFlow.collect { list ->
                val shaByEmployee = list.associate { e -> e.employeeId to e.modelSha256 }
                val countByEmployee = list.groupingBy { it.employeeId }.eachCount()
                _uiState.update {
                    it.copy(
                        enrolledEmployeeIds = shaByEmployee.keys,
                        activeEnrollmentShaByEmployee = shaByEmployee,
                        activeTemplateCountByEmployee = countByEmployee
                    )
                }
            }
        }
        viewModelScope.launch { usbDeviceManager.isDeviceConnected.collect { c -> _uiState.update { it.copy(isUsbConnected = c) } } }
        viewModelScope.launch { usbDeviceManager.deviceName.collect { n -> _uiState.update { it.copy(usbDeviceName = n) } } }
        viewModelScope.launch {
            usbDeviceManager.capturedTemplates.collect { hash ->
                _uiState.update { it.copy(lastUsbCapturedTemplate = hash, lastUsbCaptureSeq = it.lastUsbCaptureSeq + 1L) }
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
        viewModelScope.launch { runCatching { repository.enforceLogRetention() } }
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
        val next = if (_uiState.value.config.language == AppLanguage.ENGLISH) AppLanguage.BENGALI else AppLanguage.ENGLISH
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
                availableModels = embeddingEngine.listAvailableModels(),
                antiSpoofModelInfo = antiSpoofEngine?.getModelInfo() ?: AntiSpoofModelInfo(),
                availableAntiSpoofModels = antiSpoofEngine?.listAvailableModels().orEmpty()
            )
        }
    }

    fun testVoiceFeedback() {
        voiceFeedbackController.refreshLanguageStatus()
        voiceFeedbackController.speak(VoiceCue.CHECK_IN, _uiState.value.config, force = true)
    }

    fun bootstrapSuperAdmin(fullName: String, username: String, pin: String, confirmPin: String, linkedCode: String, onSuccess: () -> Unit) {
        if (pin != confirmPin) {
            _uiState.update { it.copy(authError = if (isBn) "পিন দুটি মেলেনি।" else "PIN entries do not match.") }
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
                        it.copy(authBusy = false, authError = err.message ?: if (isBn) "অ্যাডমিন তৈরি করা যায়নি।" else "Failed to create admin.")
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
                            authError = if (isBn) "ইউজারনেম বা পিন সঠিক নয়। আরও ${res.remainingAttempts} বার চেষ্টা বাকি।"
                            else "Invalid credentials. ${res.remainingAttempts} attempts left."
                        )
                    }
                }
                is AdminAuthResult.Locked -> {
                    _uiState.update {
                        it.copy(
                            authBusy = false,
                            authError = if (isBn) "অ্যাকাউন্ট সাময়িকভাবে লক হয়েছে। ${res.retryAfterSeconds} সেকেন্ড পর চেষ্টা করুন।"
                            else "Account locked. Retry in ${res.retryAfterSeconds}s."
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
                actor, existingId, code, fullName, fullNameBn, department, designation,
                joiningDate, shiftId, status, fingerprintEnabled, photoUri, clearPhoto
            ).onSuccess { saved ->
                if (prevPhoto != null && (clearPhoto || (photoUri != null && photoUri != prevPhoto))) {
                    withContext(Dispatchers.IO) { masterBackupManager.deleteInternalPhotoIfOwned(prevPhoto) }
                }
                toast(if (isBn) "${saved.employeeCode} কর্মীর তথ্য সংরক্ষিত হয়েছে।" else "Saved employee ${saved.employeeCode}.")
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
                    toast(if (isBn) "${employee.employeeCode}-এর অবস্থা আপডেট হয়েছে।" else "Updated status for ${employee.employeeCode}.")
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
                    toast(if (isBn) "${employee.employeeCode} ও তার বায়োমেট্রিক তথ্য মুছে ফেলা হয়েছে।" else "Deleted ${employee.employeeCode} and purged biometric templates.")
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
                    toast(if (isBn) "${employee.employeeCode}-এর ফেস টেমপ্লেট বাতিল হয়েছে।" else "Revoked face template for ${employee.employeeCode}.")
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
                    toast(if (isBn) "${employee.employeeCode}-এর ফিঙ্গারপ্রিন্ট নিবন্ধিত হয়েছে।" else "Enrolled fingerprint for ${employee.employeeCode}.")
                    onDone()
                }
                .onFailure { toast(it.message ?: if (isBn) "ফিঙ্গারপ্রিন্ট নিবন্ধন ব্যর্থ।" else "Failed to enroll fingerprint.") }
        }
    }

    fun revokeEmployeeFingerprint(employee: EmployeeEntity, onDone: () -> Unit) {
        val actor = _uiState.value.currentAdmin ?: return
        recordAdminInteraction()
        viewModelScope.launch {
            repository.revokeEmployeeFingerprint(actor, employee)
                .onSuccess {
                    toast(if (isBn) "${employee.employeeCode}-এর ফিঙ্গারপ্রিন্ট মুছে ফেলা হয়েছে।" else "Removed fingerprint for ${employee.employeeCode}.")
                    onDone()
                }
                .onFailure { toast(it.message ?: if (isBn) "ফিঙ্গারপ্রিন্ট মুছে ফেলা ব্যর্থ।" else "Failed to remove fingerprint.") }
        }
    }

    fun observeEnrollmentHistory(employeeId: String): Flow<List<FaceEnrollmentEntity>> =
        repository.observeEnrollmentHistory(employeeId)

    suspend fun findDuplicateFaceOwner(targetEmployeeId: String, probe: FloatArray, modelSha256: String): DuplicateFaceOwnerConflict? =
        repository.findDuplicateFaceOwner(targetEmployeeId, probe, modelSha256)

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
        return repository.enrollEmployeeFace(actor, employee, centroid, modelId, modelSha256, sampleCount, consistencyScore, true)
    }

    suspend fun completeFaceEnrollmentMultiTemplate(
        employee: EmployeeEntity,
        centroid: FloatArray,
        poseSamples: List<Pair<FaceTemplatePoseLabel, FloatArray>>,
        modelId: String,
        modelSha256: String,
        consistencyScore: Float
    ): Result<FaceEnrollmentEntity> {
        recordAdminInteraction()
        val actor = _uiState.value.currentAdmin ?: return Result.failure(SecurityException("Not authenticated"))
        return repository.enrollEmployeeFaceMultiTemplate(
            actor = actor,
            employee = employee,
            centroidEmbedding = centroid,
            poseSamples = poseSamples,
            modelId = modelId,
            modelSha256 = modelSha256,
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
                    toast(if (isBn) "'${shift.name}' শিফট সংরক্ষিত হয়েছে।" else "Shift '${shift.name}' saved.")
                    onDone()
                }
                .onFailure {
                    toast(it.message ?: if (isBn) "শিফট সংরক্ষণ করা যায়নি।" else "Failed to save shift.")
                }
        }
    }

    fun deleteShift(shift: ShiftEntity) {
        val actor = _uiState.value.currentAdmin ?: return
        viewModelScope.launch {
            repository.deleteShift(actor, shift)
                .onSuccess {
                    toast(if (isBn) "'${shift.name}' শিফট মুছে ফেলা হয়েছে।" else "Deleted shift '${shift.name}'.")
                }
                .onFailure {
                    toast(it.message ?: if (isBn) "শিফট মুছে ফেলা যায়নি।" else "Failed to delete shift.")
                }
        }
    }

    fun requestCorrection(employee: EmployeeEntity, dateLocal: String, eventType: PunchEventType, hour: Int, minute: Int, reason: String, onDone: () -> Unit) {
        val actor = _uiState.value.currentAdmin ?: return
        viewModelScope.launch {
            val zone = ClockIntegrityTracker.safeZoneId(_uiState.value.config.organizationTimezone)
            val parsedDate = runCatching { LocalDate.parse(dateLocal) }.getOrElse { LocalDate.now(zone) }
            val utcMs = parsedDate.atTime(hour.coerceIn(0, 23), minute.coerceIn(0, 59)).atZone(zone).toInstant().toEpochMilli()
            repository.requestCorrection(actor, employee, parsedDate.toString(), eventType, utcMs, reason)
                .onSuccess {
                    toast(if (isBn) "সংশোধনের অনুরোধ জমা হয়েছে।" else "Correction request submitted.")
                    onDone()
                }
                .onFailure {
                    toast(it.message ?: if (isBn) "অনুরোধ জমা দেওয়া যায়নি।" else "Request failed.")
                }
        }
    }

    fun reviewCorrection(correction: AttendanceCorrectionEntity, approve: Boolean, note: String) {
        val actor = _uiState.value.currentAdmin ?: return
        viewModelScope.launch {
            repository.reviewCorrection(actor, correction, approve, note)
                .onSuccess {
                    toast(
                        if (approve) {
                            if (isBn) "সংশোধন অনুমোদিত হয়েছে ও সমন্বিত পাঞ্চ যুক্ত হয়েছে।" else "Correction approved & linked adjustment appended."
                        } else {
                            if (isBn) "সংশোধনের অনুরোধ বাতিল করা হয়েছে।" else "Correction rejected."
                        }
                    )
                }
                .onFailure {
                    toast(it.message ?: if (isBn) "পর্যালোচনা ব্যর্থ হয়েছে।" else "Review failed.")
                }
        }
    }

    fun setReportFilter(type: ReportType, startDate: String, endDate: String, employeeId: String? = _uiState.value.reportEmployeeId) =
        modelAndReportDelegate.setReportFilter(type, startDate, endDate, employeeId)

    fun refreshReportPreview() = modelAndReportDelegate.refreshReportPreview()
    fun exportReport(format: String) = modelAndReportDelegate.exportReport(format)
    fun shareErpExport(format: ErpExportFormat) = modelAndReportDelegate.shareErpExport(format)
    fun saveErpExportToUri(format: ErpExportFormat, destinationUri: Uri) = modelAndReportDelegate.saveErpExportToUri(format, destinationUri)
    fun importTfliteModel(uri: Uri, displayName: String) = modelAndReportDelegate.importTfliteModel(uri, displayName)
    fun selectTfliteModel(modelKey: String) = modelAndReportDelegate.selectTfliteModel(modelKey)
    fun removeCustomTfliteModel(modelKey: String) = modelAndReportDelegate.removeCustomTfliteModel(modelKey)

    fun removeImportedModel() {
        val current = _uiState.value.modelInfo
        if (!current.isBuiltIn && current.modelKey.isNotBlank()) removeCustomTfliteModel(current.modelKey)
    }

    fun importAntiSpoofModel(uri: Uri, displayName: String) {
        val actor = _uiState.value.currentAdmin ?: return
        recordAdminInteraction()
        if (!hasPermission(AdminPermission.CONFIGURE_TERMINAL)) {
            toast(if (isBn) "অনুমতি নেই: CONFIGURE_TERMINAL প্রয়োজন।" else "Permission denied: CONFIGURE_TERMINAL required.")
            return
        }
        val engine = antiSpoofEngine ?: run {
            toast(if (isBn) "অ্যান্টি-স্পুফিং ইঞ্জিন পাওয়া যায়নি।" else "Anti-spoofing engine unavailable.")
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(antiSpoofActionBusy = true) }
            val result = withContext(Dispatchers.IO) { engine.importModelFromUri(uri, displayName) }
            result.onSuccess { info ->
                val list = withContext(Dispatchers.IO) { engine.listAvailableModels() }
                _uiState.update {
                    it.copy(
                        antiSpoofActionBusy = false,
                        antiSpoofModelInfo = info,
                        availableAntiSpoofModels = list
                    )
                }
                repository.logAudit(
                    "ADMIN", actor.id, actor.fullName,
                    "ANTI_SPOOF_MODEL_IMPORTED", "TERMINAL", _uiState.value.config.terminalId,
                    "Added custom PAD model '$displayName' to library (total=${list.size})"
                )
                toast(
                    if (isBn) "কাস্টম অ্যান্টি-স্পুফিং মডেল তালিকায় যুক্ত হয়েছে। সক্রিয় করতে নির্বাচন করুন।"
                    else "Added custom PAD model to library. Select it above to activate."
                )
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        antiSpoofActionBusy = false,
                        antiSpoofModelInfo = engine.getModelInfo(),
                        availableAntiSpoofModels = engine.listAvailableModels()
                    )
                }
                toast(err.message ?: if (isBn) "অ্যান্টি-স্পুফিং মডেল লোড করা যায়নি।" else "Failed to import anti-spoof model.")
            }
        }
    }

    fun selectAntiSpoofModel(modelKey: String) {
        val actor = _uiState.value.currentAdmin ?: return
        recordAdminInteraction()
        if (!hasPermission(AdminPermission.CONFIGURE_TERMINAL)) {
            toast(if (isBn) "অনুমতি নেই: CONFIGURE_TERMINAL প্রয়োজন।" else "Permission denied: CONFIGURE_TERMINAL required.")
            return
        }
        val engine = antiSpoofEngine ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(antiSpoofActionBusy = true) }
            val result = withContext(Dispatchers.IO) { engine.selectModel(modelKey) }
            result.onSuccess { info ->
                val list = withContext(Dispatchers.IO) { engine.listAvailableModels() }
                _uiState.update {
                    it.copy(
                        antiSpoofActionBusy = false,
                        antiSpoofModelInfo = info,
                        availableAntiSpoofModels = list
                    )
                }
                repository.logAudit(
                    "ADMIN", actor.id, actor.fullName,
                    "ANTI_SPOOF_MODEL_SELECTED", "TERMINAL", _uiState.value.config.terminalId,
                    "Activated PAD model '${info.modelName}' (${info.inputWidth}x${info.inputHeight}, nchw=${info.isNchw}, format=${info.inputFormat.name}, backend=${info.activeBackend})"
                )
                toast(
                    if (isBn) "সক্রিয় PAD মডেল: ${info.modelName}"
                    else "Activated PAD model: ${info.modelName}"
                )
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        antiSpoofActionBusy = false,
                        antiSpoofModelInfo = engine.getModelInfo(),
                        availableAntiSpoofModels = engine.listAvailableModels()
                    )
                }
                toast(err.message ?: if (isBn) "মডেল পরিবর্তন ব্যর্থ।" else "Failed to switch PAD model.")
            }
        }
    }

    fun updateAntiSpoofModelConfig(modelKey: String, inputFormat: PadInputFormat, cropScale: Float) {
        val actor = _uiState.value.currentAdmin ?: return
        recordAdminInteraction()
        if (!hasPermission(AdminPermission.CONFIGURE_TERMINAL)) {
            toast(if (isBn) "অনুমতি নেই: CONFIGURE_TERMINAL প্রয়োজন।" else "Permission denied: CONFIGURE_TERMINAL required.")
            return
        }
        val engine = antiSpoofEngine ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(antiSpoofActionBusy = true) }
            val result = withContext(Dispatchers.IO) {
                engine.updateCustomModelConfig(modelKey, inputFormat, cropScale)
            }
            val list = withContext(Dispatchers.IO) { engine.listAvailableModels() }
            result.onSuccess { info ->
                _uiState.update {
                    it.copy(
                        antiSpoofActionBusy = false,
                        antiSpoofModelInfo = info,
                        availableAntiSpoofModels = list
                    )
                }
                toast(if (isBn) "PAD প্রি-প্রসেসিং আপডেট হয়েছে।" else "PAD preprocessing updated.")
            }.onFailure { err ->
                _uiState.update { it.copy(antiSpoofActionBusy = false, availableAntiSpoofModels = list) }
                toast(err.message ?: if (isBn) "আপডেট ব্যর্থ।" else "Failed to update PAD config.")
            }
        }
    }

    fun removeCustomAntiSpoofModel(modelKey: String) {
        val actor = _uiState.value.currentAdmin ?: return
        recordAdminInteraction()
        if (!hasPermission(AdminPermission.CONFIGURE_TERMINAL)) {
            toast(if (isBn) "অনুমতি নেই: CONFIGURE_TERMINAL প্রয়োজন।" else "Permission denied: CONFIGURE_TERMINAL required.")
            return
        }
        val engine = antiSpoofEngine ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(antiSpoofActionBusy = true) }
            val info = withContext(Dispatchers.IO) { engine.removeCustomModel(modelKey) }
            val list = withContext(Dispatchers.IO) { engine.listAvailableModels() }
            _uiState.update {
                it.copy(
                    antiSpoofActionBusy = false,
                    antiSpoofModelInfo = info,
                    availableAntiSpoofModels = list
                )
            }
            repository.logAudit(
                "ADMIN", actor.id, actor.fullName,
                "ANTI_SPOOF_MODEL_REMOVED", "TERMINAL", _uiState.value.config.terminalId,
                "Removed custom PAD model '$modelKey'; active model is now '${info.modelName}'"
            )
            toast(
                if (isBn) "কাস্টম PAD মডেল সরানো হয়েছে। সক্রিয় মডেল: ${info.modelName}"
                else "Removed custom PAD model. Active: ${info.modelName}"
            )
        }
    }

    fun removeAntiSpoofModel() {
        val current = _uiState.value.antiSpoofModelInfo
        if (!current.isBuiltIn && current.modelKey.isNotBlank()) {
            removeCustomAntiSpoofModel(current.modelKey)
        }
    }

    fun updatePunchPolicy(
        mode: TerminalPunchMode = _uiState.value.config.terminalPunchMode,
        minInToOutGapMinutes: Int = _uiState.value.config.minInToOutGapMinutes,
        firstInLastOutEnabled: Boolean = _uiState.value.config.firstInLastOutEnabled
    ) {
        val actor = _uiState.value.currentAdmin ?: return
        if (!hasPermission(AdminPermission.CONFIGURE_TERMINAL)) {
            toast(if (isBn) "অনুমতি নেই: CONFIGURE_TERMINAL প্রয়োজন।" else "Permission denied: CONFIGURE_TERMINAL required.")
            return
        }
        val clampedGap = minInToOutGapMinutes.coerceIn(0, 720)
        viewModelScope.launch {
            prefsStore.updateConfig {
                it.copy(terminalPunchMode = mode, minInToOutGapMinutes = clampedGap, firstInLastOutEnabled = firstInLastOutEnabled)
            }
            repository.logAudit(
                "ADMIN", actor.id, actor.fullName,
                "PUNCH_POLICY_UPDATED", "TERMINAL", _uiState.value.config.terminalId,
                "Mode=${mode.name}, MinOutGap=${clampedGap}m, FirstInLastOut=$firstInLastOutEnabled"
            )
            toast(if (isBn) "পাঞ্চ নীতি সংরক্ষিত হয়েছে।" else "Punch policy saved.")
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
        val prevHwMode = _uiState.value.config.hardwareAccelerationMode
        val prevLogDays = _uiState.value.config.logRetentionDays
        val prevMaxLogs = _uiState.value.config.maxSavedLogs
        viewModelScope.launch {
            prefsStore.updateConfig(transform)
            val updated = prefsStore.getConfig()
            if (updated.language != prevLang) voiceFeedbackController.refreshLanguageStatus()
            if (updated.logRetentionDays != prevLogDays || updated.maxSavedLogs != prevMaxLogs) {
                withContext(Dispatchers.IO) {
                    repository.enforceLogRetention(updated)
                }
            }
            if (updated.hardwareAccelerationMode != prevHwMode) {
                withContext(Dispatchers.IO) {
                    embeddingEngine.setHardwareAccelerationMode(updated.hardwareAccelerationMode)
                    antiSpoofEngine?.setHardwareAccelerationMode(updated.hardwareAccelerationMode)
                }
                _uiState.update {
                    it.copy(
                        modelInfo = embeddingEngine.getModelInfo(),
                        availableModels = embeddingEngine.listAvailableModels(),
                        antiSpoofModelInfo = antiSpoofEngine?.getModelInfo() ?: AntiSpoofModelInfo(),
                        availableAntiSpoofModels = antiSpoofEngine?.listAvailableModels().orEmpty()
                    )
                }
            }
            repository.logAudit("ADMIN", actor.id, actor.fullName, "CONFIG_UPDATED", "TERMINAL", _uiState.value.config.terminalId, "Updated terminal configuration")
            toast(if (isBn) "কনফিগারেশন সংরক্ষিত হয়েছে।" else "Configuration saved.")
        }
    }

    fun exportBackup() = backupDelegate.exportBackup()
    fun restoreBackup(uri: Uri) = backupDelegate.restoreBackup(uri)
    fun suggestedMasterBackupFileName(): String = backupDelegate.suggestedMasterBackupFileName()
    fun exportMasterBackupToUri(password: String, destinationUri: Uri, onDone: () -> Unit) =
        backupDelegate.exportMasterBackupToUri(password, destinationUri, onDone)
    fun shareMasterBackup(password: String, onDone: () -> Unit) = backupDelegate.shareMasterBackup(password, onDone)
    fun restoreMasterBackup(uri: Uri, password: String, mode: MasterRestoreMode, restoreSettingsAndModel: Boolean, onDone: () -> Unit) =
        backupDelegate.restoreMasterBackup(uri, password, mode, restoreSettingsAndModel, onDone)

    fun purgeExpiredEnrollments() {
        val actor = _uiState.value.currentAdmin ?: return
        viewModelScope.launch {
            val count = repository.purgeExpiredEnrollments(actor)
            toast(
                if (isBn) "$count টি মেয়াদোত্তীর্ণ বায়োমেট্রিক টেমপ্লেট মুছে ফেলা হয়েছে।"
                else "Purged $count expired biometric template(s)."
            )
        }
    }

    fun cleanupLogsNow() {
        val actor = _uiState.value.currentAdmin ?: return
        recordAdminInteraction()
        if (!hasPermission(AdminPermission.CONFIGURE_TERMINAL)) {
            toast(if (isBn) "অনুমতি নেই: CONFIGURE_TERMINAL প্রয়োজন।" else "Permission denied: CONFIGURE_TERMINAL required.")
            return
        }
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) { repository.cleanupLogsNow(actor) }
            toast(
                if (isBn) {
                    "পরিষ্কার সম্পন্ন: ${res.punchesRemoved}টি পাঞ্চ, ${res.auditLogsRemoved}টি অডিট ও ${res.syncLogsRemoved}টি সিঙ্ক লগ মুছে ফেলা হয়েছে।"
                } else {
                    "Cleaned ${res.punchesRemoved} punch, ${res.auditLogsRemoved} audit, and ${res.syncLogsRemoved} sync log(s)."
                }
            )
        }
    }

    fun createAdditionalAdmin(fullName: String, username: String, pin: String, role: AdminRole, linkedCode: String, onDone: () -> Unit) {
        val actor = _uiState.value.currentAdmin ?: return
        viewModelScope.launch {
            repository.createAdditionalAdmin(actor, fullName, username, pin, role, linkedCode)
                .onSuccess {
                    toast(if (isBn) "${role.name} '${it.username}' তৈরি হয়েছে।" else "Created ${role.name} '${it.username}'.")
                    onDone()
                }
                .onFailure {
                    toast(it.message ?: if (isBn) "অ্যাডমিন তৈরি করা যায়নি।" else "Could not create admin.")
                }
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
                        timeProvider = container.timeProvider,
                        antiSpoofEngine = container.antiSpoofEngine
                    ) as T
            }
    }
}
