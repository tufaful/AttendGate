package com.example.feature.administration

import com.example.core.audio.VoiceEngineStatus
import com.example.core.biometric.AntiSpoofModelInfo
import com.example.core.biometric.AntiSpoofModelOption
import com.example.core.biometric.BiometricModelOption
import com.example.core.biometric.ModelInfo
import com.example.core.database.AdminUserEntity
import com.example.core.database.AttendanceCorrectionEntity
import com.example.core.database.AuditLogEntity
import com.example.core.database.EmployeeEntity
import com.example.core.database.PunchEventEntity
import com.example.core.database.ShiftEntity
import com.example.core.security.DeviceHealthSnapshot
import com.example.core.settings.TerminalConfig
import com.example.feature.reports.ReportRow
import com.example.feature.reports.ReportType
import java.time.LocalDate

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
    val activeTemplateCountByEmployee: Map<String, Int> = emptyMap(),
    val shifts: List<ShiftEntity> = emptyList(),
    val recentPunches: List<PunchEventEntity> = emptyList(),
    val corrections: List<AttendanceCorrectionEntity> = emptyList(),
    val admins: List<AdminUserEntity> = emptyList(),
    val auditLogs: List<AuditLogEntity> = emptyList(),
    val modelInfo: ModelInfo = ModelInfo(isAvailable = false),
    val availableModels: List<BiometricModelOption> = emptyList(),
    val modelActionBusy: Boolean = false,
    val antiSpoofModelInfo: AntiSpoofModelInfo = AntiSpoofModelInfo(),
    val availableAntiSpoofModels: List<AntiSpoofModelOption> = emptyList(),
    val antiSpoofActionBusy: Boolean = false,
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
