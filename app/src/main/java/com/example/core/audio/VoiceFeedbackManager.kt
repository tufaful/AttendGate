package com.example.core.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.ToneGenerator
import android.speech.tts.TextToSpeech
import com.example.core.common.TimeProvider
import com.example.core.database.PunchEventType
import com.example.core.localization.AppLanguage
import com.example.core.settings.TerminalConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * Strictly typed audio event identifiers.
 * Intentionally accepts no employee name, code, or profile payload so personal identity
 * cannot be spoken aloud at shared office doorways.
 */
enum class VoiceCue {
    CHECK_IN,
    CHECK_OUT,
    BREAK_OUT,
    BREAK_IN,
    UNKNOWN_FACE,
    LIVENESS_FAILED,
    FAILURE,
    DUPLICATE_PUNCH;

    val isSuccess: Boolean
        get() = this == CHECK_IN || this == CHECK_OUT || this == BREAK_OUT || this == BREAK_IN

    companion object {
        fun fromPunchEventType(rawType: String): VoiceCue = when (rawType) {
            PunchEventType.OUT.name -> CHECK_OUT
            PunchEventType.BREAK_OUT.name -> BREAK_OUT
            PunchEventType.BREAK_IN.name -> BREAK_IN
            else -> CHECK_IN
        }
    }
}

data class VoiceEngineStatus(
    val initialized: Boolean = false,
    val englishAvailable: Boolean = false,
    val bengaliAvailable: Boolean = false
)

sealed interface SpeechResolution {
    data class Speak(val language: AppLanguage, val text: String) : SpeechResolution
    data object AcousticToneFallback : SpeechResolution
    data object Silent : SpeechResolution
}

object VoicePhraseCatalog {
    fun phraseFor(cue: VoiceCue, language: AppLanguage): String = when (language) {
        AppLanguage.ENGLISH -> when (cue) {
            VoiceCue.CHECK_IN,
            VoiceCue.CHECK_OUT,
            VoiceCue.BREAK_OUT,
            VoiceCue.BREAK_IN -> "Thank you."
            VoiceCue.UNKNOWN_FACE,
            VoiceCue.LIVENESS_FAILED,
            VoiceCue.FAILURE -> "Please try again."
            VoiceCue.DUPLICATE_PUNCH -> "Duplicate punch."
        }
        AppLanguage.BENGALI -> when (cue) {
            VoiceCue.CHECK_IN,
            VoiceCue.CHECK_OUT,
            VoiceCue.BREAK_OUT,
            VoiceCue.BREAK_IN -> "ধন্যবাদ।"
            VoiceCue.UNKNOWN_FACE,
            VoiceCue.LIVENESS_FAILED,
            VoiceCue.FAILURE -> "আবার চেষ্টা করুন।"
            VoiceCue.DUPLICATE_PUNCH -> "ডুপ্লিকেট পাঞ্চ।"
        }
    }

    fun resolve(
        cue: VoiceCue,
        preferredLanguage: AppLanguage,
        status: VoiceEngineStatus,
        toneFallbackEnabled: Boolean,
        voiceEnabled: Boolean = true
    ): SpeechResolution {
        if (!voiceEnabled) {
            return if (toneFallbackEnabled) SpeechResolution.AcousticToneFallback else SpeechResolution.Silent
        }
        if (status.initialized) {
            val targetAvailable = when (preferredLanguage) {
                AppLanguage.BENGALI -> status.bengaliAvailable
                AppLanguage.ENGLISH -> status.englishAvailable
            }
            if (targetAvailable) {
                return SpeechResolution.Speak(preferredLanguage, phraseFor(cue, preferredLanguage))
            }
            if (preferredLanguage == AppLanguage.BENGALI && status.englishAvailable) {
                return SpeechResolution.Speak(AppLanguage.ENGLISH, phraseFor(cue, AppLanguage.ENGLISH))
            }
            if (preferredLanguage == AppLanguage.ENGLISH && status.bengaliAvailable) {
                return SpeechResolution.Speak(AppLanguage.BENGALI, phraseFor(cue, AppLanguage.BENGALI))
            }
        }
        return if (toneFallbackEnabled) SpeechResolution.AcousticToneFallback else SpeechResolution.Silent
    }
}

/**
 * Prevents repetitive stuttering when the same alert cue fires across closely spaced frames,
 * while immediately allowing any distinct cue (e.g., failure followed by success).
 */
class VoiceThrottleGuard(private val duplicateCooldownMs: Long = 2_000L) {
    private var lastCue: VoiceCue? = null
    private var lastSpokenAtMs: Long = Long.MIN_VALUE

    @Synchronized
    fun shouldSpeak(cue: VoiceCue, nowMs: Long): Boolean {
        val elapsed = nowMs - lastSpokenAtMs
        if (cue == lastCue && lastSpokenAtMs != Long.MIN_VALUE && elapsed in 0 until duplicateCooldownMs) {
            return false
        }
        lastCue = cue
        lastSpokenAtMs = nowMs
        return true
    }

    @Synchronized
    fun reset() {
        lastCue = null
        lastSpokenAtMs = Long.MIN_VALUE
    }
}

interface VoiceFeedbackController {
    val status: StateFlow<VoiceEngineStatus>
    fun speak(cue: VoiceCue, config: TerminalConfig, force: Boolean = false)
    fun isSpeaking(): Boolean = false
    fun refreshLanguageStatus()
    fun stop()
    fun shutdown()
}

class AndroidVoiceFeedbackManager(
    context: Context,
    private val timeProvider: TimeProvider
) : VoiceFeedbackController {
    private val appContext = context.applicationContext
    private val lock = Any()
    private val throttleGuard = VoiceThrottleGuard()
    private val _status = MutableStateFlow(VoiceEngineStatus())
    override val status: StateFlow<VoiceEngineStatus> = _status.asStateFlow()

    @Volatile
    private var tts: TextToSpeech? = null
    @Volatile
    private var isShutdown = false
    @Volatile
    private var activeUtteranceId: String? = null
    @Volatile
    private var activeUtteranceStartedAtMs: Long = Long.MIN_VALUE
    @Volatile
    private var toneActiveUntilMs: Long = Long.MIN_VALUE

    init {
        initializeEngine()
    }

    private fun initializeEngine() {
        runCatching {
            val instance = TextToSpeech(appContext) { initCode ->
                synchronized(lock) {
                    if (isShutdown) {
                        runCatching { tts?.shutdown() }
                        return@synchronized
                    }
                    if (initCode == TextToSpeech.SUCCESS) {
                        tts?.setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                .build()
                        )
                        tts?.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
                            override fun onStart(utteranceId: String?) = Unit
                            override fun onDone(utteranceId: String?) {
                                if (utteranceId == null || utteranceId == activeUtteranceId) {
                                    activeUtteranceId = null
                                }
                            }
                            @Deprecated("Deprecated in Java")
                            override fun onError(utteranceId: String?) {
                                if (utteranceId == null || utteranceId == activeUtteranceId) {
                                    activeUtteranceId = null
                                }
                            }
                            override fun onError(utteranceId: String?, errorCode: Int) {
                                if (utteranceId == null || utteranceId == activeUtteranceId) {
                                    activeUtteranceId = null
                                }
                            }
                            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                                if (utteranceId == null || utteranceId == activeUtteranceId) {
                                    activeUtteranceId = null
                                }
                            }
                        })
                        updateLanguageStatusLocked(initialized = true)
                    } else {
                        _status.value = VoiceEngineStatus(initialized = false)
                    }
                }
            }
            synchronized(lock) {
                if (isShutdown) {
                    runCatching { instance.shutdown() }
                } else {
                    tts = instance
                }
            }
        }.onFailure {
            _status.value = VoiceEngineStatus(initialized = false)
        }
    }

    override fun refreshLanguageStatus() {
        synchronized(lock) {
            val engine = tts
            if (engine != null && _status.value.initialized) {
                updateLanguageStatusLocked(initialized = true)
            }
        }
    }

    private fun updateLanguageStatusLocked(initialized: Boolean) {
        val engine = tts ?: return
        val enReady = isLocaleSupported(engine, Locale.US)
        val bnReady = isLocaleSupported(engine, Locale.forLanguageTag("bn-BD")) ||
            isLocaleSupported(engine, Locale.forLanguageTag("bn"))
        _status.value = VoiceEngineStatus(
            initialized = initialized,
            englishAvailable = enReady,
            bengaliAvailable = bnReady
        )
    }

    private fun isLocaleSupported(engine: TextToSpeech, locale: Locale): Boolean {
        val code = runCatching { engine.isLanguageAvailable(locale) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        return code >= TextToSpeech.LANG_AVAILABLE
    }

    override fun isSpeaking(): Boolean {
        val elapsedNow = timeProvider.elapsedRealtimeMillis()
        if (toneActiveUntilMs != Long.MIN_VALUE && elapsedNow < toneActiveUntilMs) {
            return true
        }
        val utteranceId = activeUtteranceId
        if (utteranceId != null) {
            val started = activeUtteranceStartedAtMs
            if (started != Long.MIN_VALUE && elapsedNow - started < 4_500L) {
                return true
            }
            activeUtteranceId = null
        }
        return runCatching { tts?.isSpeaking == true }.getOrDefault(false)
    }

    override fun speak(cue: VoiceCue, config: TerminalConfig, force: Boolean) {
        val voiceEnabled = config.voiceFeedbackEnabled || force
        if (!voiceEnabled && !config.voiceToneFallbackEnabled) return
        val now = timeProvider.currentTimeMillis()
        if (!force && !throttleGuard.shouldSpeak(cue, now)) return

        val resolution = VoicePhraseCatalog.resolve(
            cue = cue,
            preferredLanguage = config.language,
            status = _status.value,
            toneFallbackEnabled = config.voiceToneFallbackEnabled,
            voiceEnabled = voiceEnabled
        )
        when (resolution) {
            is SpeechResolution.Speak -> {
                val utteranceId = "ag_${cue.name}_$now"
                val spoke = synchronized(lock) {
                    val engine = tts ?: return@synchronized false
                    val locale = if (resolution.language == AppLanguage.BENGALI) {
                        val bd = Locale.forLanguageTag("bn-BD")
                        if (isLocaleSupported(engine, bd)) bd else Locale.forLanguageTag("bn")
                    } else {
                        Locale.US
                    }
                    engine.language = locale
                    engine.setSpeechRate(config.voiceSpeechRate.coerceIn(0.8f, 1.3f))
                    engine.setPitch(1.0f)
                    activeUtteranceId = utteranceId
                    activeUtteranceStartedAtMs = timeProvider.elapsedRealtimeMillis()
                    val result = engine.speak(
                        resolution.text,
                        TextToSpeech.QUEUE_FLUSH,
                        null,
                        utteranceId
                    ) == TextToSpeech.SUCCESS
                    if (!result) {
                        activeUtteranceId = null
                    }
                    result
                }
                if (!spoke && config.voiceToneFallbackEnabled) {
                    playFallbackTone(cue)
                }
            }
            SpeechResolution.AcousticToneFallback -> playFallbackTone(cue)
            SpeechResolution.Silent -> Unit
        }
    }

    private fun playFallbackTone(cue: VoiceCue) {
        runCatching {
            val toneType = when {
                cue.isSuccess -> ToneGenerator.TONE_PROP_ACK
                cue == VoiceCue.DUPLICATE_PUNCH -> ToneGenerator.TONE_PROP_BEEP
                else -> ToneGenerator.TONE_PROP_NACK
            }
            val durationMs = if (cue.isSuccess) 160 else 240
            toneActiveUntilMs = timeProvider.elapsedRealtimeMillis() + durationMs + 650L
            val generator = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80)
            generator.startTone(toneType, durationMs)
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                { runCatching { generator.release() } },
                (durationMs + 150).toLong()
            )
        }
    }

    override fun stop() {
        activeUtteranceId = null
        activeUtteranceStartedAtMs = Long.MIN_VALUE
        toneActiveUntilMs = Long.MIN_VALUE
        synchronized(lock) {
            runCatching { tts?.stop() }
        }
    }

    override fun shutdown() {
        activeUtteranceId = null
        activeUtteranceStartedAtMs = Long.MIN_VALUE
        toneActiveUntilMs = Long.MIN_VALUE
        synchronized(lock) {
            isShutdown = true
            runCatching {
                tts?.stop()
                tts?.shutdown()
            }
            tts = null
            _status.value = VoiceEngineStatus(initialized = false)
        }
    }
}
