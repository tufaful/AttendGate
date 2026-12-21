package com.example.data.repository

import android.util.Base64
import androidx.room.withTransaction
import com.example.core.database.AdminPermission
import com.example.core.database.AdminUserEntity
import com.example.core.database.AttendGateDatabase
import com.example.core.database.EmployeeEntity
import com.example.core.database.EnrollmentStatus
import com.example.core.database.FaceEnrollmentEntity
import com.example.core.database.PunchEventEntity
import com.example.core.database.ShiftEntity
import com.example.core.security.CryptoUtils
import com.example.core.security.SecretCipher
import com.example.core.settings.TerminalPreferencesStore
import com.example.feature.reports.MasterBackupBundle
import com.example.feature.reports.MasterBinaryAsset
import com.example.feature.reports.MasterEmployeeBackup
import com.example.feature.reports.MasterEmployeePhotoAsset
import com.example.feature.reports.MasterFaceEnrollmentBackup
import com.example.feature.reports.MasterRestoreMode
import com.example.feature.reports.MasterRestoreSummary
import com.example.feature.reports.TerminalConfigBackup

internal class AttendanceBackupOperations(
    private val db: AttendGateDatabase,
    private val secretCipher: SecretCipher,
    private val prefsStore: TerminalPreferencesStore,
    private val requirePermission: (AdminUserEntity, AdminPermission) -> Unit,
    private val logAudit: suspend (String, String, String, String, String, String, String) -> Unit
) {

    suspend fun restoreFromBackup(
        actor: AdminUserEntity,
        shifts: List<ShiftEntity>,
        employees: List<EmployeeEntity>,
        punches: List<PunchEventEntity>
    ): Result<Triple<Int, Int, Int>> = runCatching {
        requirePermission(actor, AdminPermission.BACKUP_RESTORE)
        var sCount = 0
        for (s in shifts) {
            db.shiftDao().upsert(s)
            sCount++
        }
        var eCount = 0
        for (e in employees) {
            if (db.employeeDao().findById(e.id) == null && db.employeeDao().findByCode(e.employeeCode) == null) {
                val qrSecret = CryptoUtils.encryptString(
                    secretCipher,
                    Base64.encodeToString(CryptoUtils.generateRandomBytes(32), Base64.NO_WRAP)
                )
                db.employeeDao().insert(e.copy(qrSecretEncrypted = qrSecret, pinHash = null, pinSalt = null))
                eCount++
            }
        }
        var pCount = 0
        for (p in punches) {
            if (db.punchEventDao().insertImmutable(p) != -1L) {
                pCount++
            }
        }
        logAudit(
            "ADMIN", actor.id, actor.fullName, "BACKUP_RESTORED", "DATABASE", "local",
            "Restored $sCount shifts, $eCount new employees, $pCount immutable punches (biometric templates & PIN hashes excluded from portable backup)"
        )
        Triple(sCount, eCount, pCount)
    }

    suspend fun buildMasterBackupBundle(
        actor: AdminUserEntity,
        tfliteModelAsset: MasterBinaryAsset? = null,
        collectPhotos: (Map<String, String?>) -> List<MasterEmployeePhotoAsset> = { emptyList() }
    ): Result<MasterBackupBundle> = runCatching {
        requirePermission(actor, AdminPermission.BACKUP_RESTORE)
        val departments = db.catalogDao().getAllDepartments()
        val designations = db.catalogDao().getAllDesignations()
        val shifts = db.shiftDao().getAll()
        val rawEmployees = db.employeeDao().getAll()
        val rawEnrollments = db.faceEnrollmentDao().getAll()
        val admins = db.adminUserDao().getAll()
        val punches = db.punchEventDao().getAllForBackup()
        val corrections = db.correctionDao().getAll()
        val syncLogs = db.syncAndAuditDao().getAllSyncLogs()
        val auditLogs = db.syncAndAuditDao().getAllAuditLogs()
        val config = prefsStore.getConfig()

        val portableEmployees = rawEmployees.map { emp ->
            val qrPlain = CryptoUtils.decryptString(secretCipher, emp.qrSecretEncrypted).orEmpty()
            MasterEmployeeBackup(
                id = emp.id,
                employeeCode = emp.employeeCode,
                fullName = emp.fullName,
                fullNameBn = emp.fullNameBn,
                departmentName = emp.departmentName,
                departmentNameBn = emp.departmentNameBn,
                designationTitle = emp.designationTitle,
                designationTitleBn = emp.designationTitleBn,
                photoUri = emp.photoUri,
                joiningDate = emp.joiningDate,
                status = emp.status,
                shiftId = emp.shiftId,
                pinHash = emp.pinHash,
                pinSalt = emp.pinSalt,
                qrSecretPlainB64 = qrPlain,
                fingerprintTemplateHash = emp.fingerprintTemplateHash,
                pinEnabled = emp.pinEnabled,
                qrEnabled = emp.qrEnabled,
                fingerprintEnabled = emp.fingerprintEnabled,
                createdAtUtcMs = emp.createdAtUtcMs,
                updatedAtUtcMs = emp.updatedAtUtcMs,
                syncStatus = emp.syncStatus
            )
        }

        val portableFaces = rawEnrollments.mapNotNull { face ->
            val plainBytes = runCatching {
                secretCipher.decrypt(face.encryptedEmbedding, face.embeddingIv)
            }.getOrNull() ?: return@mapNotNull null
            MasterFaceEnrollmentBackup(
                id = face.id,
                employeeId = face.employeeId,
                embeddingBytesB64 = Base64.encodeToString(plainBytes, Base64.NO_WRAP),
                embeddingDim = face.embeddingDim,
                modelId = face.modelId,
                modelSha256 = face.modelSha256,
                sampleCount = face.sampleCount,
                consistencyScore = face.consistencyScore,
                status = face.status,
                consentGranted = face.consentGranted,
                consentTimestampUtcMs = face.consentTimestampUtcMs,
                enrolledByAdminId = face.enrolledByAdminId,
                enrolledByAdminName = face.enrolledByAdminName,
                revokedByAdminId = face.revokedByAdminId,
                revokedAtUtcMs = face.revokedAtUtcMs,
                revocationReason = face.revocationReason,
                createdAtUtcMs = face.createdAtUtcMs,
                expiresAtUtcMs = face.expiresAtUtcMs,
                syncStatus = face.syncStatus
            )
        }

        val photoAssets = collectPhotos(rawEmployees.associate { it.id to it.photoUri })

        MasterBackupBundle(
            departments = departments,
            designations = designations,
            shifts = shifts,
            employees = portableEmployees,
            faceEnrollments = portableFaces,
            adminUsers = admins,
            punchEvents = punches,
            attendanceCorrections = corrections,
            deviceSyncLogs = syncLogs,
            auditLogs = auditLogs,
            terminalConfig = TerminalConfigBackup.from(config),
            tfliteModel = tfliteModelAsset,
            employeePhotos = photoAssets
        )
    }

    suspend fun restoreMasterBackupBundle(
        actor: AdminUserEntity,
        bundle: MasterBackupBundle,
        mode: MasterRestoreMode,
        restoreSettings: Boolean,
        modelRestored: Boolean = false,
        remappedPhotoUris: Map<String, String> = emptyMap()
    ): Result<MasterRestoreSummary> = runCatching {
        requirePermission(actor, AdminPermission.BACKUP_RESTORE)

        val counters = RestoreCounters()
        db.withTransaction {
            when (mode) {
                MasterRestoreMode.REPLACE_ALL -> applyReplaceAll(actor, bundle, remappedPhotoUris, counters)
                MasterRestoreMode.MERGE -> applyMerge(bundle, remappedPhotoUris, counters)
            }
        }

        if (restoreSettings) {
            prefsStore.replaceConfig(bundle.terminalConfig.toTerminalConfig())
        }

        logAudit(
            "ADMIN", actor.id, actor.fullName, "MASTER_BACKUP_RESTORED", "DATABASE", mode.name,
            "Master backup restored ($mode): ${counters.shifts} shifts, ${counters.employees} employees, ${counters.faces} face templates, ${counters.punches} punches, ${counters.admins} admins, settings=$restoreSettings, model=$modelRestored"
        )

        MasterRestoreSummary(
            mode = mode,
            shiftsRestored = counters.shifts,
            employeesRestored = counters.employees,
            faceTemplatesRestored = counters.faces,
            punchesRestored = counters.punches,
            adminsRestored = counters.admins,
            correctionsRestored = counters.corrections,
            settingsRestored = restoreSettings,
            modelRestored = modelRestored
        )
    }

    private suspend fun applyReplaceAll(
        actor: AdminUserEntity,
        bundle: MasterBackupBundle,
        remappedPhotoUris: Map<String, String>,
        counters: RestoreCounters
    ) {
        db.faceEnrollmentDao().deleteAll()
        db.punchEventDao().deleteAll()
        db.correctionDao().deleteAll()
        db.syncAndAuditDao().deleteAllSyncLogs()
        db.syncAndAuditDao().deleteAllAuditLogs()
        db.employeeDao().deleteAll()
        db.shiftDao().deleteAll()
        db.catalogDao().deleteAllDepartments()
        db.catalogDao().deleteAllDesignations()
        db.adminUserDao().deleteAll()

        if (bundle.departments.isNotEmpty()) db.catalogDao().upsertAllDepartments(bundle.departments)
        if (bundle.designations.isNotEmpty()) db.catalogDao().upsertAllDesignations(bundle.designations)
        if (bundle.shifts.isNotEmpty()) {
            db.shiftDao().upsertAll(bundle.shifts)
            counters.shifts = bundle.shifts.size
        }
        val validShiftIds = bundle.shifts.map { it.id }.toSet()

        val adminsToInsert = if (bundle.adminUsers.any { it.isActive }) bundle.adminUsers else listOf(actor)
        db.adminUserDao().upsertAll(adminsToInsert)
        counters.admins = adminsToInsert.size

        val employeesToInsert = bundle.employees.map { b ->
            toEmployeeEntity(b, b.shiftId?.takeIf { it in validShiftIds }, remappedPhotoUris[b.id] ?: b.photoUri)
        }
        if (employeesToInsert.isNotEmpty()) {
            db.employeeDao().upsertAll(employeesToInsert)
            counters.employees = employeesToInsert.size
        }
        val validEmployeeIds = employeesToInsert.map { it.id }.toSet()

        val facesToInsert = bundle.faceEnrollments
            .filter { it.employeeId in validEmployeeIds }
            .mapNotNull { decryptAndReencryptFace(it, it.employeeId) }
        if (facesToInsert.isNotEmpty()) {
            db.faceEnrollmentDao().upsertAll(facesToInsert)
            counters.faces = facesToInsert.size
        }

        if (bundle.punchEvents.isNotEmpty()) {
            counters.punches = db.punchEventDao().insertImmutableAll(bundle.punchEvents).count { it != -1L }
        }
        if (bundle.attendanceCorrections.isNotEmpty()) {
            db.correctionDao().upsertAll(bundle.attendanceCorrections)
            counters.corrections = bundle.attendanceCorrections.size
        }
        if (bundle.deviceSyncLogs.isNotEmpty()) db.syncAndAuditDao().upsertAllSyncLogs(bundle.deviceSyncLogs)
        if (bundle.auditLogs.isNotEmpty()) db.syncAndAuditDao().upsertAllAuditLogs(bundle.auditLogs)
    }

    private suspend fun applyMerge(
        bundle: MasterBackupBundle,
        remappedPhotoUris: Map<String, String>,
        counters: RestoreCounters
    ) {
        val existingDepts = db.catalogDao().getAllDepartments()
        val existingDeptIds = existingDepts.map { it.id }.toHashSet()
        val existingDeptNames = existingDepts.map { it.name.lowercase() }.toHashSet()
        val newDepts = bundle.departments.filter {
            it.id !in existingDeptIds && existingDeptNames.add(it.name.lowercase())
        }
        if (newDepts.isNotEmpty()) db.catalogDao().upsertAllDepartments(newDepts)

        val existingDesigs = db.catalogDao().getAllDesignations()
        val existingDesigIds = existingDesigs.map { it.id }.toHashSet()
        val existingDesigTitles = existingDesigs.map { it.title.lowercase() }.toHashSet()
        val newDesigs = bundle.designations.filter {
            it.id !in existingDesigIds && existingDesigTitles.add(it.title.lowercase())
        }
        if (newDesigs.isNotEmpty()) db.catalogDao().upsertAllDesignations(newDesigs)

        val existingShifts = db.shiftDao().getAll()
        val hasExistingDefaultShift = existingShifts.any { it.isDefault }
        val shiftById = existingShifts.associateBy { it.id }.toMutableMap()
        val shiftByName = existingShifts.associateBy { it.name.lowercase() }.toMutableMap()
        val shiftIdRemap = mutableMapOf<String, String>()
        for (incomingShift in bundle.shifts) {
            val existingMatch = shiftById[incomingShift.id] ?: shiftByName[incomingShift.name.lowercase()]
            if (existingMatch != null) {
                shiftIdRemap[incomingShift.id] = existingMatch.id
            } else {
                val adjusted = if (hasExistingDefaultShift && incomingShift.isDefault) {
                    incomingShift.copy(isDefault = false)
                } else {
                    incomingShift
                }
                db.shiftDao().upsert(adjusted)
                shiftById[adjusted.id] = adjusted
                shiftByName[adjusted.name.lowercase()] = adjusted
                shiftIdRemap[incomingShift.id] = adjusted.id
                counters.shifts++
            }
        }

        val existingAdmins = db.adminUserDao().getAll()
        val existingAdminIds = existingAdmins.map { it.id }.toHashSet()
        val existingAdminUsernames = existingAdmins.map { it.username.lowercase() }.toHashSet()
        val newAdmins = bundle.adminUsers.filter {
            it.id !in existingAdminIds && existingAdminUsernames.add(it.username.lowercase())
        }
        if (newAdmins.isNotEmpty()) {
            db.adminUserDao().upsertAll(newAdmins)
            counters.admins = newAdmins.size
        }

        val existingEmployees = db.employeeDao().getAll()
        val empById = existingEmployees.associateBy { it.id }.toMutableMap()
        val empByCode = existingEmployees.associateBy { it.employeeCode.uppercase() }.toMutableMap()
        val empIdRemap = mutableMapOf<String, String>()
        for (incoming in bundle.employees) {
            val existing = empById[incoming.id] ?: empByCode[incoming.employeeCode.uppercase()]
            if (existing != null) {
                empIdRemap[incoming.id] = existing.id
                val merged = existing.copy(
                    fullName = existing.fullName.ifBlank { incoming.fullName },
                    fullNameBn = existing.fullNameBn.ifBlank { incoming.fullNameBn },
                    departmentNameBn = existing.departmentNameBn.ifBlank { incoming.departmentNameBn },
                    designationTitleBn = existing.designationTitleBn.ifBlank { incoming.designationTitleBn },
                    photoUri = existing.photoUri ?: remappedPhotoUris[incoming.id] ?: incoming.photoUri,
                    shiftId = existing.shiftId ?: incoming.shiftId?.let { shiftIdRemap[it] ?: it }?.takeIf { it in shiftById },
                    pinHash = existing.pinHash ?: incoming.pinHash,
                    pinSalt = existing.pinSalt ?: incoming.pinSalt,
                    fingerprintTemplateHash = existing.fingerprintTemplateHash ?: incoming.fingerprintTemplateHash,
                    updatedAtUtcMs = maxOf(existing.updatedAtUtcMs, incoming.updatedAtUtcMs)
                )
                if (merged != existing) {
                    db.employeeDao().update(merged)
                    empById[existing.id] = merged
                    counters.employees++
                }
            } else {
                val mappedShift = incoming.shiftId?.let { shiftIdRemap[it] ?: it }?.takeIf { it in shiftById }
                val created = toEmployeeEntity(incoming, mappedShift, remappedPhotoUris[incoming.id] ?: incoming.photoUri)
                db.employeeDao().insert(created)
                empById[created.id] = created
                empByCode[created.employeeCode.uppercase()] = created
                empIdRemap[incoming.id] = created.id
                counters.employees++
            }
        }

        val existingFaces = db.faceEnrollmentDao().getAll()
        val existingFaceIds = existingFaces.map { it.id }.toHashSet()
        val employeesWithActiveFace = existingFaces
            .filter { it.status == EnrollmentStatus.ACTIVE.name }
            .map { it.employeeId }
            .toHashSet()
        val facesToInsert = mutableListOf<FaceEnrollmentEntity>()
        for (incomingFace in bundle.faceEnrollments) {
            if (incomingFace.id in existingFaceIds) continue
            val targetEmpId = empIdRemap[incomingFace.employeeId] ?: incomingFace.employeeId
            if (targetEmpId !in empById) continue
            if (incomingFace.status == EnrollmentStatus.ACTIVE.name && targetEmpId in employeesWithActiveFace) {
                continue
            }
            val reencrypted = decryptAndReencryptFace(incomingFace, targetEmpId) ?: continue
            facesToInsert += reencrypted
            existingFaceIds += reencrypted.id
            if (reencrypted.status == EnrollmentStatus.ACTIVE.name) {
                employeesWithActiveFace += targetEmpId
            }
        }
        if (facesToInsert.isNotEmpty()) {
            db.faceEnrollmentDao().upsertAll(facesToInsert)
            counters.faces = facesToInsert.size
        }

        val mappedPunches = bundle.punchEvents.map { p ->
            val targetEmpId = empIdRemap[p.employeeId] ?: p.employeeId
            val mappedShift = p.shiftIdSnapshot?.let { shiftIdRemap[it] ?: it }
            p.copy(employeeId = targetEmpId, shiftIdSnapshot = mappedShift)
        }
        if (mappedPunches.isNotEmpty()) {
            counters.punches = db.punchEventDao().insertImmutableAll(mappedPunches).count { it != -1L }
        }

        val existingCorrectionIds = db.correctionDao().getAll().map { it.id }.toHashSet()
        val newCorrections = bundle.attendanceCorrections
            .filter { it.id !in existingCorrectionIds }
            .map { c -> c.copy(employeeId = empIdRemap[c.employeeId] ?: c.employeeId) }
        if (newCorrections.isNotEmpty()) {
            db.correctionDao().insertAllIgnore(newCorrections)
            counters.corrections = newCorrections.size
        }

        val existingSyncIds = db.syncAndAuditDao().getAllSyncLogs().map { it.id }.toHashSet()
        val newSyncLogs = bundle.deviceSyncLogs.filter { it.id !in existingSyncIds }
        if (newSyncLogs.isNotEmpty()) db.syncAndAuditDao().upsertAllSyncLogs(newSyncLogs)

        if (bundle.auditLogs.isNotEmpty()) db.syncAndAuditDao().insertAuditLogsIgnore(bundle.auditLogs)
    }

    private fun toEmployeeEntity(
        b: MasterEmployeeBackup,
        shiftId: String?,
        photoUri: String?
    ): EmployeeEntity = EmployeeEntity(
        id = b.id,
        employeeCode = b.employeeCode,
        fullName = b.fullName,
        fullNameBn = b.fullNameBn,
        departmentName = b.departmentName,
        departmentNameBn = b.departmentNameBn,
        designationTitle = b.designationTitle,
        designationTitleBn = b.designationTitleBn,
        photoUri = photoUri,
        joiningDate = b.joiningDate,
        status = b.status,
        shiftId = shiftId,
        pinHash = b.pinHash,
        pinSalt = b.pinSalt,
        qrSecretEncrypted = encryptQrForDevice(b.qrSecretPlainB64),
        fingerprintTemplateHash = b.fingerprintTemplateHash,
        pinEnabled = b.pinEnabled,
        qrEnabled = b.qrEnabled,
        fingerprintEnabled = b.fingerprintEnabled,
        createdAtUtcMs = b.createdAtUtcMs,
        updatedAtUtcMs = b.updatedAtUtcMs,
        syncStatus = b.syncStatus
    )

    private fun encryptQrForDevice(plainB64: String): String {
        val secret = plainB64.takeIf { it.isNotBlank() }
            ?: Base64.encodeToString(CryptoUtils.generateRandomBytes(32), Base64.NO_WRAP)
        return CryptoUtils.encryptString(secretCipher, secret)
    }

    private fun decryptAndReencryptFace(
        record: MasterFaceEnrollmentBackup,
        targetEmployeeId: String
    ): FaceEnrollmentEntity? {
        val rawBytes = runCatching {
            Base64.decode(record.embeddingBytesB64, Base64.NO_WRAP)
        }.getOrNull() ?: return null
        if (rawBytes.isEmpty() || rawBytes.size % 4 != 0) return null
        val encrypted = secretCipher.encrypt(rawBytes)
        return FaceEnrollmentEntity(
            id = record.id,
            employeeId = targetEmployeeId,
            encryptedEmbedding = encrypted.ciphertext,
            embeddingIv = encrypted.iv,
            embeddingDim = record.embeddingDim,
            modelId = record.modelId,
            modelSha256 = record.modelSha256,
            sampleCount = record.sampleCount,
            consistencyScore = record.consistencyScore,
            status = record.status,
            consentGranted = record.consentGranted,
            consentTimestampUtcMs = record.consentTimestampUtcMs,
            enrolledByAdminId = record.enrolledByAdminId,
            enrolledByAdminName = record.enrolledByAdminName,
            revokedByAdminId = record.revokedByAdminId,
            revokedAtUtcMs = record.revokedAtUtcMs,
            revocationReason = record.revocationReason,
            createdAtUtcMs = record.createdAtUtcMs,
            expiresAtUtcMs = record.expiresAtUtcMs,
            syncStatus = record.syncStatus
        )
    }

    private class RestoreCounters(
        var shifts: Int = 0,
        var employees: Int = 0,
        var faces: Int = 0,
        var punches: Int = 0,
        var admins: Int = 0,
        var corrections: Int = 0
    )
}
