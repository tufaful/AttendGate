package com.example.core.camera

/**
 * 3-state lighting mode for rear LED torch and front warm-white screen fill-light.
 * Defaults to [AUTO] so low-light attendance works hands-free.
 */
enum class FlashLightMode {
    AUTO,
    ON,
    OFF;

    fun next(): FlashLightMode = when (this) {
        AUTO -> ON
        ON -> OFF
        OFF -> AUTO
    }
}

/**
 * Pure Kotlin rolling-luma hysteresis controller for hands-free flash/fill-light switching.
 *
 * Prevents strobing/oscillation via:
 * - Rolling average smoothing over recent [windowSize] frame luminance samples.
 * - Distinct turn-ON and turn-OFF thresholds (deadband hysteresis).
 * - Asymmetric hold debounce timers ([onHoldMs] vs [offHoldMs]).
 * - Extra [frontRingOffset] margin while the front warm-white ring-light is actively lit,
 *   compensating for the screen's own illumination raising measured scene luminance.
 */
class AutoLightController(
    private val windowSize: Int = 5,
    private val onHoldMs: Long = 600L,
    private val offHoldMs: Long = 1_500L,
    private val hysteresisGapLuma: Float = 70f,
    private val frontRingOffsetLuma: Float = 15f
) {
    private val samples = ArrayDeque<Float>(windowSize.coerceAtLeast(1))
    private var isAutoActive: Boolean = false
    private var belowThresholdSinceMs: Long? = null
    private var aboveThresholdSinceMs: Long? = null

    val isAutoBoostActive: Boolean
        get() = isAutoActive

    fun reset() {
        samples.clear()
        isAutoActive = false
        belowThresholdSinceMs = null
        aboveThresholdSinceMs = null
    }

    fun onModeChanged() {
        isAutoActive = false
        belowThresholdSinceMs = null
        aboveThresholdSinceMs = null
    }

    /**
     * Evaluates whether flash/fill-light should be actively ON right now.
     */
    fun evaluate(
        mode: FlashLightMode,
        rawLuma: Float,
        timestampMs: Long,
        turnOnThresholdLuma: Float = DEFAULT_TURN_ON_LUMA,
        isFrontCamera: Boolean = true
    ): Boolean {
        when (mode) {
            FlashLightMode.ON -> {
                isAutoActive = false
                belowThresholdSinceMs = null
                aboveThresholdSinceMs = null
                return true
            }
            FlashLightMode.OFF -> {
                isAutoActive = false
                belowThresholdSinceMs = null
                aboveThresholdSinceMs = null
                return false
            }
            FlashLightMode.AUTO -> Unit
        }

        if (!rawLuma.isFinite()) return isAutoActive
        val clampedLuma = rawLuma.coerceIn(0f, 255f)
        val maxWindow = windowSize.coerceAtLeast(1)
        if (samples.size >= maxWindow) samples.removeFirst()
        samples.addLast(clampedLuma)
        val smoothedLuma = samples.sum() / samples.size.toFloat()

        val onThreshold = turnOnThresholdLuma.coerceIn(MIN_THRESHOLD_LUMA, MAX_THRESHOLD_LUMA)
        val baseOffThreshold = (onThreshold + hysteresisGapLuma).coerceAtMost(210f)
        val offThreshold = if (isFrontCamera && isAutoActive) {
            (baseOffThreshold + frontRingOffsetLuma).coerceAtMost(225f)
        } else {
            baseOffThreshold
        }

        if (!isAutoActive) {
            aboveThresholdSinceMs = null
            if (smoothedLuma < onThreshold) {
                val since = belowThresholdSinceMs ?: timestampMs.also { belowThresholdSinceMs = it }
                if (timestampMs - since >= onHoldMs) {
                    isAutoActive = true
                    belowThresholdSinceMs = null
                }
            } else {
                belowThresholdSinceMs = null
            }
        } else {
            belowThresholdSinceMs = null
            if (smoothedLuma > offThreshold) {
                val since = aboveThresholdSinceMs ?: timestampMs.also { aboveThresholdSinceMs = it }
                if (timestampMs - since >= offHoldMs) {
                    isAutoActive = false
                    aboveThresholdSinceMs = null
                }
            } else {
                aboveThresholdSinceMs = null
            }
        }

        return isAutoActive
    }

    companion object {
        const val DEFAULT_TURN_ON_LUMA = 65f
        const val MIN_THRESHOLD_LUMA = 30f
        const val MAX_THRESHOLD_LUMA = 110f

        fun isLightBoostActive(mode: FlashLightMode, autoBoostActive: Boolean): Boolean =
            mode == FlashLightMode.ON || (mode == FlashLightMode.AUTO && autoBoostActive)
    }
}
