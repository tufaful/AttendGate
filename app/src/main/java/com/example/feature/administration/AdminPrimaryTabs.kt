package com.example.feature.administration

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.PendingActions
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.R
import com.example.core.common.ClockIntegrityTracker
import com.example.core.database.AdminPermission
import com.example.core.database.CorrectionStatus
import com.example.core.database.EmployeeEntity
import com.example.core.database.EmploymentStatus
import com.example.core.database.ShiftEntity
import com.example.core.database.TerminalPunchMode
import com.example.core.designsystem.LocalTerminalStatusColors
import com.example.core.localization.AppLanguage
import com.example.core.localization.LocalAppLanguage
import com.example.core.localization.LocalAppStrings
import com.example.core.localization.formatLocalizedDate
import java.time.LocalDate

private enum class EmployeeFilter {
    ALL,
    FACE_ENROLLED,
    FINGERPRINT_SET,
    INACTIVE
}


@Composable
fun EmployeesTab(
    state: AdminUiState,
    viewModel: AdminViewModel,
    onOpenEnrollment: (EmployeeEntity) -> Unit,
    onSelectEmployee: (EmployeeEntity) -> Unit
) {
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    val isBn = language == AppLanguage.BENGALI
    val statusColors = LocalTerminalStatusColors.current
    val canManage = viewModel.hasPermission(AdminPermission.MANAGE_EMPLOYEES)
    val canEnroll = viewModel.hasPermission(AdminPermission.ENROLL_BIOMETRICS)
    val canRevoke = viewModel.hasPermission(AdminPermission.REVOKE_BIOMETRICS)

    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(EmployeeFilter.ALL) }
    var editingEmployee by remember { mutableStateOf<EmployeeEntity?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var fingerprintEnrollEmployee by remember { mutableStateOf<EmployeeEntity?>(null) }
    var revokingEmployee by remember { mutableStateOf<EmployeeEntity?>(null) }
    var deletingEmployee by remember { mutableStateOf<EmployeeEntity?>(null) }

    val filtered = remember(state.employees, state.enrolledEmployeeIds, query, filter) {
        val q = query.trim().lowercase()
        state.employees.filter { emp ->
            val matchesQuery = q.isEmpty() ||
                emp.fullName.lowercase().contains(q) ||
                emp.fullNameBn.contains(q) ||
                emp.employeeCode.lowercase().contains(q) ||
                emp.departmentName.lowercase().contains(q)
            val matchesFilter = when (filter) {
                EmployeeFilter.ALL -> true
                EmployeeFilter.FACE_ENROLLED -> emp.id in state.enrolledEmployeeIds
                EmployeeFilter.FINGERPRINT_SET -> !emp.fingerprintTemplateHash.isNullOrBlank() && emp.fingerprintEnabled
                EmployeeFilter.INACTIVE -> emp.status != EmploymentStatus.ACTIVE.name
            }
            matchesQuery && matchesFilter
        }
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        val focusManager = LocalFocusManager.current
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp)
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = if (query.isNotEmpty()) {
                    {
                        IconButton(onClick = { query = "" }) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = if (isBn) "অনুসন্ধান মুছুন" else "Clear search"
                            )
                        }
                    }
                } else null,
                placeholder = {
                    Text(if (isBn) "নাম, আইডি বা বিভাগ খুঁজুন…" else "Search name, ID, department…")
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 6.dp)
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    EmployeeFilter.ALL to (if (isBn) "সবাই (${localizedNumber(state.employees.size, language)})" else "All (${state.employees.size})"),
                    EmployeeFilter.FACE_ENROLLED to (if (isBn) "ফেস নিবন্ধিত" else "Face Enrolled"),
                    EmployeeFilter.FINGERPRINT_SET to (if (isBn) "ফিঙ্গারপ্রিন্ট" else "Fingerprint"),
                    EmployeeFilter.INACTIVE to (if (isBn) "নিষ্ক্রিয়" else "Inactive")
                ).forEach { (f, label) ->
                    FilterChip(
                        selected = filter == f,
                        onClick = { filter = f },
                        label = { Text(label) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                }
            }

            if (filtered.isEmpty()) {
                val noEmployeesAtAll = state.employees.isEmpty()
                ExecutiveEmptyState(
                    icon = Icons.Filled.Groups,
                    title = if (noEmployeesAtAll) strings.noEmployeesYet else strings.noMatchingEmployees,
                    subtitle = if (noEmployeesAtAll) {
                        if (isBn) "নিচের + বাটনে ট্যাপ করে নতুন কর্মী যোগ করুন।" else "Tap the + button below to add your first employee."
                    } else {
                        if (isBn) "অন্য নাম/আইডি দিয়ে খুঁজুন বা ফিল্টার পরিবর্তন করুন।" else "Try a different search term or reset the filter."
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 92.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filtered, key = { it.id }) { emp ->
                        val isEnrolled = emp.id in state.enrolledEmployeeIds
                        val isActive = emp.status == EmploymentStatus.ACTIVE.name
                        val hasFp = !emp.fingerprintTemplateHash.isNullOrEmpty() && emp.fingerprintEnabled
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(0.5.dp, statusColors.borderSubtle),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onSelectEmployee(emp) }
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    val empDisplayName = if (isBn && emp.fullNameBn.isNotBlank()) emp.fullNameBn else emp.fullName
                                    val initials = empDisplayName.trim()
                                        .split(" ")
                                        .filter { it.isNotBlank() }
                                        .take(2)
                                        .joinToString("") { it.first().uppercase() }
                                        .ifBlank { emp.employeeCode.take(2) }
                                    Box(
                                        modifier = Modifier
                                            .size(46.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
                                            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (!emp.photoUri.isNullOrBlank()) {
                                            AsyncImage(
                                                model = emp.photoUri,
                                                contentDescription = stringResource(R.string.cd_employee_photo),
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        } else {
                                            Text(
                                                text = initials,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        val primaryName = if (isBn && emp.fullNameBn.isNotBlank()) emp.fullNameBn else emp.fullName
                                        val secondaryName = if (isBn && emp.fullNameBn.isNotBlank()) emp.fullName else emp.fullNameBn
                                        Text(
                                            text = if (secondaryName.isNotBlank()) "$primaryName ($secondaryName)" else primaryName,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${emp.employeeCode} • ${emp.departmentName.ifBlank { "—" }} • ${emp.designationTitle.ifBlank { "—" }}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            modifier = Modifier
                                                .padding(top = 6.dp)
                                                .horizontalScroll(rememberScrollState())
                                        ) {
                                            StatusBadge(
                                                text = if (isActive) strings.active else strings.inactive,
                                                color = if (isActive) statusColors.verified else statusColors.danger
                                            )
                                            StatusBadge(
                                                text = if (isEnrolled) strings.enrolled else strings.notEnrolled,
                                                color = if (isEnrolled) MaterialTheme.colorScheme.primary else statusColors.warning
                                            )
                                            if (isEnrolled) {
                                                val tplCount = state.activeTemplateCountByEmployee[emp.id] ?: 1
                                                StatusBadge(
                                                    text = if (isBn) "${localizedNumber(tplCount, language)}টি টেমপ্লেট" else "${tplCount}T",
                                                    color = if (tplCount > 1) statusColors.verified else statusColors.info
                                                )
                                            }
                                            if (hasFp) {
                                                StatusBadge(strings.fingerprintLabel, statusColors.verified)
                                            }
                                        }
                                    }
                                }

                                if (canEnroll || canRevoke || canManage) {
                                    HorizontalDivider(color = statusColors.borderSubtle)
                                }

                                if (canEnroll) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        OutlinedButton(
                                            onClick = { onOpenEnrollment(emp) },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                        ) {
                                            Icon(Icons.Filled.Face, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                text = if (isEnrolled) strings.reEnrollFace else strings.enrollFace,
                                                style = MaterialTheme.typography.labelLarge,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        OutlinedButton(
                                            onClick = { fingerprintEnrollEmployee = emp },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                        ) {
                                            Icon(Icons.Filled.Fingerprint, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                text = strings.fingerprintLabel,
                                                style = MaterialTheme.typography.labelLarge,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }

                                if ((canRevoke && isEnrolled) || canManage) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (canRevoke && isEnrolled) {
                                            TextButton(
                                                onClick = { revokingEmployee = emp },
                                                modifier = Modifier.heightIn(min = 48.dp)
                                            ) {
                                                Icon(
                                                    Icons.Filled.Block,
                                                    contentDescription = null,
                                                    tint = statusColors.warning,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Spacer(Modifier.width(4.dp))
                                                Text(
                                                    text = strings.revokeEnrollment,
                                                    color = statusColors.warning,
                                                    maxLines = 1
                                                )
                                            }
                                            Spacer(Modifier.weight(1f))
                                        }
                                        if (canManage) {
                                            IconButton(
                                                onClick = { editingEmployee = emp },
                                                modifier = Modifier.size(48.dp)
                                            ) {
                                                Icon(Icons.Filled.Edit, contentDescription = strings.editEmployee, tint = MaterialTheme.colorScheme.primary)
                                            }
                                            IconButton(
                                                onClick = { deletingEmployee = emp },
                                                modifier = Modifier.size(48.dp)
                                            ) {
                                                Icon(Icons.Filled.Delete, contentDescription = strings.delete, tint = statusColors.danger)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (canManage) {
            FloatingActionButton(
                onClick = { showAddDialog = true },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
                    .testTag("add_employee_fab")
            ) {
                Icon(Icons.Filled.Add, contentDescription = strings.addEmployee)
            }
        }
    }

    if (showAddDialog || editingEmployee != null) {
        EmployeeFormDialog(
            existing = editingEmployee,
            shifts = state.shifts,
            onPickPhoto = { uri -> viewModel.importEmployeePhoto(uri) },
            onDismiss = {
                showAddDialog = false
                editingEmployee = null
            },
            onSave = { code, name, nameBn, dept, desig, joinDate, shiftId, status, fpEn, photo, clearPhoto ->
                viewModel.saveEmployee(
                    existingId = editingEmployee?.id,
                    code = code,
                    fullName = name,
                    fullNameBn = nameBn,
                    department = dept,
                    designation = desig,
                    joiningDate = joinDate,
                    shiftId = shiftId,
                    status = status,
                    fingerprintEnabled = fpEn,
                    photoUri = photo,
                    clearPhoto = clearPhoto
                ) {
                    showAddDialog = false
                    editingEmployee = null
                }
            }
        )
    }

    fingerprintEnrollEmployee?.let { emp ->
        FingerprintEnrollDialog(
            employee = emp,
            isUsbConnected = state.isUsbConnected,
            usbDeviceName = state.usbDeviceName,
            lastUsbCapturedTemplate = state.lastUsbCapturedTemplate,
            lastUsbCaptureSeq = state.lastUsbCaptureSeq,
            canRevoke = canRevoke,
            onEnroll = { hash ->
                viewModel.enrollEmployeeFingerprint(emp, hash) {
                    fingerprintEnrollEmployee = null
                }
            },
            onRevoke = {
                viewModel.revokeEmployeeFingerprint(emp) {
                    fingerprintEnrollEmployee = null
                }
            },
            onDismiss = { fingerprintEnrollEmployee = null }
        )
    }

    revokingEmployee?.let { emp ->
        var reason by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { revokingEmployee = null },
            title = { Text("${strings.revokeEnrollment} — ${emp.employeeCode}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (isBn) {
                            "${emp.fullName}-এর সক্রিয় ফেস টেমপ্লেট বাতিল করবে। পূর্বের হাজিরার রেকর্ড অক্ষত থাকবে।"
                        } else {
                            "Revokes the active encrypted face template for ${emp.fullName}. Historical punch records stay intact."
                        }
                    )
                    OutlinedTextField(
                        value = reason,
                        onValueChange = { reason = it.take(120) },
                        label = { Text(strings.reasonLabel) },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.revokeEmployeeFace(emp, reason)
                        revokingEmployee = null
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text(strings.confirm) }
            },
            dismissButton = {
                TextButton(
                    onClick = { revokingEmployee = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text(strings.cancel) }
            }
        )
    }

    deletingEmployee?.let { emp ->
        AlertDialog(
            onDismissRequest = { deletingEmployee = null },
            title = { Text("${strings.delete} ${emp.employeeCode}?") },
            text = {
                Text(
                    if (isBn) {
                        "কর্মীর প্রোফাইল এবং এনক্রিপ্ট করা বায়োমেট্রিক টেমপ্লেট স্থায়ীভাবে মুছে ফেলবে।"
                    } else {
                        "Deletes employee profile and purges all encrypted face templates permanently."
                    }
                )
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        viewModel.deleteEmployee(emp)
                        deletingEmployee = null
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text(strings.delete) }
            },
            dismissButton = {
                TextButton(
                    onClick = { deletingEmployee = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text(strings.cancel) }
            }
        )
    }
}

