package com.example.data.repository

import android.util.Base64
import com.example.core.biometric.EnrolledTemplate
import com.example.core.common.ClockIntegrityTracker
import com.example.core.common.TimeProvider
import com.example.core.database.AdminPermission
import com.example.core.database.AdminRole
import com.example.core.database.AdminUserEntity
import com.example.core.database.AttendGateDatabase
import com.example.core.database.AttendanceCorrectionEntity
import com.example.core.database.AuditLogEntity
import com.example.core.database.CorrectionStatus
import com.example.core.database.EmployeeEntity
import com.example.core.database.EmploymentStatus
import com.example.core.database.FaceEnrollmentEntity
import com.example.core.database.FaceTemplatePoseLabel
import com.example.core.database.LivenessResult
import com.example.core.database.PunchEventEntity
import com.example.core.database.PunchEventType
import com.example.core.database.ShiftEntity
import com.example.core.database.SyncStatus
import com.example.core.database.VerificationMethod
import com.example.core.database.VerificationStatus
import com.example.core.security.CryptoUtils
import com.example.core.security.PinRateLimiter
import com.example.core.security.SecretCipher
import com.example.core.settings.TerminalConfig
import com.example.core.settings.TerminalPreferencesStore
import com.example.domain.usecase.attendance.AttendancePolicy
import com.example.domain.usecase.attendance.AttendanceStateMachine
import com.example.domain.usecase.attendance.PunchDecision
import com.example.feature.reports.MasterBackupBundle
import com.example.feature.reports.MasterBinaryAsset
import com.example.feature.reports.MasterEmployeePhotoAsset
import com.example.feature.reports.MasterRestoreMode
import com.example.feature.reports.MasterRestoreSummary
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class LogRetentionCleanupResult(
    val punchesRemoved: Int,
    val auditLogsRemoved: Int,
    val syncLogsRemoved: Int
) {
    val totalRemoved: Int get() = punchesRemoved + auditLogsRemoved + syncLogsRemoved
}

class AttendanceRepository(
    private val db: AttendGateDatabase,
    private val secretCipher: SecretCipher,
    private val prefsStore: TerminalPreferencesStore,
    private val timeProvider: TimeProvider,
    private val clockIntegrityTracker: ClockIntegrityTracker,
    private val pinRateLimiter: PinRateLimiter
) {
    private val employeeLocks = ConcurrentHashMap<String, Mutex>()
    private val logPruneMutex = Mutex()

    private fun mutexForEmployee(employeeId: String): Mutex =
        employeeLocks.getOrPut(employeeId) { Mutex() }

    private val authOps = AttendanceAdminAuthOperations(
        db = db,
        timeProvider = timeProvider,
        pinRateLimiter = pinRateLimiter,
        logAudit = ::logAudit
    )

    private val biometricOps = AttendanceBiometricOperations(
        db = db,
        secretCipher = secretCipher,
        prefsStore = prefsStore,
        timeProvider = timeProvider,
        requirePermission = authOps::requirePermission,
        logAudit = ::logAudit
    )

    private val backupOps = AttendanceBackupOperations(
        db = db,
        secretCipher = secretCipher,
        prefsStore = prefsStore,
        requirePermission = authOps::requirePermission,
        logAudit = ::logAudit
    )

    val activeAdminCountFlow: Flow<Int> = db.adminUserDao().observeActiveCount()
    val allAdminsFlow: Flow<List<AdminUserEntity>> = db.adminUserDao().observeAll()
    val allEmployeesFlow: Flow<List<EmployeeEntity>> = db.employeeDao().observeAll()
    val activeEmployeesFlow: Flow<List<EmployeeEntity>> = db.employeeDao().observeActive()
    val activeEnrollmentsFlow: Flow<List<FaceEnrollmentEntity>> = db.faceEnrollmentDao().observeAllActive()
    val allShiftsFlow: Flow<List<ShiftEntity>> = db.shiftDao().observeAll()
    @OptIn(ExperimentalCoroutinesApi::class)
    private val displayLogLimitFlow: Flow<Int> = prefsStore.configFlow
        .map { it.maxSavedLogs.coerceIn(50, 500) }
        .distinctUntilChanged()

    @OptIn(ExperimentalCoroutinesApi::class)
    val recentPunchesFlow: Flow<List<PunchEventEntity>> = displayLogLimitFlow
        .flatMapLatest { limit -> db.punchEventDao().observeRecent(limit) }
    val latestPunchFlow: Flow<PunchEventEntity?> = db.punchEventDao().observeLatest()
    val correctionsFlow: Flow<List<AttendanceCorrectionEntity>> = db.correctionDao().observeAll()
    val pendingCorrectionCountFlow: Flow<Int> = db.correctionDao().observePendingCount()
    @OptIn(ExperimentalCoroutinesApi::class)
    val auditLogsFlow: Flow<List<AuditLogEntity>> = displayLogLimitFlow
        .flatMapLatest { limit -> db.syncAndAuditDao().observeAuditLogs(limit) }

    fun observePunchesForDate(dateLocal: String): Flow<List<PunchEventEntity>> =
        db.punchEventDao().observeByDate(dateLocal)

    fun observeEnrollmentHistory(employeeId: String): Flow<List<FaceEnrollmentEntity>> =
        db.faceEnrollmentDao().observeHistoryForEmployee(employeeId)

    fun observePunchesForEmployee(employeeId: String): Flow<List<PunchEventEntity>> =
        db.punchEventDao().observeForEmployee(employeeId)

    fun observeAllForEmployee(employeeId: String): Flow<List<PunchEventEntity>> =
        db.punchEventDao().observeAllForEmployee(employeeId)

    // region Admin Authentication & RBAC

    suspend fun createInitialSuperAdmin(
        fullName: String,
        username: String,
        pin: String,
        linkedEmployeeCode: String? = null
    ): Result<AdminUserEntity> = authOps.createInitialSuperAdmin(fullName, username, pin, linkedEmployeeCode)

    suspend fun authenticateAdmin(username: String, pin: String): AdminAuthResult =
        authOps.authenticateAdmin(username, pin)

    suspend fun createAdditionalAdmin(
        actor: AdminUserEntity,
        fullName: String,
        username: String,
        pin: String,
        role: AdminRole,
        linkedEmployeeCode: String?
    ): Result<AdminUserEntity> = authOps.createAdditionalAdmin(actor, fullName, username, pin, role, linkedEmployeeCode)

    fun hasPermission(admin: AdminUserEntity, permission: AdminPermission): Boolean =
        authOps.hasPermission(admin, permission)

    // endregion

    // region Employees & Biometric Enrollment

    suspend fun saveEmployee(
        actor: AdminUserEntity,
        existingId: String?,
        employeeCode: String,
        fullName: String,
        fullNameBn: String,
        departmentName: String,
        designationTitle: String,
        joiningDate: String,
        shiftId: String?,
        status: EmploymentStatus,
        fingerprintEnabled: Boolean,
        photoUri: String?,
        clearPhoto: Boolean = false
    ): Result<EmployeeEntity> = runCatching {
        authOps.requirePermission(actor, AdminPermission.MANAGE_EMPLOYEES)
        val code = employeeCode.trim().uppercase()
        require(code.length in 2..24) { "Employee ID must be 2–24 characters." }
        require(fullName.trim().length >= 2) { "Full name is required." }
        val now = timeProvider.currentTimeMillis()
        if (existingId == null) {
            require(db.employeeDao().findByCode(code) == null) { "Employee ID $code already exists." }
            val qrSecretB64 = Base64.encodeToString(CryptoUtils.generateRandomBytes(32), Base64.NO_WRAP)
            val entity = EmployeeEntity(
                id = UUID.randomUUID().toString(),
                employeeCode = code,
                fullName = fullName.trim(),
                fullNameBn = fullNameBn.trim(),
                departmentName = departmentName.trim().ifEmpty { "General" },
                designationTitle = designationTitle.trim().ifEmpty { "Staff" },
                photoUri = if (clearPhoto) null else photoUri,
                joiningDate = joiningDate.ifBlank { LocalDate.now().toString() },
                status = status.name,
                shiftId = shiftId,
                pinHash = null,
                pinSalt = null,
                qrSecretEncrypted = CryptoUtils.encryptString(secretCipher, qrSecretB64),
                pinEnabled = false,
                qrEnabled = false,
                fingerprintEnabled = fingerprintEnabled,
                createdAtUtcMs = now,
                updatedAtUtcMs = now,
                syncStatus = SyncStatus.PENDING_SYNC.name
            )
            db.employeeDao().insert(entity)
            logAudit("ADMIN", actor.id, actor.fullName, "EMPLOYEE_CREATED", "EMPLOYEE", entity.id, "Added employee $code (${entity.fullName})")
            entity
        } else {
            val prev = db.employeeDao().findById(existingId) ?: error("Employee not found.")
            val conflict = db.employeeDao().findByCode(code)
            require(conflict == null || conflict.id == existingId) { "Employee ID $code belongs to another record." }
            val resolvedPhotoUri = when {
                clearPhoto -> null
                photoUri != null -> photoUri
                else -> prev.photoUri
            }
            val updated = prev.copy(
                employeeCode = code,
                fullName = fullName.trim(),
                fullNameBn = fullNameBn.trim(),
                departmentName = departmentName.trim().ifEmpty { "General" },
                designationTitle = designationTitle.trim().ifEmpty { "Staff" },
                photoUri = resolvedPhotoUri,
                joiningDate = joiningDate.ifBlank { prev.joiningDate },
                status = status.name,
                shiftId = shiftId,
                fingerprintEnabled = fingerprintEnabled,
                updatedAtUtcMs = now,
                syncStatus = SyncStatus.PENDING_SYNC.name
            )
            db.employeeDao().update(updated)
            logAudit("ADMIN", actor.id, actor.fullName, "EMPLOYEE_UPDATED", "EMPLOYEE", updated.id, "Updated employee $code (${updated.status})")
            updated
        }
    }

    suspend fun toggleEmployeeActive(actor: AdminUserEntity, employee: EmployeeEntity): Result<Unit> = runCatching {
        authOps.requirePermission(actor, AdminPermission.MANAGE_EMPLOYEES)
        val next = if (employee.status == EmploymentStatus.ACTIVE.name) EmploymentStatus.INACTIVE.name else EmploymentStatus.ACTIVE.name
        db.employeeDao().updateEmploymentStatus(employee.id, next, timeProvider.currentTimeMillis())
        logAudit("ADMIN", actor.id, actor.fullName, "EMPLOYEE_STATUS_CHANGED", "EMPLOYEE", employee.id, "${employee.employeeCode} set to $next")
    }

    suspend fun deleteEmployee(actor: AdminUserEntity, employee: EmployeeEntity): Result<Unit> = runCatching {
        authOps.requirePermission(actor, AdminPermission.MANAGE_EMPLOYEES)
        db.faceEnrollmentDao().purgeAllForEmployee(employee.id)
        db.employeeDao().deleteById(employee.id)
        logAudit("ADMIN", actor.id, actor.fullName, "EMPLOYEE_DELETED", "EMPLOYEE", employee.id, "Deleted employee ${employee.employeeCode} and purged biometric templates")
    }

    suspend fun enrollEmployeeFace(
        actor: AdminUserEntity,
        employee: EmployeeEntity,
        centroidEmbedding: FloatArray,
        modelId: String,
        modelSha256: String,
        sampleCount: Int,
        consistencyScore: Float,
        consentGranted: Boolean
    ): Result<FaceEnrollmentEntity> = biometricOps.enrollEmployeeFace(
        actor, employee, centroidEmbedding, modelId, modelSha256, sampleCount, consistencyScore, consentGranted
    )

    suspend fun enrollEmployeeFaceMultiTemplate(
        actor: AdminUserEntity,
        employee: EmployeeEntity,
        centroidEmbedding: FloatArray,
        poseSamples: List<Pair<FaceTemplatePoseLabel, FloatArray>>,
        modelId: String,
        modelSha256: String,
        consistencyScore: Float,
        consentGranted: Boolean
    ): Result<FaceEnrollmentEntity> = biometricOps.enrollEmployeeFaceMultiTemplate(
        actor, employee, centroidEmbedding, poseSamples, modelId, modelSha256, consistencyScore, consentGranted
    )

    suspend fun maybeAdaptEmployeeTemplate(
        employeeId: String,
        newEmbedding: FloatArray,
        modelSha256: String,
        confidence: Float,
        marginToSecond: Float,
        livenessPassed: Boolean,
        antiSpoofPassed: Boolean
    ): Boolean = biometricOps.maybeAdaptEmployeeTemplate(
        employeeId = employeeId,
        newEmbedding = newEmbedding,
        modelSha256 = modelSha256,
        confidence = confidence,
        marginToSecond = marginToSecond,
        livenessPassed = livenessPassed,
        antiSpoofPassed = antiSpoofPassed
    )

    suspend fun revokeEmployeeFace(actor: AdminUserEntity, employee: EmployeeEntity, reason: String): Result<Unit> =
        biometricOps.revokeEmployeeFace(actor, employee, reason)

    suspend fun loadDecryptedActiveTemplates(): List<EnrolledTemplate> =
        biometricOps.loadDecryptedActiveTemplates()

    suspend fun findDuplicateFaceOwner(
        targetEmployeeId: String,
        probeEmbedding: FloatArray,
        modelSha256: String
    ): DuplicateFaceOwnerConflict? = biometricOps.findDuplicateFaceOwner(targetEmployeeId, probeEmbedding, modelSha256)

    suspend fun enrollEmployeeFingerprint(actor: AdminUserEntity, employee: EmployeeEntity, templateHash: String): Result<EmployeeEntity> =
        biometricOps.enrollEmployeeFingerprint(actor, employee, templateHash)

    suspend fun revokeEmployeeFingerprint(actor: AdminUserEntity, employee: EmployeeEntity): Result<EmployeeEntity> =
        biometricOps.revokeEmployeeFingerprint(actor, employee)

    // endregion

    // region Shifts

    suspend fun saveShift(actor: AdminUserEntity, shift: ShiftEntity): Result<Unit> = runCatching {
        authOps.requirePermission(actor, AdminPermission.MANAGE_SHIFTS)
        require(shift.name.trim().length >= 2) { "Shift name is required." }
        if (shift.isDefault) db.shiftDao().clearDefaultFlag()
        db.shiftDao().upsert(shift.copy(name = shift.name.trim(), nameBn = shift.nameBn.trim()))
        logAudit("ADMIN", actor.id, actor.fullName, "SHIFT_SAVED", "SHIFT", shift.id, "Saved shift '${shift.name}'")
    }

    suspend fun deleteShift(actor: AdminUserEntity, shift: ShiftEntity): Result<Unit> = runCatching {
        authOps.requirePermission(actor, AdminPermission.MANAGE_SHIFTS)
        db.shiftDao().deleteById(shift.id)
        logAudit("ADMIN", actor.id, actor.fullName, "SHIFT_DELETED", "SHIFT", shift.id, "Deleted shift '${shift.name}'")
    }

    // endregion

    // region Attendance Punch Recording (Face & USB Fingerprint)

    suspend fun recordVerifiedFacePunch(
        employeeId: String,
        confidence: Float,
        livenessResult: LivenessResult
    ): PunchSubmissionResult {
        val emp = db.employeeDao().findById(employeeId)
            ?: return PunchSubmissionResult.Rejected("NOT_FOUND", "Employee record unavailable.")
        return submitPunchInternal(emp, VerificationMethod.FACE, livenessResult, confidence, null, null)
    }

    suspend fun verifyAndRecordAutoFingerprintPunch(templateHash: String): PunchSubmissionResult {
        val config = prefsStore.getConfig()
        if (!config.allowFingerprintFallback) {
            return PunchSubmissionResult.Rejected("FINGERPRINT_DISABLED", "Fingerprint verification is disabled by terminal policy.")
        }
        val cleaned = templateHash.trim()
        if (cleaned.isEmpty()) {
            return PunchSubmissionResult.Rejected("FINGERPRINT_MISMATCH", "Empty fingerprint template.")
        }
        val emp = db.employeeDao().findByFingerprintHash(cleaned) ?: run {
            logAudit("SYSTEM", config.terminalId, config.terminalId, "FINGERPRINT_UNMATCHED", "PUNCH", "unknown", "Unmatched USB fingerprint press")
            return PunchSubmissionResult.Rejected("FINGERPRINT_MISMATCH", "Fingerprint not recognized.")
        }
        if (emp.status != EmploymentStatus.ACTIVE.name || !emp.fingerprintEnabled) {
            return PunchSubmissionResult.Rejected("INACTIVE", emp.employeeCode)
        }
        return submitPunchInternal(emp, VerificationMethod.FINGERPRINT, LivenessResult.PASSED, 0.99f, null, null)
    }

    private suspend fun submitPunchInternal(
        employee: EmployeeEntity,
        method: VerificationMethod,
        livenessResult: LivenessResult,
        confidence: Float?,
        approver: AdminUserEntity?,
        approvalReason: String?
    ): PunchSubmissionResult = mutexForEmployee(employee.id).withLock {
        if (employee.status != EmploymentStatus.ACTIVE.name) {
            return PunchSubmissionResult.Rejected("INACTIVE", employee.employeeCode)
        }
        val config: TerminalConfig = prefsStore.getConfig()
        val zone = ClockIntegrityTracker.safeZoneId(config.organizationTimezone)
        val captureMs = timeProvider.currentTimeMillis()
        val driftSeconds = clockIntegrityTracker.evaluateDriftSeconds()
        val driftFlagged = clockIntegrityTracker.isClockDriftSuspicious()

        val shift = employee.shiftId?.let { db.shiftDao().findById(it) } ?: db.shiftDao().findDefault()
        val recent = db.punchEventDao().getRecentForEmployee(employee.id)
        val decision = AttendanceStateMachine.evaluateNextPunch(
            employeeId = employee.id,
            terminalId = config.terminalId,
            captureTimestampUtcMs = captureMs,
            recentPunchesDescending = recent,
            shift = shift,
            policy = AttendancePolicy(
                organizationZoneId = zone,
                duplicateCooldownSeconds = config.duplicateCooldownSeconds,
                duplicateWindowSeconds = config.duplicateWindowSeconds,
                terminalPunchMode = config.terminalPunchMode,
                minInToOutGapMinutes = config.minInToOutGapMinutes,
                firstInLastOutEnabled = config.firstInLastOutEnabled
            )
        )
        when (decision) {
            is PunchDecision.DuplicateRejected -> PunchSubmissionResult.Duplicate(
                employee = employee,
                previousType = decision.previousEventType,
                retryAfterSeconds = decision.retryAfterSeconds,
                reason = decision.reason
            )
            is PunchDecision.Record -> {
                val initialStatus = if (method == VerificationMethod.ADMIN_APPROVAL) {
                    VerificationStatus.ADMIN_APPROVED.name
                } else {
                    VerificationStatus.VERIFIED_OFFLINE.name
                }
                val event = PunchEventEntity(
                    eventUuid = UUID.randomUUID().toString(),
                    idempotencyKey = decision.idempotencyKey,
                    employeeId = employee.id,
                    employeeCodeSnapshot = employee.employeeCode,
                    employeeNameSnapshot = employee.fullName,
                    employeeNameBnSnapshot = employee.fullNameBn,
                    departmentSnapshot = employee.departmentName,
                    employeePhotoUriSnapshot = employee.photoUri,
                    terminalId = config.terminalId,
                    eventType = decision.eventType.name,
                    verificationMethod = method.name,
                    verificationStatus = initialStatus,
                    livenessResult = livenessResult.name,
                    matchConfidence = confidence,
                    captureTimestampUtcMs = captureMs,
                    serverReceivedTimestampUtcMs = null,
                    attendanceDateLocal = decision.attendanceDateLocal.toString(),
                    shiftIdSnapshot = shift?.id,
                    shiftNameSnapshot = shift?.name,
                    isLate = decision.isLate,
                    lateMinutes = decision.lateMinutes,
                    isEarlyLeave = decision.isEarlyLeave,
                    earlyLeaveMinutes = decision.earlyLeaveMinutes,
                    overtimeMinutes = decision.overtimeMinutes,
                    clockDriftFlagged = driftFlagged,
                    clockDriftSeconds = driftSeconds,
                    syncStatus = SyncStatus.PENDING_SYNC.name,
                    approvedByAdminId = approver?.id,
                    approvedByAdminName = approver?.fullName,
                    approvalReason = approvalReason,
                    createdAtUtcMs = captureMs
                )
                if (db.punchEventDao().insertImmutable(event) == -1L) {
                    return PunchSubmissionResult.Duplicate(employee, decision.eventType, config.duplicateCooldownSeconds)
                }
                prunePunchLogsOnly(config)
                if (method == VerificationMethod.ADMIN_APPROVAL && approver != null) {
                    logAudit("ADMIN", approver.id, approver.fullName, "ADMIN_APPROVED_PUNCH", "PUNCH_EVENT", event.eventUuid, "${event.eventType} approved for ${employee.employeeCode}: $approvalReason")
                }
                if (driftFlagged) {
                    logAudit("SYSTEM", config.terminalId, config.terminalId, "CLOCK_DRIFT_FLAGGED", "PUNCH_EVENT", event.eventUuid, "Clock drift of ${driftSeconds}s flagged on punch for ${employee.employeeCode}")
                }
                if (decision.missingPreviousInFlag) {
                    logAudit("SYSTEM", config.terminalId, config.terminalId, "MISSING_IN_FLAGGED", "PUNCH_EVENT", event.eventUuid, "OUT recorded on ${config.terminalPunchMode.name} terminal for ${employee.employeeCode} (${decision.attendanceDateLocal}) with no prior local IN")
                }
                if (decision.replacedPreviousOutUtcMs != null) {
                    val prevIso = Instant.ofEpochMilli(decision.replacedPreviousOutUtcMs).atZone(zone).toLocalTime().withNano(0)
                    val newIso = Instant.ofEpochMilli(captureMs).atZone(zone).toLocalTime().withNano(0)
                    logAudit("SYSTEM", config.terminalId, config.terminalId, "OUT_TIME_UPDATED", "PUNCH_EVENT", event.eventUuid, "Last-OUT updated for ${employee.employeeCode} (${decision.attendanceDateLocal}): $prevIso -> $newIso")
                }
                PunchSubmissionResult.Recorded(event, decision.missingPreviousOutFlag, decision.missingPreviousInFlag, decision.replacedPreviousOutUtcMs)
            }
        }
    }

    // endregion

    // region Auditable Attendance Corrections

    suspend fun requestCorrection(
        actor: AdminUserEntity,
        employee: EmployeeEntity,
        attendanceDateLocal: String,
        requestedEventType: PunchEventType,
        requestedTimestampUtcMs: Long,
        reason: String,
        originalPunchUuid: String? = null
    ): Result<AttendanceCorrectionEntity> = runCatching {
        authOps.requirePermission(actor, AdminPermission.REQUEST_CORRECTION)
        require(reason.trim().length >= 4) { "Provide a clear justification for the correction." }
        val entity = AttendanceCorrectionEntity(
            id = UUID.randomUUID().toString(),
            employeeId = employee.id,
            employeeCode = employee.employeeCode,
            employeeName = employee.fullName,
            originalPunchUuid = originalPunchUuid,
            attendanceDateLocal = attendanceDateLocal,
            requestedEventType = requestedEventType.name,
            requestedTimestampUtcMs = requestedTimestampUtcMs,
            reason = reason.trim(),
            status = CorrectionStatus.PENDING.name,
            requestedByAdminId = actor.id,
            requestedByAdminName = actor.fullName,
            createdAtUtcMs = timeProvider.currentTimeMillis()
        )
        db.correctionDao().insert(entity)
        logAudit("ADMIN", actor.id, actor.fullName, "CORRECTION_REQUESTED", "CORRECTION", entity.id, "Requested ${requestedEventType.name} for ${employee.employeeCode} on $attendanceDateLocal")
        entity
    }

    suspend fun reviewCorrection(
        actor: AdminUserEntity,
        correction: AttendanceCorrectionEntity,
        approve: Boolean,
        reviewNote: String
    ): Result<Unit> = runCatching {
        authOps.requirePermission(actor, AdminPermission.APPROVE_CORRECTION)
        val now = timeProvider.currentTimeMillis()
        val nextStatus = if (approve) CorrectionStatus.APPROVED.name else CorrectionStatus.REJECTED.name
        val updated = db.correctionDao().review(correction.id, nextStatus, actor.id, actor.fullName, reviewNote.trim(), now)
        require(updated == 1) { "Correction was already reviewed." }
        if (approve) {
            val emp = db.employeeDao().findById(correction.employeeId)
            val config = prefsStore.getConfig()
            val adjustmentEvent = PunchEventEntity(
                eventUuid = UUID.randomUUID().toString(),
                idempotencyKey = "corr_${correction.id}",
                employeeId = correction.employeeId,
                employeeCodeSnapshot = emp?.employeeCode ?: correction.employeeCode,
                employeeNameSnapshot = emp?.fullName ?: correction.employeeName,
                employeeNameBnSnapshot = emp?.fullNameBn.orEmpty(),
                departmentSnapshot = emp?.departmentName ?: "General",
                terminalId = config.terminalId,
                eventType = correction.requestedEventType,
                verificationMethod = VerificationMethod.ADMIN_APPROVAL.name,
                verificationStatus = VerificationStatus.ADMIN_APPROVED.name,
                livenessResult = LivenessResult.NOT_APPLICABLE.name,
                captureTimestampUtcMs = correction.requestedTimestampUtcMs,
                attendanceDateLocal = correction.attendanceDateLocal,
                syncStatus = SyncStatus.PENDING_SYNC.name,
                approvedByAdminId = actor.id,
                approvedByAdminName = actor.fullName,
                approvalReason = "Correction approved: ${correction.reason}",
                correctionReferenceId = correction.id,
                createdAtUtcMs = now
            )
            db.punchEventDao().insertImmutable(adjustmentEvent)
            prunePunchLogsOnly(config)
        }
        logAudit("ADMIN", actor.id, actor.fullName, "CORRECTION_$nextStatus", "CORRECTION", correction.id, "${nextStatus.lowercase()} correction for ${correction.employeeCode}")
    }

    // endregion

    // region Maintenance, Backups & Queries

    suspend fun getPunchesBetween(startDate: String, endDate: String): List<PunchEventEntity> =
        db.punchEventDao().getBetweenDates(startDate, endDate)

    suspend fun getAllEmployeesSnapshot(): List<EmployeeEntity> = db.employeeDao().getAll()
    suspend fun getAllShiftsSnapshot(): List<ShiftEntity> = db.shiftDao().getAll()
    suspend fun getAllPunchesForBackup(): List<PunchEventEntity> = db.punchEventDao().getAllForBackup()

    suspend fun purgeExpiredEnrollments(actor: AdminUserEntity): Int {
        authOps.requirePermission(actor, AdminPermission.REVOKE_BIOMETRICS)
        val removed = db.faceEnrollmentDao().purgeExpired(timeProvider.currentTimeMillis())
        logAudit("ADMIN", actor.id, actor.fullName, "RETENTION_PURGE", "FACE_ENROLLMENT", "batch", "Purged $removed expired biometric enrollments")
        return removed
    }

    suspend fun enforceLogRetention(overrideConfig: TerminalConfig? = null): LogRetentionCleanupResult =
        logPruneMutex.withLock {
            val config = overrideConfig ?: prefsStore.getConfig()
            val maxDays = config.logRetentionDays.coerceIn(7, 365)
            val maxCount = config.maxSavedLogs.coerceIn(50, 5000)
            val cutoffMs = timeProvider.currentTimeMillis() - (maxDays.toLong() * 86_400_000L)
            val punchesRemoved = db.punchEventDao().deleteOlderThan(cutoffMs) +
                db.punchEventDao().trimToMaxCount(maxCount)
            val auditRemoved = db.syncAndAuditDao().deleteAuditLogsOlderThan(cutoffMs) +
                db.syncAndAuditDao().trimAuditLogsToMaxCount(maxCount)
            val syncRemoved = db.syncAndAuditDao().deleteSyncLogsOlderThan(cutoffMs) +
                db.syncAndAuditDao().trimSyncLogsToMaxCount(maxCount)
            LogRetentionCleanupResult(
                punchesRemoved = punchesRemoved,
                auditLogsRemoved = auditRemoved,
                syncLogsRemoved = syncRemoved
            )
        }

    suspend fun cleanupLogsNow(actor: AdminUserEntity): LogRetentionCleanupResult {
        authOps.requirePermission(actor, AdminPermission.CONFIGURE_TERMINAL)
        val result = enforceLogRetention()
        val cfg = prefsStore.getConfig()
        logAudit(
            "ADMIN",
            actor.id,
            actor.fullName,
            "LOG_RETENTION_CLEANUP",
            "LOGS",
            "batch",
            "Removed ${result.punchesRemoved} punch, ${result.auditLogsRemoved} audit, ${result.syncLogsRemoved} sync log(s) (max ${cfg.logRetentionDays}d / ${cfg.maxSavedLogs})"
        )
        return result
    }

    private suspend fun prunePunchLogsOnly(config: TerminalConfig) {
        logPruneMutex.withLock {
            val maxDays = config.logRetentionDays.coerceIn(7, 365)
            val maxCount = config.maxSavedLogs.coerceIn(50, 5000)
            val cutoffMs = timeProvider.currentTimeMillis() - (maxDays.toLong() * 86_400_000L)
            db.punchEventDao().deleteOlderThan(cutoffMs)
            db.punchEventDao().trimToMaxCount(maxCount)
        }
    }

    private suspend fun pruneAuditLogsOnly(config: TerminalConfig) {
        logPruneMutex.withLock {
            val maxDays = config.logRetentionDays.coerceIn(7, 365)
            val maxCount = config.maxSavedLogs.coerceIn(50, 5000)
            val cutoffMs = timeProvider.currentTimeMillis() - (maxDays.toLong() * 86_400_000L)
            db.syncAndAuditDao().deleteAuditLogsOlderThan(cutoffMs)
            db.syncAndAuditDao().trimAuditLogsToMaxCount(maxCount)
        }
    }

    suspend fun restoreFromBackup(
        actor: AdminUserEntity,
        shifts: List<ShiftEntity>,
        employees: List<EmployeeEntity>,
        punches: List<PunchEventEntity>
    ): Result<Triple<Int, Int, Int>> = backupOps.restoreFromBackup(actor, shifts, employees, punches)

    suspend fun buildMasterBackupBundle(
        actor: AdminUserEntity,
        tfliteModelAsset: MasterBinaryAsset? = null,
        collectPhotos: (Map<String, String?>) -> List<MasterEmployeePhotoAsset> = { emptyList() }
    ): Result<MasterBackupBundle> = backupOps.buildMasterBackupBundle(actor, tfliteModelAsset, collectPhotos)

    suspend fun restoreMasterBackupBundle(
        actor: AdminUserEntity,
        bundle: MasterBackupBundle,
        mode: MasterRestoreMode,
        restoreSettings: Boolean,
        modelRestored: Boolean = false,
        remappedPhotoUris: Map<String, String> = emptyMap()
    ): Result<MasterRestoreSummary> = backupOps.restoreMasterBackupBundle(actor, bundle, mode, restoreSettings, modelRestored, remappedPhotoUris)

    suspend fun logAudit(
        actorType: String,
        actorId: String,
        actorName: String,
        action: String,
        targetType: String,
        targetId: String,
        summary: String
    ) {
        val cfg = runCatching { prefsStore.getConfig() }.getOrNull()
        val terminalId = cfg?.terminalId ?: "AG-K40-01"
        db.syncAndAuditDao().insertAuditLog(
            AuditLogEntity(
                id = UUID.randomUUID().toString(),
                actorType = actorType,
                actorId = actorId,
                actorName = actorName,
                action = action,
                targetType = targetType,
                targetId = targetId,
                summary = summary,
                terminalId = terminalId,
                timestampUtcMs = Instant.ofEpochMilli(timeProvider.currentTimeMillis()).toEpochMilli()
            )
        )
        if (cfg != null) {
            pruneAuditLogsOnly(cfg)
        }
    }

    // endregion
}
