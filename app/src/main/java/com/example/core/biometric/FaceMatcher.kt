package com.example.core.biometric

import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt

/**
 * High-speed cosine-similarity matcher for L2-normalized biometric face embeddings.
 * - Uses fast direct dot products when embeddings are already unit-normalized (with safe fallback).
 * - Groups multi-pose templates per employee (best-of-N) before top-2 ambiguity checking so an
 *   employee's own sub-templates can never trigger a false Ambiguous rejection.
 */
object FaceMatcher {
    fun isUnitNormalized(vec: FloatArray): Boolean {
        if (vec.isEmpty()) return false
        var normSq = 0.0
        for (v in vec) {
            val d = v.toDouble()
            normSq += d * d
        }
        return abs(normSq - 1.0) <= 0.02
    }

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
        // Fast path for pre-normalized unit embeddings skips two sqrt calls and division.
        if (abs(normA - 1.0) <= 0.005 && abs(normB - 1.0) <= 0.005) {
            return dot.toFloat().coerceIn(-1f, 1f)
        }
        val denom = sqrt(normA) * sqrt(normB)
        if (denom <= 1e-12) return -1f
        return (dot / denom).toFloat().coerceIn(-1f, 1f)
    }

    /**
     * Fast direct dot product assuming both vectors are verified L2-normalized.
     */
    fun dotProductUnit(a: FloatArray, b: FloatArray): Float {
        var dot = 0.0
        for (i in a.indices) {
            dot += a[i].toDouble() * b[i].toDouble()
        }
        return dot.toFloat().coerceIn(-1f, 1f)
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

        val probeIsUnit = isUnitNormalized(probe)

        // Track best score per distinct employeeId so multiple pose templates of the same person
        // reinforce identity rather than competing against each other as an ambiguity conflict.
        val bestByEmployee = HashMap<String, Pair<EnrolledTemplate, Float>>()
        for (candidate in compatible) {
            val score = if (probeIsUnit && isUnitNormalized(candidate.embedding)) {
                dotProductUnit(probe, candidate.embedding)
            } else {
                cosineSimilarity(probe, candidate.embedding)
            }
            val current = bestByEmployee[candidate.employeeId]
            if (current == null || score > current.second) {
                bestByEmployee[candidate.employeeId] = candidate to score
            }
        }

        var bestTemplate: EnrolledTemplate? = null
        var bestScore = -1f
        var secondBestScore = -1f

        for ((template, score) in bestByEmployee.values) {
            if (score > bestScore) {
                secondBestScore = bestScore
                bestScore = score
                bestTemplate = template
            } else if (score > secondBestScore) {
                secondBestScore = score
            }
        }

        val winner = bestTemplate ?: return FaceMatchResult.NoMatch(bestScore)
        if (bestScore < threshold) {
            return FaceMatchResult.NoMatch(bestScore)
        }
        val distinctEmployeeCount = bestByEmployee.size
        val margin = if (distinctEmployeeCount > 1) bestScore - secondBestScore else 1f
        if (distinctEmployeeCount > 1 && margin < ambiguityMargin) {
            return FaceMatchResult.Ambiguous(topScore = bestScore, secondScore = secondBestScore)
        }
        return FaceMatchResult.Matched(
            employeeId = winner.employeeId,
            employeeCode = winner.employeeCode,
            confidence = bestScore,
            marginToSecond = margin,
            matchedTemplateId = winner.enrollmentId,
            matchedPoseLabel = winner.poseLabel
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
     * Averages two aligned probe embeddings for borderline double-frame confirmation and
     * returns an L2-normalized combined vector.
     */
    fun averageAndNormalizeEmbeddings(first: FloatArray, second: FloatArray): FloatArray {
        if (first.size != second.size || first.isEmpty()) return second.copyOf()
        val avg = FloatArray(first.size) { i -> (first[i] + second[i]) * 0.5f }
        return TfliteFaceEmbeddingEngine.l2Normalize(avg)
    }

    /**
     * Exponential Moving Average (EMA) blend for opt-in adaptive template drift updates.
     * Defaults to 90% existing template + 10% verified new sample, re-normalized to unit length.
     */
    fun emaBlendAndNormalize(
        existingVector: FloatArray,
        newVector: FloatArray,
        alpha: Float = 0.10f
    ): FloatArray {
        if (existingVector.size != newVector.size || existingVector.isEmpty()) {
            return existingVector.copyOf()
        }
        val w = alpha.coerceIn(0.02f, 0.25f)
        val blended = FloatArray(existingVector.size) { i ->
            existingVector[i] * (1f - w) + newVector[i] * w
        }
        return TfliteFaceEmbeddingEngine.l2Normalize(blended)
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
