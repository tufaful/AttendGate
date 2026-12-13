package com.example.feature.terminal

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.sqrt

enum class StandbyWakeSource {
    TAP,
    MOTION,
    PROXIMITY
}

data class StandbySensorCapabilities(
    val hasMotionSensor: Boolean = false,
    val hasProximitySensor: Boolean = false
) {
    val hasAnyHardwareSensor: Boolean get() = hasMotionSensor || hasProximitySensor
}

/**
 * Pure Kotlin evaluator for hardware motion (linear acceleration / high-pass accelerometer)
 * and proximity transitions during Standby Dashboard mode.
 *
 * Includes a post-sleep settling window so placing the phone down or stepping away right
 * after camera sleep never immediately re-triggers the camera.
 */
class StandbyWakeEvaluator(
    private val motionThresholdMps2: Float = DEFAULT_MOTION_THRESHOLD_MPS2,
    private val settlingCooldownMs: Long = DEFAULT_SETTLING_COOLDOWN_MS
) {
    private var armedSinceElapsedMs: Long = 0L
    private var accelInitialized = false
    private val gravity = FloatArray(3)
    private var accelBaselineSamples = 0
    private var consecutiveMotionHits = 0
    private var wasFarObserved = false
    private var triggered = false

    fun arm(elapsedNowMs: Long) {
        armedSinceElapsedMs = elapsedNowMs
        accelInitialized = false
        gravity.fill(0f)
        accelBaselineSamples = 0
        consecutiveMotionHits = 0
        wasFarObserved = false
        triggered = false
    }

    fun onLinearAcceleration(x: Float, y: Float, z: Float, elapsedNowMs: Long): Boolean {
        if (triggered || isSettling(elapsedNowMs)) return false
        val magnitude = sqrt(x * x + y * y + z * z)
        if (magnitude >= motionThresholdMps2) {
            consecutiveMotionHits++
            if (consecutiveMotionHits >= 2 || magnitude >= motionThresholdMps2 * 1.45f) {
                triggered = true
                return true
            }
        } else {
            consecutiveMotionHits = 0
        }
        return false
    }

    fun onRawAccelerometer(x: Float, y: Float, z: Float, elapsedNowMs: Long): Boolean {
        if (triggered) return false
        if (!accelInitialized) {
            gravity[0] = x
            gravity[1] = y
            gravity[2] = z
            accelInitialized = true
            accelBaselineSamples = 1
            return false
        }
        val alpha = 0.82f
        gravity[0] = alpha * gravity[0] + (1f - alpha) * x
        gravity[1] = alpha * gravity[1] + (1f - alpha) * y
        gravity[2] = alpha * gravity[2] + (1f - alpha) * z
        accelBaselineSamples++

        if (isSettling(elapsedNowMs) || accelBaselineSamples < 4) {
            consecutiveMotionHits = 0
            return false
        }

        val lx = x - gravity[0]
        val ly = y - gravity[1]
        val lz = z - gravity[2]
        val linearMagnitude = sqrt(lx * lx + ly * ly + lz * lz)
        if (linearMagnitude >= motionThresholdMps2) {
            consecutiveMotionHits++
            if (consecutiveMotionHits >= 2 || linearMagnitude >= motionThresholdMps2 * 1.45f) {
                triggered = true
                return true
            }
        } else {
            consecutiveMotionHits = 0
        }
        return false
    }

    fun onProximity(distanceCm: Float, maxRangeCm: Float, elapsedNowMs: Long): Boolean {
        if (triggered) return false
        val nearCutoff = minOf(maxRangeCm, 5.0f).coerceAtLeast(1.0f)
        val isNear = distanceCm < nearCutoff
        if (!isNear) {
            wasFarObserved = true
            return false
        }
        if (isSettling(elapsedNowMs)) {
            return false
        }
        if (wasFarObserved) {
            triggered = true
            return true
        }
        return false
    }

    private fun isSettling(elapsedNowMs: Long): Boolean =
        (elapsedNowMs - armedSinceElapsedMs) < settlingCooldownMs

    companion object {
        const val DEFAULT_MOTION_THRESHOLD_MPS2 = 1.45f
        const val DEFAULT_SETTLING_COOLDOWN_MS = 1_200L
    }
}

/**
 * Tracks 10-second no-face inactivity while the camera is active.
 * Pauses/resets whenever a face is tracked, inference is in flight, a banner is visible, or a modal is open.
 */
class StandbyInactivityWatchdog(
    private val defaultTimeoutMs: Long = 10_000L
) {
    private var lastActivityElapsedMs: Long = 0L

    fun onWake(elapsedNowMs: Long) {
        lastActivityElapsedMs = elapsedNowMs
    }

    fun recordActivity(elapsedNowMs: Long) {
        lastActivityElapsedMs = elapsedNowMs
    }

    fun evaluate(
        elapsedNowMs: Long,
        standbyEnabled: Boolean,
        isCameraActive: Boolean,
        hasActiveFace: Boolean,
        hasBanner: Boolean,
        hasModal: Boolean,
        isProcessing: Boolean,
        hasDuplicateVoiceLoop: Boolean,
        timeoutMs: Long = defaultTimeoutMs
    ): InactivityDecision {
        if (!standbyEnabled || !isCameraActive) {
            return InactivityDecision(shouldSleep = false, remainingSeconds = null)
        }
        if (hasActiveFace || hasBanner || hasModal || isProcessing || hasDuplicateVoiceLoop) {
            lastActivityElapsedMs = elapsedNowMs
            return InactivityDecision(shouldSleep = false, remainingSeconds = null)
        }
        val elapsedIdle = (elapsedNowMs - lastActivityElapsedMs).coerceAtLeast(0L)
        if (elapsedIdle >= timeoutMs) {
            return InactivityDecision(shouldSleep = true, remainingSeconds = 0)
        }
        val remainingMs = timeoutMs - elapsedIdle
        val remainingSec = ((remainingMs + 999L) / 1000L).toInt().coerceAtLeast(1)
        return InactivityDecision(shouldSleep = false, remainingSeconds = remainingSec)
    }

    data class InactivityDecision(
        val shouldSleep: Boolean,
        val remainingSeconds: Int?
    )
}

@Composable
fun StandbySensorEffect(
    standbyListening: Boolean,
    onCapabilitiesDetected: (StandbySensorCapabilities) -> Unit,
    onWakeTriggered: (StandbyWakeSource) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnCapabilities by rememberUpdatedState(onCapabilitiesDetected)
    val latestOnWake by rememberUpdatedState(onWakeTriggered)

    DisposableEffect(context, lifecycleOwner, standbyListening) {
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val linearAccel = sensorManager?.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
        val rawAccel = if (linearAccel == null) {
            sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        } else {
            null
        }
        val proximity = sensorManager?.getDefaultSensor(Sensor.TYPE_PROXIMITY)

        latestOnCapabilities(
            StandbySensorCapabilities(
                hasMotionSensor = (linearAccel != null || rawAccel != null),
                hasProximitySensor = proximity != null
            )
        )

        if (!standbyListening || sensorManager == null || (linearAccel == null && rawAccel == null && proximity == null)) {
            onDispose { }
        } else {
            val evaluator = StandbyWakeEvaluator()
            var isRegistered = false

            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    val nowElapsed = SystemClock.elapsedRealtime()
                    when (event.sensor.type) {
                        Sensor.TYPE_LINEAR_ACCELERATION -> {
                            if (evaluator.onLinearAcceleration(event.values[0], event.values[1], event.values[2], nowElapsed)) {
                                sensorManager.unregisterListener(this)
                                isRegistered = false
                                latestOnWake(StandbyWakeSource.MOTION)
                            }
                        }
                        Sensor.TYPE_ACCELEROMETER -> {
                            if (evaluator.onRawAccelerometer(event.values[0], event.values[1], event.values[2], nowElapsed)) {
                                sensorManager.unregisterListener(this)
                                isRegistered = false
                                latestOnWake(StandbyWakeSource.MOTION)
                            }
                        }
                        Sensor.TYPE_PROXIMITY -> {
                            if (evaluator.onProximity(event.values[0], event.sensor.maximumRange, nowElapsed)) {
                                sensorManager.unregisterListener(this)
                                isRegistered = false
                                latestOnWake(StandbyWakeSource.PROXIMITY)
                            }
                        }
                    }
                }

                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            }

            fun registerIfResumed() {
                if (isRegistered) return
                if (!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
                evaluator.arm(SystemClock.elapsedRealtime())
                linearAccel?.let { sensorManager.registerListener(listener, it, SensorManager.SENSOR_DELAY_UI) }
                rawAccel?.let { sensorManager.registerListener(listener, it, SensorManager.SENSOR_DELAY_UI) }
                proximity?.let { sensorManager.registerListener(listener, it, SensorManager.SENSOR_DELAY_UI) }
                isRegistered = true
            }

            fun unregister() {
                if (!isRegistered) return
                sensorManager.unregisterListener(listener)
                isRegistered = false
            }

            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> registerIfResumed()
                    Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> unregister()
                    else -> Unit
                }
            }

            lifecycleOwner.lifecycle.addObserver(observer)
            registerIfResumed()

            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
                unregister()
            }
        }
    }
}
