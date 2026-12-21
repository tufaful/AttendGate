package com.example.feature.terminal

import android.graphics.Bitmap
import com.example.core.biometric.EmbeddingResult
import com.example.core.biometric.EnrolledTemplate
import com.example.core.biometric.FaceEmbeddingEngine
import com.example.core.biometric.FaceMatchResult
import com.example.core.biometric.FaceMatcher
import com.example.core.biometric.ModelNormalizationMode
import com.example.core.database.TerminalState
import com.example.core.settings.TerminalConfig

internal sealed interface FaceRecognitionOutcome {
    data class Matched(
        val employeeId: String,
        val confidence: Float
    ) : FaceRecognitionOutcome

    data class RetryQuietly(val keepLivenessForRetry: Boolean = true) : FaceRecognitionOutcome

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

    suspend fun extractAndMatch(
        embeddingEngine: FaceEmbeddingEngine,
        crop: Bitmap,
        normMode: ModelNormalizationMode,
        cachedTemplates: List<EnrolledTemplate>,
        config: TerminalConfig,
        shouldReportNoMatch: () -> Boolean
    ): FaceRecognitionOutcome {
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
                when (
                    val match = FaceMatcher.match(
                        probe = embeddingResult.vector,
                        probeModelSha256 = embeddingResult.modelSha256,
                        candidates = cachedTemplates,
                        threshold = config.matchThreshold,
                        ambiguityMargin = config.ambiguityMargin
                    )
                ) {
                    is FaceMatchResult.Matched -> FaceRecognitionOutcome.Matched(
                        employeeId = match.employeeId,
                        confidence = match.confidence
                    )
                    is FaceMatchResult.Ambiguous -> FaceRecognitionOutcome.Failed(
                        state = TerminalState.UNKNOWN_FACE,
                        code = "AMBIGUOUS_MATCH",
                        detail = "Ambiguous face match rejected for security.",
                        bestScore = match.topScore,
                        secondScore = match.secondScore,
                        thresholdUsed = config.matchThreshold
                    )
                    is FaceMatchResult.NoMatch -> {
                        if (!shouldReportNoMatch()) {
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
