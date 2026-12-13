package com.example.core.security

import java.util.concurrent.ConcurrentHashMap
import kotlin.math.min

/**
 * Exponential-backoff brute-force protection for employee and administrator PIN authentication.
 */
class PinRateLimiter(
    private val maxAttemptsBeforeLock: Int = 5,
    private val baseLockoutSeconds: Long = 60L,
    private val maxLockoutSeconds: Long = 900L
) {
    private data class AttemptState(
        val failedCount: Int = 0,
        val lockoutCount: Int = 0,
        val lockedUntilMs: Long = 0L
    )

    private val states = ConcurrentHashMap<String, AttemptState>()

    fun remainingLockoutSeconds(key: String, nowMs: Long): Int {
        val state = states[key.lowercase()] ?: return 0
        val remainingMs = state.lockedUntilMs - nowMs
        return if (remainingMs > 0L) ((remainingMs + 999L) / 1000L).toInt() else 0
    }

    /**
     * Records a failed PIN verification and returns remaining attempts before lockout (0 means locked).
     */
    fun recordFailure(key: String, nowMs: Long): Pair<Int, Int> {
        val normalized = key.lowercase()
        val current = states[normalized] ?: AttemptState()
        val nextFailed = current.failedCount + 1
        return if (nextFailed >= maxAttemptsBeforeLock) {
            val nextLockoutCount = current.lockoutCount + 1
            val lockSeconds = min(
                baseLockoutSeconds * (1L shl min(nextLockoutCount - 1, 4)),
                maxLockoutSeconds
            )
            states[normalized] = AttemptState(
                failedCount = 0,
                lockoutCount = nextLockoutCount,
                lockedUntilMs = nowMs + lockSeconds * 1000L
            )
            0 to lockSeconds.toInt()
        } else {
            states[normalized] = current.copy(failedCount = nextFailed)
            (maxAttemptsBeforeLock - nextFailed) to 0
        }
    }

    fun recordSuccess(key: String) {
        states.remove(key.lowercase())
    }
}
