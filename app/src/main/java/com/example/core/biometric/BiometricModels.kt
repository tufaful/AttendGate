package com.example.core.biometric

import android.graphics.Bitmap
import android.graphics.RectF

enum class ModelNormalizationMode {
    MINUS_ONE_TO_ONE,
    ZERO_TO_ONE,
    FACE_NET_WHITENING
}

data class ModelInfo(
    val isAvailable: Boolean,
    val modelKey: String = "",
    val modelId: String = "",
    val sourceLabel: String = "",
    val isBuiltIn: Boolean = false,
    val inputWidth: Int = 0,
    val inputHeight: Int = 0,
    val embeddingDim: Int = 0,
    val sha256: String = "",
    val fileSizeBytes: Long = 0L,
    val errorReason: String? = null
)

data class BiometricModelOption(
    val key: String,
    val displayName: String,
    val fileName: String,
    val isBuiltIn: Boolean,
    val isActive: Boolean,
    val inputWidth: Int,
    val inputHeight: Int,
    val embeddingDim: Int,
    val sha256: String,
    val fileSizeBytes: Long,
    val importedAtUtcMs: Long? = null
)

data class FaceObservation(
    val faceCount: Int,
    /** Normalized [0..1] bounding box relative to upright frame dimensions. */
    val normalizedBox: RectF?,
    val trackingId: Int?,
    val headEulerAngleX: Float, // pitch
    val headEulerAngleY: Float, // yaw
    val headEulerAngleZ: Float, // roll
    val leftEyeOpenProb: Float?,
    val rightEyeOpenProb: Float?,
    val meanLuma: Float,
    val sharpnessScore: Float,
    /** Aligned cropped face bitmap (caller recycles when done if needed). */
    val alignedFaceBitmap: Bitmap?,
    val timestampMs: Long
)

enum class QualityIssue {
    NO_FACE,
    MULTIPLE_FACES,
    TOO_FAR,
    TOO_CLOSE,
    OFF_CENTER,
    BAD_POSE,
    LOW_LIGHT,
    OVEREXPOSED,
    BLURRY
}

sealed interface FaceQualityResult {
    data class Acceptable(val luma: Float, val sharpness: Float, val widthRatio: Float) : FaceQualityResult
    data class Rejected(val issue: QualityIssue) : FaceQualityResult
}

sealed interface LivenessEvaluation {
    data class InProgress(val progress: Float, val blinked: Boolean, val headMoved: Boolean) : LivenessEvaluation
    data class Passed(val reason: String) : LivenessEvaluation
    data class Failed(val reason: String) : LivenessEvaluation
}

sealed interface EmbeddingResult {
    data class Success(val vector: FloatArray, val modelId: String, val modelSha256: String) : EmbeddingResult {
        override fun equals(other: Any?): Boolean = other is Success && vector.contentEquals(other.vector)
        override fun hashCode(): Int = vector.contentHashCode()
    }

    data class ModelUnavailable(val reason: String) : EmbeddingResult
    data class Failure(val reason: String) : EmbeddingResult
}

data class EnrolledTemplate(
    val enrollmentId: String,
    val employeeId: String,
    val employeeCode: String,
    val embedding: FloatArray,
    val modelSha256: String
) {
    override fun equals(other: Any?): Boolean = other is EnrolledTemplate && enrollmentId == other.enrollmentId
    override fun hashCode(): Int = enrollmentId.hashCode()
}

sealed interface FaceMatchResult {
    data class Matched(
        val employeeId: String,
        val employeeCode: String,
        val confidence: Float,
        val marginToSecond: Float
    ) : FaceMatchResult

    data class Ambiguous(val topScore: Float, val secondScore: Float) : FaceMatchResult
    data class NoMatch(val bestScore: Float) : FaceMatchResult
    data object NoTemplatesEnrolled : FaceMatchResult
    data object ModelMismatch : FaceMatchResult
}

data class DuplicateBiometricMatch(
    val employeeId: String,
    val employeeCode: String,
    val similarity: Float
)

sealed interface EnrollmentConsistencyResult {
    data class Valid(val centroid: FloatArray, val meanSimilarity: Float, val minSimilarity: Float) :
        EnrollmentConsistencyResult {
        override fun equals(other: Any?): Boolean = other is Valid && centroid.contentEquals(other.centroid)
        override fun hashCode(): Int = centroid.contentHashCode()
    }

    data class Inconsistent(val minSimilarity: Float, val requiredSimilarity: Float) : EnrollmentConsistencyResult
    data class InsufficientSamples(val count: Int, val required: Int) : EnrollmentConsistencyResult
}
