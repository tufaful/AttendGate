package com.example.feature.terminal

import android.graphics.Bitmap
import com.example.core.biometric.AntiSpoofEngine
import com.example.core.biometric.AntiSpoofResult
import com.example.core.biometric.EmbeddingResult
import com.example.core.biometric.EnrolledTemplate
import com.example.core.biometric.FaceEmbeddingEngine
import com.example.core.biometric.FaceMatchResult
import com.example.core.biometric.FaceMatcher
import com.example.core.biometric.ModelNormalizationMode
import com.example.core.database.TerminalState
import com.example.core.settings.TerminalConfig
import kotlin.math.abs

internal sealed interface FaceRecognitionOutcome {
    data class Matched(
        val employeeId: String,
        val confidence: Float,
        val marginToSecond: Float = 1f,
        val matchedVector: FloatArray = FloatArray(0),
        val modelSha256: String = "",
        val antiSpoofPassed: Boolean = true
    ) : FaceRecognitionOutcome {
        override fun equals(other: Any?): Boolean =
            other is Matched && employeeId == other.employeeId && confidence == other.confidence

        override fun hashCode(): Int = employeeId.hashCode()
    }

    data class RetryQuietly(
        val keepLivenessForRetry: Boolean = true,
        val pendingBorderlineEmbedding: FloatArray? = null
    ) : FaceRecognitionOutcome {
        override fun equals(other: Any?): Boolean =
            other is RetryQuietly && keepLivenessForRetry == other.keepLivenessForRetry

        override fun hashCode(): Int = keepLivenessForRetry.hashCode()
    }

    data class Failed(
        val state: TerminalState,
        val code: String,
        val detail: String,
        val bestScore: Float? = null,
        val secondScore: Float? = null,
        val thresholdUsed: Float? = null
    ) : FaceRecognitionOutcome
}

internal object TerminalFaceProcessor {
    const val BORDERLINE_BAND = 0.04f

    suspend fun extractAndMatch(
        embeddingEngine: FaceEmbeddingEngine,
        crop: Bitmap,
        normMode: ModelNormalizationMode,
        cachedTemplates: List<EnrolledTemplate>,
        config: TerminalConfig,
        shouldReportNoMatch: () -> Boolean,
        antiSpoofEngine: AntiSpoofEngine? = null,
        previousBorderlineEmbedding: FloatArray? = null,
        contextFaceBitmap: Bitmap? = null,
        antiSpoofAlignedBitmap: Bitmap? = null,
        shouldReportAntiSpoof: ((liveScore: Float, threshold: Float) -> Boolean)? = null,
        onAntiSpoofPassed: (() -> Unit)? = null
    ): FaceRecognitionOutcome {
        val antiSpoofPassed = if (antiSpoofEngine != null && config.antiSpoofingEnabled) {
            val rawSpoofCrop = antiSpoofAlignedBitmap?.takeIf { !it.isRecycled } ?: crop
            when (
                val spoofCheck = antiSpoofEngine.evaluate(
                    alignedFaceBitmap = rawSpoofCrop,
                    sensitivity = config.antiSpoofingSensitivity,
                    enabled = true,
                    contextFaceBitmap = contextFaceBitmap
                )
            ) {
                is AntiSpoofResult.Spoof -> {
                    val confirmBlock = shouldReportAntiSpoof?.invoke(
                        spoofCheck.liveScore,
                        config.antiSpoofingSensitivity
                    ) ?: true
                    if (!confirmBlock) {
                        return FaceRecognitionOutcome.RetryQuietly(keepLivenessForRetry = true)
                    }
                    return FaceRecognitionOutcome.Failed(
                        state = TerminalState.LIVENESS_FAILED,
                        code = "ANTI_SPOOF_FAILED",
                        detail = spoofCheck.reason,
                        bestScore = spoofCheck.liveScore,
                        thresholdUsed = config.antiSpoofingSensitivity
                    )
                }
                is AntiSpoofResult.Pass -> {
                    onAntiSpoofPassed?.invoke()
                    true
                }
                is AntiSpoofResult.Skipped -> true
            }
        } else {
            true
        }

        return when (val embeddingResult = embeddingEngine.extractEmbedding(crop, normMode)) {
            is EmbeddingResult.ModelUnavailable -> FaceRecognitionOutcome.Failed(
                state = TerminalState.UNKNOWN_FACE,
                code = "MODEL_UNAVAILABLE",
                detail = embeddingResult.reason
            )
            is EmbeddingResult.Failure -> FaceRecognitionOutcome.Failed(
                state = TerminalState.DEVICE_ERROR,
                code = "INFERENCE_ERROR",
                detail = embeddingResult.reason
            )
            is EmbeddingResult.Success -> {
                val isSecondBorderlineFrame = config.borderlineDoubleFrameEnabled &&
                    previousBorderlineEmbedding != null &&
                    previousBorderlineEmbedding.size == embeddingResult.vector.size

                val probeVector = if (isSecondBorderlineFrame) {
                    FaceMatcher.averageAndNormalizeEmbeddings(
                        previousBorderlineEmbedding,
                        embeddingResult.vector
                    )
                } else {
                    embeddingResult.vector
                }

                when (
                    val match = FaceMatcher.match(
                        probe = probeVector,
                        probeModelSha256 = embeddingResult.modelSha256,
                        candidates = cachedTemplates,
                        threshold = config.matchThreshold,
                        ambiguityMargin = config.ambiguityMargin
                    )
                ) {
                    is FaceMatchResult.Matched -> {
                        val isBorderline = config.borderlineDoubleFrameEnabled &&
                            !isSecondBorderlineFrame &&
                            abs(match.confidence - config.matchThreshold) <= BORDERLINE_BAND
                        if (isBorderline) {
                            FaceRecognitionOutcome.RetryQuietly(
                                keepLivenessForRetry = true,
                                pendingBorderlineEmbedding = embeddingResult.vector
                            )
                        } else {
                            FaceRecognitionOutcome.Matched(
                                employeeId = match.employeeId,
                                confidence = match.confidence,
                                marginToSecond = match.marginToSecond,
                                matchedVector = probeVector,
                                modelSha256 = embeddingResult.modelSha256,
                                antiSpoofPassed = antiSpoofPassed
                            )
                        }
                    }
                    is FaceMatchResult.Ambiguous -> FaceRecognitionOutcome.Failed(
                        state = TerminalState.UNKNOWN_FACE,
                        code = "AMBIGUOUS_MATCH",
                        detail = "Ambiguous face match rejected for security.",
                        bestScore = match.topScore,
                        secondScore = match.secondScore,
                        thresholdUsed = config.matchThreshold
                    )
                    is FaceMatchResult.NoMatch -> {
                        val isBorderline = config.borderlineDoubleFrameEnabled &&
                            !isSecondBorderlineFrame &&
                            abs(match.bestScore - config.matchThreshold) <= BORDERLINE_BAND
                        if (isBorderline) {
                            FaceRecognitionOutcome.RetryQuietly(
                                keepLivenessForRetry = true,
                                pendingBorderlineEmbedding = embeddingResult.vector
                            )
                        } else if (!shouldReportNoMatch()) {
                            FaceRecognitionOutcome.RetryQuietly(keepLivenessForRetry = true)
                        } else {
                            FaceRecognitionOutcome.Failed(
                                state = TerminalState.UNKNOWN_FACE,
                                code = "UNKNOWN_FACE",
                                detail = "",
                                bestScore = match.bestScore,
                                thresholdUsed = config.matchThreshold
                            )
                        }
                    }
                    FaceMatchResult.NoTemplatesEnrolled -> FaceRecognitionOutcome.Failed(
                        state = TerminalState.UNKNOWN_FACE,
                        code = "NO_ENROLLMENTS",
                        detail = ""
                    )
                    FaceMatchResult.ModelMismatch -> FaceRecognitionOutcome.Failed(
                        state = TerminalState.UNKNOWN_FACE,
                        code = "MODEL_MISMATCH",
                        detail = "Active recognition model changed. Re-enroll employee faces."
                    )
                }
            }
        }
    }
}
