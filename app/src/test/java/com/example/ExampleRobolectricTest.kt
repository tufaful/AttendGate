package com.example

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.database.AttendGateDatabase
import com.example.core.database.EmployeeEntity
import com.example.core.database.FaceEnrollmentEntity
import com.example.core.database.PunchEventEntity
import kotlinx.coroutines.flow.first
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
class ExampleRobolectricTest {

    private lateinit var context: Context
    private lateinit var db: AttendGateDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AttendGateDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `app label matches AttendGate`() {
        assertEquals("AttendGate", context.getString(R.string.app_name))
    }

    @Test
    fun `immutable punch insert deduplicates identical idempotency keys`() = runTest {
        val e1 = PunchEventEntity(
            eventUuid = "uuid-1",
            idempotencyKey = "idem-dup-key",
            employeeId = "emp-1",
            employeeCodeSnapshot = "E001",
            employeeNameSnapshot = "Karim",
            departmentSnapshot = "IT",
            terminalId = "AG-01",
            eventType = "IN",
            verificationMethod = "PIN",
            verificationStatus = "VERIFIED_OFFLINE",
            livenessResult = "NOT_APPLICABLE",
            captureTimestampUtcMs = 1000L,
            attendanceDateLocal = "2026-05-10",
            createdAtUtcMs = 1000L
        )
        val e2 = e1.copy(eventUuid = "uuid-2")
        assertTrue(db.punchEventDao().insertImmutable(e1) > 0L)
        assertEquals(-1L, db.punchEventDao().insertImmutable(e2))
        assertEquals(1, db.punchEventDao().getPendingSyncBatch().size)
    }

    @Test
    fun `deleting employee cascades and removes encrypted biometric templates`() = runTest {
        val emp = EmployeeEntity(
            id = "emp-del",
            employeeCode = "E099",
            fullName = "Nadia Islam",
            departmentName = "Finance",
            designationTitle = "Analyst",
            joiningDate = "2026-01-01",
            qrSecretEncrypted = "iv:ct",
            createdAtUtcMs = 1L,
            updatedAtUtcMs = 1L
        )
        db.employeeDao().insert(emp)
        db.faceEnrollmentDao().insert(
            FaceEnrollmentEntity(
                id = "fe-1",
                employeeId = emp.id,
                encryptedEmbedding = byteArrayOf(1, 2, 3, 4),
                embeddingIv = byteArrayOf(5, 6, 7, 8),
                embeddingDim = 1,
                modelId = "mobilefacenet",
                modelSha256 = "abc",
                sampleCount = 5,
                consistencyScore = 0.91f,
                consentGranted = true,
                consentTimestampUtcMs = 1L,
                enrolledByAdminId = "adm-1",
                enrolledByAdminName = "Admin",
                createdAtUtcMs = 1L
            )
        )
        assertEquals(1, db.faceEnrollmentDao().getAllActive().size)
        db.employeeDao().deleteById(emp.id)
        assertTrue(db.faceEnrollmentDao().observeHistoryForEmployee(emp.id).first().isEmpty())
    }

    @Test
    fun `geometric pre-filter rejects framing and pose errors before bitmap decoding`() {
        val centered = android.graphics.RectF(0.32f, 0.25f, 0.68f, 0.70f)
        assertEquals(
            null,
            com.example.core.biometric.FaceQualityAnalyzer.evaluateGeometry(
                faceCount = 1,
                normalizedBox = centered,
                headEulerAngleX = 2f,
                headEulerAngleY = 4f,
                headEulerAngleZ = 1f
            )
        )
        val tooFar = android.graphics.RectF(0.45f, 0.40f, 0.55f, 0.55f)
        assertEquals(
            com.example.core.biometric.QualityIssue.TOO_FAR,
            com.example.core.biometric.FaceQualityAnalyzer.evaluateGeometry(
                faceCount = 1,
                normalizedBox = tooFar,
                headEulerAngleX = 0f,
                headEulerAngleY = 0f,
                headEulerAngleZ = 0f
            )
        )
    }
}
