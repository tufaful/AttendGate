package com.example.core.database

enum class EmploymentStatus {
    ACTIVE,
    INACTIVE,
    SUSPENDED,
    TERMINATED
}

enum class AdminPermission {
    MANAGE_EMPLOYEES,
    ENROLL_BIOMETRICS,
    REVOKE_BIOMETRICS,
    APPROVE_PUNCH_FALLBACK,
    REQUEST_CORRECTION,
    APPROVE_CORRECTION,
    MANAGE_SHIFTS,
    EXPORT_REPORTS,
    CONFIGURE_TERMINAL,
    MANAGE_ADMINS,
    VIEW_AUDIT_LOGS,
    BACKUP_RESTORE
}

enum class AdminRole(val permissions: Set<AdminPermission>) {
    SUPER_ADMIN(AdminPermission.entries.toSet()),
    HR_ADMIN(
        setOf(
            AdminPermission.MANAGE_EMPLOYEES,
            AdminPermission.ENROLL_BIOMETRICS,
            AdminPermission.REVOKE_BIOMETRICS,
            AdminPermission.APPROVE_PUNCH_FALLBACK,
            AdminPermission.REQUEST_CORRECTION,
            AdminPermission.APPROVE_CORRECTION,
            AdminPermission.MANAGE_SHIFTS,
            AdminPermission.EXPORT_REPORTS,
            AdminPermission.VIEW_AUDIT_LOGS
        )
    ),
    SUPERVISOR(
        setOf(
            AdminPermission.APPROVE_PUNCH_FALLBACK,
            AdminPermission.REQUEST_CORRECTION,
            AdminPermission.EXPORT_REPORTS
        )
    ),
    AUDITOR(
        setOf(
            AdminPermission.EXPORT_REPORTS,
            AdminPermission.VIEW_AUDIT_LOGS
        )
    );

    fun hasPermission(permission: AdminPermission): Boolean = permission in permissions
}

enum class PunchEventType {
    IN,
    OUT,
    BREAK_OUT,
    BREAK_IN
}

enum class TerminalPunchMode {
    AUTO,
    IN_ONLY,
    OUT_ONLY
}

enum class VerificationMethod {
    FACE,
    FINGERPRINT,
    PIN,
    QR,
    ADMIN_APPROVAL
}

enum class VerificationStatus {
    VERIFIED_ONLINE,
    VERIFIED_OFFLINE,
    ADMIN_APPROVED,
    REJECTED
}

enum class LivenessResult {
    PASSED,
    FAILED,
    NOT_APPLICABLE,
    UNAVAILABLE
}

enum class SyncStatus {
    PENDING_SYNC,
    SYNCED,
    FAILED,
    CONFLICT
}

enum class CorrectionStatus {
    PENDING,
    APPROVED,
    REJECTED
}

enum class EnrollmentStatus {
    ACTIVE,
    REVOKED,
    SUPERSEDED
}

enum class TerminalStatus {
    ACTIVE,
    MAINTENANCE,
    REVOKED
}

/**
 * All 13 discrete terminal operating states for local biometric attendance hardware.
 */
enum class TerminalState {
    INITIALIZING,
    READY,
    FACE_DETECTED,
    IMAGE_QUALITY_CHECK,
    LIVENESS_CHECK,
    IDENTIFYING,
    EMPLOYEE_FOUND,
    PUNCH_PROCESSING,
    PUNCH_SUCCESS,
    UNKNOWN_FACE,
    LIVENESS_FAILED,
    DUPLICATE_PUNCH,
    DEVICE_ERROR
}

enum class FaceTemplateSampleKind {
    CENTROID,
    POSE_SUBTEMPLATE,
    ADAPTED
}

enum class FaceTemplatePoseLabel {
    FRONT,
    LEFT,
    RIGHT,
    FINAL,
    LEGACY
}
