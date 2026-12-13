package com.example.core.common

import android.os.SystemClock
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

interface TimeProvider {
    fun currentTimeMillis(): Long
    fun elapsedRealtimeMillis(): Long
    fun nowInstant(): Instant = Instant.ofEpochMilli(currentTimeMillis())
}

class SystemTimeProvider : TimeProvider {
    override fun currentTimeMillis(): Long = System.currentTimeMillis()
    override fun elapsedRealtimeMillis(): Long = SystemClock.elapsedRealtime()
}

/**
 * Tracks monotonic elapsedRealtime delta alongside the last server UTC anchor to detect
 * local wall-clock tampering or backward/forward jumps while the terminal operates offline.
 */
class ClockIntegrityTracker(
    private val timeProvider: TimeProvider,
    private val maxAllowedDriftSeconds: Long = 120L
) {
    @Volatile
    private var lastServerUtcMs: Long? = null

    @Volatile
    private var anchorElapsedRealtimeMs: Long? = null

    fun recordServerAnchor(serverUtcMs: Long) {
        lastServerUtcMs = serverUtcMs
        anchorElapsedRealtimeMs = timeProvider.elapsedRealtimeMillis()
    }

    fun evaluateDriftSeconds(): Long {
        val serverMs = lastServerUtcMs ?: return 0L
        val anchorElapsed = anchorElapsedRealtimeMs ?: return 0L
        val elapsedSinceAnchor = timeProvider.elapsedRealtimeMillis() - anchorElapsed
        if (elapsedSinceAnchor < 0L) {
            // Device rebooted since last anchor; cannot compute monotonic drift until next sync.
            return 0L
        }
        val expectedUtcMs = serverMs + elapsedSinceAnchor
        return (timeProvider.currentTimeMillis() - expectedUtcMs) / 1000L
    }

    fun isClockDriftSuspicious(): Boolean = abs(evaluateDriftSeconds()) > maxAllowedDriftSeconds

    fun estimatedUtcMillis(): Long {
        val serverMs = lastServerUtcMs
        val anchorElapsed = anchorElapsedRealtimeMs
        if (serverMs != null && anchorElapsed != null) {
            val delta = timeProvider.elapsedRealtimeMillis() - anchorElapsed
            if (delta >= 0L) return serverMs + delta
        }
        return timeProvider.currentTimeMillis()
    }

    companion object {
        fun safeZoneId(id: String): ZoneId =
            runCatching { ZoneId.of(id) }.getOrElse { ZoneId.of("Asia/Dhaka") }
    }
}
