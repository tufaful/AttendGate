package com.example.feature.administration

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.database.AdminPermission
import com.example.core.designsystem.LocalTerminalStatusColors
import com.example.core.localization.AppLanguage
import com.example.core.localization.LocalAppLanguage
import com.example.core.localization.LocalAppStrings
import com.example.core.localization.formatLocalizedNumber
import kotlinx.coroutines.launch
import java.time.ZoneId

@Composable
fun SettingsTab(
    state: AdminUiState,
    viewModel: AdminViewModel,
    onStartLockTask: () -> Unit,
    onStopLockTask: () -> Unit
) {
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    val isBn = language == AppLanguage.BENGALI
    val statusColors = LocalTerminalStatusColors.current
    val cfg = state.config
    val canConfig = viewModel.hasPermission(AdminPermission.CONFIGURE_TERMINAL)
    val canManageAdmins = viewModel.hasPermission(AdminPermission.MANAGE_ADMINS)
    val canBackup = viewModel.hasPermission(AdminPermission.BACKUP_RESTORE)
    val validZoneIds = remember { ZoneId.getAvailableZoneIds() }

    var terminalId by remember(cfg.terminalId) { mutableStateOf(cfg.terminalId) }
    var terminalName by remember(cfg.terminalName) { mutableStateOf(cfg.terminalName) }
    var officeLocation by remember(cfg.officeLocation) { mutableStateOf(cfg.officeLocation) }
    var timezone by remember(cfg.organizationTimezone) { mutableStateOf(cfg.organizationTimezone) }
    val timezoneValid = remember(timezone, validZoneIds) { timezone.trim() in validZoneIds }
    var showAddAdminDialog by remember { mutableStateOf(false) }
    var showMasterExportDialog by remember { mutableStateOf(false) }
    var pendingMasterExportPassword by remember { mutableStateOf("") }
    var pendingMasterRestoreUri by remember { mutableStateOf<Uri?>(null) }

    val modelPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            viewModel.importTfliteModel(uri, uri.lastPathSegment ?: "face_embedding.tflite")
        }
    }
    val antiSpoofModelPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            viewModel.importAntiSpoofModel(uri, uri.lastPathSegment ?: "anti_spoof.tflite")
        }
    }
    val backupPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.restoreBackup(uri)
    }
    val masterSaveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val pw = pendingMasterExportPassword
        pendingMasterExportPassword = ""
        if (uri != null && pw.isNotEmpty()) {
            viewModel.exportMasterBackupToUri(pw, uri) {
                showMasterExportDialog = false
            }
        }
    }
    val masterPickLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            viewModel.clearMasterBackupError()
            pendingMasterRestoreUri = uri
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Terminal Identity
        item {
            ExecutiveSectionCard(
                title = strings.terminalConfig,
                subtitle = if (isBn) "টার্মিনাল পরিচিতি ও ডিফল্ট ভাষা" else "Device identity, timezone & default language",
                icon = Icons.Filled.Settings
            ) {
                OutlinedTextField(value = terminalId, onValueChange = { terminalId = it.uppercase().take(24) }, label = { Text(if (isBn) "টার্মিনাল আইডি" else "Terminal ID") }, singleLine = true, enabled = canConfig, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = terminalName, onValueChange = { terminalName = it.take(48) }, label = { Text(if (isBn) "টার্মিনালের নাম" else "Terminal Name") }, singleLine = true, enabled = canConfig, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = officeLocation, onValueChange = { officeLocation = it.take(64) }, label = { Text(if (isBn) "অফিসের অবস্থান" else "Office Location") }, singleLine = true, enabled = canConfig, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    value = timezone,
                    onValueChange = { timezone = it.trim().take(40) },
                    label = { Text(if (isBn) "টাইমজোন (IANA)" else "Organization Timezone (IANA)") },
                    isError = !timezoneValid,
                    supportingText = if (!timezoneValid) {
                        {
                            Text(
                                if (isBn) "সঠিক IANA টাইমজোন দিন (যেমন Asia/Dhaka বা UTC)।"
                                else "Enter a valid IANA timezone (e.g. Asia/Dhaka or UTC)."
                            )
                        }
                    } else null,
                    singleLine = true,
                    enabled = canConfig,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppLanguage.entries.forEach { lang ->
                        FilterChip(
                            selected = cfg.language == lang,
                            onClick = { if (canConfig) viewModel.updateConfig { it.copy(language = lang) } },
                            label = { Text(lang.badge) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }
                if (canConfig) {
                    Button(
                        onClick = {
                            viewModel.updateConfig {
                                it.copy(
                                    terminalId = terminalId,
                                    terminalName = terminalName,
                                    officeLocation = officeLocation,
                                    organizationTimezone = timezone.trim(),
                                    isRegistered = true
                                )
                            }
                        },
                        enabled = timezoneValid,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.save)
                    }
                }
            }
        }

        // 2. Face Recognition TFLite Model Selector & Library
        item {
            TfliteModelSelectorSection(
                state = state,
                canConfig = canConfig,
                onImportClick = { modelPicker.launch(arrayOf("application/octet-stream", "*/*")) },
                onSelectModel = viewModel::selectTfliteModel,
                onDeleteCustomModel = viewModel::removeCustomTfliteModel
            )
        }

        // 2b. Terminal Standby Wallpaper & Backdrop
        item {
            val scope = rememberCoroutineScope()
            val wallpaperPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
                if (uri != null) {
                    scope.launch {
                        val imported = viewModel.importEmployeePhoto(uri)
                        if (imported != null) {
                            viewModel.updateConfig { it.copy(wallpaperTheme = "CUSTOM", wallpaperUri = imported) }
                        }
                    }
                }
            }

            ExecutiveSectionCard(
                title = if (isBn) "টার্মিনাল ওয়ালপেপার ও ব্যাকড্রপ" else "Terminal Wallpaper & Backdrop",
                subtitle = if (isBn) "প্রিভিউ ও স্ট্যান্ডবাই স্ক্রিনের ব্যাকগ্রাউন্ড থিম" else "Background theme for standby & preview screen",
                icon = Icons.Filled.Image
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        "AZURE" to (if (isBn) "ডিপ আজুর (নীল)" else "Deep Azure"),
                        "EMERALD" to (if (isBn) "এমেরাল্ড (সবুজ)" else "Emerald Executive"),
                        "SLATE" to (if (isBn) "স্লেট (ধূসর)" else "Carbon Slate"),
                        "AMETHYST" to (if (isBn) "অ্যামিথিস্ট (বেগুনি)" else "Royal Amethyst")
                    ).forEach { (themeKey, themeLabel) ->
                        FilterChip(
                            selected = cfg.wallpaperTheme == themeKey && cfg.wallpaperUri == null,
                            onClick = {
                                if (canConfig) {
                                    viewModel.updateConfig { it.copy(wallpaperTheme = themeKey, wallpaperUri = null) }
                                }
                            },
                            label = { Text(themeLabel) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }

                if (canConfig) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { wallpaperPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Filled.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (isBn) "গ্যালারি থেকে ছবি দিন" else "Custom Gallery Image",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (cfg.wallpaperUri != null) {
                            OutlinedButton(
                                onClick = { viewModel.updateConfig { it.copy(wallpaperTheme = "AZURE", wallpaperUri = null) } },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text(
                                    text = if (isBn) "মুছুন" else "Clear",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        item { PunchModePolicyCard(state, viewModel, canConfig, isBn) }
        item { BiometricPolicyCard(state, viewModel, canConfig, isBn) }
        item {
            AntiSpoofingSettingsCard(
                state = state,
                viewModel = viewModel,
                canConfig = canConfig,
                isBn = isBn,
                onImportAntiSpoofModel = { antiSpoofModelPicker.launch(arrayOf("application/octet-stream", "*/*")) },
                onSelectAntiSpoofModel = viewModel::selectAntiSpoofModel,
                onDeleteAntiSpoofModel = viewModel::removeCustomAntiSpoofModel,
                onUpdateModelConfig = viewModel::updateAntiSpoofModelConfig
            )
        }
        item { VoiceFeedbackSettingsCard(state, viewModel, canConfig, isBn) }
        item { KioskSecurityCard(state, viewModel, canConfig, isBn, onStartLockTask, onStopLockTask) }
        item {
            BackupAndAdminsCard(
                state = state,
                canBackup = canBackup,
                canManageAdmins = canManageAdmins,
                isBn = isBn,
                onMasterExportClick = {
                    viewModel.clearMasterBackupError()
                    showMasterExportDialog = true
                },
                onMasterRestoreClick = {
                    masterPickLauncher.launch(arrayOf("application/octet-stream", "application/json", "*/*"))
                },
                onJsonExportClick = viewModel::exportBackup,
                onJsonRestoreClick = { backupPicker.launch(arrayOf("application/json")) },
                onAddAdminClick = { showAddAdminDialog = true }
            )
        }

        // Device Health
        item {
            state.deviceHealth?.let { h ->
                ExecutiveSectionCard(
                    title = strings.deviceHealth,
                    icon = Icons.Filled.Smartphone,
                    accent = statusColors.verified
                ) {
                    val availRam = formatLocalizedNumber(h.availableMemoryMb, language)
                    val totalRam = formatLocalizedNumber(h.totalMemoryMb, language)
                    val freeStorage = formatLocalizedNumber(h.freeStorageMb, language)
                    val mbUnit = if (isBn) "এমবি" else "MB"
                    Text("${if (isBn) "ডিভাইস" else "Device"}: ${h.deviceModel} • ${h.androidVersion}", style = MaterialTheme.typography.bodySmall)
                    Text("${if (isBn) "র‍্যাম" else "RAM"}: $availRam / $totalRam $mbUnit", style = MaterialTheme.typography.bodySmall)
                    Text("${if (isBn) "ফ্রি স্টোরেজ" else "Storage"}: $freeStorage $mbUnit • ${if (isBn) "ফ্রন্ট ক্যামেরা" else "Front camera"}: ${if (h.hasFrontCamera) (if (isBn) "আছে" else "Yes") else (if (isBn) "নেই" else "No")}", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }

    if (showAddAdminDialog) {
        AddAdminDialog(
            isBn = isBn,
            onDismiss = { showAddAdminDialog = false },
            onSave = { name, user, pin, role, linked ->
                viewModel.createAdditionalAdmin(name, user, pin, role, linked) { showAddAdminDialog = false }
            }
        )
    }

    if (showMasterExportDialog) {
        MasterBackupExportDialog(
            state = state,
            onDismiss = {
                pendingMasterExportPassword = ""
                viewModel.clearMasterBackupError()
                showMasterExportDialog = false
            },
            onSaveToDevice = { password ->
                pendingMasterExportPassword = password
                masterSaveLauncher.launch(viewModel.suggestedMasterBackupFileName())
            },
            onShareFile = { password ->
                viewModel.shareMasterBackup(password) {
                    showMasterExportDialog = false
                }
            }
        )
    }

    pendingMasterRestoreUri?.let { selectedUri ->
        MasterBackupRestoreDialog(
            selectedUri = selectedUri,
            state = state,
            onDismiss = {
                viewModel.clearMasterBackupError()
                pendingMasterRestoreUri = null
            },
            onConfirmRestore = { password, mode, restoreSettingsAndModel ->
                viewModel.restoreMasterBackup(
                    uri = selectedUri,
                    password = password,
                    mode = mode,
                    restoreSettingsAndModel = restoreSettingsAndModel
                ) {
                    pendingMasterRestoreUri = null
                }
            }
        )
    }
}
