package com.example.feature.administration

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.EnhancedEncryption
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.LockReset
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.core.database.AdminRole
import com.example.core.designsystem.LocalTerminalStatusColors
import com.example.core.localization.LocalAppLanguage
import com.example.core.localization.LocalAppStrings
import com.example.core.localization.formatLocalizedAdminRole
import com.example.core.localization.formatLocalizedNumber

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KioskSecurityCard(
    state: AdminUiState,
    viewModel: AdminViewModel,
    canConfig: Boolean,
    isBn: Boolean,
    onStartLockTask: () -> Unit,
    onStopLockTask: () -> Unit,
    collapsible: Boolean = false,
    expanded: Boolean = true,
    onToggleExpand: () -> Unit = {}
) {
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    val statusColors = LocalTerminalStatusColors.current
    val cfg = state.config

    ExecutiveSectionCard(
        title = strings.kioskSecurity,
        subtitle = if (isBn) "ফুল-স্ক্রিন লক টাস্ক ও অটো-লগআউট সময়" else "Lock Task Mode & idle session timeout",
        icon = Icons.Filled.Security,
        accent = statusColors.warning,
        summaryBadge = if (isBn) "${formatLocalizedNumber(cfg.adminSessionTimeoutMinutes, language)} মি." else "${cfg.adminSessionTimeoutMinutes}m",
        collapsible = collapsible,
        expanded = expanded,
        onToggleExpand = onToggleExpand
    ) {
        Text(
            text = if (isBn) {
                "অ্যান্ড্রয়েড লক টাস্ক মোড টার্মিনালটিকে ফুল-স্ক্রিন পিন করে রাখে।"
            } else {
                "Android Lock Task Mode pins this terminal full-screen. Full exit prevention requires Dedicated Device (Device Owner) provisioning."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = if (isBn) "বর্তমান অবস্থা: ${state.deviceHealth?.lockTaskModeLabel ?: "অজানা"}" else "Current state: ${state.deviceHealth?.lockTaskModeLabel ?: "Unknown"}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = { onStartLockTask(); viewModel.refreshDeviceHealth() },
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(strings.enterLockTask)
            }
            OutlinedButton(
                onClick = { onStopLockTask(); viewModel.refreshDeviceHealth() },
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Icon(Icons.Filled.LockOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(strings.exitLockTask)
            }
        }
        HorizontalDivider(color = statusColors.borderSubtle)
        Text(
            text = if (isBn) "অ্যাডমিন সেশন অটো-লগআউট সময়" else "Admin Idle Session Timeout",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(5, 15, 30, 60).forEach { mins ->
                FilterChip(
                    selected = cfg.adminSessionTimeoutMinutes == mins,
                    onClick = { if (canConfig) viewModel.updateConfig { it.copy(adminSessionTimeoutMinutes = mins) } },
                    enabled = canConfig,
                    label = {
                        Text(
                            if (isBn) "${formatLocalizedNumber(mins, language)} মি." else "${mins}m"
                        )
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                )
            }
        }
    }
}

@Composable
internal fun BackupAndAdminsCard(
    state: AdminUiState,
    canBackup: Boolean,
    canManageAdmins: Boolean,
    isBn: Boolean,
    onMasterExportClick: () -> Unit,
    onMasterRestoreClick: () -> Unit,
    onJsonExportClick: () -> Unit,
    onJsonRestoreClick: () -> Unit,
    onAddAdminClick: () -> Unit,
    collapsible: Boolean = false,
    expanded: Boolean = true,
    onToggleExpand: () -> Unit = {}
) {
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    val statusColors = LocalTerminalStatusColors.current

    ExecutiveSectionCard(
        title = if (isBn) "ব্যাকআপ, রিস্টোর ও অ্যাডমিন অ্যাকাউন্ট" else "Backup, Recovery & Administrators",
        subtitle = if (isBn) "মাস্টার AES-256 ব্যাকআপ, JSON ও অ্যাডমিন তালিকা" else "AES-256 master backup, JSON & admin accounts",
        icon = Icons.Filled.Backup,
        summaryBadge = if (isBn) "${localizedNumber(state.admins.size, language)} অ্যাডমিন" else "${state.admins.size} Admins",
        collapsible = collapsible,
        expanded = expanded,
        onToggleExpand = onToggleExpand
    ) {
        if (canBackup) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.EnhancedEncryption,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = if (isBn) "মাস্টার পূর্ণ ব্যাকআপ (সবকিছু)" else "Master Full Backup (Everything)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        StatusBadge(
                            text = if (isBn) "এনক্রিপ্টেড" else "AES-256",
                            color = statusColors.verified
                        )
                    }
                    Text(
                        text = if (isBn) {
                            "সব ডেটাবেজ টেবিল, ফেস টেমপ্লেট, ফিঙ্গারপ্রিন্ট/পিন/QR, অ্যাডমিন অ্যাকাউন্ট, সেটিংস ও .tflite মডেল পাসওয়ার্ডসহ ব্যাকআপ রাখে — যেকোনো ফোনে রিস্টোরযোগ্য।"
                        } else {
                            "Backs up all tables, face templates, fingerprint/PIN/QR credentials, admins, terminal settings, and the .tflite model with password encryption for any device."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onMasterExportClick,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("master_backup_export_button")
                        ) {
                            Icon(Icons.Filled.EnhancedEncryption, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (isBn) "মাস্টার ব্যাকআপ" else "Master Backup")
                        }
                        OutlinedButton(
                            onClick = onMasterRestoreClick,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("master_backup_restore_button")
                        ) {
                            Icon(Icons.Filled.LockReset, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (isBn) "মাস্টার রিস্টোর" else "Master Restore")
                        }
                    }
                }
            }

            HorizontalDivider(color = statusColors.borderSubtle)

            Text(
                text = if (isBn) "স্ট্যান্ডার্ড পোর্টেবল ব্যাকআপ (JSON)" else "Standard Portable Backup (JSON)",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = if (isBn) {
                    "SHA-256 যাচাইকৃত হালকা JSON ব্যাকআপ (শুধু শিফট, কর্মচারীর তথ্য ও পাঞ্চ — বায়োমেট্রিক বা পিন ছাড়া)।"
                } else {
                    "Lightweight SHA-256 verified JSON (shifts, employee profiles & punches only; excludes biometrics, PINs, admins, and settings)."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(onClick = onJsonExportClick, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(strings.exportBackup)
                }
                OutlinedButton(onClick = onJsonRestoreClick, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(Icons.Filled.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(strings.restoreBackup)
                }
            }
        }
        if (canManageAdmins) {
            HorizontalDivider(color = statusColors.borderSubtle)
            Text(
                text = if (isBn) "নিবন্ধিত অ্যাডমিন (${localizedNumber(state.admins.size, LocalAppLanguage.current)})" else "Registered Admins (${state.admins.size})",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            val language = LocalAppLanguage.current
            state.admins.forEach { a ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Filled.VerifiedUser, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(15.dp))
                    Text(
                        text = "${a.fullName} (@${a.username}) — ${formatLocalizedAdminRole(a.role, language)}",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            OutlinedButton(onClick = onAddAdminClick, modifier = Modifier.heightIn(min = 48.dp)) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (isBn) "নতুন অ্যাডমিন যোগ করুন" else "Add Administrator")
            }
        }
    }
}

@Composable
internal fun AddAdminDialog(
    isBn: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, String, String, AdminRole, String) -> Unit
) {
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    var name by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var showPin by remember { mutableStateOf(false) }
    var linked by remember { mutableStateOf("") }
    var role by remember { mutableStateOf(AdminRole.HR_ADMIN) }

    val nameValid = name.trim().length >= 2
    val userValid = user.trim().length >= 3
    val pinValid = pin.length >= 6
    val canSave = nameValid && userValid && pinValid

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isBn) "নতুন অ্যাডমিন যোগ করুন" else "Add Administrator") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(48) },
                    label = { Text(strings.adminNameLabel) },
                    isError = name.isNotEmpty() && !nameValid,
                    supportingText = if (name.isNotEmpty() && !nameValid) {
                        { Text(if (isBn) "কমপক্ষে ২ অক্ষর লিখুন।" else "Enter at least 2 characters.") }
                    } else null,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = user,
                    onValueChange = { user = it.trim().take(32) },
                    label = { Text(strings.adminUsernameLabel) },
                    isError = user.isNotEmpty() && !userValid,
                    supportingText = if (user.isNotEmpty() && !userValid) {
                        { Text(if (isBn) "কমপক্ষে ৩ অক্ষর লিখুন।" else "Enter at least 3 characters.") }
                    } else null,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = pin,
                    onValueChange = { if (it.all(Char::isDigit) && it.length <= 12) pin = it },
                    label = { Text(strings.adminPinLabel) },
                    isError = pin.isNotEmpty() && !pinValid,
                    supportingText = if (pin.isNotEmpty() && !pinValid) {
                        { Text(if (isBn) "পিন কমপক্ষে ৬ সংখ্যার হতে হবে।" else "PIN must be at least 6 digits.") }
                    } else null,
                    singleLine = true,
                    visualTransformation = if (showPin) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    trailingIcon = {
                        IconButton(onClick = { showPin = !showPin }) {
                            Icon(
                                imageVector = if (showPin) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = if (isBn) "পিন দেখুন বা লুকান" else "Toggle PIN visibility"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = linked,
                    onValueChange = { linked = it.uppercase().take(24) },
                    label = { Text(if (isBn) "লিংকড এমপ্লয়ি আইডি (ঐচ্ছিক)" else "Linked Employee ID (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    AdminRole.entries.forEach { r ->
                        FilterChip(
                            selected = role == r,
                            onClick = { role = r },
                            label = { Text(formatLocalizedAdminRole(r.name, language)) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name.trim(), user.trim(), pin, role, linked.trim()) },
                enabled = canSave,
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text(strings.save) }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text(strings.cancel) }
        }
    )
}
