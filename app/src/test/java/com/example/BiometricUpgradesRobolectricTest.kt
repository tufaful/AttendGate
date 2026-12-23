package com.example

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.core.biometric.AntiSpoofCatalogEntry
import com.example.core.biometric.AntiSpoofEngine
import com.example.core.biometric.AntiSpoofModelCatalog
import com.example.core.biometric.AntiSpoofModelInfo
import com.example.core.biometric.AntiSpoofResult
import com.example.core.biometric.BiometricModelOption
import com.example.core.biometric.EmbeddingResult
import com.example.core.biometric.EnrolledTemplate
import com.example.core.biometric.FaceEmbeddingEngine
import com.example.core.biometric.HardwareAccelerationMode
import com.example.core.biometric.ModelInfo
import com.example.core.biometric.ModelNormalizationMode
import com.example.core.biometric.PadInputFormat
import com.example.core.biometric.TfliteAntiSpoofEngine
import com.example.core.camera.FlashLightMode
import com.example.core.common.TimeProvider
import java.io.ByteArrayInputStream
import java.io.File
import java.security.MessageDigest
import com.example.core.database.AdminRole
import com.example.core.database.AdminUserEntity
import com.example.core.database.AttendGateDatabase
import com.example.core.database.EmployeeEntity
import com.example.core.database.FaceTemplatePoseLabel
import com.example.core.database.FaceTemplateSampleKind
import com.example.core.security.EncryptedPayload
import com.example.core.security.SecretCipher
import com.example.core.settings.TerminalConfig
import com.example.core.settings.TerminalPreferencesStore
import com.example.data.repository.AttendanceBiometricOperations
import com.example.feature.terminal.FaceRecognitionOutcome
import com.example.feature.terminal.TerminalFaceProcessor
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class BiometricUpgradesRobolectricTest {

    private lateinit var context: Context
    private lateinit var db: AttendGateDatabase
    private lateinit var prefsStore: TerminalPreferencesStore
    private lateinit var fakeCipher: SecretCipher

    private var fakeNowMs: Long = 1_780_000_000_000L
    private val fakeTime = object : TimeProvider {
        override fun currentTimeMillis(): Long = fakeNowMs
        override fun elapsedRealtimeMillis(): Long = fakeNowMs
    }

    private val auditActions = mutableListOf<String>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AttendGateDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        fakeCipher = object : SecretCipher {
            override fun encrypt(plaintext: ByteArray): EncryptedPayload =
                EncryptedPayload(ciphertext = plaintext.copyOf(), iv = byteArrayOf(1, 2, 3, 4))
            override fun decrypt(ciphertext: ByteArray, iv: ByteArray): ByteArray =
                ciphertext.copyOf()
        }
        prefsStore = TerminalPreferencesStore(context, fakeCipher)
        auditActions.clear()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `Room MIGRATION_1_2 preserves legacy enrollments as CENTROID LEGACY`() {
        val cfg = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(null)
            .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        """
                        CREATE TABLE face_enrollments (
                            id TEXT NOT NULL PRIMARY KEY,
                            employeeId TEXT NOT NULL,
                            encryptedEmbedding BLOB NOT NULL,
                            embeddingIv BLOB NOT NULL,
                            embeddingDim INTEGER NOT NULL,
                            modelId TEXT NOT NULL,
                            modelSha256 TEXT NOT NULL,
                            sampleCount INTEGER NOT NULL,
                            consistencyScore REAL NOT NULL,
                            status TEXT NOT NULL,
                            consentGranted INTEGER NOT NULL,
                            consentTimestampUtcMs INTEGER NOT NULL,
                            enrolledByAdminId TEXT NOT NULL,
                            enrolledByAdminName TEXT NOT NULL,
                            createdAtUtcMs INTEGER NOT NULL,
                            expiresAtUtcMs INTEGER,
                            revokedAtUtcMs INTEGER,
                            revokedByAdminId TEXT,
                            revocationReason TEXT
                        )
                        """.trimIndent()
                    )
                    db.execSQL(
                        """
                        INSERT INTO face_enrollments VALUES (
                            'legacy-1', 'emp-1', X'01020304', X'05060708', 4, 'facenet', 'sha1',
                            4, 0.91, 'ACTIVE', 1, 1000, 'adm-1', 'Root', 1000, NULL, NULL, NULL, NULL
                        )
                        """.trimIndent()
                    )
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()

        val helper = FrameworkSQLiteOpenHelperFactory().create(cfg)
        try {
            val sqlDb = helper.writableDatabase
            AttendGateDatabase.MIGRATION_1_2.migrate(sqlDb)
            sqlDb.query("SELECT id, templateGroupId, sampleKind, poseLabel FROM face_enrollments WHERE id = 'legacy-1'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("legacy-1", c.getString(0))
                assertEquals("", c.getString(1))
                assertEquals("CENTROID", c.getString(2))
                assertEquals("LEGACY", c.getString(3))
            }
            sqlDb.query("PRAGMA index_list('face_enrollments')").use { c ->
                val indexes = mutableListOf<String>()
                while (c.moveToNext()) indexes.add(c.getString(1))
                assertTrue(indexes.contains("index_face_enrollments_templateGroupId"))
            }
        } finally {
            helper.close()
        }
    }

    @Test
    fun `multi-template enrollment stores centroid plus pose sub-templates and adaptive EMA respects all gates`() = runTest {
        val emp = EmployeeEntity(
            id = "emp-multi",
            employeeCode = "E500",
            fullName = "Sadia Rahman",
            departmentName = "Tech",
            designationTitle = "Engineer",
            joiningDate = "2026-01-01",
            qrSecretEncrypted = "iv:ct",
            createdAtUtcMs = fakeNowMs,
            updatedAtUtcMs = fakeNowMs
        )
        db.employeeDao().insert(emp)

        val admin = AdminUserEntity(
            id = "adm-1",
            username = "admin",
            fullName = "Super Admin",
            role = AdminRole.SUPER_ADMIN.name,
            pinHash = "hash",
            pinSalt = "salt",
            createdAtUtcMs = fakeNowMs
        )

        val ops = AttendanceBiometricOperations(
            db = db,
            secretCipher = fakeCipher,
            prefsStore = prefsStore,
            timeProvider = fakeTime,
            requirePermission = { _, _ -> },
            logAudit = { _, _, _, action, _, _, _ -> auditActions.add(action) }
        )

        val centroid = floatArrayOf(1f, 0f, 0f, 0f)
        val poses = listOf(
            FaceTemplatePoseLabel.FRONT to floatArrayOf(0.99f, 0.1f, 0f, 0f),
            FaceTemplatePoseLabel.LEFT to floatArrayOf(0.98f, 0.15f, 0f, 0f),
            FaceTemplatePoseLabel.RIGHT to floatArrayOf(0.97f, 0.12f, 0.05f, 0f),
            FaceTemplatePoseLabel.FINAL to floatArrayOf(0.99f, 0.08f, 0f, 0f)
        )

        val enrollResult = ops.enrollEmployeeFaceMultiTemplate(
            actor = admin,
            employee = emp,
            centroidEmbedding = centroid,
            poseSamples = poses,
            modelId = "FaceNet 512",
            modelSha256 = "sha512",
            consistencyScore = 0.94f,
            consentGranted = true
        )
        assertTrue(enrollResult.isSuccess)
        val activeRows = db.faceEnrollmentDao().getActiveForEmployee(emp.id)
        assertEquals(5, activeRows.size)
        val groupIds = activeRows.map { it.templateGroupId }.toSet()
        assertEquals(1, groupIds.size)
        assertEquals(1, activeRows.count { it.sampleKind == FaceTemplateSampleKind.CENTROID.name })
        assertEquals(4, activeRows.count { it.sampleKind == FaceTemplateSampleKind.POSE_SUBTEMPLATE.name })

        // Default OFF -> must NOT adapt even after 48h
        val newProbe = floatArrayOf(0f, 1f, 0f, 0f)
        fakeNowMs += 48L * 60L * 60L * 1000L
        assertFalse(
            ops.maybeAdaptEmployeeTemplate(emp.id, newProbe, "sha512", 0.92f, 0.25f, true, true)
        )

        // Enable opt-in adaptive update
        prefsStore.updateConfig { it.copy(adaptiveTemplateUpdateEnabled = true) }

        // Gate rejections: low confidence, low margin, failed anti-spoof, failed liveness
        assertFalse(ops.maybeAdaptEmployeeTemplate(emp.id, newProbe, "sha512", 0.80f, 0.25f, true, true))
        assertFalse(ops.maybeAdaptEmployeeTemplate(emp.id, newProbe, "sha512", 0.92f, 0.10f, true, true))
        assertFalse(ops.maybeAdaptEmployeeTemplate(emp.id, newProbe, "sha512", 0.92f, 0.25f, true, false))
        assertFalse(ops.maybeAdaptEmployeeTemplate(emp.id, newProbe, "sha512", 0.92f, 0.25f, false, true))

        // All gates pass + >24h elapsed -> updates CENTROID to ADAPTED, leaves 4 POSE_SUBTEMPLATEs untouched
        assertTrue(ops.maybeAdaptEmployeeTemplate(emp.id, newProbe, "sha512", 0.92f, 0.25f, true, true))
        val afterRows = db.faceEnrollmentDao().getActiveForEmployee(emp.id)
        assertEquals(1, afterRows.count { it.sampleKind == FaceTemplateSampleKind.ADAPTED.name })
        assertEquals(4, afterRows.count { it.sampleKind == FaceTemplateSampleKind.POSE_SUBTEMPLATE.name })
        assertTrue(auditActions.contains("FACE_TEMPLATE_ADAPTED"))

        // Immediate second call blocked by 24h cooldown
        assertFalse(ops.maybeAdaptEmployeeTemplate(emp.id, newProbe, "sha512", 0.95f, 0.30f, true, true))
    }

    @Test
    fun `terminal face processor buffers borderline frame and confirms on averaged second frame`() = runTest {
        val probe1 = floatArrayOf(0.56f, 0.828f, 0f, 0f) // ~0.56 vs threshold 0.58 (borderline within ±0.04)
        val probe2 = floatArrayOf(0.64f, 0.768f, 0f, 0f) // average shifts cleanly >= 0.60
        var callCount = 0

        val fakeEngine = fakeEmbeddingEngine {
            val vec = if (callCount++ == 0) probe1 else probe2
            EmbeddingResult.Success(vec, "test", "shaT")
        }
        val fakeSpoofPass = object : AntiSpoofEngine {
            override fun getModelInfo() = AntiSpoofModelInfo()
            override fun importModelFromUri(
                uri: Uri,
                displayName: String,
                inputFormat: PadInputFormat,
                cropScale: Float
            ) = Result.failure<AntiSpoofModelInfo>(UnsupportedOperationException())
            override fun removeCustomModel() = AntiSpoofModelInfo()
            override fun setHardwareAccelerationMode(mode: HardwareAccelerationMode) = Unit
            override fun evaluate(
                alignedFaceBitmap: Bitmap,
                sensitivity: Float,
                enabled: Boolean,
                contextFaceBitmap: Bitmap?
            ) = AntiSpoofResult.Pass(liveScore = 0.92f, source = "TEST")
            override fun close() = Unit
        }

        val templates = listOf(
            EnrolledTemplate("t1", "e1", "E001", floatArrayOf(1f, 0f, 0f, 0f), "shaT")
        )
        val bmp = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        val config = TerminalConfig(matchThreshold = 0.58f, borderlineDoubleFrameEnabled = true, antiSpoofingEnabled = true)

        // Frame 1: borderline score triggers RetryQuietly carrying pendingBorderlineEmbedding
        val out1 = TerminalFaceProcessor.extractAndMatch(
            embeddingEngine = fakeEngine,
            crop = bmp,
            normMode = ModelNormalizationMode.MINUS_ONE_TO_ONE,
            cachedTemplates = templates,
            config = config,
            shouldReportNoMatch = { true },
            antiSpoofEngine = fakeSpoofPass,
            previousBorderlineEmbedding = null
        )
        assertTrue("Expected RetryQuietly on borderline frame 1, got $out1", out1 is FaceRecognitionOutcome.RetryQuietly)
        val buffered = (out1 as FaceRecognitionOutcome.RetryQuietly).pendingBorderlineEmbedding
        assertNotNull(buffered)

        // Frame 2: averaged vector clears threshold and matches
        val out2 = TerminalFaceProcessor.extractAndMatch(
            embeddingEngine = fakeEngine,
            crop = bmp,
            normMode = ModelNormalizationMode.MINUS_ONE_TO_ONE,
            cachedTemplates = templates,
            config = config,
            shouldReportNoMatch = { true },
            antiSpoofEngine = fakeSpoofPass,
            previousBorderlineEmbedding = buffered
        )
        assertTrue("Expected Matched on averaged borderline frame 2, got $out2", out2 is FaceRecognitionOutcome.Matched)
        assertEquals("e1", (out2 as FaceRecognitionOutcome.Matched).employeeId)
    }

    @Test
    fun `terminal face processor rejects spoof attempt before running embedding inference`() = runTest {
        var inferenceCalled = false
        val fakeEngine = fakeEmbeddingEngine {
            inferenceCalled = true
            EmbeddingResult.Success(floatArrayOf(1f, 0f, 0f, 0f), "test", "shaT")
        }
        val fakeSpoofBlock = object : AntiSpoofEngine {
            override fun getModelInfo() = AntiSpoofModelInfo()
            override fun importModelFromUri(
                uri: Uri,
                displayName: String,
                inputFormat: PadInputFormat,
                cropScale: Float
            ) = Result.failure<AntiSpoofModelInfo>(UnsupportedOperationException())
            override fun removeCustomModel() = AntiSpoofModelInfo()
            override fun setHardwareAccelerationMode(mode: HardwareAccelerationMode) = Unit
            override fun evaluate(
                alignedFaceBitmap: Bitmap,
                sensitivity: Float,
                enabled: Boolean,
                contextFaceBitmap: Bitmap?
            ) = AntiSpoofResult.Spoof(liveScore = 0.21f, source = "BUILTIN_SIGNAL", reason = "SCREEN_MOIRE_DETECTED")
            override fun close() = Unit
        }

        val bmp = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        val out = TerminalFaceProcessor.extractAndMatch(
            embeddingEngine = fakeEngine,
            crop = bmp,
            normMode = ModelNormalizationMode.MINUS_ONE_TO_ONE,
            cachedTemplates = emptyList(),
            config = TerminalConfig(antiSpoofingEnabled = true),
            shouldReportNoMatch = { true },
            antiSpoofEngine = fakeSpoofBlock
        )
        assertTrue(out is FaceRecognitionOutcome.Failed)
        assertEquals("ANTI_SPOOF_FAILED", (out as FaceRecognitionOutcome.Failed).code)
        assertFalse("Embedding inference must be skipped when anti-spoofing blocks frame", inferenceCalled)
    }

    @Test
    fun `bundled MiniFASNetV2 asset matches expected size TFL3 header and SHA-256`() {
        val bytes = context.assets.open(AntiSpoofModelCatalog.BUNDLED_ASSET_PATH).use { it.readBytes() }
        assertEquals(1_850_744, bytes.size)
        assertEquals('T'.code.toByte(), bytes[4])
        assertEquals('F'.code.toByte(), bytes[5])
        assertEquals('L'.code.toByte(), bytes[6])
        assertEquals('3'.code.toByte(), bytes[7])
        val sha256 = MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }
        assertEquals(
            "4ff758f470b757d9005b418c9978693f09b8f2a5e7b7ee848c160db21208e1b2",
            sha256
        )
    }

    @Test
    fun `AntiSpoofModelCatalog validates TFL3 streaming import and persists custom library metadata`() {
        val catalog = AntiSpoofModelCatalog(context)
        val tmpInvalid = File(catalog.customModelsDir(), "invalid_test.tmp")
        val badBytes = ByteArray(60 * 1024) { 0x01 }
        val invalidRes = runCatching {
            catalog.streamToTempFileAndValidate(ByteArrayInputStream(badBytes), tmpInvalid)
        }
        assertTrue("Expected non-TFL3 file to be rejected", invalidRes.isFailure)
        assertFalse("Temp file must be deleted on validation failure", tmpInvalid.exists())

        val validBytes = ByteArray(60 * 1024) { 0x00 }.apply {
            this[4] = 'T'.code.toByte()
            this[5] = 'F'.code.toByte()
            this[6] = 'L'.code.toByte()
            this[7] = '3'.code.toByte()
        }
        val tmpValid = File(catalog.customModelsDir(), "valid_test.tmp")
        val streamed = catalog.streamToTempFileAndValidate(ByteArrayInputStream(validBytes), tmpValid)
        assertEquals(60L * 1024L, streamed.sizeBytes)
        assertEquals(64, streamed.sha256.length)
        tmpValid.delete()

        val entry = AntiSpoofCatalogEntry(
            key = "custom:pad_test01",
            displayName = "Custom PAD Test",
            fileName = "custom_pad.tflite",
            storedFileName = "custom_pad_test01.tflite",
            isBuiltIn = false,
            inputWidth = 128,
            inputHeight = 128,
            isNchw = false,
            inputFormat = PadInputFormat.RGB_0_1,
            cropScale = 1.5f,
            outputClasses = 2,
            sha256 = streamed.sha256,
            fileSizeBytes = streamed.sizeBytes,
            importedAtUtcMs = 1_000L
        )
        catalog.saveCustomCatalog(listOf(entry))
        val reloaded = catalog.loadCustomCatalog()
        assertEquals(1, reloaded.size)
        assertEquals("custom:pad_test01", reloaded[0].key)
        assertEquals(PadInputFormat.RGB_0_1, reloaded[0].inputFormat)
        assertEquals(1.5f, reloaded[0].cropScale, 0.001f)
        assertFalse(reloaded[0].isNchw)
        catalog.saveCustomCatalog(emptyList())
    }

    @Test
    fun `TfliteAntiSpoofEngine refuses deleting built-in key and persists default AUTO light settings`() = runTest {
        val catalog = AntiSpoofModelCatalog(context)
        catalog.persistActiveKey(AntiSpoofModelCatalog.BUNDLED_MODEL_KEY)

        val engine = TfliteAntiSpoofEngine(context)
        try {
            val before = engine.getModelInfo()
            val afterDelete = engine.removeCustomModel(AntiSpoofModelCatalog.BUNDLED_MODEL_KEY)
            assertEquals(before.modelKey, afterDelete.modelKey)
            assertEquals(AntiSpoofModelCatalog.BUNDLED_MODEL_KEY, catalog.readPersistedActiveKey())

            // Without Android native LiteRT JNI on JVM host, evaluate safely falls back to signal screening
            val bmp = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
            val result = engine.evaluate(bmp, sensitivity = 0.55f, enabled = true)
            assertTrue(result is AntiSpoofResult.Pass || result is AntiSpoofResult.Spoof)
            bmp.recycle()
        } finally {
            engine.close()
        }

        // Verify DataStore default light mode and threshold persistence
        assertEquals(FlashLightMode.AUTO, prefsStore.getConfig().defaultLightMode)
        assertEquals(65f, prefsStore.getConfig().autoLightThresholdLuma, 0.01f)
        prefsStore.updateConfig { it.copy(defaultLightMode = FlashLightMode.ON, autoLightThresholdLuma = 80f) }
        assertEquals(FlashLightMode.ON, prefsStore.getConfig().defaultLightMode)
        assertEquals(80f, prefsStore.getConfig().autoLightThresholdLuma, 0.01f)
    }

    private fun fakeEmbeddingEngine(onExtract: () -> EmbeddingResult): FaceEmbeddingEngine {
        val info = ModelInfo(isAvailable = true, modelId = "test", sha256 = "shaT")
        return object : FaceEmbeddingEngine {
            override fun getModelInfo(): ModelInfo = info
            override fun listAvailableModels(): List<BiometricModelOption> = emptyList()
            override fun reloadModel(): ModelInfo = info
            override fun setHardwareAccelerationMode(mode: HardwareAccelerationMode): ModelInfo = info
            override fun selectModel(modelKey: String): Result<ModelInfo> = Result.failure(UnsupportedOperationException())
            override fun importModelFromUri(uri: Uri, displayName: String, activateImmediately: Boolean): Result<BiometricModelOption> =
                Result.failure(UnsupportedOperationException())
            override fun importModelFromBytes(bytes: ByteArray, displayName: String, activateImmediately: Boolean): Result<BiometricModelOption> =
                Result.failure(UnsupportedOperationException())
            override fun removeCustomModel(modelKey: String): Result<ModelInfo> = Result.failure(UnsupportedOperationException())
            override fun exportImportedModelBytes(): ByteArray? = null
            override fun removeImportedModel(): ModelInfo = info
            override fun extractEmbedding(alignedFaceBitmap: Bitmap, normalizationMode: ModelNormalizationMode): EmbeddingResult = onExtract()
            override fun close() = Unit
        }
    }
}
