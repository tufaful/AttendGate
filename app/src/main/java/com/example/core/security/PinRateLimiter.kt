package com.example.core.security

import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.min

/**
 * Persistence contract for [PinRateLimiter] lockout state so brute-force protections survive
 * process deaths, force-stops, and device restarts.
 */
interface PinLockoutPersistence {
    fun load(): Map<String, PinAttemptRecord>
    fun save(records: Map<String, PinAttemptRecord>)
}

data class PinAttemptRecord(
    val failedCount: Int = 0,
    val lockoutCount: Int = 0,
    val lockedUntilMs: Long = 0L
)

/**
 * Atomic file-backed persistence inside app-private internal storage.
 * Uses a strict hex-keyed text format with no Android framework JSON stubs so it works
 * identically on Android (API 24+) and local JVM unit tests.
 */
class FilePinLockoutPersistence(private val file: File) : PinLockoutPersistence {
    override fun load(): Map<String, PinAttemptRecord> = runCatching {
        if (!file.exists()) return emptyMap()
        val map = mutableMapOf<String, PinAttemptRecord>()
        file.forEachLine(Charsets.UTF_8) { line ->
            val sep = line.indexOf(':')
            if (sep <= 0) return@forEachLine
            val decodedKey = decodeHexUtf8(line.substring(0, sep)) ?: return@forEachLine
            val parts = line.substring(sep + 1).split(',')
            if (parts.size != 3) return@forEachLine
            val failed = parts[0].toIntOrNull()?.coerceAtLeast(0) ?: return@forEachLine
            val lockouts = parts[1].toIntOrNull()?.coerceAtLeast(0) ?: return@forEachLine
            val lockedUntil = parts[2].toLongOrNull()?.coerceAtLeast(0L) ?: return@forEachLine
            map[decodedKey] = PinAttemptRecord(failed, lockouts, lockedUntil)
        }
        map
    }.getOrDefault(emptyMap())

    override fun save(records: Map<String, PinAttemptRecord>) {
        runCatching {
            file.parentFile?.let { if (!it.exists()) it.mkdirs() }
            if (records.isEmpty()) {
                if (file.exists()) file.delete()
                return
            }
            val payload = buildString {
                for ((k, v) in records) {
                    append(encodeHexUtf8(k))
                    append(':')
                    append(v.failedCount.coerceAtLeast(0))
                    append(',')
                    append(v.lockoutCount.coerceAtLeast(0))
                    append(',')
                    append(v.lockedUntilMs.coerceAtLeast(0L))
                    append('\n')
                }
            }
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(payload, Charsets.UTF_8)
            if (file.exists()) file.delete()
            if (!tmp.renameTo(file)) {
                file.writeText(payload, Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    private fun encodeHexUtf8(value: String): String {
        val bytes = value.toByteArray(Charsets.UTF_8)
        val hexChars = "0123456789abcdef"
        val out = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            out[i * 2] = hexChars[v ushr 4]
            out[i * 2 + 1] = hexChars[v and 0x0F]
        }
        return String(out)
    }

    private fun decodeHexUtf8(hex: String): String? {
        if (hex.length % 2 != 0) return null
        val out = ByteArray(hex.length / 2)
        for (i in out.indices) {
            val hi = hex[i * 2].digitToIntOrNull(16) ?: return null
            val lo = hex[i * 2 + 1].digitToIntOrNull(16) ?: return null
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return String(out, Charsets.UTF_8)
    }
}

/**
 * Exponential-backoff brute-force protection for employee and administrator PIN authentication.
 * When supplied with a [PinLockoutPersistence], lockout windows persist across app restarts.
 */
class PinRateLimiter(
    private val maxAttemptsBeforeLock: Int = 5,
    private val baseLockoutSeconds: Long = 60L,
    private val maxLockoutSeconds: Long = 900L,
    private val persistence: PinLockoutPersistence? = null
) {
    private val writeLock = Any()
    private val states = ConcurrentHashMap<String, PinAttemptRecord>().apply {
        persistence?.load()?.let { putAll(it) }
    }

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
        val result: Pair<Int, Int>
        synchronized(writeLock) {
            val current = states[normalized] ?: PinAttemptRecord()
            val nextFailed = current.failedCount + 1
            result = if (nextFailed >= maxAttemptsBeforeLock) {
                val nextLockoutCount = current.lockoutCount + 1
                val lockSeconds = min(
                    baseLockoutSeconds * (1L shl min(nextLockoutCount - 1, 4)),
                    maxLockoutSeconds
                )
                states[normalized] = PinAttemptRecord(
                    failedCount = 0,
                    lockoutCount = nextLockoutCount,
                    lockedUntilMs = nowMs + lockSeconds * 1000L
                )
                0 to lockSeconds.toInt()
            } else {
                states[normalized] = current.copy(failedCount = nextFailed)
                (maxAttemptsBeforeLock - nextFailed) to 0
            }
            pruneExpiredAndPersist(nowMs)
        }
        return result
    }

    fun recordSuccess(key: String) {
        synchronized(writeLock) {
            if (states.remove(key.lowercase()) != null) {
                persistence?.save(states.toMap())
            }
        }
    }

    private fun pruneExpiredAndPersist(nowMs: Long) {
        val staleWindowMs = maxLockoutSeconds * 1000L
        states.entries.removeIf { (_, v) ->
            v.failedCount == 0 && v.lockedUntilMs > 0L && (nowMs - v.lockedUntilMs) > staleWindowMs
        }
        persistence?.save(states.toMap())
    }
}
