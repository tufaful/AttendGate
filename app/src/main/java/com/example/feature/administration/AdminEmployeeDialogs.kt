package com.example.feature.administration

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.R
import com.example.core.database.EmployeeEntity
import com.example.core.database.EmploymentStatus
import com.example.core.database.ShiftEntity
import com.example.core.designsystem.LocalTerminalStatusColors
import com.example.core.localization.AppLanguage
import com.example.core.localization.LocalAppLanguage
import com.example.core.localization.LocalAppStrings
import kotlinx.coroutines.launch
import java.time.LocalDate

@Composable
internal fun EmployeeFormDialog(
    existing: EmployeeEntity?,
    shifts: List<ShiftEntity>,
    onPickPhoto: suspend (Uri) -> String?,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String, String, String, String?, EmploymentStatus, Boolean, String?, Boolean) -> Unit
) {
    val strings = LocalAppStrings.current
    val isBn = LocalAppLanguage.current == AppLanguage.BENGALI
    val statusColors = LocalTerminalStatusColors.current
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf(existing?.employeeCode.orEmpty()) }
    var fullName by remember { mutableStateOf(existing?.fullName.orEmpty()) }
    var fullNameBn by remember { mutableStateOf(existing?.fullNameBn.orEmpty()) }
    var department by remember { mutableStateOf(existing?.departmentName.orEmpty()) }
    var designation by remember { mutableStateOf(existing?.designationTitle.orEmpty()) }
    var joiningDate by remember { mutableStateOf(existing?.joiningDate ?: LocalDate.now().toString()) }
    var selectedShiftId by remember { mutableStateOf(existing?.shiftId) }
    var isActive by remember { mutableStateOf((existing?.status ?: EmploymentStatus.ACTIVE.name) == EmploymentStatus.ACTIVE.name) }
    var fingerprintEnabled by remember { mutableStateOf(existing?.fingerprintEnabled ?: true) }
    var photoUri by remember { mutableStateOf(existing?.photoUri) }
    var clearPhoto by remember { mutableStateOf(false) }
    var photoError by remember { mutableStateOf<String?>(null) }

    val canSave = code.trim().length >= 2 && fullName.trim().length >= 2

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                val imported = onPickPhoto(uri)
                if (imported != null) {
                    photoUri = imported
                    clearPhoto = false
                    photoError = null
                } else {
                    photoError = if (isBn) "ছবি ইম্পোর্ট করা যায়নি। অন্য ছবি চেষ্টা করুন।" else "Could not import photo. Please try another image."
                }
            }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, statusColors.border),
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .padding(12.dp)
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = if (existing == null) strings.addEmployee else strings.editEmployee,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .border(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        if (!photoUri.isNullOrBlank() && !clearPhoto) {
                            AsyncImage(
                                model = photoUri,
                                contentDescription = stringResource(R.string.cd_employee_photo),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.Person,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }
                    Column(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.horizontalScroll(rememberScrollState())
                        ) {
                            OutlinedButton(
                                onClick = {
                                    photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    if (photoUri != null && !clearPhoto) (if (isBn) "ছবি পরিবর্তন" else "Change Photo")
                                    else (if (isBn) "প্রোফাইল ছবি" else "Pick Photo")
                                )
                            }
                            if (photoUri != null && !clearPhoto) {
                                TextButton(
                                    onClick = {
                                        photoUri = null
                                        clearPhoto = true
                                        photoError = null
                                    },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text(if (isBn) "মুছুন" else "Clear", color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                        photoError?.let { err ->
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodySmall,
                                color = statusColors.danger
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.uppercase().take(24) },
                    label = { Text(if (isBn) "এমপ্লয়ি আইডি * (যেমন EMP-101)" else "Employee ID * (e.g. EMP-101)") },
                    leadingIcon = { Icon(Icons.Filled.Badge, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("emp_code_input")
                )
                OutlinedTextField(
                    value = fullName,
                    onValueChange = { fullName = it.take(80) },
                    label = { Text(if (isBn) "পূর্ণ নাম (ইংরেজি) *" else "Full Name (English) *") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("emp_name_input")
                )
                OutlinedTextField(
                    value = fullNameBn,
                    onValueChange = { fullNameBn = it.take(80) },
                    label = { Text(if (isBn) "পূর্ণ নাম (বাংলা - ঐচ্ছিক)" else "Full Name (Bengali - optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = department,
                        onValueChange = { department = it.take(50) },
                        label = { Text(if (isBn) "বিভাগ" else "Department") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = designation,
                        onValueChange = { designation = it.take(50) },
                        label = { Text(if (isBn) "পদবি" else "Designation") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                DatePickerButtonField(
                    label = if (isBn) "যোগদানের তারিখ" else "Joining Date",
                    isoDate = joiningDate,
                    onDateSelected = { joiningDate = it },
                    modifier = Modifier.fillMaxWidth()
                )
                if (shifts.isNotEmpty()) {
                    Text(if (isBn) "নির্ধারিত শিফট" else "Assigned Shift", style = MaterialTheme.typography.labelLarge)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    ) {
                        FilterChip(
                            selected = selectedShiftId == null,
                            onClick = { selectedShiftId = null },
                            label = { Text(if (isBn) "ডিফল্ট" else "Default") },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                        shifts.forEach { s ->
                            FilterChip(
                                selected = selectedShiftId == s.id,
                                onClick = { selectedShiftId = s.id },
                                label = { Text(s.name, maxLines = 1) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }
                }
                ToggleLine(if (isBn) "চাকরি সক্রিয়" else "Employment Active", isActive) { isActive = it }
                ToggleLine(if (isBn) "USB ফিঙ্গারপ্রিন্ট পাঞ্চ চালু" else "Allow USB Fingerprint Punch", fingerprintEnabled) { fingerprintEnabled = it }

                if (!canSave) {
                    Text(
                        text = if (isBn) "সংরক্ষণের জন্য এমপ্লয়ি আইডি ও নাম কমপক্ষে ২ অক্ষরের হতে হবে।" else "Employee ID and Full Name must each be at least 2 characters.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text(strings.cancel) }
                    Button(
                        onClick = {
                            onSave(
                                code, fullName, fullNameBn, department, designation, joiningDate,
                                selectedShiftId, if (isActive) EmploymentStatus.ACTIVE else EmploymentStatus.INACTIVE,
                                fingerprintEnabled, photoUri, clearPhoto
                            )
                        },
                        enabled = canSave,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("emp_save_button")
                    ) { Text(strings.save) }
                }
            }
        }
    }
}

@Composable
internal fun FingerprintEnrollDialog(
    employee: EmployeeEntity,
    isUsbConnected: Boolean,
    usbDeviceName: String?,
    lastUsbCapturedTemplate: String?,
    lastUsbCaptureSeq: Long,
    canRevoke: Boolean,
    onEnroll: (templateHash: String) -> Unit,
    onRevoke: () -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    val isBn = LocalAppLanguage.current == AppLanguage.BENGALI
    val statusColors = LocalTerminalStatusColors.current
    var templateInput by remember(employee.id) { mutableStateOf(employee.fingerprintTemplateHash.orEmpty()) }
    var capturedFromUsb by remember(employee.id) { mutableStateOf(false) }
    var showAdvanced by remember(employee.id) { mutableStateOf(false) }
    val baselineSeq = remember(employee.id) { lastUsbCaptureSeq }

    LaunchedEffect(lastUsbCaptureSeq) {
        if (lastUsbCaptureSeq > baselineSeq && !lastUsbCapturedTemplate.isNullOrBlank()) {
            templateInput = lastUsbCapturedTemplate
            capturedFromUsb = true
        }
    }

    val displayName = if (isBn && employee.fullNameBn.isNotBlank()) employee.fullNameBn else employee.fullName

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, statusColors.border),
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .padding(12.dp)
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Filled.Fingerprint, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text(
                        text = if (isBn) "ফিঙ্গারপ্রিন্ট নিবন্ধন" else "Enroll Fingerprint",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    text = "$displayName (${employee.employeeCode})",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )

                Surface(
                    color = if (isUsbConnected) statusColors.verifiedContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = if (isUsbConnected) Icons.Filled.VerifiedUser else Icons.Filled.Usb,
                            contentDescription = null,
                            tint = if (isUsbConnected) statusColors.verified else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = if (isUsbConnected) {
                                    if (isBn) "USB স্ক্যানার সংযুক্ত — এখন কর্মীর আঙুল রাখুন" else "USB Scanner Connected — press finger now"
                                } else {
                                    if (isBn) "USB OTG স্ক্যানারের জন্য অপেক্ষা করা হচ্ছে…" else "Waiting for USB OTG Scanner…"
                                },
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isUsbConnected) statusColors.verifiedOnContainer else MaterialTheme.colorScheme.onSurface
                            )
                            if (isUsbConnected && !usbDeviceName.isNullOrBlank()) {
                                Text(
                                    text = usbDeviceName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = statusColors.verifiedOnContainer.copy(alpha = 0.85f)
                                )
                            }
                        }
                    }
                }

                if (capturedFromUsb) {
                    StatusBadge(
                        text = if (isBn) "USB স্ক্যানার থেকে স্বয়ংক্রিয়ভাবে গৃহীত" else "Captured live from USB scanner",
                        color = statusColors.verified
                    )
                }

                Text(
                    text = if (isBn) {
                        "USB OTG স্ক্যানার সংযুক্ত করে কর্মীর আঙুল রাখলে টেমপ্লেট স্বয়ংক্রিয়ভাবে যুক্ত হয়ে যাবে।"
                    } else {
                        "Connect a USB OTG fingerprint reader and place the employee's finger to capture automatically."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // Collapsible Advanced section for manual template hash entry
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, statusColors.borderSubtle),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { showAdvanced = !showAdvanced }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (isBn) "${strings.advancedLabel}: ম্যানুয়াল টেমপ্লেট" else "${strings.advancedLabel}: Manual Template Entry",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Icon(
                            imageVector = if (showAdvanced) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                AnimatedVisibility(visible = showAdvanced) {
                    OutlinedTextField(
                        value = templateInput,
                        onValueChange = {
                            templateInput = it
                            capturedFromUsb = false
                        },
                        label = { Text(if (isBn) "বায়োমেট্রিক টেমপ্লেট / হ্যাশ" else "Biometric Template / Hash") },
                        placeholder = {
                            Text(
                                if (isBn) "শুধু প্রযুক্তিগত ব্যবহারের জন্য" else "For technical use only"
                            )
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!employee.fingerprintTemplateHash.isNullOrBlank() && canRevoke) {
                        TextButton(onClick = onRevoke, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(strings.delete, color = statusColors.danger)
                        }
                    } else {
                        Spacer(Modifier.width(1.dp))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text(strings.cancel) }
                        Button(
                            onClick = { onEnroll(templateInput.trim()) },
                            enabled = templateInput.isNotBlank(),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Filled.Fingerprint, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(strings.save)
                        }
                    }
                }
            }
        }
    }
}
