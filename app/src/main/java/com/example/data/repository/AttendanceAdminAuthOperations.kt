package com.example.data.repository

import com.example.core.common.TimeProvider
import com.example.core.database.AdminPermission
import com.example.core.database.AdminRole
import com.example.core.database.AdminUserEntity
import com.example.core.database.AttendGateDatabase
import com.example.core.security.CryptoUtils
import com.example.core.security.PinRateLimiter
import java.util.UUID

internal class AttendanceAdminAuthOperations(
    private val db: AttendGateDatabase,
    private val timeProvider: TimeProvider,
    private val pinRateLimiter: PinRateLimiter,
    private val logAudit: suspend (String, String, String, String, String, String, String) -> Unit
) {

    suspend fun createInitialSuperAdmin(
        fullName: String,
        username: String,
        pin: String,
        linkedEmployeeCode: String? = null
    ): Result<AdminUserEntity> = runCatching {
        require(db.adminUserDao().getActiveCount() == 0) { "An administrator account already exists." }
        require(fullName.trim().length >= 2) { "Enter a valid administrator name." }
        require(username.trim().length >= 3) { "Username must be at least 3 characters." }
        require(pin.length in 6..12 && pin.all { it.isDigit() }) { "Admin PIN must be 6–12 digits." }

        val hashed = CryptoUtils.hashPin(pin)
        val now = timeProvider.currentTimeMillis()
        val admin = AdminUserEntity(
            id = UUID.randomUUID().toString(),
            username = username.trim().lowercase(),
            fullName = fullName.trim(),
            role = AdminRole.SUPER_ADMIN.name,
            pinHash = hashed.hashBase64,
            pinSalt = hashed.saltBase64,
            linkedEmployeeCode = linkedEmployeeCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() },
            isActive = true,
            createdAtUtcMs = now,
            lastLoginUtcMs = now
        )
        db.adminUserDao().insert(admin)
        logAudit(
            "ADMIN", admin.id, admin.fullName,
            "ADMIN_BOOTSTRAP", "ADMIN_USER", admin.id,
            "Initial SUPER_ADMIN account '${admin.username}' provisioned"
        )
        admin
    }

    suspend fun authenticateAdmin(username: String, pin: String): AdminAuthResult {
        val now = timeProvider.currentTimeMillis()
        val key = "admin:${username.trim().lowercase()}"
        val locked = pinRateLimiter.remainingLockoutSeconds(key, now)
        if (locked > 0) return AdminAuthResult.Locked(locked)

        val admin = db.adminUserDao().findActiveByUsername(username.trim())
        if (admin == null || !CryptoUtils.verifyPin(pin, admin.pinHash, admin.pinSalt)) {
            val (remaining, lockSec) = pinRateLimiter.recordFailure(key, now)
            logAudit(
                "SYSTEM", "auth", username.trim().ifEmpty { "unknown" },
                "ADMIN_LOGIN_FAILED", "ADMIN_USER", admin?.id ?: "none",
                if (lockSec > 0) "Admin account locked for ${lockSec}s after failed PIN attempts"
                else "Failed admin PIN attempt"
            )
            return if (lockSec > 0) AdminAuthResult.Locked(lockSec) else AdminAuthResult.Invalid(remaining)
        }
        pinRateLimiter.recordSuccess(key)
        db.adminUserDao().updateLastLogin(admin.id, now)
        logAudit(
            "ADMIN", admin.id, admin.fullName,
            "ADMIN_LOGIN_SUCCESS", "ADMIN_USER", admin.id,
            "Administrator authenticated (${admin.role})"
        )
        return AdminAuthResult.Success(admin)
    }

    suspend fun createAdditionalAdmin(
        actor: AdminUserEntity,
        fullName: String,
        username: String,
        pin: String,
        role: AdminRole,
        linkedEmployeeCode: String?
    ): Result<AdminUserEntity> = runCatching {
        requirePermission(actor, AdminPermission.MANAGE_ADMINS)
        require(fullName.trim().length >= 2) { "Name is required." }
        require(username.trim().length >= 3) { "Username must be at least 3 characters." }
        require(pin.length in 6..12 && pin.all { it.isDigit() }) { "PIN must be 6–12 digits." }
        val hashed = CryptoUtils.hashPin(pin)
        val admin = AdminUserEntity(
            id = UUID.randomUUID().toString(),
            username = username.trim().lowercase(),
            fullName = fullName.trim(),
            role = role.name,
            pinHash = hashed.hashBase64,
            pinSalt = hashed.saltBase64,
            linkedEmployeeCode = linkedEmployeeCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() },
            isActive = true,
            createdAtUtcMs = timeProvider.currentTimeMillis()
        )
        db.adminUserDao().insert(admin)
        logAudit("ADMIN", actor.id, actor.fullName, "ADMIN_CREATED", "ADMIN_USER", admin.id, "Created ${role.name} '${admin.username}'")
        admin
    }

    fun hasPermission(admin: AdminUserEntity, permission: AdminPermission): Boolean {
        val role = runCatching { AdminRole.valueOf(admin.role) }.getOrDefault(AdminRole.AUDITOR)
        return admin.isActive && role.hasPermission(permission)
    }

    fun requirePermission(admin: AdminUserEntity, permission: AdminPermission) {
        if (!hasPermission(admin, permission)) {
            throw SecurityException("Permission denied: requires ${permission.name}")
        }
    }
}
