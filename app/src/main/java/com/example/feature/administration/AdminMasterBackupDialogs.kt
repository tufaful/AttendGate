package com.example.feature.administration

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.EnhancedEncryption
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockReset
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import com.example.core.designsystem.LocalTerminalStatusColors
import com.example.core.localization.AppLanguage
import com.example.core.localization.LocalAppLanguage
import com.example.core.localization.LocalAppStrings
import com.example.feature.reports.MasterBackupCrypto
import com.example.feature.reports.MasterRestoreMode

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MasterBackupExportDialog(
    state: AdminUiState,
    onDismiss: () -> Unit,
    onSaveToDevice: (password: String) -> Unit,
    onShareFile: (password: String) -> Unit
) {
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    val isBn = language == AppLanguage.BENGALI
    val statusColors = LocalTerminalStatusColors.current

    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }

    val minLen = MasterBackupCrypto.MIN_PASSWORD_LENGTH
    val passwordTooShort = password.isNotEmpty() && password.length < minLen
    val passwordMismatch = confirmPassword.isNotEmpty() && password != confirmPassword
    val canSubmit = !state.masterBackupBusy &&
        password.length >= minLen &&
        password == confirmPassword

    AlertDialog(
        onDismissRequest = { if (!state.masterBackupBusy) onDismiss() },
        icon = {
            Icon(
                imageVector = Icons.Filled.EnhancedEncryption,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                text = if (isBn) "মাস্টার পূর্ণ ব্যাকআপ তৈরি" else "Create Master Full Backup",
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = if (isBn) {
                        "সব ডেটাবেজ টেবিল, ফেস বায়োমেট্রিক, ফিঙ্গারপ্রিন্ট/পিন/QR, অ্যাডমিন অ্যাকাউন্ট, সেটিংস এবং .tflite মডেল পাসওয়ার্ড দিয়ে এনক্রিপ্ট হবে।"
                    } else {
                        "Encrypts all database tables, face templates, fingerprint/PIN/QR credentials, admins, settings, and the .tflite model for any device."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    StatusBadge(
                        text = if (isBn) "${localizedNumber(state.employees.size, language)} কর্মী" else "${state.employees.size} Staff",
                        color = MaterialTheme.colorScheme.primary
                    )
                    StatusBadge(
                        text = if (isBn) "${localizedNumber(state.enrolledEmployeeIds.size, language)} ফেস" else "${state.enrolledEmployeeIds.size} Faces",
                        color = statusColors.verified
                    )
                    StatusBadge(
                        text = if (isBn) "${localizedNumber(state.admins.size, language)} অ্যাডমিন" else "${state.admins.size} Admins",
                        color = statusColors.info
                    )
                    StatusBadge(
                        text = if (state.modelInfo.isAvailable) {
                            if (isBn) "TFLite মডেল সহ" else "+ TFLite Model"
                        } else {
                            if (isBn) "সেটিংস সহ" else "+ Settings"
                        },
                        color = if (state.modelInfo.isAvailable) statusColors.verified else statusColors.warning
                    )
                }

                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it.take(64) },
                    label = {
                        Text(
                            if (isBn) "ব্যাকআপ পাসওয়ার্ড (কমপক্ষে ৮ অক্ষর)"
                            else "Backup Password (min 8 chars)"
                        )
                    },
                    singleLine = true,
                    enabled = !state.masterBackupBusy,
                    isError = passwordTooShort,
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        IconButton(onClick = { showPassword = !showPassword }) {
                            Icon(
                                imageVector = if (showPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = if (isBn) "পাসওয়ার্ড দেখুন" else "Toggle password visibility"
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("master_export_password_input")
                )

                OutlinedTextField(
                    value = confirmPassword,
                    onValueChange = { confirmPassword = it.take(64) },
                    label = {
                        Text(
                            if (isBn) "পাসওয়ার্ড নিশ্চিত করুন" else "Confirm Password"
                        )
                    },
                    singleLine = true,
                    enabled = !state.masterBackupBusy,
                    isError = passwordMismatch,
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("master_export_confirm_input")
                )

                if (passwordTooShort) {
                    Text(
                        text = if (isBn) "পাসওয়ার্ড কমপক্ষে ৮ অক্ষরের হতে হবে।" else "Password must be at least 8 characters.",
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColors.danger
                    )
                } else if (passwordMismatch) {
                    Text(
                        text = if (isBn) "দুটি পাসওয়ার্ড মেলেনি।" else "Passwords do not match.",
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColors.danger
                    )
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = statusColors.warning.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, statusColors.warning.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Warning,
                            contentDescription = null,
                            tint = statusColors.warning,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = if (isBn) {
                                "পাসওয়ার্ডটি নিরাপদে সংরক্ষণ করুন — পাসওয়ার্ড ভুলে গেলে ব্যাকআপ পুনরুদ্ধার করা যাবে না।"
                            } else {
                                "Store this password safely — forgotten passwords cannot be recovered."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                if (state.masterBackupError != null) {
                    Text(
                        text = state.masterBackupError,
                        style = MaterialTheme.typography.bodySmall,
                        color = statusColors.danger
                    )
                }

                if (state.masterBackupBusy) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text(
                            text = if (isBn) "এনক্রিপ্ট ও সংরক্ষণ হচ্ছে…" else "Encrypting Master Backup…",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        },
        confirmButton = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { onShareFile(password) },
                        enabled = canSubmit,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("master_export_share_button")
                    ) {
                        Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (isBn) "শেয়ার" else "Share")
                    }
                    Button(
                        onClick = { onSaveToDevice(password) },
                        enabled = canSubmit,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("master_export_save_button")
                    ) {
                        Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (isBn) "সেভ করুন" else "Save File")
                    }
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !state.masterBackupBusy
            ) {
                Text(strings.cancel)
            }
        }
    )
}

@Composable
fun MasterBackupRestoreDialog(
    selectedUri: Uri,
    state: AdminUiState,
    onDismiss: () -> Unit,
    onConfirmRestore: (password: String, mode: MasterRestoreMode, restoreSettingsAndModel: Boolean) -> Unit
) {
    val strings = LocalAppStrings.current
    val isBn = LocalAppLanguage.current == AppLanguage.BENGALI
    val statusColors = LocalTerminalStatusColors.current

    var password by remember(selectedUri) { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var selectedMode by remember { mutableStateOf(MasterRestoreMode.MERGE) }
    var restoreSettingsAndModel by remember { mutableStateOf(true) }

    val effectiveRestoreSettings = selectedMode == MasterRestoreMode.REPLACE_ALL || restoreSettingsAndModel

    AlertDialog(
        onDismissRequest = { if (!state.masterBackupBusy) onDismiss() },
        icon = {
            Icon(
                imageVector = Icons.Filled.LockReset,
                contentDescription = null,
                tint = if (selectedMode == MasterRestoreMode.REPLACE_ALL) statusColors.warning else MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                text = if (isBn) "মাস্টার ব্যাকআপ রিস্টোর" else "Restore Master Backup",
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = if (isBn) {
                        "নির্বাচিত ফাইল: ${selectedUri.lastPathSegment ?: "master.agmaster"}"
                    } else {
                        "Selected archive: ${selectedUri.lastPathSegment ?: "master.agmaster"}"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it.take(64) },
                    label = { Text(if (isBn) "ব্যাকআপ পাসওয়ার্ড দিন" else "Enter Backup Password") },
                    singleLine = true,
                    enabled = !state.masterBackupBusy,
                    leadingIcon = { Icon(Icons.Filled.Lock, contentDescription = null) },
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        IconButton(onClick = { showPassword = !showPassword }) {
                            Icon(
                                imageVector = if (showPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = if (isBn) "পাসওয়ার্ড দেখুন" else "Toggle password visibility"
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("master_restore_password_input")
                )

                Text(
                    text = if (isBn) "রিস্টোর পদ্ধতি বেছে নিন:" else "Choose Restore Mode:",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )

                RestoreModeOptionCard(
                    title = if (isBn) "নিরাপদে মার্জ করুন (প্রস্তাবিত)" else "Merge Safely (Recommended)",
                    subtitle = if (isBn) {
                        "বর্তমান রেকর্ড রেখে নতুন কর্মী, বায়োমেট্রিক, পাঞ্চ ও অ্যাডমিন যোগ করবে।"
                    } else {
                        "Keeps existing data, adds missing staff, biometrics, punches & admins safely."
                    },
                    selected = selectedMode == MasterRestoreMode.MERGE,
                    accent = MaterialTheme.colorScheme.primary,
                    enabled = !state.masterBackupBusy,
                    testTag = "master_restore_mode_merge",
                    onClick = { selectedMode = MasterRestoreMode.MERGE }
                )

                RestoreModeOptionCard(
                    title = if (isBn) "সম্পূর্ণ প্রতিস্থাপন (Replace All)" else "Replace All (Clean Device Clone)",
                    subtitle = if (isBn) {
                        "এই ডিভাইসের বর্তমান সব ডেটা মুছে ব্যাকআপের হুবহু কপি বসাবে।"
                    } else {
                        "Clears existing local tables atomically and restores an exact clone."
                    },
                    selected = selectedMode == MasterRestoreMode.REPLACE_ALL,
                    accent = statusColors.warning,
                    enabled = !state.masterBackupBusy,
                    testTag = "master_restore_mode_replace",
                    onClick = { selectedMode = MasterRestoreMode.REPLACE_ALL }
                )

                ToggleLine(
                    label = if (isBn) "টার্মিনাল সেটিংস ও .tflite মডেল রিস্টোর করুন" else "Restore Terminal Settings & .tflite Model",
                    checked = effectiveRestoreSettings,
                    enabled = !state.masterBackupBusy && selectedMode == MasterRestoreMode.MERGE,
                    onCheckedChange = { restoreSettingsAndModel = it }
                )

                if (selectedMode == MasterRestoreMode.REPLACE_ALL) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = statusColors.warning.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, statusColors.warning.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Warning,
                                contentDescription = null,
                                tint = statusColors.warning,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = if (isBn) {
                                    "সতর্কতা: সম্পূর্ণ প্রতিস্থাপন করলে বর্তমান ডিভাইসের সব হাজিরা ও কর্মচারী তালিকা প্রতিস্থাপিত হবে।"
                                } else {
                                    "Warning: Replace All removes current local records before writing the backup."
                                },
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }

                if (state.masterBackupError != null) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = statusColors.danger.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, statusColors.danger.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = state.masterBackupError,
                            style = MaterialTheme.typography.bodySmall,
                            color = statusColors.danger,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                if (state.masterBackupBusy) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text(
                            text = if (isBn) "ডিক্রিপ্ট ও রিস্টোর হচ্ছে…" else "Decrypting & restoring data…",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirmRestore(password, selectedMode, effectiveRestoreSettings) },
                enabled = !state.masterBackupBusy && password.isNotEmpty(),
                colors = if (selectedMode == MasterRestoreMode.REPLACE_ALL) {
                    ButtonDefaults.buttonColors(containerColor = statusColors.warning)
                } else {
                    ButtonDefaults.buttonColors()
                },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("master_restore_confirm_button")
            ) {
                Text(if (isBn) "রিস্টোর করুন" else "Restore Now")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !state.masterBackupBusy
            ) {
                Text(strings.cancel)
            }
        }
    )
}

@Composable
private fun RestoreModeOptionCard(
    title: String,
    subtitle: String,
    selected: Boolean,
    accent: androidx.compose.ui.graphics.Color,
    enabled: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    val statusColors = LocalTerminalStatusColors.current
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) accent.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) accent else statusColors.borderSubtle
        ),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .testTag(testTag)
            .clickable(enabled = enabled, onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            RadioButton(selected = selected, onClick = if (enabled) onClick else null, enabled = enabled)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
