package com.example.core.audio

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * Provides distinct tactile feedback strictly for Duplicate and Failure punch outcomes.
 * Successful punches intentionally produce no vibration.
 */
object PunchHapticFeedback {
    fun trigger(context: Context, isDuplicate: Boolean) {
        runCatching {
            val vibrator = resolveVibrator(context) ?: return
            if (!vibrator.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val effect = if (isDuplicate) {
                    VibrationEffect.createOneShot(80L, 180)
                } else {
                    VibrationEffect.createWaveform(longArrayOf(0L, 60L, 70L, 80L), -1)
                }
                vibrator.vibrate(effect)
            } else {
                @Suppress("DEPRECATION")
                if (isDuplicate) {
                    vibrator.vibrate(80L)
                } else {
                    vibrator.vibrate(longArrayOf(0L, 60L, 70L, 80L), -1)
                }
            }
        }
    }

    private fun resolveVibrator(context: Context): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            manager?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }
}
