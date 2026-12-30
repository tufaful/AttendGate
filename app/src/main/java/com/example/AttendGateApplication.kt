package com.example

import android.app.Application
import com.example.core.audio.AndroidVoiceFeedbackManager
import com.example.core.audio.VoiceFeedbackController
import com.example.core.biometric.AntiSpoofEngine
import com.example.core.biometric.FaceEmbeddingEngine
import com.example.core.biometric.TfliteAntiSpoofEngine
import com.example.core.biometric.TfliteFaceEmbeddingEngine
import com.example.core.common.ClockIntegrityTracker
import com.example.core.common.SystemTimeProvider
import com.example.core.common.TimeProvider
import com.example.core.database.AttendGateDatabase
import com.example.core.security.DeviceHealthMonitor
import com.example.core.security.KeystoreSecretCipher
import com.example.core.security.PinRateLimiter
import com.example.core.security.SecretCipher
import com.example.core.settings.TerminalPreferencesStore
import com.example.data.repository.AttendanceRepository
import com.example.feature.reports.MasterBackupManager
import com.example.feature.reports.ReportExportManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Explicit constructor-injection dependency graph for the 100% offline local terminal application.
 * Keeps dependency boundaries strict and unit-testable without annotation-processor overhead.
 */
class AppContainer(application: Application) {
    val timeProvider: TimeProvider = SystemTimeProvider()
    val clockIntegrityTracker = ClockIntegrityTracker(timeProvider)
    val secretCipher: SecretCipher = KeystoreSecretCipher()
    val deviceHealthMonitor = DeviceHealthMonitor(application)
    val database: AttendGateDatabase = AttendGateDatabase.create(application)
    val preferencesStore = TerminalPreferencesStore(application, secretCipher)
    val pinRateLimiter = PinRateLimiter(
        persistence = com.example.core.security.FilePinLockoutPersistence(
            java.io.File(application.filesDir, "security/pin_lockout.json")
        )
    )
    val voiceFeedbackController: VoiceFeedbackController = AndroidVoiceFeedbackManager(application, timeProvider)
    val faceEmbeddingEngine: FaceEmbeddingEngine = TfliteFaceEmbeddingEngine(application)
    val antiSpoofEngine: AntiSpoofEngine = TfliteAntiSpoofEngine(application)
    val usbFingerprintDeviceManager = com.example.core.biometric.UsbFingerprintDeviceManager(application)
    val attendanceRepository = AttendanceRepository(
        db = database,
        secretCipher = secretCipher,
        prefsStore = preferencesStore,
        timeProvider = timeProvider,
        clockIntegrityTracker = clockIntegrityTracker,
        pinRateLimiter = pinRateLimiter
    )
    val reportExportManager = ReportExportManager(application)
    val masterBackupManager = MasterBackupManager(application)
}

class AttendGateApplication : Application() {
    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        appScope.launch {
            runCatching { container.attendanceRepository.enforceLogRetention() }
        }
    }
}
