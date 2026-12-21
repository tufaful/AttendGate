package com.example.feature.administration

import android.net.Uri
import android.util.Base64
import com.example.core.biometric.FaceEmbeddingEngine
import com.example.core.database.AdminPermission
import com.example.core.database.AdminUserEntity
import com.example.core.database.EmployeeEntity
import com.example.core.localization.AppLanguage
import com.example.core.security.CryptoUtils
import com.example.core.security.DeviceHealthMonitor
import com.example.data.repository.AttendanceRepository
import com.example.feature.reports.MasterBackupBundle
import com.example.feature.reports.MasterBackupCrypto
import com.example.feature.reports.MasterBackupError
import com.example.feature.reports.MasterBackupException
import com.example.feature.reports.MasterBackupManager
import com.example.feature.reports.MasterBinaryAsset
import com.example.feature.reports.MasterRestoreMode
import com.example.feature.reports.ReportExportManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class AdminBackupDelegate(
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<AdminUiState>,
    private val repository: AttendanceRepository,
    private val embeddingEngine: FaceEmbeddingEngine,
    private val reportExportManager: ReportExportManager,
    private val masterBackupManager: MasterBackupManager,
    private val deviceHealthMonitor: DeviceHealthMonitor,
    private val hasPermission: (AdminPermission) -> Boolean,
    private val onRefreshReportPreview: () -> Unit,
    private val onToast: (String) -> Unit
) {

    fun exportBackup() {
        val actor = uiState.value.currentAdmin ?: return
        if (!hasPermission(AdminPermission.BACKUP_RESTORE)) {
            onToast("Permission denied.")
            return
        }
        scope.launch(Dispatchers.IO) {
            runCatching {
                val file = reportExportManager.writeBackup(
                    terminalId = uiState.value.config.terminalId,
                    shifts = repository.getAllShiftsSnapshot(),
                    employees = repository.getAllEmployeesSnapshot(),
                    punches = repository.getAllPunchesForBackup()
                )
                repository.logAudit(
                    "ADMIN", actor.id, actor.fullName,
                    "BACKUP_EXPORTED", "DATABASE", file.name,
                    "Exported SHA-256 verified portable JSON backup"
                )
                file
            }.onSuccess { file ->
                withContext(Dispatchers.Main) {
                    reportExportManager.shareFile(file, "application/json")
                    onToast("Backup saved: ${file.name}")
                }
            }.onFailure { err ->
                onToast("Backup failed: ${err.message}")
            }
        }
    }

    fun restoreBackup(uri: Uri) {
        val actor = uiState.value.currentAdmin ?: return
        scope.launch(Dispatchers.IO) {
            reportExportManager.parseAndVerifyBackup(uri)
                .onSuccess { payload ->
                    val employees = payload.employees.map {
                        EmployeeEntity(
                            id = it.id,
                            employeeCode = it.employeeCode,
                            fullName = it.fullName,
                            fullNameBn = it.fullNameBn,
                            departmentName = it.departmentName,
                            designationTitle = it.designationTitle,
                            joiningDate = it.joiningDate,
                            status = it.status,
                            shiftId = it.shiftId,
                            qrSecretEncrypted = "",
                            createdAtUtcMs = it.createdAtUtcMs,
                            updatedAtUtcMs = it.updatedAtUtcMs
                        )
                    }
                    repository.restoreFromBackup(actor, payload.shifts, employees, payload.punches)
                        .onSuccess { (s, e, p) ->
                            onToast("Restored $s shifts, $e employees, $p punches (verified SHA-256).")
                        }
                        .onFailure { onToast(it.message ?: "Restore failed.") }
                }
                .onFailure { err ->
                    onToast(err.message ?: "Invalid backup file.")
                }
        }
    }

    fun suggestedMasterBackupFileName(): String =
        masterBackupManager.suggestedMasterFileName(uiState.value.config.terminalId)

    fun exportMasterBackupToUri(password: String, destinationUri: Uri, onDone: () -> Unit) {
        val actor = uiState.value.currentAdmin ?: return
        if (!hasPermission(AdminPermission.BACKUP_RESTORE)) {
            onToast("Permission denied.")
            return
        }
        scope.launch(Dispatchers.IO) {
            uiState.update { it.copy(masterBackupBusy = true, masterBackupError = null) }
            runCatching {
                val bundle = buildEncryptedMasterPayload(actor)
                val encryptedBytes = MasterBackupCrypto.sealToJsonBytes(
                    bundle = bundle,
                    sourceTerminalId = uiState.value.config.terminalId,
                    password = password
                )
                masterBackupManager.writeBytesToUri(destinationUri, encryptedBytes)
                val fileName = masterBackupManager.suggestedMasterFileName(uiState.value.config.terminalId)
                repository.logAudit(
                    "ADMIN", actor.id, actor.fullName,
                    "MASTER_BACKUP_SAVED", "DATABASE", fileName,
                    "Saved encrypted Master Backup (${bundle.employees.size} employees, ${bundle.faceEnrollments.size} face templates, ${bundle.punchEvents.size} punches, model=${bundle.tfliteModel != null})"
                )
                Triple(fileName, encryptedBytes.size, bundle)
            }.onSuccess { (fileName, byteSize, bundle) ->
                val isBn = uiState.value.config.language == AppLanguage.BENGALI
                val sizeKb = (byteSize / 1024).coerceAtLeast(1)
                uiState.update { it.copy(masterBackupBusy = false, masterBackupError = null) }
                withContext(Dispatchers.Main) {
                    onDone()
                    onToast(
                        if (isBn) {
                            "মাস্টার ব্যাকআপ সংরক্ষিত হয়েছে (${bundle.employees.size} কর্মী, ${bundle.faceEnrollments.size} ফেস, ${bundle.punchEvents.size} পাঞ্চ • $sizeKb KB)"
                        } else {
                            "Master Backup saved ($fileName • ${bundle.employees.size} staff, ${bundle.faceEnrollments.size} faces, ${bundle.punchEvents.size} punches • $sizeKb KB)"
                        }
                    )
                }
            }.onFailure { err ->
                uiState.update {
                    it.copy(
                        masterBackupBusy = false,
                        masterBackupError = err.message ?: "Master Backup failed."
                    )
                }
            }
        }
    }

    fun shareMasterBackup(password: String, onDone: () -> Unit) {
        val actor = uiState.value.currentAdmin ?: return
        if (!hasPermission(AdminPermission.BACKUP_RESTORE)) {
            onToast("Permission denied.")
            return
        }
        scope.launch(Dispatchers.IO) {
            uiState.update { it.copy(masterBackupBusy = true, masterBackupError = null) }
            runCatching {
                val bundle = buildEncryptedMasterPayload(actor)
                val encryptedBytes = MasterBackupCrypto.sealToJsonBytes(
                    bundle = bundle,
                    sourceTerminalId = uiState.value.config.terminalId,
                    password = password
                )
                val fileName = masterBackupManager.suggestedMasterFileName(uiState.value.config.terminalId)
                val file = masterBackupManager.writeMasterBackupFile(fileName, encryptedBytes)
                repository.logAudit(
                    "ADMIN", actor.id, actor.fullName,
                    "MASTER_BACKUP_SHARED", "DATABASE", file.name,
                    "Exported encrypted Master Backup (${bundle.employees.size} employees, ${bundle.faceEnrollments.size} face templates, ${bundle.punchEvents.size} punches, model=${bundle.tfliteModel != null})"
                )
                file to bundle
            }.onSuccess { (file, bundle) ->
                val isBn = uiState.value.config.language == AppLanguage.BENGALI
                uiState.update { it.copy(masterBackupBusy = false, masterBackupError = null) }
                withContext(Dispatchers.Main) {
                    onDone()
                    reportExportManager.shareFile(file, "application/octet-stream")
                    onToast(
                        if (isBn) {
                            "মাস্টার ব্যাকআপ প্রস্তুত (${bundle.employees.size} কর্মী, ${bundle.faceEnrollments.size} ফেস, ${bundle.punchEvents.size} পাঞ্চ)।"
                        } else {
                            "Master Backup ready: ${file.name}"
                        }
                    )
                }
            }.onFailure { err ->
                uiState.update {
                    it.copy(
                        masterBackupBusy = false,
                        masterBackupError = err.message ?: "Master Backup failed."
                    )
                }
            }
        }
    }

    fun restoreMasterBackup(
        uri: Uri,
        password: String,
        mode: MasterRestoreMode,
        restoreSettingsAndModel: Boolean,
        onDone: () -> Unit
    ) {
        val actor = uiState.value.currentAdmin ?: return
        if (!hasPermission(AdminPermission.BACKUP_RESTORE)) {
            onToast("Permission denied.")
            return
        }
        scope.launch(Dispatchers.IO) {
            uiState.update { it.copy(masterBackupBusy = true, masterBackupError = null) }
            runCatching {
                val rawBytes = masterBackupManager.readBytesFromUri(uri)
                val bundle = MasterBackupCrypto.openFromJsonBytes(rawBytes, password)
                val shouldApplySettings = mode == MasterRestoreMode.REPLACE_ALL || restoreSettingsAndModel

                var modelRestored = false
                if (shouldApplySettings && bundle.tfliteModel != null) {
                    val modelBytes = Base64.decode(bundle.tfliteModel.bytesBase64, Base64.NO_WRAP)
                    val importedOption = embeddingEngine.importModelFromBytes(
                        bytes = modelBytes,
                        displayName = bundle.tfliteModel.fileName,
                        activateImmediately = true
                    ).getOrThrow()
                    modelRestored = importedOption.isActive
                }

                val remappedPhotos = masterBackupManager.restoreInternalPhotoAssets(
                    assets = bundle.employeePhotos,
                    clearExisting = mode == MasterRestoreMode.REPLACE_ALL
                )

                repository.restoreMasterBackupBundle(
                    actor = actor,
                    bundle = bundle,
                    mode = mode,
                    restoreSettings = shouldApplySettings,
                    modelRestored = modelRestored,
                    remappedPhotoUris = remappedPhotos
                ).getOrThrow()
            }.onSuccess { summary ->
                val latestModelInfo = embeddingEngine.getModelInfo()
                val latestModels = embeddingEngine.listAvailableModels()
                val snap = runCatching { deviceHealthMonitor.capture() }.getOrNull()
                onRefreshReportPreview()
                val isBn = uiState.value.config.language == AppLanguage.BENGALI
                uiState.update {
                    it.copy(
                        masterBackupBusy = false,
                        masterBackupError = null,
                        modelInfo = latestModelInfo,
                        availableModels = latestModels,
                        deviceHealth = snap
                    )
                }
                withContext(Dispatchers.Main) {
                    onDone()
                    onToast(
                        if (isBn) {
                            "মাস্টার রিস্টোর সম্পন্ন: ${summary.employeesRestored} কর্মী, ${summary.faceTemplatesRestored} ফেস, ${summary.punchesRestored} পাঞ্চ, ${summary.shiftsRestored} শিফট, ${summary.adminsRestored} অ্যাডমিন।"
                        } else {
                            "Master Restore complete: ${summary.employeesRestored} staff, ${summary.faceTemplatesRestored} faces, ${summary.punchesRestored} punches, ${summary.shiftsRestored} shifts, ${summary.adminsRestored} admins."
                        }
                    )
                }
            }.onFailure { err ->
                val isBn = uiState.value.config.language == AppLanguage.BENGALI
                val friendly = when (err) {
                    is MasterBackupException -> if (isBn) {
                        when (err.code) {
                            MasterBackupError.WRONG_PASSWORD_OR_TAMPERED ->
                                "পাসওয়ার্ড ভুল অথবা ব্যাকআপ ফাইলটি পরিবর্তিত হয়েছে।"
                            MasterBackupError.INVALID_FORMAT ->
                                "সঠিক AttendGate মাস্টার ব্যাকআপ (.agmaster) ফাইল নয়।"
                            MasterBackupError.WEAK_PASSWORD ->
                                "পাসওয়ার্ড কমপক্ষে ৮ অক্ষরের হতে হবে।"
                            MasterBackupError.ARCHIVE_TOO_LARGE ->
                                "ব্যাকআপ ফাইলের আকার সীমার বাইরে।"
                        }
                    } else {
                        err.message ?: "Master Restore failed."
                    }
                    else -> err.message ?: if (isBn) "রিস্টোর ব্যর্থ হয়েছে।" else "Master Restore failed."
                }
                uiState.update {
                    it.copy(
                        masterBackupBusy = false,
                        masterBackupError = friendly
                    )
                }
            }
        }
    }

    private suspend fun buildEncryptedMasterPayload(actor: AdminUserEntity): MasterBackupBundle {
        val modelBytes = embeddingEngine.exportImportedModelBytes()
        val modelAsset = if (modelBytes != null) {
            val info = embeddingEngine.getModelInfo()
            MasterBinaryAsset(
                fileName = info.modelId.ifBlank { "face_embedding.tflite" },
                sha256 = CryptoUtils.sha256Hex(modelBytes),
                bytesBase64 = Base64.encodeToString(modelBytes, Base64.NO_WRAP)
            )
        } else {
            null
        }
        return repository.buildMasterBackupBundle(
            actor = actor,
            tfliteModelAsset = modelAsset,
            collectPhotos = { photoMap -> masterBackupManager.collectInternalPhotoAssets(photoMap) }
        ).getOrThrow()
    }
}
