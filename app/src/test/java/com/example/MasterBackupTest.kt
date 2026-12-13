package com.example

import android.app.Application
import android.content.Context
import android.util.Base64
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.biometric.ModelNormalizationMode
import com.example.core.common.ClockIntegrityTracker
import com.example.core.common.TimeProvider
import com.example.core.database.AdminRole
import com.example.core.database.AdminUserEntity
import com.example.core.database.AttendGateDatabase
import com.example.core.database.AttendanceCorrectionEntity
import com.example.core.database.AuditLogEntity
import com.example.core.database.DepartmentEntity
import com.example.core.database.DesignationEntity
import com.example.core.database.DeviceSyncLogEntity
import com.example.core.database.EmployeeEntity
import com.example.core.database.EnrollmentStatus
import com.example.core.database.FaceEnrollmentEntity
import com.example.core.database.PunchEventEntity
import com.example.core.database.ShiftEntity
import com.example.core.database.TerminalPunchMode
import com.example.core.localization.AppLanguage
import com.example.core.security.CryptoUtils
import com.example.core.security.EncryptedPayload
import com.example.core.security.PinRateLimiter
import com.example.core.security.SecretCipher
import com.example.core.settings.TerminalConfig
import com.example.core.settings.TerminalPreferencesStore
import com.example.data.repository.AttendanceRepository
import com.example.feature.reports.MasterBackupBundle
import com.example.feature.reports.MasterBackupCrypto
import com.example.feature.reports.MasterBackupError
import com.example.feature.reports.MasterBackupException
import com.example.feature.reports.MasterBinaryAsset
import com.example.feature.reports.MasterRestoreMode
import com.example.feature.reports.TerminalConfigBackup
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MasterBackupTest {

    private class FakeDeviceCipher(private val xorMask: Byte) : SecretCipher {
        override fun encrypt(plaintext: ByteArray): EncryptedPayload {
            val out = ByteArray(plaintext.size) { i -> (plaintext[i].toInt() xor xorMask.toInt()).toByte() }
            return EncryptedPayload(ciphertext = out, iv = byteArrayOf(xorMask, 1, 2, 3))
        }

        override fun decrypt(ciphertext: ByteArray, iv: ByteArray): ByteArray {
            require(iv.isNotEmpty() && iv[0] == xorMask) { "Wrong device Keystore key!" }
            return ByteArray(ciphertext.size) { i -> (ciphertext[i].toInt() xor xorMask.toInt()).toByte() }
        }
    }

    private lateinit var context: Context
    private lateinit var sourceDb: AttendGateDatabase
    private lateinit var destDb: AttendGateDatabase
    private val fixedTime = object : TimeProvider {
        override fun currentTimeMillis(): Long = 1_780_000_000_000L
        override fun elapsedRealtimeMillis(): Long = 50_000L
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        sourceDb = Room.inMemoryDatabaseBuilder(context, AttendGateDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        destDb = Room.inMemoryDatabaseBuilder(context, AttendGateDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        sourceDb.close()
        destDb.close()
    }

    @Test
    fun `master backup crypto seals and verifies password and rejects wrong password or tampering`() {
        val modelBytes = byteArrayOf(0, 0, 0, 0, 'T'.code.toByte(), 'F'.code.toByte(), 'L'.code.toByte(), '3'.code.toByte(), 9, 8, 7)
        val bundle = MasterBackupBundle(
            departments = listOf(DepartmentEntity("d1", "Engineering", "ইঞ্জিনিয়ারিং", 100L)),
            terminalConfig = TerminalConfigBackup(
                terminalId = "GATE-02",
                languageCode = AppLanguage.BENGALI.code,
                terminalPunchMode = TerminalPunchMode.IN_ONLY.name,
                modelNormalizationMode = ModelNormalizationMode.FACE_NET_WHITENING.name
            ),
            tfliteModel = MasterBinaryAsset(
                fileName = "mobilefacenet.tflite",
                sha256 = CryptoUtils.sha256Hex(modelBytes),
                bytesBase64 = Base64.encodeToString(modelBytes, Base64.NO_WRAP)
            )
        )

        val sealed = MasterBackupCrypto.sealToJsonBytes(
            bundle = bundle,
            sourceTerminalId = "GATE-02",
            password = "StrongPassword!99",
            iterations = 10_000
        )

        val opened = MasterBackupCrypto.openFromJsonBytes(sealed, "StrongPassword!99")
        assertEquals(1, opened.departments.size)
        assertEquals("GATE-02", opened.terminalConfig.terminalId)
        assertEquals(AppLanguage.BENGALI.code, opened.terminalConfig.languageCode)
        assertEquals("mobilefacenet.tflite", opened.tfliteModel?.fileName)
        val decodedModel = Base64.decode(opened.tfliteModel!!.bytesBase64, Base64.NO_WRAP)
        assertArrayEquals(modelBytes, decodedModel)

        // Wrong password must fail
        val wrongPw = runCatching { MasterBackupCrypto.openFromJsonBytes(sealed, "WrongPass123") }.exceptionOrNull()
        assertTrue(wrongPw is MasterBackupException)
        assertEquals(MasterBackupError.WRONG_PASSWORD_OR_TAMPERED, (wrongPw as MasterBackupException).code)

        // Weak password must fail
        val weakPw = runCatching {
            MasterBackupCrypto.sealToJsonBytes(bundle, "GATE-02", "1234", iterations = 10_000)
        }.exceptionOrNull()
        assertTrue(weakPw is MasterBackupException)
        assertEquals(MasterBackupError.WEAK_PASSWORD, (weakPw as MasterBackupException).code)

        // Tampering ciphertext bytes must fail GCM authentication
        val text = String(sealed, Charsets.UTF_8)
        val tamperedIdx = text.lastIndexOf("\"ciphertextBase64\":\"") + 22
        val chars = text.toCharArray()
        chars[tamperedIdx] = if (chars[tamperedIdx] == 'A') 'B' else 'A'
        val tamperErr = runCatching {
            MasterBackupCrypto.openFromJsonBytes(String(chars).toByteArray(Charsets.UTF_8), "StrongPassword!99")
        }.exceptionOrNull()
        assertTrue(tamperErr is MasterBackupException)
    }

    @Test
    fun `cross-device master backup replace_all transfers all 10 tables settings and re-encrypts biometrics`() = runTest {
        val sourceCipher = FakeDeviceCipher(0x3A)
        val destCipher = FakeDeviceCipher(0x7C)
        val prefsStore = TerminalPreferencesStore(context, sourceCipher)
        prefsStore.replaceConfig(
            TerminalConfig(
                terminalId = "HQ-MAIN-01",
                terminalName = "Lobby Kiosk",
                language = AppLanguage.BENGALI,
                terminalPunchMode = TerminalPunchMode.AUTO,
                minInToOutGapMinutes = 45,
                matchThreshold = 0.61f
            )
        )

        val sourceRepo = AttendanceRepository(
            sourceDb, sourceCipher, prefsStore, fixedTime, ClockIntegrityTracker(fixedTime), PinRateLimiter()
        )
        val destRepo = AttendanceRepository(
            destDb, destCipher, prefsStore, fixedTime, ClockIntegrityTracker(fixedTime), PinRateLimiter()
        )

        val admin = sourceRepo.createInitialSuperAdmin("Main Admin", "super", "123456").getOrThrow()
        sourceDb.catalogDao().upsertAllDepartments(listOf(DepartmentEntity("dept-1", "Ops", "অপারেশন", 10L)))
        sourceDb.catalogDao().upsertAllDesignations(listOf(DesignationEntity("desig-1", "Lead", "লিড", 10L)))
        val shift = ShiftEntity("shift-1", "Day Shift", "ডে শিফট", 540, 1080, false, isDefault = true, createdAtUtcMs = 10L)
        sourceDb.shiftDao().upsert(shift)

        val rawQrSecret = "PORTABLE_QR_SECRET_32_BYTES_1234"
        val emp = EmployeeEntity(
            id = "emp-1",
            employeeCode = "E101",
            fullName = "Arif Rahman",
            fullNameBn = "আরিফ রহমান",
            departmentName = "Ops",
            designationTitle = "Lead",
            joiningDate = "2026-01-01",
            shiftId = shift.id,
            pinHash = "hash-pin-1",
            pinSalt = "salt-pin-1",
            qrSecretEncrypted = CryptoUtils.encryptString(sourceCipher, rawQrSecret),
            fingerprintTemplateHash = "FP_HASH_ARIF",
            createdAtUtcMs = 20L,
            updatedAtUtcMs = 20L
        )
        sourceDb.employeeDao().insert(emp)

        val embeddingFloats = floatArrayOf(0.5f, 0.25f, -0.75f, 0.125f)
        val rawEmbedBytes = CryptoUtils.floatArrayToBytes(embeddingFloats)
        val encryptedEmbed = sourceCipher.encrypt(rawEmbedBytes)
        sourceDb.faceEnrollmentDao().insert(
            FaceEnrollmentEntity(
                id = "face-1",
                employeeId = emp.id,
                encryptedEmbedding = encryptedEmbed.ciphertext,
                embeddingIv = encryptedEmbed.iv,
                embeddingDim = 4,
                modelId = "mobilefacenet",
                modelSha256 = "sha123",
                sampleCount = 5,
                consistencyScore = 0.94f,
                status = EnrollmentStatus.ACTIVE.name,
                consentGranted = true,
                consentTimestampUtcMs = 25L,
                enrolledByAdminId = admin.id,
                enrolledByAdminName = admin.fullName,
                createdAtUtcMs = 25L
            )
        )

        sourceDb.punchEventDao().insertImmutable(
            PunchEventEntity(
                eventUuid = "p-1",
                idempotencyKey = "idem-1",
                employeeId = emp.id,
                employeeCodeSnapshot = "E101",
                employeeNameSnapshot = "Arif Rahman",
                departmentSnapshot = "Ops",
                terminalId = "HQ-MAIN-01",
                eventType = "IN",
                verificationMethod = "FACE",
                verificationStatus = "VERIFIED_OFFLINE",
                livenessResult = "PASSED",
                captureTimestampUtcMs = 1000L,
                attendanceDateLocal = "2026-05-10",
                createdAtUtcMs = 1000L
            )
        )
        sourceDb.correctionDao().insert(
            AttendanceCorrectionEntity(
                id = "corr-1",
                employeeId = emp.id,
                employeeCode = "E101",
                employeeName = "Arif Rahman",
                attendanceDateLocal = "2026-05-10",
                requestedEventType = "OUT",
                requestedTimestampUtcMs = 2000L,
                reason = "Forgot punch",
                requestedByAdminId = admin.id,
                requestedByAdminName = admin.fullName,
                createdAtUtcMs = 2000L
            )
        )
        sourceDb.syncAndAuditDao().insertSyncLog(
            DeviceSyncLogEntity("sync-1", "OUTBOUND", 1, 1, 0, 0, "OK", null, 100L, 120L)
        )

        val bundle = sourceRepo.buildMasterBackupBundle(admin).getOrThrow()
        val encryptedArchive = MasterBackupCrypto.sealToJsonBytes(bundle, "HQ-MAIN-01", "MasterKey#2026", iterations = 10_000)

        // Mutate local settings before restore to prove settings restoration overrides it
        prefsStore.replaceConfig(TerminalConfig(terminalId = "WIPED-TERM", language = AppLanguage.ENGLISH, minInToOutGapMinutes = 5))

        val destAdmin = AdminUserEntity("temp-admin", "temp", "Temp", "", AdminRole.SUPER_ADMIN.name, "h", "s", null, true, 1L)
        val decryptedBundle = MasterBackupCrypto.openFromJsonBytes(encryptedArchive, "MasterKey#2026")
        val summary = destRepo.restoreMasterBackupBundle(
            actor = destAdmin,
            bundle = decryptedBundle,
            mode = MasterRestoreMode.REPLACE_ALL,
            restoreSettings = true
        ).getOrThrow()

        assertEquals(1, summary.employeesRestored)
        assertEquals(1, summary.faceTemplatesRestored)
        assertEquals(1, summary.punchesRestored)
        assertEquals(1, summary.shiftsRestored)
        assertEquals(1, summary.adminsRestored)
        assertEquals(1, summary.correctionsRestored)

        // Verify destination device can decrypt QR & Face using its OWN key (destCipher), NOT sourceCipher
        val restoredEmp = destDb.employeeDao().findByCode("E101")
        assertNotNull(restoredEmp)
        assertEquals("FP_HASH_ARIF", restoredEmp!!.fingerprintTemplateHash)
        assertEquals("hash-pin-1", restoredEmp.pinHash)
        assertEquals(rawQrSecret, CryptoUtils.decryptString(destCipher, restoredEmp.qrSecretEncrypted))

        val restoredFace = destDb.faceEnrollmentDao().getAllActive().single()
        val decryptedBytesOnDest = destCipher.decrypt(restoredFace.encryptedEmbedding, restoredFace.embeddingIv)
        val restoredFloats = CryptoUtils.bytesToFloatArray(decryptedBytesOnDest)
        assertArrayEquals(embeddingFloats, restoredFloats, 0.0001f)

        // Verify all other tables & TerminalConfig restored
        assertEquals(1, destDb.catalogDao().getAllDepartments().size)
        assertEquals(1, destDb.catalogDao().getAllDesignations().size)
        assertEquals(1, destDb.syncAndAuditDao().getAllSyncLogs().size)
        val restoredCfg = prefsStore.getConfig()
        assertEquals("HQ-MAIN-01", restoredCfg.terminalId)
        assertEquals(AppLanguage.BENGALI, restoredCfg.language)
        assertEquals(45, restoredCfg.minInToOutGapMinutes)
    }

    @Test
    fun `master backup merge mode preserves existing records and adds missing employees biometrics and punches`() = runTest {
        val cipher = FakeDeviceCipher(0x55)
        val prefsStore = TerminalPreferencesStore(context, cipher)
        val repo = AttendanceRepository(
            destDb, cipher, prefsStore, fixedTime, ClockIntegrityTracker(fixedTime), PinRateLimiter()
        )
        val localAdmin = repo.createInitialSuperAdmin("Local Admin", "localadmin", "123456").getOrThrow()
        destDb.shiftDao().upsert(ShiftEntity("local-shift", "Day Shift", "", 540, 1080, false, isDefault = true, createdAtUtcMs = 1L))
        destDb.employeeDao().insert(
            EmployeeEntity(
                id = "local-e1",
                employeeCode = "E101",
                fullName = "Existing User",
                departmentName = "Ops",
                designationTitle = "Staff",
                joiningDate = "2026-01-01",
                shiftId = "local-shift",
                qrSecretEncrypted = CryptoUtils.encryptString(cipher, "EXISTING_QR_SECRET"),
                createdAtUtcMs = 1L,
                updatedAtUtcMs = 1L
            )
        )

        // Populate sourceDb with overlapping shift name + overlapping employee code + brand new employee + punches
        val sourceAdmin = AdminUserEntity("src-adm", "remoteadmin", "Remote Admin", "", AdminRole.HR_ADMIN.name, "h2", "s2", null, true, 5L)
        sourceDb.adminUserDao().insert(sourceAdmin)
        sourceDb.shiftDao().upsert(ShiftEntity("src-shift", "Day Shift", "", 540, 1080, false, isDefault = true, createdAtUtcMs = 2L))
        sourceDb.employeeDao().insert(
            EmployeeEntity(
                id = "src-e1-different-uuid",
                employeeCode = "E101",
                fullName = "Existing User",
                fullNameBn = "বিদ্যমান কর্মী",
                departmentName = "Ops",
                designationTitle = "Staff",
                joiningDate = "2026-01-01",
                shiftId = "src-shift",
                pinHash = "migrated-pin-hash",
                pinSalt = "migrated-pin-salt",
                qrSecretEncrypted = CryptoUtils.encryptString(cipher, "OTHER_SECRET"),
                createdAtUtcMs = 2L,
                updatedAtUtcMs = 50L
            )
        )
        sourceDb.employeeDao().insert(
            EmployeeEntity(
                id = "src-e2",
                employeeCode = "E202",
                fullName = "New Joiner",
                departmentName = "HR",
                designationTitle = "Officer",
                joiningDate = "2026-02-01",
                shiftId = "src-shift",
                qrSecretEncrypted = CryptoUtils.encryptString(cipher, "NEW_QR_SECRET"),
                createdAtUtcMs = 3L,
                updatedAtUtcMs = 3L
            )
        )
        val encFace = cipher.encrypt(CryptoUtils.floatArrayToBytes(floatArrayOf(0.1f, 0.9f)))
        sourceDb.faceEnrollmentDao().insert(
            FaceEnrollmentEntity(
                id = "face-e2",
                employeeId = "src-e2",
                encryptedEmbedding = encFace.ciphertext,
                embeddingIv = encFace.iv,
                embeddingDim = 2,
                modelId = "m1",
                modelSha256 = "s1",
                sampleCount = 5,
                consistencyScore = 0.9f,
                consentGranted = true,
                consentTimestampUtcMs = 3L,
                enrolledByAdminId = sourceAdmin.id,
                enrolledByAdminName = sourceAdmin.fullName,
                createdAtUtcMs = 3L
            )
        )
        sourceDb.punchEventDao().insertImmutable(
            PunchEventEntity(
                eventUuid = "p-merge-1",
                idempotencyKey = "idem-merge-1",
                employeeId = "src-e1-different-uuid",
                employeeCodeSnapshot = "E101",
                employeeNameSnapshot = "Existing User",
                departmentSnapshot = "Ops",
                terminalId = "T2",
                eventType = "IN",
                verificationMethod = "PIN",
                verificationStatus = "VERIFIED_OFFLINE",
                livenessResult = "NOT_APPLICABLE",
                captureTimestampUtcMs = 5000L,
                attendanceDateLocal = "2026-05-11",
                createdAtUtcMs = 5000L
            )
        )

        val sourceRepo = AttendanceRepository(
            sourceDb, cipher, prefsStore, fixedTime, ClockIntegrityTracker(fixedTime), PinRateLimiter()
        )
        val bundle = sourceRepo.buildMasterBackupBundle(localAdmin).getOrThrow()

        val summary = repo.restoreMasterBackupBundle(
            actor = localAdmin,
            bundle = bundle,
            mode = MasterRestoreMode.MERGE,
            restoreSettings = false
        ).getOrThrow()

        // Existing E101 preserved (merged Bengali name + missing PIN), new E202 added, remoteadmin added, punch remapped & inserted
        val allEmployees = destDb.employeeDao().getAll()
        assertEquals(2, allEmployees.size)
        val mergedE101 = destDb.employeeDao().findByCode("E101")!!
        assertEquals("local-e1", mergedE101.id)
        assertEquals("বিদ্যমান কর্মী", mergedE101.fullNameBn)
        assertEquals("migrated-pin-hash", mergedE101.pinHash)
        // Existing QR secret on local E101 stays untouched during safe merge
        assertEquals("EXISTING_QR_SECRET", CryptoUtils.decryptString(cipher, mergedE101.qrSecretEncrypted))

        assertEquals(2, destDb.adminUserDao().getAll().size)
        assertEquals(1, destDb.faceEnrollmentDao().getAllActive().size)
        assertEquals(1, summary.punchesRestored)
        // Punch employeeId remapped cleanly to local-e1
        val mergedPunch = destDb.punchEventDao().getAllForBackup().single()
        assertEquals("local-e1", mergedPunch.employeeId)
    }
}
