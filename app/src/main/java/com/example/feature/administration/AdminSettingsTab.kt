package com.example.feature.administration

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.UnfoldLess
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.database.AdminPermission
import com.example.core.designsystem.LocalTerminalStatusColors
import com.example.core.localization.AppLanguage
import com.example.core.localization.LocalAppLanguage
import kotlinx.coroutines.launch

private enum class SettingsStage(
    val icon: ImageVector,
    val sections: Set<String>
) {
    ALL(Icons.Filled.Tune, emptySet()),
    GENERAL(Icons.Filled.Settings, setOf("identity", "display", "voice")),
    ATTENDANCE(Icons.Filled.SwapHoriz, setOf("punch_mode", "checkin_guard")),
    SECURITY(Icons.Filled.Security, setOf("camera_lighting", "face_policy", "kiosk")),
    DATA(Icons.Filled.Backup, setOf("backup_admins", "retention")),
    ADVANCED(Icons.Filled.Memory, setOf("face_model", "antispoof", "device_health"))
}

private val ALL_SECTION_IDS = setOf(
    "identity",
    "display",
    "voice",
    "punch_mode",
    "checkin_guard",
    "camera_lighting",
    "face_policy",
    "kiosk",
    "backup_admins",
    "retention",
    "face_model",
    "antispoof",
    "device_health"
)

@Composable
fun SettingsTab(
    state: AdminUiState,
    viewModel: AdminViewModel,
    onStartLockTask: () -> Unit,
    onStopLockTask: () -> Unit
) {
    val language = LocalAppLanguage.current
    val isBn = language == AppLanguage.BENGALI
    val statusColors = LocalTerminalStatusColors.current
    val canConfig = viewModel.hasPermission(AdminPermission.CONFIGURE_TERMINAL)
    val canManageAdmins = viewModel.hasPermission(AdminPermission.MANAGE_ADMINS)
    val canBackup = viewModel.hasPermission(AdminPermission.BACKUP_RESTORE)

    var selectedStage by remember { mutableStateOf(SettingsStage.ALL) }
    var expandedSections by remember { mutableStateOf(setOf("identity")) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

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

    fun toggleSection(id: String) {
        expandedSections = if (id in expandedSections) {
            expandedSections - id
        } else {
            expandedSections + id
        }
    }

    fun selectStage(stage: SettingsStage) {
        selectedStage = stage
        if (stage != SettingsStage.ALL) {
            expandedSections = expandedSections + stage.sections
        }
        scope.launch { listState.animateScrollToItem(0) }
    }

    val visibleStages = remember(selectedStage) {
        if (selectedStage == SettingsStage.ALL) {
            setOf(
                SettingsStage.GENERAL,
                SettingsStage.ATTENDANCE,
                SettingsStage.SECURITY,
                SettingsStage.DATA,
                SettingsStage.ADVANCED
            )
        } else {
            setOf(selectedStage)
        }
    }
    val allExpanded = ALL_SECTION_IDS.all { it in expandedSections }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp)
        ) {
            // Progressive Stage Navigation Bar
            Surface(
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SettingsStage.entries.forEach { stage ->
                            val label = when (stage) {
                                SettingsStage.ALL -> if (isBn) "সব ধাপ" else "All Steps"
                                SettingsStage.GENERAL -> if (isBn) "১ · সাধারণ" else "1 · General"
                                SettingsStage.ATTENDANCE -> if (isBn) "২ · পাঞ্চ নীতি" else "2 · Punch Rules"
                                SettingsStage.SECURITY -> if (isBn) "৩ · ফেস ও নিরাপত্তা" else "3 · Security"
                                SettingsStage.DATA -> if (isBn) "৪ · ব্যাকআপ ও টিম" else "4 · Data & Team"
                                SettingsStage.ADVANCED -> if (isBn) "৫ · অ্যাডভান্সড" else "5 · Advanced"
                            }
                            FilterChip(
                                selected = selectedStage == stage,
                                onClick = { selectStage(stage) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = stage.icon,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                label = { Text(label, maxLines = 1) },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("settings_stage_${stage.name.lowercase()}")
                            )
                        }
                    }
                    HorizontalDivider(color = statusColors.borderSubtle)
                }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (selectedStage == SettingsStage.ALL) {
                    item(key = "progressive_guide_bar") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = if (isBn) {
                                    "ধাপে ধাপে সাজানো — সহজ সেটআপ থেকে অ্যাডভান্সড"
                                } else {
                                    "Ordered step-by-step from basic setup to advanced AI"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp)
                            )
                            TextButton(
                                onClick = {
                                    expandedSections = if (allExpanded) {
                                        setOf("identity")
                                    } else {
                                        ALL_SECTION_IDS
                                    }
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Icon(
                                    imageVector = if (allExpanded) Icons.Filled.UnfoldLess else Icons.Filled.UnfoldMore,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = if (allExpanded) {
                                        if (isBn) " সংক্ষিপ্ত করুন" else " Collapse"
                                    } else {
                                        if (isBn) " সব খুলুন" else " Expand All"
                                    }
                                )
                            }
                        }
                    }
                }

                // Stage 1: General, Display & Audio
                if (SettingsStage.GENERAL in visibleStages) {
                    item(key = "stage_1_header") {
                        SettingsStageHeader(
                            stepLabel = if (isBn) "১" else "1",
                            title = if (isBn) "প্রাথমিক পরিচিতি, ডিসপ্লে ও ভয়েস" else "General Identity, Display & Audio",
                            subtitle = if (isBn) "টার্মিনালের নাম, ভাষা, ওয়ালপেপার ও ভয়েস ফিডব্যাক" else "Terminal info, language, standby backdrop & voice"
                        )
                    }
                    item(key = "card_identity") {
                        TerminalIdentityCard(
                            state = state,
                            viewModel = viewModel,
                            canConfig = canConfig,
                            isBn = isBn,
                            collapsible = true,
                            expanded = "identity" in expandedSections,
                            onToggleExpand = { toggleSection("identity") }
                        )
                    }
                    item(key = "card_display") {
                        DisplayAndScreenCard(
                            state = state,
                            viewModel = viewModel,
                            canConfig = canConfig,
                            isBn = isBn,
                            collapsible = true,
                            expanded = "display" in expandedSections,
                            onToggleExpand = { toggleSection("display") }
                        )
                    }
                    item(key = "card_voice") {
                        VoiceFeedbackSettingsCard(
                            state = state,
                            viewModel = viewModel,
                            canConfig = canConfig,
                            isBn = isBn,
                            collapsible = true,
                            expanded = "voice" in expandedSections,
                            onToggleExpand = { toggleSection("voice") }
                        )
                    }
                }

                // Stage 2: Attendance & Punch Rules
                if (SettingsStage.ATTENDANCE in visibleStages) {
                    item(key = "stage_2_header") {
                        SettingsStageHeader(
                            stepLabel = if (isBn) "২" else "2",
                            title = if (isBn) "হাজিরা ও পাঞ্চ নিয়ম" else "Attendance & Punch Rules",
                            subtitle = if (isBn) "প্রবেশ/প্রস্থান মোড, ডাবল-পাঞ্চ বিরতি ও ফিঙ্গারপ্রিন্ট" else "Punch direction, anti-double-punch & fallback check-in"
                        )
                    }
                    item(key = "card_punch_mode") {
                        PunchModePolicyCard(
                            state = state,
                            viewModel = viewModel,
                            canConfig = canConfig,
                            isBn = isBn,
                            collapsible = true,
                            expanded = "punch_mode" in expandedSections,
                            onToggleExpand = { toggleSection("punch_mode") }
                        )
                    }
                    item(key = "card_checkin_guard") {
                        CheckinGuardCard(
                            state = state,
                            viewModel = viewModel,
                            canConfig = canConfig,
                            isBn = isBn,
                            collapsible = true,
                            expanded = "checkin_guard" in expandedSections,
                            onToggleExpand = { toggleSection("checkin_guard") }
                        )
                    }
                }

                // Stage 3: Camera, Biometrics & Kiosk Security
                if (SettingsStage.SECURITY in visibleStages) {
                    item(key = "stage_3_header") {
                        SettingsStageHeader(
                            stepLabel = if (isBn) "৩" else "3",
                            title = if (isBn) "ক্যামেরা, ফেস ও কিয়স্ক নিরাপত্তা" else "Camera, Face Policy & Kiosk Security",
                            subtitle = if (isBn) "ফ্ল্যাশ লাইট, লাইভনেস যাচাই ও টার্মিনাল লক" else "Lighting controls, match sensitivity & kiosk lock"
                        )
                    }
                    item(key = "card_camera_lighting") {
                        CameraLightingCard(
                            state = state,
                            viewModel = viewModel,
                            canConfig = canConfig,
                            isBn = isBn,
                            collapsible = true,
                            expanded = "camera_lighting" in expandedSections,
                            onToggleExpand = { toggleSection("camera_lighting") }
                        )
                    }
                    item(key = "card_face_policy") {
                        FaceVerificationPolicyCard(
                            state = state,
                            viewModel = viewModel,
                            canConfig = canConfig,
                            isBn = isBn,
                            collapsible = true,
                            expanded = "face_policy" in expandedSections,
                            onToggleExpand = { toggleSection("face_policy") }
                        )
                    }
                    item(key = "card_kiosk") {
                        KioskSecurityCard(
                            state = state,
                            viewModel = viewModel,
                            canConfig = canConfig,
                            isBn = isBn,
                            onStartLockTask = onStartLockTask,
                            onStopLockTask = onStopLockTask,
                            collapsible = true,
                            expanded = "kiosk" in expandedSections,
                            onToggleExpand = { toggleSection("kiosk") }
                        )
                    }
                }

                // Stage 4: Backup, Administrators & Data Retention
                if (SettingsStage.DATA in visibleStages) {
                    item(key = "stage_4_header") {
                        SettingsStageHeader(
                            stepLabel = if (isBn) "৪" else "4",
                            title = if (isBn) "ব্যাকআপ, অ্যাডমিন ও ডেটা সংরক্ষণ" else "Backup, Admins & Data Retention",
                            subtitle = if (isBn) "নিরাপদ ব্যাকআপ/রিস্টোর, অ্যাডমিন টিম ও লগ সীমা" else "Encrypted backup, admin roles & log retention"
                        )
                    }
                    if (canBackup || canManageAdmins) {
                        item(key = "card_backup_admins") {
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
                                onAddAdminClick = { showAddAdminDialog = true },
                                collapsible = true,
                                expanded = "backup_admins" in expandedSections,
                                onToggleExpand = { toggleSection("backup_admins") }
                            )
                        }
                    }
                    item(key = "card_retention") {
                        BiometricRetentionCard(
                            state = state,
                            viewModel = viewModel,
                            canConfig = canConfig,
                            isBn = isBn,
                            collapsible = true,
                            expanded = "retention" in expandedSections,
                            onToggleExpand = { toggleSection("retention") }
                        )
                    }
                }

                // Stage 5: Advanced AI Models & Device Diagnostics
                if (SettingsStage.ADVANCED in visibleStages) {
                    item(key = "stage_5_header") {
                        SettingsStageHeader(
                            stepLabel = if (isBn) "৫" else "5",
                            title = if (isBn) "অ্যাডভান্সড AI মডেল ও ডিভাইস" else "Advanced AI Models & Diagnostics",
                            subtitle = if (isBn) "টেকনিক্যাল ব্যবহারকারীদের জন্য (.tflite, PAD ও হার্ডওয়্যার)" else "Technical controls (.tflite models, anti-spoofing & device health)"
                        )
                    }
                    item(key = "card_face_model") {
                        TfliteModelSelectorSection(
                            state = state,
                            canConfig = canConfig,
                            onImportClick = { modelPicker.launch(arrayOf("application/octet-stream", "*/*")) },
                            onSelectModel = viewModel::selectTfliteModel,
                            onDeleteCustomModel = viewModel::removeCustomTfliteModel,
                            onSelectNormalization = { mode ->
                                viewModel.updateConfig { it.copy(modelNormalizationMode = mode) }
                            },
                            onSelectHardwareAcceleration = { mode ->
                                viewModel.updateConfig { it.copy(hardwareAccelerationMode = mode) }
                            },
                            collapsible = true,
                            expanded = "face_model" in expandedSections,
                            onToggleExpand = { toggleSection("face_model") }
                        )
                    }
                    item(key = "card_antispoof") {
                        AntiSpoofingSettingsCard(
                            state = state,
                            viewModel = viewModel,
                            canConfig = canConfig,
                            isBn = isBn,
                            onImportAntiSpoofModel = { antiSpoofModelPicker.launch(arrayOf("application/octet-stream", "*/*")) },
                            onSelectAntiSpoofModel = viewModel::selectAntiSpoofModel,
                            onDeleteAntiSpoofModel = viewModel::removeCustomAntiSpoofModel,
                            onUpdateModelConfig = viewModel::updateAntiSpoofModelConfig,
                            collapsible = true,
                            expanded = "antispoof" in expandedSections,
                            onToggleExpand = { toggleSection("antispoof") }
                        )
                    }
                    if (state.deviceHealth != null) {
                        item(key = "card_device_health") {
                            DeviceHealthCard(
                                state = state,
                                isBn = isBn,
                                collapsible = true,
                                expanded = "device_health" in expandedSections,
                                onToggleExpand = { toggleSection("device_health") }
                            )
                        }
                    }
                }

                if (selectedStage == SettingsStage.ALL || selectedStage == SettingsStage.ADVANCED) {
                    item(key = "card_about_app") {
                        AboutAppCard(isBn = isBn)
                    }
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
