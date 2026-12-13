package com.example.data.repository

import android.util.Base64
import androidx.room.withTransaction
import com.example.core.biometric.EnrolledTemplate
import com.example.core.biometric.FaceMatcher
import com.example.core.common.ClockIntegrityTracker
import com.example.core.common.TimeProvider
import com.example.core.database.AdminPermission
import com.example.core.database.AdminRole
import com.example.core.database.AdminUserEntity
import com.example.core.database.AttendGateDatabase
import com.example.core.database.AttendanceCorrectionEntity
import com.example.core.database.AuditLogEntity
import com.example.core.database.CorrectionStatus
import com.example.core.database.DepartmentEntity
import com.example.core.database.DesignationEntity
import com.example.core.database.DeviceSyncLogEntity
import com.example.core.database.EmployeeEntity
import com.example.core.database.EmploymentStatus
import com.example.core.database.EnrollmentStatus
import com.example.core.database.FaceEnrollmentEntity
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
import com.example.domain.usecase.attendance.DuplicateReason
import com.example.domain.usecase.attendance.PunchDecision
import com.example.feature.reports.MasterBackupBundle
import com.example.feature.reports.MasterBinaryAsset
import com.example.feature.reports.MasterEmployeeBackup
import com.example.feature.reports.MasterEmployeePhotoAsset
import com.example.feature.reports.MasterFaceEnrollmentBackup
import com.example.feature.reports.MasterRestoreMode
import com.example.feature.reports.MasterRestoreSummary
import com.example.feature.reports.TerminalConfigBackup
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

sealed interface AdminAuthResult {
    data class Success(val admin: AdminUserEntity) : AdminAuthResult
    data class Invalid(val remainingAttempts: Int) : AdminAuthResult
    data class Locked(val retryAfterSeconds: Int) : AdminAuthResult
}

sealed interface PunchSubmissionResult {
    data class Recorded(
        val event: PunchEventEntity,
        val missingPreviousOut: Boolean,
        val missingPreviousIn: Boolean = false,
        val replacedPreviousOutUtcMs: Long? = null
    ) : PunchSubmissionResult
    data class Duplicate(
        val employee: EmployeeEntity,
        val previousType: PunchEventType,
        val retryAfterSeconds: Int?,
        val reason: DuplicateReason = DuplicateReason.COOLDOWN
    ) : PunchSubmissionResult
    data class Rejected(val reasonCode: String, val message: String) : PunchSubmissionResult
}

data class DuplicateFaceOwnerConflict(
    val employeeId: String,
    val employeeCode: String,
    val employeeName: String,
    val similarity: Float
)

class DuplicateBiometricEnrollmentException(
    val conflict: DuplicateFaceOwnerConflict
) : IllegalStateException(
    "This face is already enrolled under ${conflict.employeeName} (${conflict.employeeCode}) with ${(conflict.similarity * 100).toInt()}% match."
)

class AttendanceRepository(
    private val db: AttendGateDatabase,
    private val secretCipher: SecretCipher,
    private val prefsStore: TerminalPreferencesStore,
    private val timeProvider: TimeProvider,
    private val clockIntegrityTracker: ClockIntegrityTracker,
    private val pinRateLimiter: PinRateLimiter
) {
    private val employeeLocks = ConcurrentHashMap<String, Mutex>()

    private fun mutexForEmployee(employeeId: String): Mutex =
        employeeLocks.getOrPut(employeeId) { Mutex() }

    val activeAdminCountFlow: Flow<Int> = db.adminUserDao().observeActiveCount()
    val allAdminsFlow: Flow<List<AdminUserEntity>> = db.adminUserDao().observeAll()
    val allEmployeesFlow: Flow<List<EmployeeEntity>> = db.employeeDao().observeAll()
    val activeEmployeesFlow: Flow<List<EmployeeEntity>> = db.employeeDao().observeActive()
    val activeEnrollmentsFlow: Flow<List<FaceEnrollmentEntity>> = db.faceEnrollmentDao().observeAllActive()
    val allShiftsFlow: Flow<List<ShiftEntity>> = db.shiftDao().observeAll()
    val recentPunchesFlow: Flow<List<PunchEventEntity>> = db.punchEventDao().observeRecent(250)
    val latestPunchFlow: Flow<PunchEventEntity?> = db.punchEventDao().observeLatest()
    val correctionsFlow: Flow<List<AttendanceCorrectionEntity>> = db.correctionDao().observeAll()
    val pendingCorrectionCountFlow: Flow<Int> = db.correctionDao().observePendingCount()
    val auditLogsFlow = db.syncAndAuditDao().observeAuditLogs()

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
    ): Result<AdminUserEntity> = runCatching {
        require(db.adminUserDao().getActiveCount() == 0) { "An administrator account already exists." }
        require(fullName.trim().length >= 2) { "Enter a valid administrator name." }
        require(username.trim().length >= 3) { "Username must be at least 3 characters." }
        require(pin.length in 6..12 && pin.all { it.isDigit() }) { "Admin PIN must be 6–12 digits." }

        val hashed = CryptoUtils.hashPin(pin)
        val now = timeProvider.currentTimeMillis()
        val admin = AdminUserEntity(
            id = UUID.randomUUID().toString(),
            username = username.trim().lowercase(),
            fullName = fullName.trim(),
            role = AdminRole.SUPER_ADMIN.name,
            pinHash = hashed.hashBase64,
            pinSalt = hashed.saltBase64,
            linkedEmployeeCode = linkedEmployeeCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() },
            isActive = true,
            createdAtUtcMs = now,
            lastLoginUtcMs = now
        )
        db.adminUserDao().insert(admin)
        logAudit(
            actorType = "ADMIN",
            actorId = admin.id,
            actorName = admin.fullName,
            action = "ADMIN_BOOTSTRAP",
            targetType = "ADMIN_USER",
            targetId = admin.id,
            summary = "Initial SUPER_ADMIN account '${admin.username}' provisioned"
        )
        admin
    }

    suspend fun authenticateAdmin(username: String, pin: String): AdminAuthResult {
        val now = timeProvider.currentTimeMillis()
        val key = "admin:${username.trim().lowercase()}"
        val locked = pinRateLimiter.remainingLockoutSeconds(key, now)
        if (locked > 0) return AdminAuthResult.Locked(locked)

        val admin = db.adminUserDao().findActiveByUsername(username.trim())
        if (admin == null || !CryptoUtils.verifyPin(pin, admin.pinHash, admin.pinSalt)) {
            val (remaining, lockSec) = pinRateLimiter.recordFailure(key, now)
            logAudit(
                actorType = "SYSTEM",
                actorId = "auth",
                actorName = username.trim().ifEmpty { "unknown" },
                action = "ADMIN_LOGIN_FAILED",
                targetType = "ADMIN_USER",
                targetId = admin?.id ?: "none",
                summary = if (lockSec > 0) "Admin account locked for ${lockSec}s after failed PIN attempts"
                else "Failed admin PIN attempt"
            )
            return if (lockSec > 0) AdminAuthResult.Locked(lockSec) else AdminAuthResult.Invalid(remaining)
        }
        pinRateLimiter.recordSuccess(key)
        db.adminUserDao().updateLastLogin(admin.id, now)
        logAudit(
            actorType = "ADMIN",
            actorId = admin.id,
            actorName = admin.fullName,
            action = "ADMIN_LOGIN_SUCCESS",
            targetType = "ADMIN_USER",
            targetId = admin.id,
            summary = "Administrator authenticated (${admin.role})"
        )
        return AdminAuthResult.Success(admin)
    }

    suspend fun createAdditionalAdmin(
        actor: AdminUserEntity,
        fullName: String,
        username: String,
        pin: String,
        role: AdminRole,
        linkedEmployeeCode: String?
    ): Result<AdminUserEntity> = runCatching {
        requirePermission(actor, AdminPermission.MANAGE_ADMINS)
        require(fullName.trim().length >= 2) { "Name is required." }
        require(username.trim().length >= 3) { "Username must be at least 3 characters." }
        require(pin.length in 6..12 && pin.all { it.isDigit() }) { "PIN must be 6–12 digits." }
        val hashed = CryptoUtils.hashPin(pin)
        val admin = AdminUserEntity(
            id = UUID.randomUUID().toString(),
            username = username.trim().lowercase(),
            fullName = fullName.trim(),
            role = role.name,
            pinHash = hashed.hashBase64,
            pinSalt = hashed.saltBase64,
            linkedEmployeeCode = linkedEmployeeCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() },
            isActive = true,
            createdAtUtcMs = timeProvider.currentTimeMillis()
        )
        db.adminUserDao().insert(admin)
        logAudit("ADMIN", actor.id, actor.fullName, "ADMIN_CREATED", "ADMIN_USER", admin.id, "Created ${role.name} '${admin.username}'")
        admin
    }

    fun hasPermission(admin: AdminUserEntity, permission: AdminPermission): Boolean {
        val role = runCatching { AdminRole.valueOf(admin.role) }.getOrDefault(AdminRole.AUDITOR)
        return admin.isActive && role.hasPermission(permission)
    }

    private fun requirePermission(admin: AdminUserEntity, permission: AdminPermission) {
        if (!hasPermission(admin, permission)) {
            throw SecurityException("Permission denied: requires ${permission.name}")
        }
    }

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
        requirePermission(actor, AdminPermission.MANAGE_EMPLOYEES)
        val code = employeeCode.trim().uppercase()
        require(code.length in 2..24) { "Employee ID must be 2–24 characters." }
        require(fullName.trim().length >= 2) { "Full name is required." }
        val now = timeProvider.currentTimeMillis()
        if (existingId == null) {
            require(db.employeeDao().findByCode(code) == null) { "Employee ID $code already exists." }
            val rawQrSecret = CryptoUtils.generateRandomBytes(32)
            val qrSecretB64 = Base64.encodeToString(rawQrSecret, Base64.NO_WRAP)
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
        requirePermission(actor, AdminPermission.MANAGE_EMPLOYEES)
        val next = if (employee.status == EmploymentStatus.ACTIVE.name) {
            EmploymentStatus.INACTIVE.name
        } else {
            EmploymentStatus.ACTIVE.name
        }
        db.employeeDao().updateEmploymentStatus(employee.id, next, timeProvider.currentTimeMillis())
        logAudit("ADMIN", actor.id, actor.fullName, "EMPLOYEE_STATUS_CHANGED", "EMPLOYEE", employee.id, "${employee.employeeCode} set to $next")
    }

    suspend fun deleteEmployee(actor: AdminUserEntity, employee: EmployeeEntity): Result<Unit> = runCatching {
        requirePermission(actor, AdminPermission.MANAGE_EMPLOYEES)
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
    ): Result<FaceEnrollmentEntity> = runCatching {
        requirePermission(actor, AdminPermission.ENROLL_BIOMETRICS)
        require(consentGranted) { "Explicit biometric consent is required before enrollment." }
        if (!actor.linkedEmployeeCode.isNullOrBlank() &&
            actor.linkedEmployeeCode.equals(employee.employeeCode, ignoreCase = true)
        ) {
            throw SecurityException("Self-enrollment is prohibited. Another authorized administrator must enroll your biometrics.")
        }
        val config = prefsStore.getConfig()
        val existingConflict = findDuplicateFaceOwner(
            targetEmployeeId = employee.id,
            probeEmbedding = centroidEmbedding,
            modelSha256 = modelSha256
        )
        if (existingConflict != null) {
            logAudit(
                actorType = "ADMIN",
                actorId = actor.id,
                actorName = actor.fullName,
                action = "FACE_ENROLL_BLOCKED_DUPLICATE",
                targetType = "EMPLOYEE",
                targetId = employee.id,
                summary = "Blocked duplicate enrollment for ${employee.employeeCode}: matches ${existingConflict.employeeCode} (${(existingConflict.similarity * 100).toInt()}%)"
            )
            throw DuplicateBiometricEnrollmentException(existingConflict)
        }

        val now = timeProvider.currentTimeMillis()
        val rawBytes = CryptoUtils.floatArrayToBytes(centroidEmbedding)
        val encrypted = secretCipher.encrypt(rawBytes)
        rawBytes.fill(0)

        db.faceEnrollmentDao().supersedeActiveForEmployee(employee.id, actor.id, now)
        val retentionMs = config.biometricRetentionDays.toLong() * 86_400_000L
        val record = FaceEnrollmentEntity(
            id = UUID.randomUUID().toString(),
            employeeId = employee.id,
            encryptedEmbedding = encrypted.ciphertext,
            embeddingIv = encrypted.iv,
            embeddingDim = centroidEmbedding.size,
            modelId = modelId,
            modelSha256 = modelSha256,
            sampleCount = sampleCount,
            consistencyScore = consistencyScore,
            status = EnrollmentStatus.ACTIVE.name,
            consentGranted = true,
            consentTimestampUtcMs = now,
            enrolledByAdminId = actor.id,
            enrolledByAdminName = actor.fullName,
            createdAtUtcMs = now,
            expiresAtUtcMs = now + retentionMs
        )
        db.faceEnrollmentDao().insert(record)
        logAudit(
            actorType = "ADMIN",
            actorId = actor.id,
            actorName = actor.fullName,
            action = "FACE_ENROLLED",
            targetType = "FACE_ENROLLMENT",
            targetId = record.id,
            summary = "Enrolled ${employee.employeeCode} ($sampleCount samples, dim=${centroidEmbedding.size}, model=$modelId)"
        )
        record
    }

    suspend fun revokeEmployeeFace(
        actor: AdminUserEntity,
        employee: EmployeeEntity,
        reason: String
    ): Result<Unit> = runCatching {
        requirePermission(actor, AdminPermission.REVOKE_BIOMETRICS)
        val now = timeProvider.currentTimeMillis()
        val cleanReason = reason.trim().ifEmpty { "Revoked by administrator" }
        db.faceEnrollmentDao().revokeActiveForEmployee(employee.id, actor.id, now, cleanReason)
        logAudit("ADMIN", actor.id, actor.fullName, "FACE_REVOKED", "EMPLOYEE", employee.id, "Revoked biometric template for ${employee.employeeCode}: $cleanReason")
    }

    suspend fun loadDecryptedActiveTemplates(): List<EnrolledTemplate> {
        val activeEmployees = db.employeeDao().getAll()
            .filter { it.status == EmploymentStatus.ACTIVE.name }
            .associateBy { it.id }
        val enrollments = db.faceEnrollmentDao().getAllActive()
        val now = timeProvider.currentTimeMillis()
        return enrollments.mapNotNull { record ->
            if (record.expiresAtUtcMs != null && record.expiresAtUtcMs < now) return@mapNotNull null
            val emp = activeEmployees[record.employeeId] ?: return@mapNotNull null
            runCatching {
                val plain = secretCipher.decrypt(record.encryptedEmbedding, record.embeddingIv)
                val floats = CryptoUtils.bytesToFloatArray(plain)
                plain.fill(0)
                EnrolledTemplate(
                    enrollmentId = record.id,
                    employeeId = emp.id,
                    employeeCode = emp.employeeCode,
                    embedding = floats,
                    modelSha256 = record.modelSha256
                )
            }.getOrNull()
        }
    }

    suspend fun findDuplicateFaceOwner(
        targetEmployeeId: String,
        probeEmbedding: FloatArray,
        modelSha256: String
    ): DuplicateFaceOwnerConflict? {
        val config = prefsStore.getConfig()
        val templates = loadDecryptedActiveTemplates()
        val match = FaceMatcher.findDuplicateIdentity(
            probe = probeEmbedding,
            probeModelSha256 = modelSha256,
            targetEmployeeId = targetEmployeeId,
            existingTemplates = templates,
            threshold = config.matchThreshold.coerceIn(0.50f, 0.85f)
        ) ?: return null
        val owner = db.employeeDao().findById(match.employeeId)
        val ownerName = owner?.fullName?.takeIf { it.isNotBlank() } ?: match.employeeCode
        return DuplicateFaceOwnerConflict(
            employeeId = match.employeeId,
            employeeCode = match.employeeCode,
            employeeName = ownerName,
            similarity = match.similarity
        )
    }

    // endregion

    // region Shifts

    suspend fun saveShift(actor: AdminUserEntity, shift: ShiftEntity): Result<Unit> = runCatching {
        requirePermission(actor, AdminPermission.MANAGE_SHIFTS)
        require(shift.name.trim().length >= 2) { "Shift name is required." }
        if (shift.isDefault) {
            db.shiftDao().clearDefaultFlag()
        }
        db.shiftDao().upsert(shift.copy(name = shift.name.trim(), nameBn = shift.nameBn.trim()))
        logAudit("ADMIN", actor.id, actor.fullName, "SHIFT_SAVED", "SHIFT", shift.id, "Saved shift '${shift.name}'")
    }

    suspend fun deleteShift(actor: AdminUserEntity, shift: ShiftEntity): Result<Unit> = runCatching {
        requirePermission(actor, AdminPermission.MANAGE_SHIFTS)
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
        return submitPunchInternal(
            employee = emp,
            method = VerificationMethod.FACE,
            livenessResult = livenessResult,
            confidence = confidence,
            approver = null,
            approvalReason = null
        )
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
        val emp = db.employeeDao().findByFingerprintHash(cleaned)
            ?: run {
                logAudit("SYSTEM", config.terminalId, config.terminalId, "FINGERPRINT_UNMATCHED", "PUNCH", "unknown", "Unmatched USB fingerprint press")
                return PunchSubmissionResult.Rejected("FINGERPRINT_MISMATCH", "Fingerprint not recognized.")
            }
        if (emp.status != EmploymentStatus.ACTIVE.name || !emp.fingerprintEnabled) {
            return PunchSubmissionResult.Rejected("INACTIVE", "Fingerprint verification is disabled for ${emp.employeeCode}.")
        }
        return submitPunchInternal(
            employee = emp,
            method = VerificationMethod.FINGERPRINT,
            livenessResult = LivenessResult.PASSED,
            confidence = 0.99f,
            approver = null,
            approvalReason = null
        )
    }

    suspend fun enrollEmployeeFingerprint(
        actor: AdminUserEntity,
        employee: EmployeeEntity,
        templateHash: String
    ): Result<EmployeeEntity> = runCatching {
        requirePermission(actor, AdminPermission.ENROLL_BIOMETRICS)
        val cleaned = templateHash.trim()
        require(cleaned.isNotEmpty()) { "Valid fingerprint template is required." }
        val existingOwner = db.employeeDao().findByFingerprintHash(cleaned)
        if (existingOwner != null && existingOwner.id != employee.id) {
            error("This fingerprint template is already enrolled under ${existingOwner.fullName} (${existingOwner.employeeCode}).")
        }
        val now = timeProvider.currentTimeMillis()
        val updated = employee.copy(
            fingerprintTemplateHash = cleaned,
            fingerprintEnabled = true,
            updatedAtUtcMs = now,
            syncStatus = SyncStatus.PENDING_SYNC.name
        )
        db.employeeDao().update(updated)
        logAudit("ADMIN", actor.id, actor.fullName, "FINGERPRINT_ENROLLED", "EMPLOYEE", employee.id, "Enrolled fingerprint for ${employee.employeeCode}")
        updated
    }

    suspend fun revokeEmployeeFingerprint(
        actor: AdminUserEntity,
        employee: EmployeeEntity
    ): Result<EmployeeEntity> = runCatching {
        requirePermission(actor, AdminPermission.REVOKE_BIOMETRICS)
        val now = timeProvider.currentTimeMillis()
        val updated = employee.copy(
            fingerprintTemplateHash = null,
            updatedAtUtcMs = now,
            syncStatus = SyncStatus.PENDING_SYNC.name
        )
        db.employeeDao().update(updated)
        logAudit("ADMIN", actor.id, actor.fullName, "FINGERPRINT_REVOKED", "EMPLOYEE", employee.id, "Removed enrolled fingerprint for ${employee.employeeCode}")
        updated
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
            return PunchSubmissionResult.Rejected("INACTIVE", "Employee account is ${employee.status}.")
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
            is PunchDecision.DuplicateRejected -> {
                PunchSubmissionResult.Duplicate(
                    employee = employee,
                    previousType = decision.previousEventType,
                    retryAfterSeconds = decision.retryAfterSeconds,
                    reason = decision.reason
                )
            }
            is PunchDecision.Record -> {
                // 100% local Room database truth: punches are stored as VERIFIED_OFFLINE (or ADMIN_APPROVED).
                val initialVerificationStatus = if (method == VerificationMethod.ADMIN_APPROVAL) {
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
                    verificationStatus = initialVerificationStatus,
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
                val rowId = db.punchEventDao().insertImmutable(event)
                if (rowId == -1L) {
                    return PunchSubmissionResult.Duplicate(
                        employee = employee,
                        previousType = decision.eventType,
                        retryAfterSeconds = config.duplicateCooldownSeconds
                    )
                }
                if (method == VerificationMethod.ADMIN_APPROVAL && approver != null) {
                    logAudit(
                        actorType = "ADMIN",
                        actorId = approver.id,
                        actorName = approver.fullName,
                        action = "ADMIN_APPROVED_PUNCH",
                        targetType = "PUNCH_EVENT",
                        targetId = event.eventUuid,
                        summary = "${event.eventType} approved for ${employee.employeeCode}: $approvalReason"
                    )
                }
                if (driftFlagged) {
                    logAudit(
                        actorType = "SYSTEM",
                        actorId = config.terminalId,
                        actorName = config.terminalId,
                        action = "CLOCK_DRIFT_FLAGGED",
                        targetType = "PUNCH_EVENT",
                        targetId = event.eventUuid,
                        summary = "Clock drift of ${driftSeconds}s flagged on punch for ${employee.employeeCode}"
                    )
                }
                if (decision.missingPreviousInFlag) {
                    logAudit(
                        actorType = "SYSTEM",
                        actorId = config.terminalId,
                        actorName = config.terminalId,
                        action = "MISSING_IN_FLAGGED",
                        targetType = "PUNCH_EVENT",
                        targetId = event.eventUuid,
                        summary = "OUT recorded on ${config.terminalPunchMode.name} terminal for ${employee.employeeCode} (${decision.attendanceDateLocal}) with no prior local IN"
                    )
                }
                if (decision.replacedPreviousOutUtcMs != null) {
                    val prevIso = java.time.Instant.ofEpochMilli(decision.replacedPreviousOutUtcMs).atZone(zone).toLocalTime().withNano(0)
                    val newIso = java.time.Instant.ofEpochMilli(captureMs).atZone(zone).toLocalTime().withNano(0)
                    logAudit(
                        actorType = "SYSTEM",
                        actorId = config.terminalId,
                        actorName = config.terminalId,
                        action = "OUT_TIME_UPDATED",
                        targetType = "PUNCH_EVENT",
                        targetId = event.eventUuid,
                        summary = "Last-OUT updated for ${employee.employeeCode} (${decision.attendanceDateLocal}): $prevIso -> $newIso"
                    )
                }
                PunchSubmissionResult.Recorded(
                    event = event,
                    missingPreviousOut = decision.missingPreviousOutFlag,
                    missingPreviousIn = decision.missingPreviousInFlag,
                    replacedPreviousOutUtcMs = decision.replacedPreviousOutUtcMs
                )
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
        requirePermission(actor, AdminPermission.REQUEST_CORRECTION)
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
        requirePermission(actor, AdminPermission.APPROVE_CORRECTION)
        val now = timeProvider.currentTimeMillis()
        val nextStatus = if (approve) CorrectionStatus.APPROVED.name else CorrectionStatus.REJECTED.name
        val updated = db.correctionDao().review(
            id = correction.id,
            status = nextStatus,
            adminId = actor.id,
            adminName = actor.fullName,
            note = reviewNote.trim(),
            reviewedAt = now
        )
        require(updated == 1) { "Correction was already reviewed." }
        if (approve) {
            val emp = db.employeeDao().findById(correction.employeeId)
            val config = prefsStore.getConfig()
            // Raw historical punches stay immutable; append a new adjustment event referencing the correction.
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
        }
        logAudit("ADMIN", actor.id, actor.fullName, "CORRECTION_$nextStatus", "CORRECTION", correction.id, "${nextStatus.lowercase()} correction for ${correction.employeeCode}")
    }

    // endregion

    // region Maintenance & Queries

    suspend fun getPunchesBetween(startDate: String, endDate: String): List<PunchEventEntity> =
        db.punchEventDao().getBetweenDates(startDate, endDate)

    suspend fun getAllEmployeesSnapshot(): List<EmployeeEntity> = db.employeeDao().getAll()

    suspend fun getAllShiftsSnapshot(): List<ShiftEntity> = db.shiftDao().getAll()

    suspend fun getAllPunchesForBackup(): List<PunchEventEntity> = db.punchEventDao().getAllForBackup()

    suspend fun purgeExpiredEnrollments(actor: AdminUserEntity): Int {
        requirePermission(actor, AdminPermission.REVOKE_BIOMETRICS)
        val removed = db.faceEnrollmentDao().purgeExpired(timeProvider.currentTimeMillis())
        logAudit("ADMIN", actor.id, actor.fullName, "RETENTION_PURGE", "FACE_ENROLLMENT", "batch", "Purged $removed expired biometric enrollments")
        return removed
    }

    suspend fun restoreFromBackup(
        actor: AdminUserEntity,
        shifts: List<ShiftEntity>,
        employees: List<EmployeeEntity>,
        punches: List<PunchEventEntity>
    ): Result<Triple<Int, Int, Int>> = runCatching {
        requirePermission(actor, AdminPermission.BACKUP_RESTORE)
        var sCount = 0
        for (s in shifts) {
            db.shiftDao().upsert(s)
            sCount++
        }
        var eCount = 0
        for (e in employees) {
            if (db.employeeDao().findById(e.id) == null && db.employeeDao().findByCode(e.employeeCode) == null) {
                val qrSecret = CryptoUtils.encryptString(
                    secretCipher,
                    Base64.encodeToString(CryptoUtils.generateRandomBytes(32), Base64.NO_WRAP)
                )
                db.employeeDao().insert(e.copy(qrSecretEncrypted = qrSecret, pinHash = null, pinSalt = null))
                eCount++
            }
        }
        var pCount = 0
        for (p in punches) {
            if (db.punchEventDao().insertImmutable(p) != -1L) {
                pCount++
            }
        }
        logAudit(
            "ADMIN", actor.id, actor.fullName, "BACKUP_RESTORED", "DATABASE", "local",
            "Restored $sCount shifts, $eCount new employees, $pCount immutable punches (biometric templates & PIN hashes excluded from portable backup)"
        )
        Triple(sCount, eCount, pCount)
    }

    suspend fun buildMasterBackupBundle(
        actor: AdminUserEntity,
        tfliteModelAsset: MasterBinaryAsset? = null,
        collectPhotos: (Map<String, String?>) -> List<MasterEmployeePhotoAsset> = { emptyList() }
    ): Result<MasterBackupBundle> = runCatching {
        requirePermission(actor, AdminPermission.BACKUP_RESTORE)
        val departments = db.catalogDao().getAllDepartments()
        val designations = db.catalogDao().getAllDesignations()
        val shifts = db.shiftDao().getAll()
        val rawEmployees = db.employeeDao().getAll()
        val rawEnrollments = db.faceEnrollmentDao().getAll()
        val admins = db.adminUserDao().getAll()
        val punches = db.punchEventDao().getAllForBackup()
        val corrections = db.correctionDao().getAll()
        val syncLogs = db.syncAndAuditDao().getAllSyncLogs()
        val auditLogs = db.syncAndAuditDao().getAllAuditLogs()
        val config = prefsStore.getConfig()

        val portableEmployees = rawEmployees.map { emp ->
            val qrPlain = CryptoUtils.decryptString(secretCipher, emp.qrSecretEncrypted).orEmpty()
            MasterEmployeeBackup(
                id = emp.id,
                employeeCode = emp.employeeCode,
                fullName = emp.fullName,
                fullNameBn = emp.fullNameBn,
                departmentName = emp.departmentName,
                departmentNameBn = emp.departmentNameBn,
                designationTitle = emp.designationTitle,
                designationTitleBn = emp.designationTitleBn,
                photoUri = emp.photoUri,
                joiningDate = emp.joiningDate,
                status = emp.status,
                shiftId = emp.shiftId,
                pinHash = emp.pinHash,
                pinSalt = emp.pinSalt,
                qrSecretPlainB64 = qrPlain,
                fingerprintTemplateHash = emp.fingerprintTemplateHash,
                pinEnabled = emp.pinEnabled,
                qrEnabled = emp.qrEnabled,
                fingerprintEnabled = emp.fingerprintEnabled,
                createdAtUtcMs = emp.createdAtUtcMs,
                updatedAtUtcMs = emp.updatedAtUtcMs,
                syncStatus = emp.syncStatus
            )
        }

        val portableFaces = rawEnrollments.mapNotNull { face ->
            val plainBytes = runCatching {
                secretCipher.decrypt(face.encryptedEmbedding, face.embeddingIv)
            }.getOrNull() ?: return@mapNotNull null
            MasterFaceEnrollmentBackup(
                id = face.id,
                employeeId = face.employeeId,
                embeddingBytesB64 = Base64.encodeToString(plainBytes, Base64.NO_WRAP),
                embeddingDim = face.embeddingDim,
                modelId = face.modelId,
                modelSha256 = face.modelSha256,
                sampleCount = face.sampleCount,
                consistencyScore = face.consistencyScore,
                status = face.status,
                consentGranted = face.consentGranted,
                consentTimestampUtcMs = face.consentTimestampUtcMs,
                enrolledByAdminId = face.enrolledByAdminId,
                enrolledByAdminName = face.enrolledByAdminName,
                revokedByAdminId = face.revokedByAdminId,
                revokedAtUtcMs = face.revokedAtUtcMs,
                revocationReason = face.revocationReason,
                createdAtUtcMs = face.createdAtUtcMs,
                expiresAtUtcMs = face.expiresAtUtcMs,
                syncStatus = face.syncStatus
            )
        }

        val photoAssets = collectPhotos(rawEmployees.associate { it.id to it.photoUri })

        MasterBackupBundle(
            departments = departments,
            designations = designations,
            shifts = shifts,
            employees = portableEmployees,
            faceEnrollments = portableFaces,
            adminUsers = admins,
            punchEvents = punches,
            attendanceCorrections = corrections,
            deviceSyncLogs = syncLogs,
            auditLogs = auditLogs,
            terminalConfig = TerminalConfigBackup.from(config),
            tfliteModel = tfliteModelAsset,
            employeePhotos = photoAssets
        )
    }

    suspend fun restoreMasterBackupBundle(
        actor: AdminUserEntity,
        bundle: MasterBackupBundle,
        mode: MasterRestoreMode,
        restoreSettings: Boolean,
        modelRestored: Boolean = false,
        remappedPhotoUris: Map<String, String> = emptyMap()
    ): Result<MasterRestoreSummary> = runCatching {
        requirePermission(actor, AdminPermission.BACKUP_RESTORE)

        fun encryptQrForDevice(plainB64: String): String {
            val secret = plainB64.takeIf { it.isNotBlank() }
                ?: Base64.encodeToString(CryptoUtils.generateRandomBytes(32), Base64.NO_WRAP)
            return CryptoUtils.encryptString(secretCipher, secret)
        }

        fun decryptAndReencryptFace(
            record: MasterFaceEnrollmentBackup,
            targetEmployeeId: String
        ): FaceEnrollmentEntity? {
            val rawBytes = runCatching {
                Base64.decode(record.embeddingBytesB64, Base64.NO_WRAP)
            }.getOrNull() ?: return null
            if (rawBytes.isEmpty() || rawBytes.size % 4 != 0) return null
            val encrypted = secretCipher.encrypt(rawBytes)
            return FaceEnrollmentEntity(
                id = record.id,
                employeeId = targetEmployeeId,
                encryptedEmbedding = encrypted.ciphertext,
                embeddingIv = encrypted.iv,
                embeddingDim = record.embeddingDim,
                modelId = record.modelId,
                modelSha256 = record.modelSha256,
                sampleCount = record.sampleCount,
                consistencyScore = record.consistencyScore,
                status = record.status,
                consentGranted = record.consentGranted,
                consentTimestampUtcMs = record.consentTimestampUtcMs,
                enrolledByAdminId = record.enrolledByAdminId,
                enrolledByAdminName = record.enrolledByAdminName,
                revokedByAdminId = record.revokedByAdminId,
                revokedAtUtcMs = record.revokedAtUtcMs,
                revocationReason = record.revocationReason,
                createdAtUtcMs = record.createdAtUtcMs,
                expiresAtUtcMs = record.expiresAtUtcMs,
                syncStatus = record.syncStatus
            )
        }

        var shiftsCount = 0
        var employeesCount = 0
        var facesCount = 0
        var punchesCount = 0
        var adminsCount = 0
        var correctionsCount = 0

        db.withTransaction {
            when (mode) {
                MasterRestoreMode.REPLACE_ALL -> {
                    db.faceEnrollmentDao().deleteAll()
                    db.punchEventDao().deleteAll()
                    db.correctionDao().deleteAll()
                    db.syncAndAuditDao().deleteAllSyncLogs()
                    db.syncAndAuditDao().deleteAllAuditLogs()
                    db.employeeDao().deleteAll()
                    db.shiftDao().deleteAll()
                    db.catalogDao().deleteAllDepartments()
                    db.catalogDao().deleteAllDesignations()
                    db.adminUserDao().deleteAll()

                    if (bundle.departments.isNotEmpty()) {
                        db.catalogDao().upsertAllDepartments(bundle.departments)
                    }
                    if (bundle.designations.isNotEmpty()) {
                        db.catalogDao().upsertAllDesignations(bundle.designations)
                    }
                    if (bundle.shifts.isNotEmpty()) {
                        db.shiftDao().upsertAll(bundle.shifts)
                        shiftsCount = bundle.shifts.size
                    }
                    val validShiftIds = bundle.shifts.map { it.id }.toSet()

                    val adminsToInsert = if (bundle.adminUsers.any { it.isActive }) {
                        bundle.adminUsers
                    } else {
                        listOf(actor)
                    }
                    db.adminUserDao().upsertAll(adminsToInsert)
                    adminsCount = adminsToInsert.size

                    val employeesToInsert = bundle.employees.map { b ->
                        EmployeeEntity(
                            id = b.id,
                            employeeCode = b.employeeCode,
                            fullName = b.fullName,
                            fullNameBn = b.fullNameBn,
                            departmentName = b.departmentName,
                            departmentNameBn = b.departmentNameBn,
                            designationTitle = b.designationTitle,
                            designationTitleBn = b.designationTitleBn,
                            photoUri = remappedPhotoUris[b.id] ?: b.photoUri,
                            joiningDate = b.joiningDate,
                            status = b.status,
                            shiftId = b.shiftId?.takeIf { it in validShiftIds },
                            pinHash = b.pinHash,
                            pinSalt = b.pinSalt,
                            qrSecretEncrypted = encryptQrForDevice(b.qrSecretPlainB64),
                            fingerprintTemplateHash = b.fingerprintTemplateHash,
                            pinEnabled = b.pinEnabled,
                            qrEnabled = b.qrEnabled,
                            fingerprintEnabled = b.fingerprintEnabled,
                            createdAtUtcMs = b.createdAtUtcMs,
                            updatedAtUtcMs = b.updatedAtUtcMs,
                            syncStatus = b.syncStatus
                        )
                    }
                    if (employeesToInsert.isNotEmpty()) {
                        db.employeeDao().upsertAll(employeesToInsert)
                        employeesCount = employeesToInsert.size
                    }
                    val validEmployeeIds = employeesToInsert.map { it.id }.toSet()

                    val facesToInsert = bundle.faceEnrollments
                        .filter { it.employeeId in validEmployeeIds }
                        .mapNotNull { decryptAndReencryptFace(it, it.employeeId) }
                    if (facesToInsert.isNotEmpty()) {
                        db.faceEnrollmentDao().upsertAll(facesToInsert)
                        facesCount = facesToInsert.size
                    }

                    if (bundle.punchEvents.isNotEmpty()) {
                        val rowIds = db.punchEventDao().insertImmutableAll(bundle.punchEvents)
                        punchesCount = rowIds.count { it != -1L }
                    }
                    if (bundle.attendanceCorrections.isNotEmpty()) {
                        db.correctionDao().upsertAll(bundle.attendanceCorrections)
                        correctionsCount = bundle.attendanceCorrections.size
                    }
                    if (bundle.deviceSyncLogs.isNotEmpty()) {
                        db.syncAndAuditDao().upsertAllSyncLogs(bundle.deviceSyncLogs)
                    }
                    if (bundle.auditLogs.isNotEmpty()) {
                        db.syncAndAuditDao().upsertAllAuditLogs(bundle.auditLogs)
                    }
                }

                MasterRestoreMode.MERGE -> {
                    val existingDepts = db.catalogDao().getAllDepartments()
                    val existingDeptIds = existingDepts.map { it.id }.toHashSet()
                    val existingDeptNames = existingDepts.map { it.name.lowercase() }.toHashSet()
                    val newDepts = bundle.departments.filter {
                        it.id !in existingDeptIds && existingDeptNames.add(it.name.lowercase())
                    }
                    if (newDepts.isNotEmpty()) db.catalogDao().upsertAllDepartments(newDepts)

                    val existingDesigs = db.catalogDao().getAllDesignations()
                    val existingDesigIds = existingDesigs.map { it.id }.toHashSet()
                    val existingDesigTitles = existingDesigs.map { it.title.lowercase() }.toHashSet()
                    val newDesigs = bundle.designations.filter {
                        it.id !in existingDesigIds && existingDesigTitles.add(it.title.lowercase())
                    }
                    if (newDesigs.isNotEmpty()) db.catalogDao().upsertAllDesignations(newDesigs)

                    val existingShifts = db.shiftDao().getAll()
                    val hasExistingDefaultShift = existingShifts.any { it.isDefault }
                    val shiftById = existingShifts.associateBy { it.id }.toMutableMap()
                    val shiftByName = existingShifts.associateBy { it.name.lowercase() }.toMutableMap()
                    val shiftIdRemap = mutableMapOf<String, String>()
                    for (incomingShift in bundle.shifts) {
                        val existingMatch = shiftById[incomingShift.id]
                            ?: shiftByName[incomingShift.name.lowercase()]
                        if (existingMatch != null) {
                            shiftIdRemap[incomingShift.id] = existingMatch.id
                        } else {
                            val adjusted = if (hasExistingDefaultShift && incomingShift.isDefault) {
                                incomingShift.copy(isDefault = false)
                            } else {
                                incomingShift
                            }
                            db.shiftDao().upsert(adjusted)
                            shiftById[adjusted.id] = adjusted
                            shiftByName[adjusted.name.lowercase()] = adjusted
                            shiftIdRemap[incomingShift.id] = adjusted.id
                            shiftsCount++
                        }
                    }

                    val existingAdmins = db.adminUserDao().getAll()
                    val existingAdminIds = existingAdmins.map { it.id }.toHashSet()
                    val existingAdminUsernames = existingAdmins.map { it.username.lowercase() }.toHashSet()
                    val newAdmins = bundle.adminUsers.filter {
                        it.id !in existingAdminIds && existingAdminUsernames.add(it.username.lowercase())
                    }
                    if (newAdmins.isNotEmpty()) {
                        db.adminUserDao().upsertAll(newAdmins)
                        adminsCount = newAdmins.size
                    }

                    val existingEmployees = db.employeeDao().getAll()
                    val empById = existingEmployees.associateBy { it.id }.toMutableMap()
                    val empByCode = existingEmployees.associateBy { it.employeeCode.uppercase() }.toMutableMap()
                    val empIdRemap = mutableMapOf<String, String>()
                    for (incoming in bundle.employees) {
                        val existing = empById[incoming.id] ?: empByCode[incoming.employeeCode.uppercase()]
                        if (existing != null) {
                            empIdRemap[incoming.id] = existing.id
                            val merged = existing.copy(
                                fullName = existing.fullName.ifBlank { incoming.fullName },
                                fullNameBn = existing.fullNameBn.ifBlank { incoming.fullNameBn },
                                departmentNameBn = existing.departmentNameBn.ifBlank { incoming.departmentNameBn },
                                designationTitleBn = existing.designationTitleBn.ifBlank { incoming.designationTitleBn },
                                photoUri = existing.photoUri ?: remappedPhotoUris[incoming.id] ?: incoming.photoUri,
                                shiftId = existing.shiftId ?: incoming.shiftId?.let { shiftIdRemap[it] ?: it }?.takeIf { it in shiftById },
                                pinHash = existing.pinHash ?: incoming.pinHash,
                                pinSalt = existing.pinSalt ?: incoming.pinSalt,
                                fingerprintTemplateHash = existing.fingerprintTemplateHash ?: incoming.fingerprintTemplateHash,
                                updatedAtUtcMs = maxOf(existing.updatedAtUtcMs, incoming.updatedAtUtcMs)
                            )
                            if (merged != existing) {
                                db.employeeDao().update(merged)
                                empById[existing.id] = merged
                                employeesCount++
                            }
                        } else {
                            val mappedShift = incoming.shiftId?.let { shiftIdRemap[it] ?: it }?.takeIf { it in shiftById }
                            val created = EmployeeEntity(
                                id = incoming.id,
                                employeeCode = incoming.employeeCode,
                                fullName = incoming.fullName,
                                fullNameBn = incoming.fullNameBn,
                                departmentName = incoming.departmentName,
                                departmentNameBn = incoming.departmentNameBn,
                                designationTitle = incoming.designationTitle,
                                designationTitleBn = incoming.designationTitleBn,
                                photoUri = remappedPhotoUris[incoming.id] ?: incoming.photoUri,
                                joiningDate = incoming.joiningDate,
                                status = incoming.status,
                                shiftId = mappedShift,
                                pinHash = incoming.pinHash,
                                pinSalt = incoming.pinSalt,
                                qrSecretEncrypted = encryptQrForDevice(incoming.qrSecretPlainB64),
                                fingerprintTemplateHash = incoming.fingerprintTemplateHash,
                                pinEnabled = incoming.pinEnabled,
                                qrEnabled = incoming.qrEnabled,
                                fingerprintEnabled = incoming.fingerprintEnabled,
                                createdAtUtcMs = incoming.createdAtUtcMs,
                                updatedAtUtcMs = incoming.updatedAtUtcMs,
                                syncStatus = incoming.syncStatus
                            )
                            db.employeeDao().insert(created)
                            empById[created.id] = created
                            empByCode[created.employeeCode.uppercase()] = created
                            empIdRemap[incoming.id] = created.id
                            employeesCount++
                        }
                    }

                    val existingFaces = db.faceEnrollmentDao().getAll()
                    val existingFaceIds = existingFaces.map { it.id }.toHashSet()
                    val employeesWithActiveFace = existingFaces
                        .filter { it.status == EnrollmentStatus.ACTIVE.name }
                        .map { it.employeeId }
                        .toHashSet()
                    val facesToInsert = mutableListOf<FaceEnrollmentEntity>()
                    for (incomingFace in bundle.faceEnrollments) {
                        if (incomingFace.id in existingFaceIds) continue
                        val targetEmpId = empIdRemap[incomingFace.employeeId] ?: incomingFace.employeeId
                        if (targetEmpId !in empById) continue
                        if (incomingFace.status == EnrollmentStatus.ACTIVE.name && targetEmpId in employeesWithActiveFace) {
                            continue
                        }
                        val reencrypted = decryptAndReencryptFace(incomingFace, targetEmpId) ?: continue
                        facesToInsert += reencrypted
                        existingFaceIds += reencrypted.id
                        if (reencrypted.status == EnrollmentStatus.ACTIVE.name) {
                            employeesWithActiveFace += targetEmpId
                        }
                    }
                    if (facesToInsert.isNotEmpty()) {
                        db.faceEnrollmentDao().upsertAll(facesToInsert)
                        facesCount = facesToInsert.size
                    }

                    val mappedPunches = bundle.punchEvents.map { p ->
                        val targetEmpId = empIdRemap[p.employeeId] ?: p.employeeId
                        val mappedShift = p.shiftIdSnapshot?.let { shiftIdRemap[it] ?: it }
                        p.copy(employeeId = targetEmpId, shiftIdSnapshot = mappedShift)
                    }
                    if (mappedPunches.isNotEmpty()) {
                        val rowIds = db.punchEventDao().insertImmutableAll(mappedPunches)
                        punchesCount = rowIds.count { it != -1L }
                    }

                    val existingCorrectionIds = db.correctionDao().getAll().map { it.id }.toHashSet()
                    val newCorrections = bundle.attendanceCorrections
                        .filter { it.id !in existingCorrectionIds }
                        .map { c ->
                            c.copy(employeeId = empIdRemap[c.employeeId] ?: c.employeeId)
                        }
                    if (newCorrections.isNotEmpty()) {
                        db.correctionDao().insertAllIgnore(newCorrections)
                        correctionsCount = newCorrections.size
                    }

                    val existingSyncIds = db.syncAndAuditDao().getAllSyncLogs().map { it.id }.toHashSet()
                    val newSyncLogs = bundle.deviceSyncLogs.filter { it.id !in existingSyncIds }
                    if (newSyncLogs.isNotEmpty()) db.syncAndAuditDao().upsertAllSyncLogs(newSyncLogs)

                    if (bundle.auditLogs.isNotEmpty()) {
                        db.syncAndAuditDao().insertAuditLogsIgnore(bundle.auditLogs)
                    }
                }
            }
        }

        if (restoreSettings) {
            prefsStore.replaceConfig(bundle.terminalConfig.toTerminalConfig())
        }

        logAudit(
            "ADMIN", actor.id, actor.fullName, "MASTER_BACKUP_RESTORED", "DATABASE", mode.name,
            "Master backup restored ($mode): $shiftsCount shifts, $employeesCount employees, $facesCount face templates, $punchesCount punches, $adminsCount admins, settings=$restoreSettings, model=$modelRestored"
        )

        MasterRestoreSummary(
            mode = mode,
            shiftsRestored = shiftsCount,
            employeesRestored = employeesCount,
            faceTemplatesRestored = facesCount,
            punchesRestored = punchesCount,
            adminsRestored = adminsCount,
            correctionsRestored = correctionsCount,
            settingsRestored = restoreSettings,
            modelRestored = modelRestored
        )
    }

    suspend fun logAudit(
        actorType: String,
        actorId: String,
        actorName: String,
        action: String,
        targetType: String,
        targetId: String,
        summary: String
    ) {
        val terminalId = runCatching { prefsStore.getConfig().terminalId }.getOrDefault("AG-K40-01")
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
    }

    // endregion
}
