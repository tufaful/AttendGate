package com.example.feature.terminal

import android.graphics.RectF
import com.example.core.biometric.ModelInfo
import com.example.core.biometric.QualityIssue
import com.example.core.camera.FlashLightMode
import com.example.core.database.EmployeeEntity
import com.example.core.database.PunchEventEntity
import com.example.core.database.TerminalState
import com.example.core.settings.TerminalConfig
import com.example.domain.usecase.attendance.DuplicateReason

data class DailyTerminalStats(
    val presentCount: Int = 0,
    val totalPunches: Int = 0,
    val lateCount: Int = 0
)

sealed interface TerminalResultBanner {
    val createdAtMs: Long

    data class Success(
        val event: PunchEventEntity,
        val missingPreviousOut: Boolean,
        val missingPreviousIn: Boolean,
        val replacedPreviousOutUtcMs: Long?,
        override val createdAtMs: Long,
        val holdDurationMs: Long = 3_000L
    ) : TerminalResultBanner

    data class Duplicate(
        val employeeName: String,
        val employeeNameBn: String,
        val employeeCode: String,
        val previousEventType: String,
        val reason: DuplicateReason?,
        val retryAfterSeconds: Int?,
        override val createdAtMs: Long,
        val employeePhotoUri: String? = null,
        val department: String = "",
        val holdDurationMs: Long = 3_000L
    ) : TerminalResultBanner

    data class Failure(
        val state: TerminalState,
        val code: String,
        val detail: String,
        override val createdAtMs: Long,
        val bestScore: Float? = null,
        val secondScore: Float? = null,
        val thresholdUsed: Float? = null
    ) : TerminalResultBanner
}

data class TerminalUiState(
    val config: TerminalConfig = TerminalConfig(),
    val nowUtcMs: Long = System.currentTimeMillis(),
    val isCameraBound: Boolean = false,
    val hasCameraPermission: Boolean = false,
    val terminalState: TerminalState = TerminalState.INITIALIZING,
    val qualityIssue: QualityIssue? = null,
    val detectedBox: RectF? = null,
    val livenessProgress: Float = 0f,
    val observedSceneLuma: Float = 128f,
    val lightMode: FlashLightMode = FlashLightMode.AUTO,
    val isAutoLightActive: Boolean = false,
    val lightBoostEnabled: Boolean = false,
    val modelInfo: ModelInfo = ModelInfo(isAvailable = false),
    val enrolledTemplateCount: Int = 0,
    val activeBanner: TerminalResultBanner? = null,
    val deviceErrorDetail: String? = null,
    val stats: DailyTerminalStats = DailyTerminalStats(),
    val latestPunch: PunchEventEntity? = null,
    val activeEmployees: List<EmployeeEntity> = emptyList(),
    val isUsbDeviceConnected: Boolean = false,
    val usbDeviceName: String? = null,
    val isCameraActive: Boolean = false,
    val sensorCapabilities: StandbySensorCapabilities = StandbySensorCapabilities(),
    val standbyCountdownSeconds: Int? = null
)
