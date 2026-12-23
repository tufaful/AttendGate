package com.example.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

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
    version = 2,
    exportSchema = true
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

        /**
         * Non-destructive migration preserving all existing single-template enrollments
         * as active CENTROID / LEGACY rows while enabling multi-template pose storage.
         */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE face_enrollments ADD COLUMN templateGroupId TEXT NOT NULL DEFAULT ''"
                )
                db.execSQL(
                    "ALTER TABLE face_enrollments ADD COLUMN sampleKind TEXT NOT NULL DEFAULT 'CENTROID'"
                )
                db.execSQL(
                    "ALTER TABLE face_enrollments ADD COLUMN poseLabel TEXT NOT NULL DEFAULT 'LEGACY'"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_face_enrollments_templateGroupId ON face_enrollments(templateGroupId)"
                )
            }
        }

        fun create(context: Context): AttendGateDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                AttendGateDatabase::class.java,
                DB_NAME
            )
                .addMigrations(MIGRATION_1_2)
                .build()
    }
}
