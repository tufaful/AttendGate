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
import com.example.core.database.FaceTemplatePoseLabel
import com.example.core.database.FaceTemplateSampleKind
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

    /**
     * Stores 1 CENTROID template plus individual labeled POSE_SUBTEMPLATEs under a shared
     * templateGroupId. Legacy single-template enrollments remain untouched until re-enrolled.
     */
    suspend fun enrollEmployeeFaceMultiTemplate(
        actor: AdminUserEntity,
        employee: EmployeeEntity,
        centroidEmbedding: FloatArray,
        poseSamples: List<Pair<FaceTemplatePoseLabel, FloatArray>>,
        modelId: String,
        modelSha256: String,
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
        val retentionMs = config.biometricRetentionDays.toLong() * 86_400_000L
        val groupId = UUID.randomUUID().toString()
        val sampleCount = poseSamples.size.coerceAtLeast(1)

        db.faceEnrollmentDao().supersedeActiveForEmployee(employee.id, actor.id, now)

        val records = mutableListOf<FaceEnrollmentEntity>()
        val centroidBytes = CryptoUtils.floatArrayToBytes(centroidEmbedding)
        val centroidEnc = secretCipher.encrypt(centroidBytes)
        centroidBytes.fill(0)

        val centroidRecord = FaceEnrollmentEntity(
            id = UUID.randomUUID().toString(),
            employeeId = employee.id,
            encryptedEmbedding = centroidEnc.ciphertext,
            embeddingIv = centroidEnc.iv,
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
            expiresAtUtcMs = now + retentionMs,
            templateGroupId = groupId,
            sampleKind = FaceTemplateSampleKind.CENTROID.name,
            poseLabel = FaceTemplatePoseLabel.FRONT.name
        )
        records.add(centroidRecord)

        for ((poseLabel, vector) in poseSamples) {
            if (vector.size != centroidEmbedding.size) continue
            val bytes = CryptoUtils.floatArrayToBytes(vector)
            val enc = secretCipher.encrypt(bytes)
            bytes.fill(0)
            records.add(
                FaceEnrollmentEntity(
                    id = UUID.randomUUID().toString(),
                    employeeId = employee.id,
                    encryptedEmbedding = enc.ciphertext,
                    embeddingIv = enc.iv,
                    embeddingDim = vector.size,
                    modelId = modelId,
                    modelSha256 = modelSha256,
                    sampleCount = 1,
                    consistencyScore = consistencyScore,
                    status = EnrollmentStatus.ACTIVE.name,
                    consentGranted = true,
                    consentTimestampUtcMs = now,
                    enrolledByAdminId = actor.id,
                    enrolledByAdminName = actor.fullName,
                    createdAtUtcMs = now,
                    expiresAtUtcMs = now + retentionMs,
                    templateGroupId = groupId,
                    sampleKind = FaceTemplateSampleKind.POSE_SUBTEMPLATE.name,
                    poseLabel = poseLabel.name
                )
            )
        }

        db.faceEnrollmentDao().upsertAll(records)
        logAudit(
            "ADMIN", actor.id, actor.fullName,
            "FACE_ENROLLED", "FACE_ENROLLMENT", centroidRecord.id,
            "Enrolled multi-template ${employee.employeeCode} (1 centroid + ${records.size - 1} pose sub-templates, dim=${centroidEmbedding.size}, model=$modelId)"
        )
        centroidRecord
    }

    /**
     * Strictly gated opt-in Exponential Moving Average (EMA) template adaptation.
     * Disabled by default (`adaptiveTemplateUpdateEnabled == false`).
     */
    suspend fun maybeAdaptEmployeeTemplate(
        employeeId: String,
        newEmbedding: FloatArray,
        modelSha256: String,
        confidence: Float,
        marginToSecond: Float,
        livenessPassed: Boolean,
        antiSpoofPassed: Boolean
    ): Boolean {
        val config = prefsStore.getConfig()
        if (!config.adaptiveTemplateUpdateEnabled) return false
        if (!livenessPassed || !antiSpoofPassed) return false
        if (confidence < ADAPTIVE_MIN_CONFIDENCE || marginToSecond < ADAPTIVE_MIN_MARGIN) return false

        val activeRows = db.faceEnrollmentDao().getActiveForEmployee(employeeId)
        val targetRow = activeRows.firstOrNull {
            it.sampleKind == FaceTemplateSampleKind.CENTROID.name ||
                it.sampleKind == FaceTemplateSampleKind.ADAPTED.name
        } ?: return false
        if (targetRow.modelSha256.isNotBlank() && modelSha256.isNotBlank() &&
            targetRow.modelSha256 != modelSha256
        ) {
            return false
        }

        val now = timeProvider.currentTimeMillis()
        if (now - targetRow.createdAtUtcMs < ADAPTIVE_COOLDOWN_MS) return false

        val plain = runCatching {
            secretCipher.decrypt(targetRow.encryptedEmbedding, targetRow.embeddingIv)
        }.getOrNull() ?: return false
        val currentVec = CryptoUtils.bytesToFloatArray(plain)
        plain.fill(0)
        if (currentVec.size != newEmbedding.size) return false

        val blended = FaceMatcher.emaBlendAndNormalize(
            existingVector = currentVec,
            newVector = newEmbedding,
            alpha = ADAPTIVE_EMA_ALPHA
        )
        val newBytes = CryptoUtils.floatArrayToBytes(blended)
        val encrypted = secretCipher.encrypt(newBytes)
        newBytes.fill(0)

        db.faceEnrollmentDao().updateAdaptedEmbedding(
            id = targetRow.id,
            encryptedEmbedding = encrypted.ciphertext,
            embeddingIv = encrypted.iv,
            sampleKind = FaceTemplateSampleKind.ADAPTED.name,
            updatedAtUtcMs = now
        )
        logAudit(
            "SYSTEM", config.terminalId, config.terminalId,
            "FACE_TEMPLATE_ADAPTED", "FACE_ENROLLMENT", targetRow.id,
            "EMA adapted template for employeeId=$employeeId (conf=${(confidence * 100).toInt()}%, margin=${"%.2f".format(marginToSecond)}, alpha=$ADAPTIVE_EMA_ALPHA)"
        )
        return true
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
                    modelSha256 = record.modelSha256,
                    templateGroupId = record.templateGroupId,
                    sampleKind = record.sampleKind,
                    poseLabel = record.poseLabel,
                    createdAtUtcMs = record.createdAtUtcMs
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

    companion object {
        const val ADAPTIVE_MIN_CONFIDENCE = 0.85f
        const val ADAPTIVE_MIN_MARGIN = 0.14f
        const val ADAPTIVE_COOLDOWN_MS = 24L * 60L * 60L * 1000L
        const val ADAPTIVE_EMA_ALPHA = 0.10f
    }
}
