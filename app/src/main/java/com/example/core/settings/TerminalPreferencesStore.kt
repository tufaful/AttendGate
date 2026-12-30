package com.example.core.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.core.biometric.HardwareAccelerationMode
import com.example.core.biometric.ModelNormalizationMode
import com.example.core.camera.AutoLightController
import com.example.core.camera.FlashLightMode
import com.example.core.database.TerminalPunchMode
import com.example.core.database.TerminalStatus
import com.example.core.localization.AppLanguage
import com.example.core.security.SecretCipher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.terminalDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "attendgate_terminal_prefs"
)

data class TerminalConfig(
    val terminalId: String = "TERM-UNREGISTERED",
    val terminalName: String = "Main Lobby Terminal",
    val officeLocation: String = "Head Office",
    val terminalStatus: TerminalStatus = TerminalStatus.ACTIVE,
    val isRegistered: Boolean = false,
    val organizationName: String = "Single Organization",
    val organizationTimezone: String = "Asia/Dhaka",
    val language: AppLanguage = AppLanguage.ENGLISH,
    val useFrontCamera: Boolean = true,
    val matchThreshold: Float = 0.58f,
    val ambiguityMargin: Float = 0.08f,
    val modelNormalizationMode: ModelNormalizationMode = ModelNormalizationMode.MINUS_ONE_TO_ONE,
    val livenessRequired: Boolean = true,
    val requireBlinkForLiveness: Boolean = false,
    val adaptiveLightingEnabled: Boolean = true,
    val queueFrontFaceModeEnabled: Boolean = true,
    val minFaceWidthRatio: Float = 0.16f,
    val minBrightnessLuma: Float = 14f,
    val terminalPunchMode: TerminalPunchMode = TerminalPunchMode.AUTO,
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
    val hardwareAccelerationMode: HardwareAccelerationMode = HardwareAccelerationMode.AUTO_GPU_FALLBACK,
    val antiSpoofingEnabled: Boolean = true,
    val antiSpoofingSensitivity: Float = 0.48f,
    val adaptiveTemplateUpdateEnabled: Boolean = false,
    val occlusionDetectionEnabled: Boolean = true,
    val borderlineDoubleFrameEnabled: Boolean = true,
    val defaultLightMode: FlashLightMode = FlashLightMode.AUTO,
    val autoLightThresholdLuma: Float = AutoLightController.DEFAULT_TURN_ON_LUMA,
    val wallpaperTheme: String = "AZURE",
    val wallpaperUri: String? = null
)

class TerminalPreferencesStore(
    private val context: Context,
    @Suppress("unused") private val secretCipher: SecretCipher
) {
    private object Keys {
        val TERMINAL_ID = stringPreferencesKey("terminal_id")
        val TERMINAL_NAME = stringPreferencesKey("terminal_name")
        val OFFICE_LOCATION = stringPreferencesKey("office_location")
        val TERMINAL_STATUS = stringPreferencesKey("terminal_status")
        val IS_REGISTERED = booleanPreferencesKey("is_registered")
        val ORG_NAME = stringPreferencesKey("org_name")
        val ORG_TIMEZONE = stringPreferencesKey("org_timezone")
        val LANGUAGE_CODE = stringPreferencesKey("language_code")
        val USE_FRONT_CAMERA = booleanPreferencesKey("use_front_camera")
        val MATCH_THRESHOLD = floatPreferencesKey("match_threshold")
        val AMBIGUITY_MARGIN = floatPreferencesKey("ambiguity_margin")
        val LIVENESS_REQUIRED = booleanPreferencesKey("liveness_required")
        val REQUIRE_BLINK = booleanPreferencesKey("require_blink")
        val MIN_FACE_RATIO = floatPreferencesKey("min_face_ratio")
        val MIN_LUMA = floatPreferencesKey("min_luma")
        val PUNCH_MODE = stringPreferencesKey("terminal_punch_mode")
        val MIN_IN_TO_OUT_GAP_MIN = intPreferencesKey("min_in_to_out_gap_min")
        val FIRST_IN_LAST_OUT = booleanPreferencesKey("first_in_last_out_enabled")
        val DUP_COOLDOWN_SEC = intPreferencesKey("dup_cooldown_sec")
        val DUP_WINDOW_SEC = intPreferencesKey("dup_window_sec")
        val SUCCESS_DISPLAY_SEC = intPreferencesKey("success_display_sec")
        val ALLOW_FINGERPRINT = booleanPreferencesKey("allow_fingerprint")
        val ADMIN_TIMEOUT_MIN = intPreferencesKey("admin_timeout_min")
        val RETENTION_DAYS = intPreferencesKey("retention_days")
        val LOG_RETENTION_DAYS = intPreferencesKey("log_retention_days")
        val MAX_SAVED_LOGS = intPreferencesKey("max_saved_logs")
        val KEEP_SCREEN_AWAKE = booleanPreferencesKey("keep_screen_awake")
        val STANDBY_DASHBOARD_ENABLED = booleanPreferencesKey("standby_dashboard_enabled")
        val CAMERA_IDLE_TIMEOUT_SEC = intPreferencesKey("camera_idle_timeout_sec")
        val VOICE_FEEDBACK_ENABLED = booleanPreferencesKey("voice_feedback_enabled")
        val VOICE_SPEECH_RATE = floatPreferencesKey("voice_speech_rate")
        val VOICE_TONE_FALLBACK = booleanPreferencesKey("voice_tone_fallback")
        val SELECTED_MODEL_KEY = stringPreferencesKey("selected_model_key")
        val MODEL_NAME = stringPreferencesKey("model_name")
        val MODEL_SHA256 = stringPreferencesKey("model_sha256")
        val MODEL_NORMALIZATION = stringPreferencesKey("model_normalization_mode")
        val ADAPTIVE_LIGHTING = booleanPreferencesKey("adaptive_lighting_enabled")
        val HARDWARE_ACCEL_MODE = stringPreferencesKey("hardware_acceleration_mode")
        val ANTI_SPOOFING_ENABLED = booleanPreferencesKey("anti_spoofing_enabled")
        val ANTI_SPOOFING_SENSITIVITY = floatPreferencesKey("anti_spoofing_sensitivity")
        val ADAPTIVE_TEMPLATE_UPDATE = booleanPreferencesKey("adaptive_template_update_enabled")
        val OCCLUSION_DETECTION_ENABLED = booleanPreferencesKey("occlusion_detection_enabled")
        val BORDERLINE_DOUBLE_FRAME = booleanPreferencesKey("borderline_double_frame_enabled")
        val DEFAULT_LIGHT_MODE = stringPreferencesKey("default_light_mode")
        val AUTO_LIGHT_THRESHOLD_LUMA = floatPreferencesKey("auto_light_threshold_luma")
        val WALLPAPER_THEME = stringPreferencesKey("wallpaper_theme")
        val WALLPAPER_URI = stringPreferencesKey("wallpaper_uri")
        val QUEUE_FRONT_FACE_MODE = booleanPreferencesKey("queue_front_face_mode_enabled")
    }

    val configFlow: Flow<TerminalConfig> = context.applicationContext.terminalDataStore.data.map { p ->
        TerminalConfig(
            terminalId = p[Keys.TERMINAL_ID] ?: "AG-K40-01",
            terminalName = p[Keys.TERMINAL_NAME] ?: "Main Entrance Terminal",
            officeLocation = p[Keys.OFFICE_LOCATION] ?: "Head Office",
            terminalStatus = runCatching {
                TerminalStatus.valueOf(p[Keys.TERMINAL_STATUS] ?: TerminalStatus.ACTIVE.name)
            }.getOrDefault(TerminalStatus.ACTIVE),
            isRegistered = p[Keys.IS_REGISTERED] ?: false,
            organizationName = p[Keys.ORG_NAME] ?: "Organization Terminal",
            organizationTimezone = p[Keys.ORG_TIMEZONE] ?: "Asia/Dhaka",
            language = AppLanguage.fromCode(p[Keys.LANGUAGE_CODE]),
            useFrontCamera = p[Keys.USE_FRONT_CAMERA] ?: true,
            matchThreshold = (p[Keys.MATCH_THRESHOLD] ?: 0.58f).coerceIn(0.42f, 0.92f),
            ambiguityMargin = p[Keys.AMBIGUITY_MARGIN] ?: 0.08f,
            modelNormalizationMode = runCatching {
                ModelNormalizationMode.valueOf(
                    p[Keys.MODEL_NORMALIZATION] ?: ModelNormalizationMode.MINUS_ONE_TO_ONE.name
                )
            }.getOrDefault(ModelNormalizationMode.MINUS_ONE_TO_ONE),
            livenessRequired = p[Keys.LIVENESS_REQUIRED] ?: true,
            requireBlinkForLiveness = p[Keys.REQUIRE_BLINK] ?: false,
            adaptiveLightingEnabled = p[Keys.ADAPTIVE_LIGHTING] ?: true,
            queueFrontFaceModeEnabled = p[Keys.QUEUE_FRONT_FACE_MODE] ?: true,
            minFaceWidthRatio = p[Keys.MIN_FACE_RATIO] ?: 0.16f,
            minBrightnessLuma = (p[Keys.MIN_LUMA] ?: 14f).coerceIn(10f, 100f),
            terminalPunchMode = runCatching {
                TerminalPunchMode.valueOf(p[Keys.PUNCH_MODE] ?: TerminalPunchMode.AUTO.name)
            }.getOrDefault(TerminalPunchMode.AUTO),
            minInToOutGapMinutes = (p[Keys.MIN_IN_TO_OUT_GAP_MIN] ?: 30).coerceIn(0, 720),
            firstInLastOutEnabled = p[Keys.FIRST_IN_LAST_OUT] ?: true,
            duplicateCooldownSeconds = p[Keys.DUP_COOLDOWN_SEC] ?: 60,
            duplicateWindowSeconds = p[Keys.DUP_WINDOW_SEC] ?: 180,
            successDisplaySeconds = (p[Keys.SUCCESS_DISPLAY_SEC] ?: 3).coerceIn(1, 8),
            allowFingerprintFallback = p[Keys.ALLOW_FINGERPRINT] ?: true,
            adminSessionTimeoutMinutes = p[Keys.ADMIN_TIMEOUT_MIN] ?: 15,
            biometricRetentionDays = p[Keys.RETENTION_DAYS] ?: 365,
            logRetentionDays = (p[Keys.LOG_RETENTION_DAYS] ?: 90).coerceIn(7, 365),
            maxSavedLogs = (p[Keys.MAX_SAVED_LOGS] ?: 300).coerceIn(50, 5000),
            keepScreenAwake = p[Keys.KEEP_SCREEN_AWAKE] ?: true,
            standbyDashboardEnabled = p[Keys.STANDBY_DASHBOARD_ENABLED] ?: true,
            cameraIdleTimeoutSeconds = (p[Keys.CAMERA_IDLE_TIMEOUT_SEC] ?: 10).coerceIn(5, 60),
            voiceFeedbackEnabled = p[Keys.VOICE_FEEDBACK_ENABLED] ?: true,
            voiceSpeechRate = (p[Keys.VOICE_SPEECH_RATE] ?: 1.0f).coerceIn(0.8f, 1.3f),
            voiceToneFallbackEnabled = p[Keys.VOICE_TONE_FALLBACK] ?: true,
            selectedModelKey = p[Keys.SELECTED_MODEL_KEY] ?: "bundled:facenet_512",
            installedModelName = p[Keys.MODEL_NAME] ?: "",
            installedModelSha256 = p[Keys.MODEL_SHA256] ?: "",
            hardwareAccelerationMode = runCatching {
                HardwareAccelerationMode.valueOf(
                    p[Keys.HARDWARE_ACCEL_MODE] ?: HardwareAccelerationMode.AUTO_GPU_FALLBACK.name
                )
            }.getOrDefault(HardwareAccelerationMode.AUTO_GPU_FALLBACK),
            antiSpoofingEnabled = p[Keys.ANTI_SPOOFING_ENABLED] ?: true,
            antiSpoofingSensitivity = (p[Keys.ANTI_SPOOFING_SENSITIVITY] ?: 0.48f).coerceIn(0.25f, 0.90f),
            adaptiveTemplateUpdateEnabled = p[Keys.ADAPTIVE_TEMPLATE_UPDATE] ?: false,
            occlusionDetectionEnabled = p[Keys.OCCLUSION_DETECTION_ENABLED] ?: true,
            borderlineDoubleFrameEnabled = p[Keys.BORDERLINE_DOUBLE_FRAME] ?: true,
            defaultLightMode = runCatching {
                FlashLightMode.valueOf(p[Keys.DEFAULT_LIGHT_MODE] ?: FlashLightMode.AUTO.name)
            }.getOrDefault(FlashLightMode.AUTO),
            autoLightThresholdLuma = (p[Keys.AUTO_LIGHT_THRESHOLD_LUMA] ?: AutoLightController.DEFAULT_TURN_ON_LUMA)
                .coerceIn(AutoLightController.MIN_THRESHOLD_LUMA, AutoLightController.MAX_THRESHOLD_LUMA),
            wallpaperTheme = p[Keys.WALLPAPER_THEME] ?: "AZURE",
            wallpaperUri = p[Keys.WALLPAPER_URI]
        )
    }

    suspend fun getConfig(): TerminalConfig = configFlow.first()

    suspend fun updateConfig(transform: (TerminalConfig) -> TerminalConfig) {
        val current = getConfig()
        val updated = transform(current)
        context.applicationContext.terminalDataStore.edit { p -> writeConfig(p, updated) }
    }

    suspend fun replaceConfig(updated: TerminalConfig) {
        context.applicationContext.terminalDataStore.edit { p -> writeConfig(p, updated) }
    }

    private fun writeConfig(p: MutablePreferences, updated: TerminalConfig) {
        p[Keys.TERMINAL_ID] = updated.terminalId.trim().ifEmpty { "AG-K40-01" }
        p[Keys.TERMINAL_NAME] = updated.terminalName.trim()
        p[Keys.OFFICE_LOCATION] = updated.officeLocation.trim()
        p[Keys.TERMINAL_STATUS] = updated.terminalStatus.name
        p[Keys.IS_REGISTERED] = updated.isRegistered
        p[Keys.ORG_NAME] = updated.organizationName.trim()
        p[Keys.ORG_TIMEZONE] = updated.organizationTimezone.trim()
        p[Keys.LANGUAGE_CODE] = updated.language.code
        p[Keys.USE_FRONT_CAMERA] = updated.useFrontCamera
        p[Keys.MATCH_THRESHOLD] = updated.matchThreshold.coerceIn(0.42f, 0.92f)
        p[Keys.AMBIGUITY_MARGIN] = updated.ambiguityMargin.coerceIn(0.02f, 0.25f)
        p[Keys.MODEL_NORMALIZATION] = updated.modelNormalizationMode.name
        p[Keys.LIVENESS_REQUIRED] = updated.livenessRequired
        p[Keys.REQUIRE_BLINK] = updated.requireBlinkForLiveness
        p[Keys.ADAPTIVE_LIGHTING] = updated.adaptiveLightingEnabled
        p[Keys.MIN_FACE_RATIO] = updated.minFaceWidthRatio.coerceIn(0.14f, 0.45f)
        p[Keys.MIN_LUMA] = updated.minBrightnessLuma.coerceIn(10f, 100f)
        p[Keys.PUNCH_MODE] = updated.terminalPunchMode.name
        p[Keys.MIN_IN_TO_OUT_GAP_MIN] = updated.minInToOutGapMinutes.coerceIn(0, 720)
        p[Keys.FIRST_IN_LAST_OUT] = updated.firstInLastOutEnabled
        p[Keys.DUP_COOLDOWN_SEC] = updated.duplicateCooldownSeconds.coerceIn(10, 600)
        p[Keys.DUP_WINDOW_SEC] = updated.duplicateWindowSeconds.coerceIn(30, 1800)
        p[Keys.SUCCESS_DISPLAY_SEC] = updated.successDisplaySeconds.coerceIn(1, 8)
        p[Keys.ALLOW_FINGERPRINT] = updated.allowFingerprintFallback
        p[Keys.ADMIN_TIMEOUT_MIN] = updated.adminSessionTimeoutMinutes.coerceIn(1, 120)
        p[Keys.RETENTION_DAYS] = updated.biometricRetentionDays.coerceIn(30, 3650)
        p[Keys.LOG_RETENTION_DAYS] = updated.logRetentionDays.coerceIn(7, 365)
        p[Keys.MAX_SAVED_LOGS] = updated.maxSavedLogs.coerceIn(50, 5000)
        p[Keys.KEEP_SCREEN_AWAKE] = updated.keepScreenAwake
        p[Keys.STANDBY_DASHBOARD_ENABLED] = updated.standbyDashboardEnabled
        p[Keys.CAMERA_IDLE_TIMEOUT_SEC] = updated.cameraIdleTimeoutSeconds.coerceIn(5, 60)
        p[Keys.VOICE_FEEDBACK_ENABLED] = updated.voiceFeedbackEnabled
        p[Keys.VOICE_SPEECH_RATE] = updated.voiceSpeechRate.coerceIn(0.8f, 1.3f)
        p[Keys.VOICE_TONE_FALLBACK] = updated.voiceToneFallbackEnabled
        p[Keys.SELECTED_MODEL_KEY] = updated.selectedModelKey
        p[Keys.MODEL_NAME] = updated.installedModelName
        p[Keys.MODEL_SHA256] = updated.installedModelSha256
        p[Keys.HARDWARE_ACCEL_MODE] = updated.hardwareAccelerationMode.name
        p[Keys.ANTI_SPOOFING_ENABLED] = updated.antiSpoofingEnabled
        p[Keys.ANTI_SPOOFING_SENSITIVITY] = updated.antiSpoofingSensitivity.coerceIn(0.25f, 0.90f)
        p[Keys.ADAPTIVE_TEMPLATE_UPDATE] = updated.adaptiveTemplateUpdateEnabled
        p[Keys.OCCLUSION_DETECTION_ENABLED] = updated.occlusionDetectionEnabled
        p[Keys.BORDERLINE_DOUBLE_FRAME] = updated.borderlineDoubleFrameEnabled
        p[Keys.DEFAULT_LIGHT_MODE] = updated.defaultLightMode.name
        p[Keys.AUTO_LIGHT_THRESHOLD_LUMA] = updated.autoLightThresholdLuma
            .coerceIn(AutoLightController.MIN_THRESHOLD_LUMA, AutoLightController.MAX_THRESHOLD_LUMA)
        p[Keys.WALLPAPER_THEME] = updated.wallpaperTheme
        p[Keys.WALLPAPER_URI] = updated.wallpaperUri.orEmpty()
        p[Keys.QUEUE_FRONT_FACE_MODE] = updated.queueFrontFaceModeEnabled
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.applicationContext.terminalDataStore.edit { it[Keys.LANGUAGE_CODE] = language.code }
    }
}
