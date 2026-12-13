package com.example.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        DepartmentEntity::class,
        DesignationEntity::class,
        ShiftEntity::class,
        EmployeeEntity::class,
        FaceEnrollmentEntity::class,
        AdminUserEntity::class,
        PunchEventEntity::class,
        AttendanceCorrectionEntity::class,
        DeviceSyncLogEntity::class,
        AuditLogEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class AttendGateDatabase : RoomDatabase() {
    abstract fun catalogDao(): CatalogDao
    abstract fun adminUserDao(): AdminUserDao
    abstract fun shiftDao(): ShiftDao
    abstract fun employeeDao(): EmployeeDao
    abstract fun faceEnrollmentDao(): FaceEnrollmentDao
    abstract fun punchEventDao(): PunchEventDao
    abstract fun correctionDao(): AttendanceCorrectionDao
    abstract fun syncAndAuditDao(): SyncAndAuditDao

    companion object {
        const val DB_NAME = "attendgate_terminal.db"

        fun create(context: Context): AttendGateDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                AttendGateDatabase::class.java,
                DB_NAME
            ).build()
    }
}
