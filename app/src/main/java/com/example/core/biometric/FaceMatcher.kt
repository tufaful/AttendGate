package com.example.core.biometric

import kotlin.math.min
import kotlin.math.sqrt

/**
 * Cosine-similarity matcher for L2-normalized biometric face embeddings.
 * Enforces both minimum similarity threshold and top-2 ambiguity margin to minimize false accepts.
 */
object FaceMatcher {
    fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size || a.isEmpty()) return -1f
        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for (i in a.indices) {
            val va = a[i].toDouble()
            val vb = b[i].toDouble()
            dot += va * vb
            normA += va * va
            normB += vb * vb
        }
        val denom = sqrt(normA) * sqrt(normB)
        if (denom <= 1e-12) return -1f
        return (dot / denom).toFloat()
    }

    fun match(
        probe: FloatArray,
        probeModelSha256: String,
        candidates: List<EnrolledTemplate>,
        threshold: Float = 0.58f,
        ambiguityMargin: Float = 0.08f
    ): FaceMatchResult {
        if (candidates.isEmpty()) return FaceMatchResult.NoTemplatesEnrolled

        val compatible = candidates.filter {
            it.embedding.size == probe.size &&
                (probeModelSha256.isEmpty() || it.modelSha256.isEmpty() || it.modelSha256 == probeModelSha256)
        }
        if (compatible.isEmpty()) return FaceMatchResult.ModelMismatch

        var bestTemplate: EnrolledTemplate? = null
        var bestScore = -1f
        var secondBestScore = -1f

        for (candidate in compatible) {
            val score = cosineSimilarity(probe, candidate.embedding)
            if (score > bestScore) {
                secondBestScore = bestScore
                bestScore = score
                bestTemplate = candidate
            } else if (score > secondBestScore) {
                secondBestScore = score
            }
        }

        val winner = bestTemplate ?: return FaceMatchResult.NoMatch(bestScore)
        if (bestScore < threshold) {
            return FaceMatchResult.NoMatch(bestScore)
        }
        val margin = if (compatible.size > 1) bestScore - secondBestScore else 1f
        if (compatible.size > 1 && margin < ambiguityMargin) {
            return FaceMatchResult.Ambiguous(topScore = bestScore, secondScore = secondBestScore)
        }
        return FaceMatchResult.Matched(
            employeeId = winner.employeeId,
            employeeCode = winner.employeeCode,
            confidence = bestScore,
            marginToSecond = margin
        )
    }

    /**
     * Checks whether [probe] already matches an active enrolled template belonging to a DIFFERENT
     * employee ([candidate.employeeId != targetEmployeeId]) so one person cannot enroll under
     * multiple employee profiles.
     */
    fun findDuplicateIdentity(
        probe: FloatArray,
        probeModelSha256: String,
        targetEmployeeId: String,
        existingTemplates: List<EnrolledTemplate>,
        threshold: Float = 0.58f
    ): DuplicateBiometricMatch? {
        if (existingTemplates.isEmpty() || probe.isEmpty()) return null
        val otherEmployees = existingTemplates.filter {
            it.employeeId != targetEmployeeId &&
                it.embedding.size == probe.size &&
                (probeModelSha256.isEmpty() || it.modelSha256.isEmpty() || it.modelSha256 == probeModelSha256)
        }
        var bestMatch: EnrolledTemplate? = null
        var bestScore = -1f
        for (candidate in otherEmployees) {
            val score = cosineSimilarity(probe, candidate.embedding)
            if (score > bestScore) {
                bestScore = score
                bestMatch = candidate
            }
        }
        val match = bestMatch ?: return null
        return if (bestScore >= threshold) {
            DuplicateBiometricMatch(
                employeeId = match.employeeId,
                employeeCode = match.employeeCode,
                similarity = bestScore
            )
        } else {
            null
        }
    }

    /**
     * Validates that all captured face enrollment samples belong consistently to the same person,
     * then builds an L2-normalized centroid template.
     */
    fun aggregateAndValidateEnrollment(
        samples: List<FloatArray>,
        requiredSamples: Int = 5,
        minPairwiseSimilarity: Float = 0.60f
    ): EnrollmentConsistencyResult {
        if (samples.size < requiredSamples) {
            return EnrollmentConsistencyResult.InsufficientSamples(samples.size, requiredSamples)
        }
        val dim = samples.first().size
        if (dim == 0 || samples.any { it.size != dim }) {
            return EnrollmentConsistencyResult.Inconsistent(-1f, minPairwiseSimilarity)
        }

        var minSim = 1f
        var sumSim = 0f
        var pairs = 0
        for (i in samples.indices) {
            for (j in i + 1 until samples.size) {
                val sim = cosineSimilarity(samples[i], samples[j])
                minSim = min(minSim, sim)
                sumSim += sim
                pairs++
            }
        }
        if (minSim < minPairwiseSimilarity) {
            return EnrollmentConsistencyResult.Inconsistent(minSim, minPairwiseSimilarity)
        }

        val centroid = FloatArray(dim)
        for (sample in samples) {
            for (d in 0 until dim) {
                centroid[d] += sample[d] / samples.size.toFloat()
            }
        }
        val normalized = TfliteFaceEmbeddingEngine.l2Normalize(centroid)
        val meanSim = if (pairs > 0) sumSim / pairs else 1f
        return EnrollmentConsistencyResult.Valid(
            centroid = normalized,
            meanSimilarity = meanSim,
            minSimilarity = minSim
        )
    }
}
