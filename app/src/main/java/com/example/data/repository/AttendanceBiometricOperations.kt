package com.example.data.repository

import com.example.core.biometric.EnrolledTemplate
import com.example.core.biometric.FaceMatcher
import com.example.core.common.TimeProvider
import com.example.core.database.AdminPermission
import com.example.core.database.AdminUserEntity
import com.example.core.database.AttendGateDatabase
import com.example.core.database.EmployeeEntity
import com.example.core.database.EmploymentStatus
import com.example.core.database.EnrollmentStatus
import com.example.core.database.FaceEnrollmentEntity
import com.example.core.database.SyncStatus
import com.example.core.security.CryptoUtils
import com.example.core.security.SecretCipher
import com.example.core.settings.TerminalPreferencesStore
import java.util.UUID

internal class AttendanceBiometricOperations(
    private val db: AttendGateDatabase,
    private val secretCipher: SecretCipher,
    private val prefsStore: TerminalPreferencesStore,
    private val timeProvider: TimeProvider,
    private val requirePermission: (AdminUserEntity, AdminPermission) -> Unit,
    private val logAudit: suspend (String, String, String, String, String, String, String) -> Unit
) {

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
                "ADMIN", actor.id, actor.fullName,
                "FACE_ENROLL_BLOCKED_DUPLICATE", "EMPLOYEE", employee.id,
                "Blocked duplicate enrollment for ${employee.employeeCode}: matches ${existingConflict.employeeCode} (${(existingConflict.similarity * 100).toInt()}%)"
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
            "ADMIN", actor.id, actor.fullName,
            "FACE_ENROLLED", "FACE_ENROLLMENT", record.id,
            "Enrolled ${employee.employeeCode} ($sampleCount samples, dim=${centroidEmbedding.size}, model=$modelId)"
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
}
