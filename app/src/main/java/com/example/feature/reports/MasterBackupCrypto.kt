package com.example.feature.reports

import android.util.Base64
import com.example.core.security.CryptoUtils
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import java.time.Instant
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

enum class MasterBackupError {
    WEAK_PASSWORD,
    INVALID_FORMAT,
    WRONG_PASSWORD_OR_TAMPERED,
    ARCHIVE_TOO_LARGE
}

class MasterBackupException(
    val code: MasterBackupError,
    message: String,
    cause: Throwable? = null
) : IllegalArgumentException(message, cause)

/**
 * Portable, password-encrypted, GZIP-compressed Master Backup codec.
 *
 * Uses PBKDF2WithHmacSHA256 (120,000 iterations, random 16-byte salt) to derive a 256-bit AES key
 * and AES/GCM/NoPadding (random 12-byte IV, 128-bit authentication tag) so biometrics, credentials,
 * settings, and TFLite models migrate safely across Android devices without hardware Keystore coupling.
 */
object MasterBackupCrypto {
    const val MIN_PASSWORD_LENGTH = 8
    private const val PBKDF2_ALGO = "PBKDF2WithHmacSHA256"
    private const val DEFAULT_ITERATIONS = 120_000
    private const val KEY_BITS = 256
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val GCM_TAG_BITS = 128
    private const val MAX_DECOMPRESSED_BYTES = 220 * 1024 * 1024

    private val secureRandom = SecureRandom()
    private val moshi: Moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val envelopeAdapter = moshi.adapter(MasterBackupEnvelope::class.java)
    private val payloadAdapter = moshi.adapter(MasterBackupPayload::class.java)
    private val bundleAdapter = moshi.adapter(MasterBackupBundle::class.java)

    fun sealToJsonBytes(
        bundle: MasterBackupBundle,
        sourceTerminalId: String,
        password: String,
        iterations: Int = DEFAULT_ITERATIONS
    ): ByteArray {
        val passwordChars = password.toCharArray()
        try {
            if (passwordChars.size < MIN_PASSWORD_LENGTH) {
                throw MasterBackupException(
                    MasterBackupError.WEAK_PASSWORD,
                    "Backup password must be at least $MIN_PASSWORD_LENGTH characters."
                )
            }
            val nowUtc = Instant.now().toString()
            val bundleJson = bundleAdapter.toJson(bundle)
            val bundleSha256 = CryptoUtils.sha256Hex(bundleJson.toByteArray(Charsets.UTF_8))
            val payload = MasterBackupPayload(
                schemaVersion = MasterBackupEnvelope.CURRENT_SCHEMA_VERSION,
                exportedAtUtc = nowUtc,
                sourceTerminalId = sourceTerminalId,
                payloadSha256 = bundleSha256,
                bundleJson = bundleJson
            )
            val payloadBytes = payloadAdapter.toJson(payload).toByteArray(Charsets.UTF_8)
            val compressed = gzip(payloadBytes)

            val salt = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }
            val iv = ByteArray(IV_BYTES).also { secureRandom.nextBytes(it) }
            val keyBytes = deriveKey(passwordChars, salt, iterations)
            val ciphertext = try {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
                cipher.doFinal(compressed)
            } finally {
                keyBytes.fill(0)
            }

            val envelope = MasterBackupEnvelope(
                format = MasterBackupEnvelope.FORMAT_ID,
                schemaVersion = MasterBackupEnvelope.CURRENT_SCHEMA_VERSION,
                kdf = PBKDF2_ALGO,
                iterations = iterations,
                saltBase64 = Base64.encodeToString(salt, Base64.NO_WRAP),
                cipher = "AES/GCM/NoPadding",
                ivBase64 = Base64.encodeToString(iv, Base64.NO_WRAP),
                createdAtUtc = nowUtc,
                sourceTerminalId = sourceTerminalId,
                ciphertextBase64 = Base64.encodeToString(ciphertext, Base64.NO_WRAP)
            )
            return envelopeAdapter.toJson(envelope).toByteArray(Charsets.UTF_8)
        } finally {
            passwordChars.fill('\u0000')
        }
    }

    fun openFromJsonBytes(rawBytes: ByteArray, password: String): MasterBackupBundle {
        val passwordChars = password.toCharArray()
        try {
            if (passwordChars.isEmpty()) {
                throw MasterBackupException(
                    MasterBackupError.WRONG_PASSWORD_OR_TAMPERED,
                    "Enter the Master Backup password."
                )
            }
            val rawText = runCatching { String(rawBytes, Charsets.UTF_8) }.getOrElse {
                throw MasterBackupException(MasterBackupError.INVALID_FORMAT, "Unreadable Master Backup file.", it)
            }
            val envelope = runCatching { envelopeAdapter.fromJson(rawText) }.getOrNull()
                ?: throw MasterBackupException(MasterBackupError.INVALID_FORMAT, "Not a valid AttendGate Master Backup file.")

            if (envelope.format != MasterBackupEnvelope.FORMAT_ID ||
                envelope.schemaVersion != MasterBackupEnvelope.CURRENT_SCHEMA_VERSION ||
                envelope.iterations !in 10_000..1_000_000
            ) {
                throw MasterBackupException(
                    MasterBackupError.INVALID_FORMAT,
                    "Unsupported Master Backup format or schema version."
                )
            }

            val salt = runCatching { Base64.decode(envelope.saltBase64, Base64.NO_WRAP) }.getOrNull()
            val iv = runCatching { Base64.decode(envelope.ivBase64, Base64.NO_WRAP) }.getOrNull()
            val ciphertext = runCatching { Base64.decode(envelope.ciphertextBase64, Base64.NO_WRAP) }.getOrNull()
            if (salt == null || iv == null || ciphertext == null || salt.size < 8 || iv.size != IV_BYTES) {
                throw MasterBackupException(MasterBackupError.INVALID_FORMAT, "Corrupt Master Backup header metadata.")
            }

            val keyBytes = deriveKey(passwordChars, salt, envelope.iterations)
            val compressed = try {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
                cipher.doFinal(ciphertext)
            } catch (e: AEADBadTagException) {
                throw MasterBackupException(
                    MasterBackupError.WRONG_PASSWORD_OR_TAMPERED,
                    "Incorrect backup password or file has been modified.",
                    e
                )
            } catch (e: Exception) {
                throw MasterBackupException(
                    MasterBackupError.WRONG_PASSWORD_OR_TAMPERED,
                    "Decryption failed: check your password or file integrity.",
                    e
                )
            } finally {
                keyBytes.fill(0)
            }

            val payloadBytes = gunzipBounded(compressed)
            val payload = runCatching {
                payloadAdapter.fromJson(String(payloadBytes, Charsets.UTF_8))
            }.getOrNull() ?: throw MasterBackupException(
                MasterBackupError.INVALID_FORMAT,
                "Decrypted backup payload is malformed."
            )

            val computedSha = CryptoUtils.sha256Hex(payload.bundleJson.toByteArray(Charsets.UTF_8))
            if (!computedSha.equals(payload.payloadSha256, ignoreCase = true)) {
                throw MasterBackupException(
                    MasterBackupError.WRONG_PASSWORD_OR_TAMPERED,
                    "Master Backup SHA-256 verification failed."
                )
            }

            return runCatching { bundleAdapter.fromJson(payload.bundleJson) }.getOrNull()
                ?: throw MasterBackupException(
                    MasterBackupError.INVALID_FORMAT,
                    "Unable to decode Master Backup database bundle."
                )
        } finally {
            passwordChars.fill('\u0000')
        }
    }

    private fun deriveKey(passwordChars: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val copy = passwordChars.copyOf()
        val spec = PBEKeySpec(copy, salt, iterations, KEY_BITS)
        return try {
            SecretKeyFactory.getInstance(PBKDF2_ALGO).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
            copy.fill('\u0000')
        }
    }

    private fun gzip(input: ByteArray): ByteArray {
        val bos = ByteArrayOutputStream()
        GZIPOutputStream(bos).use { it.write(input) }
        return bos.toByteArray()
    }

    private fun gunzipBounded(compressed: ByteArray): ByteArray {
        val bos = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0
        GZIPInputStream(ByteArrayInputStream(compressed)).use { gis ->
            while (true) {
                val read = gis.read(buffer)
                if (read == -1) break
                total += read
                if (total > MAX_DECOMPRESSED_BYTES) {
                    throw MasterBackupException(
                        MasterBackupError.ARCHIVE_TOO_LARGE,
                        "Master Backup archive exceeds maximum allowed size."
                    )
                }
                bos.write(buffer, 0, read)
            }
        }
        return bos.toByteArray()
    }
}
