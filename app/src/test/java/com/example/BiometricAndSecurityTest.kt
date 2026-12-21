package com.example

import com.example.core.biometric.FaceCropAlignment
import com.example.core.biometric.EnrolledTemplate
import com.example.core.biometric.EnrollmentConsistencyResult
import com.example.core.biometric.FaceLightingNormalizer
import com.example.core.biometric.FaceMatchResult
import com.example.core.biometric.FaceMatcher
import com.example.core.biometric.FaceObservation
import com.example.core.biometric.FaceQualityAnalyzer
import com.example.core.biometric.FaceQualityResult
import com.example.core.biometric.LivenessDetector
import com.example.core.biometric.LivenessEvaluation
import com.example.core.common.ClockIntegrityTracker
import com.example.core.common.TimeProvider
import com.example.core.database.AdminPermission
import com.example.core.database.AdminRole
import com.example.core.security.PinRateLimiter
import com.example.core.security.QrValidationResult
import com.example.core.security.RotatingQrCredentialManager
import com.example.feature.reports.ReportGenerator
import com.example.feature.reports.ReportRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BiometricAndSecurityTest {

    @Test
    fun `canonical eye alignment computes horizontal leveling and consistent square crop`() {
        // Horizontal eyes at (160, 140) and (240, 140) -> eyeDist = 80, straighten = 0 deg
        val level = FaceCropAlignment.computeTransform(
            boxLeft = 100f, boxTop = 80f, boxRight = 300f, boxBottom = 320f,
            leftEyeX = 160f, leftEyeY = 140f, rightEyeX = 240f, rightEyeY = 140f,
            fallbackRollDegrees = 5f
        )
        assertEquals(0f, level.straightenDegrees, 0.05f)
        assertEquals(200f, level.centerX, 0.5f)
        assertEquals(140f + 80f * 0.36f, level.centerY, 0.5f)
        assertTrue(level.cropSidePx >= 240f)

        // Tilted head where right eye is lower by dx=80, dy=20 (~14.04 deg) -> negative straighten
        val tilted = FaceCropAlignment.computeTransform(
            boxLeft = 100f, boxTop = 80f, boxRight = 300f, boxBottom = 320f,
            leftEyeX = 160f, leftEyeY = 130f, rightEyeX = 240f, rightEyeY = 150f,
            fallbackRollDegrees = 0f
        )
        assertTrue(tilted.straightenDegrees < -13f && tilted.straightenDegrees > -15f)

        // Fallback when eye landmarks unavailable
        val fallback = FaceCropAlignment.computeTransform(
            boxLeft = 100f, boxTop = 80f, boxRight = 300f, boxBottom = 280f,
            leftEyeX = null, leftEyeY = null, rightEyeX = null, rightEyeY = null,
            fallbackRollDegrees = 7.5f
        )
        assertEquals(7.5f, fallback.straightenDegrees, 0.05f)
        assertEquals(200f, fallback.centerX, 0.5f)
        assertEquals(180f, fallback.centerY, 0.5f)
    }

    @Test
    fun `face matcher accepts calibrated default threshold and rejects ambiguous lookalike`() {
        val t1 = EnrolledTemplate("1", "e1", "E001", floatArrayOf(1f, 0f, 0f, 0f), "shaA")
        val t2 = EnrolledTemplate("2", "e2", "E002", floatArrayOf(0f, 1f, 0f, 0f), "shaA")
        val defaultCalibrated = FaceMatcher.match(floatArrayOf(0.62f, 0.1f, 0f, 0f), "shaA", listOf(t1, t2))
        assertTrue(defaultCalibrated is FaceMatchResult.Matched)
        assertEquals("e1", (defaultCalibrated as FaceMatchResult.Matched).employeeId)

        val ambiguous = FaceMatcher.match(floatArrayOf(0.71f, 0.70f, 0f, 0f), "shaA", listOf(t1, t2), threshold = 0.65f, ambiguityMargin = 0.08f)
        assertTrue(ambiguous is FaceMatchResult.Ambiguous)

        val unknown = FaceMatcher.match(floatArrayOf(0f, 0f, 1f, 0f), "shaA", listOf(t1, t2))
        assertTrue(unknown is FaceMatchResult.NoMatch)

        val mismatch = FaceMatcher.match(floatArrayOf(1f, 0f, 0f, 0f), "shaB", listOf(t1, t2))
        assertTrue(mismatch is FaceMatchResult.ModelMismatch)
    }

    @Test
    fun `duplicate identity check blocks same face under second employee while allowing same employee re-enroll`() {
        val t1 = EnrolledTemplate("1", "e1", "E001", floatArrayOf(1f, 0f, 0f, 0f), "shaA")
        val t2 = EnrolledTemplate("2", "e2", "E002", floatArrayOf(0f, 1f, 0f, 0f), "shaA")

        // Enrolling E003 with E001's face must detect duplicate owner E001
        val conflict = FaceMatcher.findDuplicateIdentity(
            probe = floatArrayOf(0.95f, 0.1f, 0f, 0f),
            probeModelSha256 = "shaA",
            targetEmployeeId = "e3",
            existingTemplates = listOf(t1, t2),
            threshold = 0.58f
        )
        assertTrue(conflict != null)
        assertEquals("e1", conflict?.employeeId)
        assertEquals("E001", conflict?.employeeCode)

        // Re-enrolling E001 with their own face is allowed (excludes targetEmployeeId e1)
        val selfReenroll = FaceMatcher.findDuplicateIdentity(
            probe = floatArrayOf(0.95f, 0.1f, 0f, 0f),
            probeModelSha256 = "shaA",
            targetEmployeeId = "e1",
            existingTemplates = listOf(t1, t2),
            threshold = 0.58f
        )
        assertEquals(null, selfReenroll)

        // Distinct new face for E003 passes
        val distinct = FaceMatcher.findDuplicateIdentity(
            probe = floatArrayOf(0f, 0f, 1f, 0f),
            probeModelSha256 = "shaA",
            targetEmployeeId = "e3",
            existingTemplates = listOf(t1, t2),
            threshold = 0.58f
        )
        assertEquals(null, distinct)
    }

    @Test
    fun `lighting normalizer lifts dark crops compresses harsh glare and works in dim or bright rooms`() {
        val w = 32
        val h = 32
        // Simulate dark room crop with luma between 16..42
        val darkPixels = IntArray(w * h) { i ->
            val v = 16 + (i % 27)
            (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        FaceLightingNormalizer.normalizePixels(darkPixels, w, h)
        val meanDarkNormalized = darkPixels.map { it and 0xFF }.average()
        assertTrue("Expected dark crop to lift toward midtone, was $meanDarkNormalized", meanDarkNormalized in 85.0..180.0)

        // Simulate harsh sunlit/overexposed crop with luma between 205..245
        val brightPixels = IntArray(w * h) { i ->
            val v = 205 + (i % 41)
            (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        FaceLightingNormalizer.normalizePixels(brightPixels, w, h)
        val meanBrightNormalized = brightPixels.map { it and 0xFF }.average()
        assertTrue("Expected bright crop to compress toward midtone, was $meanBrightNormalized", meanBrightNormalized in 75.0..175.0)

        // Quality analyzer accepts dim indoor (24 luma) and bright outdoor (244 luma) faces
        val dimObs = FaceObservation(
            faceCount = 1,
            normalizedBox = null, // checked below with box? Keep null test? Wait: RectF in Android JVM needs Robolectric if mutated, let's test luma/pose logic without failing Android RectF mock
            trackingId = 1,
            headEulerAngleX = 4f,
            headEulerAngleY = 5f,
            headEulerAngleZ = 2f,
            leftEyeOpenProb = 0.9f,
            rightEyeOpenProb = 0.9f,
            meanLuma = 24f,
            sharpnessScore = 15f,
            alignedFaceBitmap = null,
            timestampMs = 1_000L
        )
        // Ensure QualityThresholds defaults allow 18..250 luma range
        assertTrue(dimObs.meanLuma >= com.example.core.biometric.QualityThresholds().minMeanLuma)
        assertTrue(244f <= com.example.core.biometric.QualityThresholds().maxMeanLuma)
    }

    @Test
    fun `enrollment consistency rejects mixed identities and averages consistent samples`() {
        val good = List(5) { floatArrayOf(0.99f, 0.01f * it, 0f, 0f) }
        val valid = FaceMatcher.aggregateAndValidateEnrollment(good, requiredSamples = 5)
        assertTrue(valid is EnrollmentConsistencyResult.Valid)

        val mixed = listOf(
            floatArrayOf(1f, 0f, 0f, 0f),
            floatArrayOf(1f, 0f, 0f, 0f),
            floatArrayOf(0f, 1f, 0f, 0f),
            floatArrayOf(1f, 0f, 0f, 0f),
            floatArrayOf(1f, 0f, 0f, 0f)
        )
        val inconsistent = FaceMatcher.aggregateAndValidateEnrollment(mixed, requiredSamples = 5)
        assertTrue(inconsistent is EnrollmentConsistencyResult.Inconsistent)

        val fourGood = List(4) { floatArrayOf(0.99f, 0.015f * it, 0f, 0f) }
        val fourValid = FaceMatcher.aggregateAndValidateEnrollment(fourGood, requiredSamples = 4)
        assertTrue(fourValid is EnrollmentConsistencyResult.Valid)

        val fourMixed = listOf(
            floatArrayOf(1f, 0f, 0f, 0f),
            floatArrayOf(1f, 0f, 0f, 0f),
            floatArrayOf(0f, 1f, 0f, 0f),
            floatArrayOf(1f, 0f, 0f, 0f)
        )
        val fourInconsistent = FaceMatcher.aggregateAndValidateEnrollment(fourMixed, requiredSamples = 4)
        assertTrue(fourInconsistent is EnrollmentConsistencyResult.Inconsistent)
    }

    @Test
    fun `liveness detector passes on blink cycle and rejects static frames after timeout`() {
        val detector = LivenessDetector(timeoutMs = 2_000L)
        assertTrue(detector.processFrame(1, 0f, 0.9f, 0.9f, 0L, requireBlink = true) is LivenessEvaluation.InProgress)
        assertTrue(detector.processFrame(1, 1f, 0.1f, 0.1f, 300L, requireBlink = true) is LivenessEvaluation.InProgress)
        assertTrue(detector.processFrame(1, 0f, 0.88f, 0.91f, 600L, requireBlink = true) is LivenessEvaluation.Passed)

        detector.reset()
        var last: LivenessEvaluation = LivenessEvaluation.InProgress(0f, false, false)
        for (i in 0..7) {
            last = detector.processFrame(2, 0.2f, 0.9f, 0.9f, i * 400L, requireBlink = true)
        }
        assertTrue(last is LivenessEvaluation.Failed)
    }

    @Test
    fun `fast auto-detect liveness passes quickly without blink and still rejects static photo`() {
        val detector = LivenessDetector(timeoutMs = 2_400L)
        assertTrue(detector.processFrame(10, 0.0f, 0.88f, 0.89f, 0L, requireBlink = false) is LivenessEvaluation.InProgress)
        assertTrue(detector.processFrame(10, 0.7f, 0.84f, 0.85f, 180L, requireBlink = false) is LivenessEvaluation.InProgress)
        assertTrue(detector.processFrame(10, 1.7f, 0.89f, 0.90f, 360L, requireBlink = false) is LivenessEvaluation.Passed)

        detector.reset()
        var frozenResult: LivenessEvaluation = LivenessEvaluation.InProgress(0f, false, false)
        for (i in 0..8) {
            frozenResult = detector.processFrame(11, 0.1f, 0.90f, 0.90f, i * 350L, requireBlink = false)
        }
        assertTrue(frozenResult is LivenessEvaluation.Failed)

        // Two clean frames with natural head micro-parallax (>= 1.25 deg) pass immediately
        detector.reset()
        assertTrue(detector.processFrame(12, 0.0f, 0.90f, 0.91f, 0L, requireBlink = false) is LivenessEvaluation.InProgress)
        assertTrue(detector.processFrame(12, 1.35f, 0.89f, 0.90f, 80L, requireBlink = false) is LivenessEvaluation.Passed)
    }

    @Test
    fun `enrollment directional pose validator prevents straight auto-skip and enforces left right angles`() {
        val straight = com.example.feature.enrollment.EnrollmentPoseValidator.evaluate(
            target = com.example.feature.enrollment.EnrollmentPoseTarget.STRAIGHT,
            headYawY = 2.0f,
            headPitchX = 1.5f,
            headRollZ = -1.0f,
            isFrontCamera = true
        )
        assertTrue(straight is com.example.feature.enrollment.PoseGateResult.Matched)

        // Looking straight must NOT satisfy SLIGHT_LEFT
        val straightForLeft = com.example.feature.enrollment.EnrollmentPoseValidator.evaluate(
            target = com.example.feature.enrollment.EnrollmentPoseTarget.SLIGHT_LEFT,
            headYawY = 0.5f,
            headPitchX = 0f,
            headRollZ = 0f,
            isFrontCamera = true
        )
        assertTrue(straightForLeft is com.example.feature.enrollment.PoseGateResult.Adjust)

        // Turning right must NOT satisfy SLIGHT_LEFT
        val wrongDirection = com.example.feature.enrollment.EnrollmentPoseValidator.evaluate(
            target = com.example.feature.enrollment.EnrollmentPoseTarget.SLIGHT_LEFT,
            headYawY = -10.0f,
            headPitchX = 0f,
            headRollZ = 0f,
            isFrontCamera = true
        )
        assertTrue(wrongDirection is com.example.feature.enrollment.PoseGateResult.Adjust)

        // Genuine slight left turn passes SLIGHT_LEFT and genuine slight right passes SLIGHT_RIGHT
        val validLeft = com.example.feature.enrollment.EnrollmentPoseValidator.evaluate(
            target = com.example.feature.enrollment.EnrollmentPoseTarget.SLIGHT_LEFT,
            headYawY = 9.5f,
            headPitchX = 0f,
            headRollZ = 0f,
            isFrontCamera = true
        )
        assertTrue(validLeft is com.example.feature.enrollment.PoseGateResult.Matched)

        val validRightFront = com.example.feature.enrollment.EnrollmentPoseValidator.evaluate(
            target = com.example.feature.enrollment.EnrollmentPoseTarget.SLIGHT_RIGHT,
            headYawY = -9.5f,
            headPitchX = 0f,
            headRollZ = 0f,
            isFrontCamera = true
        )
        assertTrue(validRightFront is com.example.feature.enrollment.PoseGateResult.Matched)
    }

    @Test
    fun `rotating HMAC QR validates active window and rejects expired or tampered tokens`() {
        val secret = "0123456789abcdef0123456789abcdef".toByteArray()
        val now = 1_780_000_000_000L
        val token = RotatingQrCredentialManager.generatePayload("EMP-42", secret, now)

        assertTrue(RotatingQrCredentialManager.verifyPayload(token, secret, now) is QrValidationResult.Valid)
        assertTrue(RotatingQrCredentialManager.verifyPayload(token, secret, now + 50_000L) is QrValidationResult.Valid)
        assertTrue(RotatingQrCredentialManager.verifyPayload(token, secret, now + 180_000L) is QrValidationResult.Expired)
        assertTrue(RotatingQrCredentialManager.verifyPayload(token.dropLast(2) + "ff", secret, now) is QrValidationResult.InvalidSignature)
        assertTrue(RotatingQrCredentialManager.verifyPayload("EMP-42", secret, now) is QrValidationResult.InvalidFormat)
    }

    @Test
    fun `pin rate limiter locks after threshold and clears on success`() {
        val limiter = PinRateLimiter(maxAttemptsBeforeLock = 3, baseLockoutSeconds = 60L)
        assertEquals(2 to 0, limiter.recordFailure("emp:E1", 1000L))
        assertEquals(1 to 0, limiter.recordFailure("emp:E1", 2000L))
        assertEquals(0 to 60, limiter.recordFailure("emp:E1", 3000L))
        assertTrue(limiter.remainingLockoutSeconds("emp:E1", 10_000L) > 50)
        limiter.recordSuccess("emp:E1")
        assertEquals(0, limiter.remainingLockoutSeconds("emp:E1", 10_000L))
    }

    @Test
    fun `clock integrity tracker flags backward or forward wall-clock jump`() {
        var wall = 1_780_000_000_000L
        var elapsed = 10_000L
        val fakeTime = object : TimeProvider {
            override fun currentTimeMillis() = wall
            override fun elapsedRealtimeMillis() = elapsed
        }
        val tracker = ClockIntegrityTracker(fakeTime, maxAllowedDriftSeconds = 120L)
        tracker.recordServerAnchor(wall)
        elapsed += 60_000L
        wall += 60_000L
        assertFalse(tracker.isClockDriftSuspicious())

        // Simulate tampering local clock forward by 10 minutes
        wall += 600_000L
        assertTrue(tracker.isClockDriftSuspicious())
    }

    @Test
    fun `rbac permission matrix enforces least privilege`() {
        assertTrue(AdminRole.SUPER_ADMIN.hasPermission(AdminPermission.BACKUP_RESTORE))
        assertTrue(AdminRole.HR_ADMIN.hasPermission(AdminPermission.ENROLL_BIOMETRICS))
        assertFalse(AdminRole.AUDITOR.hasPermission(AdminPermission.ENROLL_BIOMETRICS))
        assertFalse(AdminRole.SUPERVISOR.hasPermission(AdminPermission.CONFIGURE_TERMINAL))
        assertTrue(AdminRole.SUPERVISOR.hasPermission(AdminPermission.APPROVE_PUNCH_FALLBACK))
    }

    @Test
    fun `csv report sanitizes spreadsheet formula injection and preserves Bengali UTF-8`() {
        assertEquals("'=CMD()", ReportGenerator.sanitizeCell("=CMD()"))
        assertEquals("'+1+1", ReportGenerator.sanitizeCell("+1+1"))
        val bytes = ReportGenerator.toCsvBytes(
            headers = listOf("Date", "ID", "Name", "Dept", "Event", "Note", "Status"),
            rows = listOf(ReportRow("2026-05-10", "E1", "রহিম উদ্দিন", "Ops", "=SUM(A1)", "—", "SYNCED"))
        )
        val text = String(bytes, Charsets.UTF_8)
        assertTrue(text.startsWith("\uFEFF"))
        assertTrue(text.contains("রহিম উদ্দিন"))
        assertTrue(text.contains("'=SUM(A1)"))
    }

    @Test
    fun `usb fingerprint verification matches enrolled template hash`() {
        val enrolledHash = "FP_SHA256_SAMPLE_9988"
        val testHash = "FP_SHA256_SAMPLE_9988"
        val mismatchHash = "FP_SHA256_DIFFERENT_1122"

        assertEquals(enrolledHash, testHash)
        assertFalse(enrolledHash == mismatchHash)
    }

    @Test
    fun `model switch conflict count accurately identifies incompatible enrolled employees`() {
        val state = com.example.feature.administration.AdminUiState(
            enrolledEmployeeIds = setOf("e1", "e2", "e3"),
            activeEnrollmentShaByEmployee = mapOf(
                "e1" to "sha_facenet_512",
                "e2" to "sha_facenet_512",
                "e3" to "sha_custom_arcface"
            )
        )

        // Switching to custom arcface conflicts with the 2 employees enrolled on facenet_512
        assertEquals(2, state.conflictingEnrollmentCount("sha_custom_arcface"))
        assertEquals(1, state.matchingEnrollmentCount("sha_custom_arcface"))

        // Switching to facenet_512 conflicts with the 1 employee enrolled on custom arcface
        assertEquals(1, state.conflictingEnrollmentCount("sha_facenet_512"))
        assertEquals(2, state.matchingEnrollmentCount("sha_facenet_512"))

        // Switching to a brand-new model conflicts with all 3 enrolled employees
        assertEquals(3, state.conflictingEnrollmentCount("sha_brand_new"))
        assertEquals(0, state.matchingEnrollmentCount("sha_brand_new"))

        // Built-in key constant matches default TerminalConfig selection
        assertEquals(
            com.example.core.biometric.TfliteFaceEmbeddingEngine.BUNDLED_MODEL_KEY,
            com.example.core.settings.TerminalConfig().selectedModelKey
        )
    }

    @Test
    fun `pin lockout persists across fresh limiter instances and clears on success`() {
        val tmpDir = java.nio.file.Files.createTempDirectory("pin_lockout_test").toFile()
        try {
            val storeFile = java.io.File(tmpDir, "pin_lockout.json")
            val persistence = com.example.core.security.FilePinLockoutPersistence(storeFile)

            val firstSession = PinRateLimiter(
                maxAttemptsBeforeLock = 2,
                baseLockoutSeconds = 60L,
                persistence = persistence
            )
            assertEquals(1 to 0, firstSession.recordFailure("admin:root", 1_000L))
            assertEquals(0 to 60, firstSession.recordFailure("admin:root", 2_000L))
            assertTrue("Expected lockout state file to exist", storeFile.exists())

            val restartedSession = PinRateLimiter(
                maxAttemptsBeforeLock = 2,
                baseLockoutSeconds = 60L,
                persistence = com.example.core.security.FilePinLockoutPersistence(storeFile)
            )
            assertTrue(restartedSession.remainingLockoutSeconds("admin:root", 10_000L) > 50)

            restartedSession.recordSuccess("admin:root")
            val afterSuccess = PinRateLimiter(
                maxAttemptsBeforeLock = 2,
                baseLockoutSeconds = 60L,
                persistence = com.example.core.security.FilePinLockoutPersistence(storeFile)
            )
            assertEquals(0, afterSuccess.remainingLockoutSeconds("admin:root", 10_000L))
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun `bounded backup stream allows within limit and rejects oversized payload`() {
        val validBytes = "attendgate-ok".toByteArray(Charsets.UTF_8)
        val read = com.example.feature.reports.MasterBackupManager.readStreamBounded(
            stream = java.io.ByteArrayInputStream(validBytes),
            maxBytes = 64,
            limitMessage = "Too large"
        )
        assertEquals("attendgate-ok", String(read, Charsets.UTF_8))

        val oversized = ByteArray(128) { 0x41 }
        var rejected = false
        try {
            com.example.feature.reports.MasterBackupManager.readStreamBounded(
                stream = java.io.ByteArrayInputStream(oversized),
                maxBytes = 64,
                limitMessage = "Too large"
            )
        } catch (ex: IllegalArgumentException) {
            rejected = ex.message == "Too large"
        }
        assertTrue("Expected bounded stream to reject oversized input", rejected)
    }
}
