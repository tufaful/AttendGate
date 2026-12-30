package com.example

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.common.ClockIntegrityTracker
import com.example.core.common.TimeProvider
import com.example.core.database.AttendGateDatabase
import com.example.core.database.AuditLogEntity
import com.example.core.database.DeviceSyncLogEntity
import com.example.core.database.PunchEventEntity
import com.example.core.security.EncryptedPayload
import com.example.core.security.PinRateLimiter
import com.example.core.security.SecretCipher
import com.example.core.settings.TerminalConfig
import com.example.core.settings.TerminalPreferencesStore
import com.example.data.repository.AttendanceRepository
import com.example.feature.reports.TerminalConfigBackup
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LogRetentionTest {

    private class DummyCipher : SecretCipher {
        override fun encrypt(plaintext: ByteArray): EncryptedPayload =
            EncryptedPayload(plaintext, byteArrayOf(1, 2, 3, 4))

        override fun decrypt(ciphertext: ByteArray, iv: ByteArray): ByteArray = ciphertext
    }

    private lateinit var context: Context
    private lateinit var db: AttendGateDatabase
    private lateinit var prefsStore: TerminalPreferencesStore
    private lateinit var repo: AttendanceRepository

    private val nowMs = 1_800_000_000_000L
    private val dayMs = 86_400_000L
    private val fixedTime = object : TimeProvider {
        override fun currentTimeMillis(): Long = nowMs
        override fun elapsedRealtimeMillis(): Long = 10_000L
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AttendGateDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        prefsStore = TerminalPreferencesStore(context, DummyCipher())
        repo = AttendanceRepository(
            db = db,
            secretCipher = DummyCipher(),
            prefsStore = prefsStore,
            timeProvider = fixedTime,
            clockIntegrityTracker = ClockIntegrityTracker(fixedTime),
            pinRateLimiter = PinRateLimiter()
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `default terminal config sets 90 days and 300 logs retention`() = runTest {
        val cfg = TerminalConfig()
        assertEquals(90, cfg.logRetentionDays)
        assertEquals(300, cfg.maxSavedLogs)

        val backup = TerminalConfigBackup.from(cfg)
        assertEquals(90, backup.logRetentionDays)
        assertEquals(300, backup.maxSavedLogs)
        assertEquals(90, backup.toTerminalConfig().logRetentionDays)
        assertEquals(300, backup.toTerminalConfig().maxSavedLogs)
    }

    @Test
    fun `enforceLogRetention removes logs older than 90 days across all three log tables`() = runTest {
        val oldTs = nowMs - (91L * dayMs)
        val recentTs = nowMs - (10L * dayMs)

        db.punchEventDao().insertImmutableAll(
            listOf(
                samplePunch("p-old", oldTs),
                samplePunch("p-new", recentTs)
            )
        )
        db.syncAndAuditDao().insertAuditLogsIgnore(
            listOf(
                sampleAudit("a-old", oldTs),
                sampleAudit("a-new", recentTs)
            )
        )
        db.syncAndAuditDao().upsertAllSyncLogs(
            listOf(
                sampleSync("s-old", oldTs),
                sampleSync("s-new", recentTs)
            )
        )

        val result = repo.enforceLogRetention(TerminalConfig(logRetentionDays = 90, maxSavedLogs = 300))

        assertEquals(1, result.punchesRemoved)
        assertEquals(1, result.auditLogsRemoved)
        assertEquals(1, result.syncLogsRemoved)
        assertEquals(listOf("p-new"), db.punchEventDao().getAllForBackup().map { it.eventUuid })
        assertEquals(listOf("a-new"), db.syncAndAuditDao().getAllAuditLogs().map { it.id })
        assertEquals(listOf("s-new"), db.syncAndAuditDao().getAllSyncLogs().map { it.id })
    }

    @Test
    fun `enforceLogRetention trims logs beyond max 300 keeping newest entries`() = runTest {
        val total = 350
        val punches = (1..total).map { i ->
            samplePunch("p-$i", nowMs - ((total - i) * 60_000L))
        }
        val audits = (1..total).map { i ->
            sampleAudit("a-$i", nowMs - ((total - i) * 60_000L))
        }
        val syncs = (1..total).map { i ->
            sampleSync("s-$i", nowMs - ((total - i) * 60_000L))
        }

        db.punchEventDao().insertImmutableAll(punches)
        db.syncAndAuditDao().insertAuditLogsIgnore(audits)
        db.syncAndAuditDao().upsertAllSyncLogs(syncs)

        val result = repo.enforceLogRetention(TerminalConfig(logRetentionDays = 90, maxSavedLogs = 300))

        assertEquals(50, result.punchesRemoved)
        assertEquals(50, result.auditLogsRemoved)
        assertEquals(50, result.syncLogsRemoved)

        val remainingPunches = db.punchEventDao().getAllForBackup()
        assertEquals(300, remainingPunches.size)
        assertEquals("p-51", remainingPunches.first().eventUuid)
        assertEquals("p-350", remainingPunches.last().eventUuid)
        assertTrue(remainingPunches.none { it.eventUuid == "p-1" })

        val remainingAudits = db.syncAndAuditDao().getAllAuditLogs()
        assertEquals(300, remainingAudits.size)
        assertEquals("a-51", remainingAudits.first().id)
        assertEquals("a-350", remainingAudits.last().id)

        val remainingSyncs = db.syncAndAuditDao().getAllSyncLogs()
        assertEquals(300, remainingSyncs.size)
        assertEquals("s-51", remainingSyncs.first().id)
        assertEquals("s-350", remainingSyncs.last().id)
    }

    private fun samplePunch(id: String, ts: Long) = PunchEventEntity(
        eventUuid = id,
        idempotencyKey = "idem-$id",
        employeeId = "emp-1",
        employeeCodeSnapshot = "E1",
        employeeNameSnapshot = "Test User",
        departmentSnapshot = "Ops",
        terminalId = "T1",
        eventType = "IN",
        verificationMethod = "FACE",
        verificationStatus = "VERIFIED_OFFLINE",
        livenessResult = "PASSED",
        captureTimestampUtcMs = ts,
        attendanceDateLocal = "2026-12-01",
        createdAtUtcMs = ts
    )

    private fun sampleAudit(id: String, ts: Long) = AuditLogEntity(
        id = id,
        actorType = "ADMIN",
        actorId = "adm-1",
        actorName = "Admin",
        action = "TEST",
        targetType = "SYSTEM",
        targetId = id,
        summary = "summary $id",
        terminalId = "T1",
        timestampUtcMs = ts
    )

    private fun sampleSync(id: String, ts: Long) = DeviceSyncLogEntity(
        id = id,
        direction = "OUTBOUND",
        batchSize = 1,
        syncedCount = 1,
        failedCount = 0,
        conflictCount = 0,
        status = "OK",
        startedAtUtcMs = ts,
        finishedAtUtcMs = ts + 100L
    )
}
