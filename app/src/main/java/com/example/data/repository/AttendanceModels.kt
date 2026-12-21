package com.example.data.repository

import com.example.core.database.AdminUserEntity
import com.example.core.database.EmployeeEntity
import com.example.core.database.PunchEventEntity
import com.example.core.database.PunchEventType
import com.example.domain.usecase.attendance.DuplicateReason

sealed interface AdminAuthResult {
    data class Success(val admin: AdminUserEntity) : AdminAuthResult
    data class Invalid(val remainingAttempts: Int) : AdminAuthResult
    data class Locked(val retryAfterSeconds: Int) : AdminAuthResult
}

sealed interface PunchSubmissionResult {
    data class Recorded(
        val event: PunchEventEntity,
        val missingPreviousOut: Boolean,
        val missingPreviousIn: Boolean = false,
        val replacedPreviousOutUtcMs: Long? = null
    ) : PunchSubmissionResult

    data class Duplicate(
        val employee: EmployeeEntity,
        val previousType: PunchEventType,
        val retryAfterSeconds: Int?,
        val reason: DuplicateReason = DuplicateReason.COOLDOWN
    ) : PunchSubmissionResult

    data class Rejected(val reasonCode: String, val message: String) : PunchSubmissionResult
}

data class DuplicateFaceOwnerConflict(
    val employeeId: String,
    val employeeCode: String,
    val employeeName: String,
    val similarity: Float
)

class DuplicateBiometricEnrollmentException(
    val conflict: DuplicateFaceOwnerConflict
) : IllegalStateException(
    "This face is already enrolled under ${conflict.employeeName} (${conflict.employeeCode}) with ${(conflict.similarity * 100).toInt()}% match."
)
