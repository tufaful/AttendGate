package com.example.core.database

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "departments",
    indices = [Index(value = ["name"], unique = true)]
)
data class DepartmentEntity(
    @PrimaryKey val id: String,
    val name: String,
    val nameBn: String = "",
    val createdAtUtcMs: Long
)

@Entity(
    tableName = "designations",
    indices = [Index(value = ["title"], unique = true)]
)
data class DesignationEntity(
    @PrimaryKey val id: String,
    val title: String,
    val titleBn: String = "",
    val createdAtUtcMs: Long
)

@Entity(
    tableName = "shifts",
    indices = [Index(value = ["name"], unique = true)]
)
data class ShiftEntity(
    @PrimaryKey val id: String,
    val name: String,
    val nameBn: String = "",
    /** Minutes from local midnight (0..1439). E.g. 09:00 = 540, 22:00 = 1320 */
    val startMinuteOfDay: Int,
    /** Minutes from local midnight (0..1439). If < startMinuteOfDay, shift is overnight. */
    val endMinuteOfDay: Int,
    val isOvernight: Boolean,
    val graceMinutes: Int = 15,
    val earlyLeaveGraceMinutes: Int = 10,
    val breakEnabled: Boolean = false,
    val expectedBreakMinutes: Int = 60,
    val overtimeThresholdMinutes: Int = 30,
    val maxSessionHours: Int = 16,
    val isDefault: Boolean = false,
    val createdAtUtcMs: Long
)

@Entity(
    tableName = "employees",
    indices = [
        Index(value = ["employeeCode"], unique = true),
        Index(value = ["shiftId"]),
        Index(value = ["status"])
    ],
    foreignKeys = [
        ForeignKey(
            entity = ShiftEntity::class,
            parentColumns = ["id"],
            childColumns = ["shiftId"],
            onDelete = ForeignKey.SET_NULL
        )
    ]
)
data class EmployeeEntity(
    @PrimaryKey val id: String,
    val employeeCode: String,
    val fullName: String,
    val fullNameBn: String = "",
    val departmentName: String,
    val departmentNameBn: String = "",
    val designationTitle: String,
    val designationTitleBn: String = "",
    /** Optional profile avatar stored inside app-private files or selected via Android Photo Picker. */
    val photoUri: String? = null,
    /** ISO-8601 date string yyyy-MM-dd */
    val joiningDate: String,
    val status: String = EmploymentStatus.ACTIVE.name,
    val shiftId: String? = null,
    val pinHash: String? = null,
    val pinSalt: String? = null,
    /** Keystore AES-GCM encrypted Base64 string of 32-byte per-employee HMAC secret. */
    val qrSecretEncrypted: String,
    val fingerprintTemplateHash: String? = null,
    val pinEnabled: Boolean = true,
    val qrEnabled: Boolean = true,
    val fingerprintEnabled: Boolean = true,
    val createdAtUtcMs: Long,
    val updatedAtUtcMs: Long,
    val syncStatus: String = SyncStatus.PENDING_SYNC.name
)

@Entity(
    tableName = "face_enrollments",
    indices = [
        Index(value = ["employeeId"]),
        Index(value = ["status"]),
        Index(value = ["templateGroupId"])
    ],
    foreignKeys = [
        ForeignKey(
            entity = EmployeeEntity::class,
            parentColumns = ["id"],
            childColumns = ["employeeId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class FaceEnrollmentEntity(
    @PrimaryKey val id: String,
    val employeeId: String,
    val encryptedEmbedding: ByteArray,
    val embeddingIv: ByteArray,
    val embeddingDim: Int,
    val modelId: String,
    val modelSha256: String,
    val sampleCount: Int,
    val consistencyScore: Float,
    val status: String = EnrollmentStatus.ACTIVE.name,
    val consentGranted: Boolean,
    val consentTimestampUtcMs: Long,
    val enrolledByAdminId: String,
    val enrolledByAdminName: String,
    val revokedByAdminId: String? = null,
    val revokedAtUtcMs: Long? = null,
    val revocationReason: String? = null,
    val createdAtUtcMs: Long,
    val expiresAtUtcMs: Long? = null,
    val syncStatus: String = SyncStatus.PENDING_SYNC.name,
    val templateGroupId: String = "",
    val sampleKind: String = FaceTemplateSampleKind.CENTROID.name,
    val poseLabel: String = FaceTemplatePoseLabel.LEGACY.name
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is FaceEnrollmentEntity) return false
        return id == other.id &&
            employeeId == other.employeeId &&
            encryptedEmbedding.contentEquals(other.encryptedEmbedding) &&
            embeddingIv.contentEquals(other.embeddingIv) &&
            status == other.status &&
            templateGroupId == other.templateGroupId &&
            sampleKind == other.sampleKind &&
            poseLabel == other.poseLabel
    }

    override fun hashCode(): Int = id.hashCode()
}

@Entity(
    tableName = "admin_users",
    indices = [Index(value = ["username"], unique = true)]
)
data class AdminUserEntity(
    @PrimaryKey val id: String,
    val username: String,
    val fullName: String,
    val email: String = "",
    val role: String = AdminRole.SUPER_ADMIN.name,
    val pinHash: String,
    val pinSalt: String,
    /** Linked employeeCode if admin is also an employee; enforces no self-enrollment rule. */
    val linkedEmployeeCode: String? = null,
    val isActive: Boolean = true,
    val createdAtUtcMs: Long,
    val lastLoginUtcMs: Long? = null
)

/**
 * Immutable raw attendance punch ledger. Capture payload columns must never be mutated after insert;
 * adjustments are persisted strictly in [AttendanceCorrectionEntity].
 */
@Entity(
    tableName = "punch_events",
    indices = [
        Index(value = ["idempotencyKey"], unique = true),
        Index(value = ["employeeId", "captureTimestampUtcMs"]),
        Index(value = ["attendanceDateLocal"]),
        Index(value = ["syncStatus"])
    ]
)
data class PunchEventEntity(
    @PrimaryKey val eventUuid: String,
    val idempotencyKey: String,
    val employeeId: String,
    val employeeCodeSnapshot: String,
    val employeeNameSnapshot: String,
    val employeeNameBnSnapshot: String = "",
    val departmentSnapshot: String,
    val employeePhotoUriSnapshot: String? = null,
    val terminalId: String,
    val eventType: String,
    val verificationMethod: String,
    val verificationStatus: String,
    val livenessResult: String,
    val matchConfidence: Float? = null,
    val captureTimestampUtcMs: Long,
    val serverReceivedTimestampUtcMs: Long? = null,
    /** Assigned attendance business date yyyy-MM-dd in organization timezone (handles overnight shifts). */
    val attendanceDateLocal: String,
    val shiftIdSnapshot: String? = null,
    val shiftNameSnapshot: String? = null,
    val isLate: Boolean = false,
    val lateMinutes: Int = 0,
    val isEarlyLeave: Boolean = false,
    val earlyLeaveMinutes: Int = 0,
    val overtimeMinutes: Int = 0,
    val clockDriftFlagged: Boolean = false,
    val clockDriftSeconds: Long = 0L,
    val syncStatus: String = SyncStatus.PENDING_SYNC.name,
    val syncAttempts: Int = 0,
    val lastSyncError: String? = null,
    val approvedByAdminId: String? = null,
    val approvedByAdminName: String? = null,
    val approvalReason: String? = null,
    val correctionReferenceId: String? = null,
    val createdAtUtcMs: Long
)

@Entity(
    tableName = "attendance_corrections",
    indices = [
        Index(value = ["employeeId"]),
        Index(value = ["status"]),
        Index(value = ["attendanceDateLocal"])
    ]
)
data class AttendanceCorrectionEntity(
    @PrimaryKey val id: String,
    val employeeId: String,
    val employeeCode: String,
    val employeeName: String,
    val originalPunchUuid: String? = null,
    val attendanceDateLocal: String,
    val requestedEventType: String,
    val requestedTimestampUtcMs: Long,
    val reason: String,
    val status: String = CorrectionStatus.PENDING.name,
    val requestedByAdminId: String,
    val requestedByAdminName: String,
    val reviewedByAdminId: String? = null,
    val reviewedByAdminName: String? = null,
    val reviewNote: String? = null,
    val createdAtUtcMs: Long,
    val reviewedAtUtcMs: Long? = null,
    val syncStatus: String = SyncStatus.PENDING_SYNC.name
)

@Entity(
    tableName = "device_sync_logs",
    indices = [Index(value = ["startedAtUtcMs"])]
)
data class DeviceSyncLogEntity(
    @PrimaryKey val id: String,
    val direction: String,
    val batchSize: Int,
    val syncedCount: Int,
    val failedCount: Int,
    val conflictCount: Int,
    val status: String,
    val errorSummary: String? = null,
    val startedAtUtcMs: Long,
    val finishedAtUtcMs: Long
)

@Entity(
    tableName = "audit_logs",
    indices = [Index(value = ["timestampUtcMs"]), Index(value = ["action"])]
)
data class AuditLogEntity(
    @PrimaryKey val id: String,
    val actorType: String,
    val actorId: String,
    val actorName: String,
    val action: String,
    val targetType: String,
    val targetId: String,
    val summary: String,
    val terminalId: String,
    val timestampUtcMs: Long,
    val syncStatus: String = SyncStatus.PENDING_SYNC.name
)
