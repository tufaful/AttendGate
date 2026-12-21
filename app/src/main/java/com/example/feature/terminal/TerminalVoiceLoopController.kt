package com.example.feature.terminal

import com.example.core.audio.VoiceFeedbackController

/**
 * Coordinates duplicate voice cue playback state.
 * Duplicate prompts are intentionally spoken once per duplicate event rather than looped continuously.
 */
internal class TerminalVoiceLoopController(
    private val voiceFeedbackController: VoiceFeedbackController
) {
    @Volatile
    var activeTrackingId: Int? = null
        private set

    val isLoopActive: Boolean = false

    fun stop(silenceAudio: Boolean) {
        activeTrackingId = null
        if (silenceAudio) {
            voiceFeedbackController.stop()
        }
    }
}
