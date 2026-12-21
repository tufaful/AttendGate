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
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TextButton(
                    onClick = onDismiss,
                    enabled = !state.masterBackupBusy,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(strings.cancel)
                }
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
    )
}

