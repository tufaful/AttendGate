package com.example.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface AdminUserDao {
    @Query("SELECT * FROM admin_users ORDER BY createdAtUtcMs ASC")
    fun observeAll(): Flow<List<AdminUserEntity>>

    @Query("SELECT COUNT(*) FROM admin_users WHERE isActive = 1")
    fun observeActiveCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM admin_users WHERE isActive = 1")
    suspend fun getActiveCount(): Int

    @Query("SELECT * FROM admin_users WHERE LOWER(username) = LOWER(:username) AND isActive = 1 LIMIT 1")
    suspend fun findActiveByUsername(username: String): AdminUserEntity?

    @Query("SELECT * FROM admin_users WHERE isActive = 1")
    suspend fun getAllActive(): List<AdminUserEntity>

    @Query("SELECT * FROM admin_users ORDER BY createdAtUtcMs ASC")
    suspend fun getAll(): List<AdminUserEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(admin: AdminUserEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(admins: List<AdminUserEntity>)

    @Query("DELETE FROM admin_users")
    suspend fun deleteAll()

    @Query("UPDATE admin_users SET lastLoginUtcMs = :timestampMs WHERE id = :adminId")
    suspend fun updateLastLogin(adminId: String, timestampMs: Long)
}

@Dao
interface CatalogDao {
    @Query("SELECT * FROM departments ORDER BY name COLLATE NOCASE ASC")
    suspend fun getAllDepartments(): List<DepartmentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAllDepartments(departments: List<DepartmentEntity>)

    @Query("DELETE FROM departments")
    suspend fun deleteAllDepartments()

    @Query("SELECT * FROM designations ORDER BY title COLLATE NOCASE ASC")
    suspend fun getAllDesignations(): List<DesignationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAllDesignations(designations: List<DesignationEntity>)

    @Query("DELETE FROM designations")
    suspend fun deleteAllDesignations()
}

@Dao
interface ShiftDao {
    @Query("SELECT * FROM shifts ORDER BY isDefault DESC, startMinuteOfDay ASC")
    fun observeAll(): Flow<List<ShiftEntity>>

    @Query("SELECT * FROM shifts")
    suspend fun getAll(): List<ShiftEntity>

    @Query("SELECT * FROM shifts WHERE id = :shiftId LIMIT 1")
    suspend fun findById(shiftId: String): ShiftEntity?

    @Query("SELECT * FROM shifts WHERE isDefault = 1 LIMIT 1")
    suspend fun findDefault(): ShiftEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(shift: ShiftEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(shifts: List<ShiftEntity>)

    @Query("UPDATE shifts SET isDefault = 0")
    suspend fun clearDefaultFlag()

    @Query("DELETE FROM shifts WHERE id = :shiftId")
    suspend fun deleteById(shiftId: String)

    @Query("DELETE FROM shifts")
    suspend fun deleteAll()
}

@Dao
interface EmployeeDao {
    @Query("SELECT * FROM employees ORDER BY fullName COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<EmployeeEntity>>

    @Query("SELECT * FROM employees WHERE status = 'ACTIVE' ORDER BY fullName COLLATE NOCASE ASC")
    fun observeActive(): Flow<List<EmployeeEntity>>

    @Query("SELECT * FROM employees")
    suspend fun getAll(): List<EmployeeEntity>

    @Query("SELECT * FROM employees WHERE id = :id LIMIT 1")
    suspend fun findById(id: String): EmployeeEntity?

    @Query("SELECT * FROM employees WHERE UPPER(employeeCode) = UPPER(:code) LIMIT 1")
    suspend fun findByCode(code: String): EmployeeEntity?

    @Query("SELECT * FROM employees WHERE fingerprintTemplateHash = :hash AND status = 'ACTIVE' LIMIT 1")
    suspend fun findByFingerprintHash(hash: String): EmployeeEntity?

    @Query("SELECT * FROM employees WHERE syncStatus = 'PENDING_SYNC'")
    suspend fun getPendingSync(): List<EmployeeEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(employee: EmployeeEntity)

    @Update
    suspend fun update(employee: EmployeeEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(employees: List<EmployeeEntity>)

    @Query("UPDATE employees SET syncStatus = :status WHERE id = :id")
    suspend fun updateSyncStatus(id: String, status: String)

    @Query("UPDATE employees SET status = :status, updatedAtUtcMs = :updatedAt, syncStatus = 'PENDING_SYNC' WHERE id = :id")
    suspend fun updateEmploymentStatus(id: String, status: String, updatedAt: Long)

    @Query("DELETE FROM employees WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM employees")
    suspend fun deleteAll()
}

@Dao
interface FaceEnrollmentDao {
    @Query("SELECT * FROM face_enrollments WHERE status = 'ACTIVE'")
    fun observeAllActive(): Flow<List<FaceEnrollmentEntity>>

    @Query("SELECT * FROM face_enrollments WHERE status = 'ACTIVE'")
    suspend fun getAllActive(): List<FaceEnrollmentEntity>

    @Query("SELECT * FROM face_enrollments WHERE employeeId = :employeeId AND status = 'ACTIVE' ORDER BY createdAtUtcMs DESC")
    suspend fun getActiveForEmployee(employeeId: String): List<FaceEnrollmentEntity>

    @Query("SELECT * FROM face_enrollments ORDER BY createdAtUtcMs ASC")
    suspend fun getAll(): List<FaceEnrollmentEntity>

    @Query("SELECT * FROM face_enrollments WHERE employeeId = :employeeId ORDER BY createdAtUtcMs DESC")
    fun observeHistoryForEmployee(employeeId: String): Flow<List<FaceEnrollmentEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(enrollment: FaceEnrollmentEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(enrollments: List<FaceEnrollmentEntity>)

    @Query(
        """
        UPDATE face_enrollments
        SET encryptedEmbedding = :encryptedEmbedding,
            embeddingIv = :embeddingIv,
            sampleKind = :sampleKind,
            createdAtUtcMs = :updatedAtUtcMs,
            syncStatus = 'PENDING_SYNC'
        WHERE id = :id AND status = 'ACTIVE'
        """
    )
    suspend fun updateAdaptedEmbedding(
        id: String,
        encryptedEmbedding: ByteArray,
        embeddingIv: ByteArray,
        sampleKind: String,
        updatedAtUtcMs: Long
    )

    @Query(
        """
        UPDATE face_enrollments
        SET status = 'SUPERSEDED', revokedByAdminId = :adminId, revokedAtUtcMs = :timestampMs,
            revocationReason = 'Superseded by re-enrollment', syncStatus = 'PENDING_SYNC'
        WHERE employeeId = :employeeId AND status = 'ACTIVE'
        """
    )
    suspend fun supersedeActiveForEmployee(employeeId: String, adminId: String, timestampMs: Long)

    @Query(
        """
        UPDATE face_enrollments
        SET status = 'REVOKED', revokedByAdminId = :adminId, revokedAtUtcMs = :timestampMs,
            revocationReason = :reason, syncStatus = 'PENDING_SYNC'
        WHERE employeeId = :employeeId AND status = 'ACTIVE'
        """
    )
    suspend fun revokeActiveForEmployee(
        employeeId: String,
        adminId: String,
        timestampMs: Long,
        reason: String
    )

    @Query("DELETE FROM face_enrollments WHERE employeeId = :employeeId")
    suspend fun purgeAllForEmployee(employeeId: String)

    @Query("DELETE FROM face_enrollments WHERE expiresAtUtcMs IS NOT NULL AND expiresAtUtcMs < :nowMs")
    suspend fun purgeExpired(nowMs: Long): Int

    @Query("DELETE FROM face_enrollments")
    suspend fun deleteAll()
}

@Dao
interface PunchEventDao {
    @Query("SELECT * FROM punch_events ORDER BY captureTimestampUtcMs DESC LIMIT :limit")
    fun observeRecent(limit: Int = 300): Flow<List<PunchEventEntity>>

    @Query("SELECT * FROM punch_events WHERE attendanceDateLocal = :dateLocal ORDER BY captureTimestampUtcMs DESC")
    fun observeByDate(dateLocal: String): Flow<List<PunchEventEntity>>

    @Query("SELECT * FROM punch_events WHERE employeeId = :employeeId ORDER BY captureTimestampUtcMs DESC LIMIT :limit")
    fun observeForEmployee(employeeId: String, limit: Int = 100): Flow<List<PunchEventEntity>>

    @Query("SELECT * FROM punch_events WHERE employeeId = :employeeId ORDER BY captureTimestampUtcMs DESC")
    fun observeAllForEmployee(employeeId: String): Flow<List<PunchEventEntity>>

    @Query("SELECT * FROM punch_events ORDER BY captureTimestampUtcMs DESC LIMIT 1")
    fun observeLatest(): Flow<PunchEventEntity?>

    @Query("SELECT COUNT(*) FROM punch_events WHERE syncStatus IN ('PENDING_SYNC', 'FAILED')")
    fun observePendingSyncCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM punch_events WHERE syncStatus = 'CONFLICT'")
    fun observeConflictCount(): Flow<Int>

    @Query("SELECT * FROM punch_events WHERE employeeId = :employeeId ORDER BY captureTimestampUtcMs DESC LIMIT 10")
    suspend fun getRecentForEmployee(employeeId: String): List<PunchEventEntity>

    @Query("SELECT * FROM punch_events WHERE attendanceDateLocal BETWEEN :startDate AND :endDate ORDER BY captureTimestampUtcMs ASC")
    suspend fun getBetweenDates(startDate: String, endDate: String): List<PunchEventEntity>

    @Query("SELECT * FROM punch_events WHERE syncStatus IN ('PENDING_SYNC', 'FAILED') AND syncAttempts < :maxRetries ORDER BY captureTimestampUtcMs ASC LIMIT :batchSize")
    suspend fun getPendingSyncBatch(maxRetries: Int = 8, batchSize: Int = 50): List<PunchEventEntity>

    @Query("SELECT * FROM punch_events WHERE idempotencyKey = :key LIMIT 1")
    suspend fun findByIdempotencyKey(key: String): PunchEventEntity?

    @Query("SELECT * FROM punch_events ORDER BY captureTimestampUtcMs ASC")
    suspend fun getAllForBackup(): List<PunchEventEntity>

    /** Immutable append-only insert; duplicate idempotency keys are safely ignored. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertImmutable(event: PunchEventEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertImmutableAll(events: List<PunchEventEntity>): List<Long>

    @Query("DELETE FROM punch_events WHERE captureTimestampUtcMs < :cutoffMs")
    suspend fun deleteOlderThan(cutoffMs: Long): Int

    @Query(
        """
        DELETE FROM punch_events
        WHERE eventUuid NOT IN (
            SELECT eventUuid FROM punch_events
            ORDER BY captureTimestampUtcMs DESC
            LIMIT :maxCount
        )
        """
    )
    suspend fun trimToMaxCount(maxCount: Int): Int

    @Query("SELECT COUNT(*) FROM punch_events")
    suspend fun countAll(): Int

    @Query("DELETE FROM punch_events")
    suspend fun deleteAll()

    /** Only synchronization metadata may be updated after capture; raw punch facts remain immutable. */
    @Query(
        """
        UPDATE punch_events
        SET syncStatus = :syncStatus,
            verificationStatus = :verificationStatus,
            serverReceivedTimestampUtcMs = :serverReceivedUtcMs,
            syncAttempts = syncAttempts + 1,
            lastSyncError = :error
        WHERE eventUuid = :eventUuid
        """
    )
    suspend fun updateSyncMetadata(
        eventUuid: String,
        syncStatus: String,
        verificationStatus: String,
        serverReceivedUtcMs: Long?,
        error: String?
    )

    @Query("UPDATE punch_events SET syncAttempts = 0, syncStatus = 'PENDING_SYNC' WHERE syncStatus = 'FAILED'")
    suspend fun resetFailedForRetry(): Int
}

@Dao
interface AttendanceCorrectionDao {
    @Query("SELECT * FROM attendance_corrections ORDER BY createdAtUtcMs DESC")
    fun observeAll(): Flow<List<AttendanceCorrectionEntity>>

    @Query("SELECT COUNT(*) FROM attendance_corrections WHERE status = 'PENDING'")
    fun observePendingCount(): Flow<Int>

    @Query("SELECT * FROM attendance_corrections ORDER BY createdAtUtcMs ASC")
    suspend fun getAll(): List<AttendanceCorrectionEntity>

    @Query("SELECT * FROM attendance_corrections WHERE id = :id LIMIT 1")
    suspend fun findById(id: String): AttendanceCorrectionEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(correction: AttendanceCorrectionEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(corrections: List<AttendanceCorrectionEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(corrections: List<AttendanceCorrectionEntity>)

    @Query("DELETE FROM attendance_corrections")
    suspend fun deleteAll()

    @Query(
        """
        UPDATE attendance_corrections
        SET status = :status, reviewedByAdminId = :adminId, reviewedByAdminName = :adminName,
            reviewNote = :note, reviewedAtUtcMs = :reviewedAt, syncStatus = 'PENDING_SYNC'
        WHERE id = :id AND status = 'PENDING'
        """
    )
    suspend fun review(
        id: String,
        status: String,
        adminId: String,
        adminName: String,
        note: String,
        reviewedAt: Long
    ): Int
}

@Dao
interface SyncAndAuditDao {
    @Query("SELECT * FROM device_sync_logs ORDER BY startedAtUtcMs DESC LIMIT :limit")
    fun observeSyncLogs(limit: Int = 300): Flow<List<DeviceSyncLogEntity>>

    @Query("SELECT * FROM device_sync_logs ORDER BY startedAtUtcMs ASC")
    suspend fun getAllSyncLogs(): List<DeviceSyncLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSyncLog(log: DeviceSyncLogEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAllSyncLogs(logs: List<DeviceSyncLogEntity>)

    @Query("DELETE FROM device_sync_logs WHERE startedAtUtcMs < :cutoffMs")
    suspend fun deleteSyncLogsOlderThan(cutoffMs: Long): Int

    @Query(
        """
        DELETE FROM device_sync_logs
        WHERE id NOT IN (
            SELECT id FROM device_sync_logs
            ORDER BY startedAtUtcMs DESC
            LIMIT :maxCount
        )
        """
    )
    suspend fun trimSyncLogsToMaxCount(maxCount: Int): Int

    @Query("DELETE FROM device_sync_logs")
    suspend fun deleteAllSyncLogs()

    @Query("SELECT * FROM audit_logs ORDER BY timestampUtcMs DESC LIMIT :limit")
    fun observeAuditLogs(limit: Int = 300): Flow<List<AuditLogEntity>>

    @Query("SELECT * FROM audit_logs ORDER BY timestampUtcMs ASC")
    suspend fun getAllAuditLogs(): List<AuditLogEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAuditLog(log: AuditLogEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAuditLogsIgnore(logs: List<AuditLogEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAllAuditLogs(logs: List<AuditLogEntity>)

    @Query("DELETE FROM audit_logs WHERE timestampUtcMs < :cutoffMs")
    suspend fun deleteAuditLogsOlderThan(cutoffMs: Long): Int

    @Query(
        """
        DELETE FROM audit_logs
        WHERE id NOT IN (
            SELECT id FROM audit_logs
            ORDER BY timestampUtcMs DESC
            LIMIT :maxCount
        )
        """
    )
    suspend fun trimAuditLogsToMaxCount(maxCount: Int): Int

    @Query("DELETE FROM audit_logs")
    suspend fun deleteAllAuditLogs()

    @Query("SELECT * FROM audit_logs WHERE syncStatus = 'PENDING_SYNC' ORDER BY timestampUtcMs ASC LIMIT 50")
    suspend fun getPendingAuditLogs(): List<AuditLogEntity>

    @Query("UPDATE audit_logs SET syncStatus = 'SYNCED' WHERE id IN (:ids)")
    suspend fun markAuditLogsSynced(ids: List<String>)
}
