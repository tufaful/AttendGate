package com.example.core.security

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.math.abs

sealed interface QrValidationResult {
    data class Valid(val employeeCode: String, val timeStep: Long) : QrValidationResult
    data object Expired : QrValidationResult
    data object InvalidFormat : QrValidationResult
    data object InvalidSignature : QrValidationResult
}

/**
 * Generates and verifies short-lived rotating HMAC-SHA256 QR credentials.
 * Format: AGQR|v1|<employeeCode>|<60s_time_step>|<16_byte_hmac_hex>
 * Rejects unsigned static QR codes and limits replay window to ±1 step (±60s clock skew).
 */
object RotatingQrCredentialManager {
    private const val PREFIX = "AGQR"
    private const val VERSION = "v1"
    const val STEP_SECONDS = 60L
    private const val ALLOWED_STEP_SKEW = 1L
    private const val HMAC_ALGO = "HmacSHA256"

    fun currentTimeStep(epochMillis: Long): Long = (epochMillis / 1000L) / STEP_SECONDS

    fun secondsRemainingInStep(epochMillis: Long): Int {
        val elapsed = (epochMillis / 1000L) % STEP_SECONDS
        return (STEP_SECONDS - elapsed).toInt()
    }

    fun generatePayload(employeeCode: String, secretBytes: ByteArray, epochMillis: Long): String {
        val step = currentTimeStep(epochMillis)
        val macHex = computeMacHex(employeeCode.trim().uppercase(), step, secretBytes)
        return "$PREFIX|$VERSION|${employeeCode.trim().uppercase()}|$step|$macHex"
    }

    fun parseEmployeeCode(rawPayload: String): String? {
        val parts = rawPayload.trim().split('|')
        if (parts.size != 5 || parts[0] != PREFIX || parts[1] != VERSION) return null
        return parts[2].trim().uppercase().takeIf { it.isNotEmpty() }
    }

    fun verifyPayload(
        rawPayload: String,
        secretBytes: ByteArray,
        nowEpochMillis: Long
    ): QrValidationResult {
        val parts = rawPayload.trim().split('|')
        if (parts.size != 5 || parts[0] != PREFIX || parts[1] != VERSION) {
            return QrValidationResult.InvalidFormat
        }
        val code = parts[2].trim().uppercase()
        val step = parts[3].toLongOrNull() ?: return QrValidationResult.InvalidFormat
        val providedMac = parts[4].trim().lowercase()
        if (code.isEmpty() || providedMac.length != 32) {
            return QrValidationResult.InvalidFormat
        }

        val currentStep = currentTimeStep(nowEpochMillis)
        if (abs(currentStep - step) > ALLOWED_STEP_SKEW) {
            return QrValidationResult.Expired
        }

        val expectedMac = computeMacHex(code, step, secretBytes)
        val matched = MessageDigest.isEqual(
            providedMac.toByteArray(Charsets.UTF_8),
            expectedMac.toByteArray(Charsets.UTF_8)
        )
        return if (matched) {
            QrValidationResult.Valid(employeeCode = code, timeStep = step)
        } else {
            QrValidationResult.InvalidSignature
        }
    }

    private fun computeMacHex(employeeCode: String, step: Long, secretBytes: ByteArray): String {
        val mac = Mac.getInstance(HMAC_ALGO)
        mac.init(SecretKeySpec(secretBytes, HMAC_ALGO))
        val data = "$PREFIX:$VERSION:$employeeCode:$step".toByteArray(Charsets.UTF_8)
        val full = mac.doFinal(data)
        return full.take(16).joinToString("") { "%02x".format(it) }
    }

    fun renderQrBitmap(content: String, sizePx: Int = 512): Bitmap? = runCatching {
        val hints = mapOf(
            EncodeHintType.MARGIN to 1,
            EncodeHintType.CHARACTER_SET to "UTF-8"
        )
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
        val pixels = IntArray(sizePx * sizePx)
        for (y in 0 until sizePx) {
            val offset = y * sizePx
            for (x in 0 until sizePx) {
                pixels[offset + x] = if (matrix[x, y]) Color.BLACK else Color.WHITE
            }
        }
        Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
        }
    }.getOrNull()
}
