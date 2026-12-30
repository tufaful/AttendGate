package com.example.feature.reports

import com.example.core.biometric.HardwareAccelerationMode
import com.example.core.biometric.ModelNormalizationMode
import com.example.core.camera.AutoLightController
import com.example.core.camera.FlashLightMode
import com.example.core.database.AdminUserEntity
import com.example.core.database.AttendanceCorrectionEntity
import com.example.core.database.AuditLogEntity
import com.example.core.database.DepartmentEntity
import com.example.core.database.DesignationEntity
import com.example.core.database.DeviceSyncLogEntity
import com.example.core.database.PunchEventEntity
import com.example.core.database.ShiftEntity
import com.example.core.database.TerminalPunchMode
import com.example.core.database.TerminalStatus
import com.example.core.localization.AppLanguage
import com.example.core.settings.TerminalConfig

enum class MasterRestoreMode {
    MERGE,
    REPLACE_ALL
}

data class MasterBackupEnvelope(
    val format: String = FORMAT_ID,
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val kdf: String = "PBKDF2WithHmacSHA256",
    val iterations: Int = 120_000,
    val saltBase64: String,
    val cipher: String = "AES/GCM/NoPadding",
    val ivBase64: String,
    val createdAtUtc: String,
    val sourceTerminalId: String,
    val ciphertextBase64: String
) {
    companion object {
        const val FORMAT_ID = "ATTENDGATE_MASTER_BACKUP"
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

data class MasterBackupPayload(
    val schemaVersion: Int = MasterBackupEnvelope.CURRENT_SCHEMA_VERSION,
    val exportedAtUtc: String,
    val sourceTerminalId: String,
    val payloadSha256: String,
    val bundleJson: String
)

data class MasterEmployeeBackup(
    val id: String,
    val employeeCode: String,
    val fullName: String,
    val fullNameBn: String = "",
    val departmentName: String,
    val departmentNameBn: String = "",
    val designationTitle: String,
    val designationTitleBn: String = "",
    val photoUri: String? = null,
    val joiningDate: String,
    val status: String,
    val shiftId: String? = null,
    val pinHash: String? = null,
    val pinSalt: String? = null,
    /** Decrypted 32-byte HMAC secret encoded as Base64 so it can be re-encrypted on another device. */
    val qrSecretPlainB64: String = "",
    val fingerprintTemplateHash: String? = null,
    val pinEnabled: Boolean = true,
    val qrEnabled: Boolean = true,
    val fingerprintEnabled: Boolean = true,
    val createdAtUtcMs: Long,
    val updatedAtUtcMs: Long,
    val syncStatus: String
)

data class MasterFaceEnrollmentBackup(
    val id: String,
    val employeeId: String,
    /** Decrypted little-endian float32 embedding bytes encoded as Base64 for cross-device re-encryption. */
    val embeddingBytesB64: String,
    val embeddingDim: Int,
    val modelId: String,
    val modelSha256: String,
    val sampleCount: Int,
    val consistencyScore: Float,
    val status: String,
    val consentGranted: Boolean,
    val consentTimestampUtcMs: Long,
    val enrolledByAdminId: String,
    val enrolledByAdminName: String,
    val revokedByAdminId: String? = null,
    val revokedAtUtcMs: Long? = null,
    val revocationReason: String? = null,
    val createdAtUtcMs: Long,
    val expiresAtUtcMs: Long? = null,
    val syncStatus: String
)

data class MasterBinaryAsset(
    val fileName: String,
    val sha256: String,
    val bytesBase64: String
)

data class MasterEmployeePhotoAsset(
    val employeeId: String,
    val fileName: String,
    val bytesBase64: String
)

data class TerminalConfigBackup(
    val terminalId: String = "AG-K40-01",
    val terminalName: String = "Main Entrance Terminal",
    val officeLocation: String = "Head Office",
    val terminalStatus: String = TerminalStatus.ACTIVE.name,
    val isRegistered: Boolean = false,
    val organizationName: String = "Organization Terminal",
    val organizationTimezone: String = "Asia/Dhaka",
    val languageCode: String = AppLanguage.ENGLISH.code,
    val useFrontCamera: Boolean = true,
    val matchThreshold: Float = 0.58f,
    val ambiguityMargin: Float = 0.08f,
    val modelNormalizationMode: String = ModelNormalizationMode.MINUS_ONE_TO_ONE.name,
    val livenessRequired: Boolean = true,
    val requireBlinkForLiveness: Boolean = false,
    val adaptiveLightingEnabled: Boolean = true,
    val queueFrontFaceModeEnabled: Boolean = true,
    val minFaceWidthRatio: Float = 0.16f,
    val minBrightnessLuma: Float = 14f,
    val terminalPunchMode: String = TerminalPunchMode.AUTO.name,
    val minInToOutGapMinutes: Int = 30,
    val firstInLastOutEnabled: Boolean = true,
    val duplicateCooldownSeconds: Int = 60,
    val duplicateWindowSeconds: Int = 180,
    val successDisplaySeconds: Int = 3,
    val allowFingerprintFallback: Boolean = true,
    val adminSessionTimeoutMinutes: Int = 15,
    val biometricRetentionDays: Int = 365,
    val logRetentionDays: Int = 90,
    val maxSavedLogs: Int = 300,
    val keepScreenAwake: Boolean = true,
    val standbyDashboardEnabled: Boolean = true,
    val cameraIdleTimeoutSeconds: Int = 10,
    val voiceFeedbackEnabled: Boolean = true,
    val voiceSpeechRate: Float = 1.0f,
    val voiceToneFallbackEnabled: Boolean = true,
    val selectedModelKey: String = "bundled:facenet_512",
    val installedModelName: String = "",
    val installedModelSha256: String = "",
    val hardwareAccelerationMode: String = HardwareAccelerationMode.AUTO_GPU_FALLBACK.name,
    val antiSpoofingEnabled: Boolean = true,
    val antiSpoofingSensitivity: Float = 0.48f,
    val adaptiveTemplateUpdateEnabled: Boolean = false,
    val occlusionDetectionEnabled: Boolean = true,
    val borderlineDoubleFrameEnabled: Boolean = true,
    val defaultLightMode: String = FlashLightMode.AUTO.name,
    val autoLightThresholdLuma: Float = AutoLightController.DEFAULT_TURN_ON_LUMA,
    val wallpaperTheme: String = "AZURE"
) {
    fun toTerminalConfig(): TerminalConfig = TerminalConfig(
        terminalId = terminalId,
        terminalName = terminalName,
        officeLocation = officeLocation,
        terminalStatus = runCatching { TerminalStatus.valueOf(terminalStatus) }.getOrDefault(TerminalStatus.ACTIVE),
        isRegistered = isRegistered,
        organizationName = organizationName,
        organizationTimezone = organizationTimezone,
        language = AppLanguage.fromCode(languageCode),
        useFrontCamera = useFrontCamera,
        matchThreshold = matchThreshold.coerceIn(0.42f, 0.92f),
        ambiguityMargin = ambiguityMargin.coerceIn(0.02f, 0.25f),
        modelNormalizationMode = runCatching {
            ModelNormalizationMode.valueOf(modelNormalizationMode)
        }.getOrDefault(ModelNormalizationMode.MINUS_ONE_TO_ONE),
        livenessRequired = livenessRequired,
        requireBlinkForLiveness = requireBlinkForLiveness,
        adaptiveLightingEnabled = adaptiveLightingEnabled,
        queueFrontFaceModeEnabled = queueFrontFaceModeEnabled,
        minFaceWidthRatio = minFaceWidthRatio.coerceIn(0.14f, 0.45f),
        minBrightnessLuma = minBrightnessLuma.coerceIn(10f, 100f),
        terminalPunchMode = runCatching {
            TerminalPunchMode.valueOf(terminalPunchMode)
        }.getOrDefault(TerminalPunchMode.AUTO),
        minInToOutGapMinutes = minInToOutGapMinutes.coerceIn(0, 720),
        firstInLastOutEnabled = firstInLastOutEnabled,
        duplicateCooldownSeconds = duplicateCooldownSeconds.coerceIn(10, 600),
        duplicateWindowSeconds = duplicateWindowSeconds.coerceIn(30, 1800),
        successDisplaySeconds = successDisplaySeconds.coerceIn(1, 8),
        allowFingerprintFallback = allowFingerprintFallback,
        adminSessionTimeoutMinutes = adminSessionTimeoutMinutes.coerceIn(1, 120),
        biometricRetentionDays = biometricRetentionDays.coerceIn(30, 3650),
        logRetentionDays = logRetentionDays.coerceIn(7, 365),
        maxSavedLogs = maxSavedLogs.coerceIn(50, 5000),
        keepScreenAwake = keepScreenAwake,
        standbyDashboardEnabled = standbyDashboardEnabled,
        cameraIdleTimeoutSeconds = cameraIdleTimeoutSeconds.coerceIn(5, 60),
        voiceFeedbackEnabled = voiceFeedbackEnabled,
        voiceSpeechRate = voiceSpeechRate.coerceIn(0.8f, 1.3f),
        voiceToneFallbackEnabled = voiceToneFallbackEnabled,
        selectedModelKey = selectedModelKey.ifBlank { "bundled:facenet_512" },
        installedModelName = installedModelName,
        installedModelSha256 = installedModelSha256,
        hardwareAccelerationMode = runCatching {
            HardwareAccelerationMode.valueOf(hardwareAccelerationMode)
        }.getOrDefault(HardwareAccelerationMode.AUTO_GPU_FALLBACK),
        antiSpoofingEnabled = antiSpoofingEnabled,
        antiSpoofingSensitivity = antiSpoofingSensitivity.coerceIn(0.25f, 0.90f),
        adaptiveTemplateUpdateEnabled = adaptiveTemplateUpdateEnabled,
        occlusionDetectionEnabled = occlusionDetectionEnabled,
        borderlineDoubleFrameEnabled = borderlineDoubleFrameEnabled,
        defaultLightMode = runCatching {
            FlashLightMode.valueOf(defaultLightMode)
        }.getOrDefault(FlashLightMode.AUTO),
        autoLightThresholdLuma = autoLightThresholdLuma.coerceIn(
            AutoLightController.MIN_THRESHOLD_LUMA,
            AutoLightController.MAX_THRESHOLD_LUMA
        ),
        wallpaperTheme = wallpaperTheme.ifBlank { "AZURE" }
    )

    companion object {
        fun from(cfg: TerminalConfig): TerminalConfigBackup = TerminalConfigBackup(
            terminalId = cfg.terminalId,
            terminalName = cfg.terminalName,
            officeLocation = cfg.officeLocation,
            terminalStatus = cfg.terminalStatus.name,
            isRegistered = cfg.isRegistered,
            organizationName = cfg.organizationName,
            organizationTimezone = cfg.organizationTimezone,
            languageCode = cfg.language.code,
            useFrontCamera = cfg.useFrontCamera,
            matchThreshold = cfg.matchThreshold,
            ambiguityMargin = cfg.ambiguityMargin,
            modelNormalizationMode = cfg.modelNormalizationMode.name,
            livenessRequired = cfg.livenessRequired,
            requireBlinkForLiveness = cfg.requireBlinkForLiveness,
            adaptiveLightingEnabled = cfg.adaptiveLightingEnabled,
            queueFrontFaceModeEnabled = cfg.queueFrontFaceModeEnabled,
            minFaceWidthRatio = cfg.minFaceWidthRatio,
            minBrightnessLuma = cfg.minBrightnessLuma,
            terminalPunchMode = cfg.terminalPunchMode.name,
            minInToOutGapMinutes = cfg.minInToOutGapMinutes,
            firstInLastOutEnabled = cfg.firstInLastOutEnabled,
            duplicateCooldownSeconds = cfg.duplicateCooldownSeconds,
            duplicateWindowSeconds = cfg.duplicateWindowSeconds,
            successDisplaySeconds = cfg.successDisplaySeconds,
            allowFingerprintFallback = cfg.allowFingerprintFallback,
            adminSessionTimeoutMinutes = cfg.adminSessionTimeoutMinutes,
            biometricRetentionDays = cfg.biometricRetentionDays,
            logRetentionDays = cfg.logRetentionDays,
            maxSavedLogs = cfg.maxSavedLogs,
            keepScreenAwake = cfg.keepScreenAwake,
            standbyDashboardEnabled = cfg.standbyDashboardEnabled,
            cameraIdleTimeoutSeconds = cfg.cameraIdleTimeoutSeconds,
            voiceFeedbackEnabled = cfg.voiceFeedbackEnabled,
            voiceSpeechRate = cfg.voiceSpeechRate,
            voiceToneFallbackEnabled = cfg.voiceToneFallbackEnabled,
            selectedModelKey = cfg.selectedModelKey,
            installedModelName = cfg.installedModelName,
            installedModelSha256 = cfg.installedModelSha256,
            hardwareAccelerationMode = cfg.hardwareAccelerationMode.name,
            antiSpoofingEnabled = cfg.antiSpoofingEnabled,
            antiSpoofingSensitivity = cfg.antiSpoofingSensitivity,
            adaptiveTemplateUpdateEnabled = cfg.adaptiveTemplateUpdateEnabled,
            occlusionDetectionEnabled = cfg.occlusionDetectionEnabled,
            borderlineDoubleFrameEnabled = cfg.borderlineDoubleFrameEnabled,
            defaultLightMode = cfg.defaultLightMode.name,
            autoLightThresholdLuma = cfg.autoLightThresholdLuma,
            wallpaperTheme = cfg.wallpaperTheme
        )
    }
}

data class MasterBackupBundle(
    val departments: List<DepartmentEntity> = emptyList(),
    val designations: List<DesignationEntity> = emptyList(),
    val shifts: List<ShiftEntity> = emptyList(),
    val employees: List<MasterEmployeeBackup> = emptyList(),
    val faceEnrollments: List<MasterFaceEnrollmentBackup> = emptyList(),
    val adminUsers: List<AdminUserEntity> = emptyList(),
    val punchEvents: List<PunchEventEntity> = emptyList(),
    val attendanceCorrections: List<AttendanceCorrectionEntity> = emptyList(),
    val deviceSyncLogs: List<DeviceSyncLogEntity> = emptyList(),
    val auditLogs: List<AuditLogEntity> = emptyList(),
    val terminalConfig: TerminalConfigBackup = TerminalConfigBackup(),
    val tfliteModel: MasterBinaryAsset? = null,
    val employeePhotos: List<MasterEmployeePhotoAsset> = emptyList()
)

data class MasterExportSummary(
    val fileName: String,
    val byteSize: Long,
    val employeeCount: Int,
    val faceEnrollmentCount: Int,
    val punchCount: Int,
    val shiftCount: Int,
    val adminCount: Int,
    val hasTfliteModel: Boolean
)

data class MasterRestoreSummary(
    val mode: MasterRestoreMode,
    val shiftsRestored: Int,
    val employeesRestored: Int,
    val faceTemplatesRestored: Int,
    val punchesRestored: Int,
    val adminsRestored: Int,
    val correctionsRestored: Int,
    val settingsRestored: Boolean,
    val modelRestored: Boolean
)
