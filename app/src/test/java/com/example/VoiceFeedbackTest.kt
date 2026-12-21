package com.example

import com.example.core.audio.SpeechResolution
import com.example.core.audio.VoiceCue
import com.example.core.audio.VoiceEngineStatus
import com.example.core.audio.VoicePhraseCatalog
import com.example.core.audio.VoiceThrottleGuard
import com.example.core.localization.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceFeedbackTest {

    @Test
    fun `every voice cue provides non-empty status-only English and Bengali scripts`() {
        for (cue in VoiceCue.entries) {
            val en = VoicePhraseCatalog.phraseFor(cue, AppLanguage.ENGLISH)
            val bn = VoicePhraseCatalog.phraseFor(cue, AppLanguage.BENGALI)
            assertTrue("Missing EN phrase for $cue", en.isNotBlank())
            assertTrue("Missing BN phrase for $cue", bn.isNotBlank())
            assertFalse("Unexpected placeholder in EN phrase for $cue", en.contains("%"))
            assertFalse("Unexpected placeholder in BN phrase for $cue", bn.contains("%"))
        }
        assertEquals("Thank you.", VoicePhraseCatalog.phraseFor(VoiceCue.CHECK_IN, AppLanguage.ENGLISH))
        assertEquals("Please try again.", VoicePhraseCatalog.phraseFor(VoiceCue.UNKNOWN_FACE, AppLanguage.ENGLISH))
        assertEquals("Please try again.", VoicePhraseCatalog.phraseFor(VoiceCue.FAILURE, AppLanguage.ENGLISH))
        assertEquals("Duplicate punch.", VoicePhraseCatalog.phraseFor(VoiceCue.DUPLICATE_PUNCH, AppLanguage.ENGLISH))
        assertEquals("ধন্যবাদ।", VoicePhraseCatalog.phraseFor(VoiceCue.CHECK_OUT, AppLanguage.BENGALI))
        assertEquals("আবার চেষ্টা করুন।", VoicePhraseCatalog.phraseFor(VoiceCue.FAILURE, AppLanguage.BENGALI))
        assertEquals("ডুপ্লিকেট পাঞ্চ।", VoicePhraseCatalog.phraseFor(VoiceCue.DUPLICATE_PUNCH, AppLanguage.BENGALI))
    }

    @Test
    fun `punch event types map cleanly to voice cues`() {
        assertEquals(VoiceCue.CHECK_IN, VoiceCue.fromPunchEventType("IN"))
        assertEquals(VoiceCue.CHECK_OUT, VoiceCue.fromPunchEventType("OUT"))
        assertEquals(VoiceCue.BREAK_OUT, VoiceCue.fromPunchEventType("BREAK_OUT"))
        assertEquals(VoiceCue.BREAK_IN, VoiceCue.fromPunchEventType("BREAK_IN"))
    }

    @Test
    fun `resolve prefers active language and gracefully falls back to English or acoustic tone`() {
        val bothReady = VoiceEngineStatus(initialized = true, englishAvailable = true, bengaliAvailable = true)
        val bnResult = VoicePhraseCatalog.resolve(VoiceCue.CHECK_IN, AppLanguage.BENGALI, bothReady, true)
        assertTrue(bnResult is SpeechResolution.Speak && bnResult.language == AppLanguage.BENGALI)

        val enOnly = VoiceEngineStatus(initialized = true, englishAvailable = true, bengaliAvailable = false)
        val fallbackEn = VoicePhraseCatalog.resolve(VoiceCue.CHECK_OUT, AppLanguage.BENGALI, enOnly, true)
        assertTrue(fallbackEn is SpeechResolution.Speak && fallbackEn.language == AppLanguage.ENGLISH)

        val noneReady = VoiceEngineStatus(initialized = false)
        assertEquals(
            SpeechResolution.AcousticToneFallback,
            VoicePhraseCatalog.resolve(VoiceCue.DUPLICATE_PUNCH, AppLanguage.ENGLISH, noneReady, true)
        )
        assertEquals(
            SpeechResolution.Silent,
            VoicePhraseCatalog.resolve(VoiceCue.DUPLICATE_PUNCH, AppLanguage.ENGLISH, noneReady, false)
        )

        // Voice disabled, tone fallback enabled -> still plays acoustic beep tone
        assertEquals(
            SpeechResolution.AcousticToneFallback,
            VoicePhraseCatalog.resolve(VoiceCue.CHECK_IN, AppLanguage.BENGALI, bothReady, toneFallbackEnabled = true, voiceEnabled = false)
        )
        // Both disabled -> silent
        assertEquals(
            SpeechResolution.Silent,
            VoicePhraseCatalog.resolve(VoiceCue.CHECK_IN, AppLanguage.BENGALI, bothReady, toneFallbackEnabled = false, voiceEnabled = false)
        )
    }

    @Test
    fun `throttle guard blocks duplicate cue inside cooldown but allows distinct cues immediately`() {
        val guard = VoiceThrottleGuard(duplicateCooldownMs = 2_000L)
        assertTrue(guard.shouldSpeak(VoiceCue.UNKNOWN_FACE, 10_000L))
        assertFalse(guard.shouldSpeak(VoiceCue.UNKNOWN_FACE, 10_800L))
        assertTrue(guard.shouldSpeak(VoiceCue.CHECK_IN, 11_000L))
        assertTrue(guard.shouldSpeak(VoiceCue.UNKNOWN_FACE, 12_500L))
    }
}
