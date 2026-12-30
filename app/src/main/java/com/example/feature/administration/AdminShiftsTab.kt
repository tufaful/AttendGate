package com.example.feature.administration

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.database.AdminPermission
import com.example.core.database.ShiftEntity
import com.example.core.designsystem.LocalTerminalStatusColors
import com.example.core.localization.AppLanguage
import com.example.core.localization.LocalAppLanguage
import com.example.core.localization.LocalAppStrings
import com.example.core.localization.formatLocalizedHourMinute
import com.example.core.localization.formatLocalizedNumber

@Composable
fun ShiftsTab(state: AdminUiState, viewModel: AdminViewModel) {
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    val isBn = language == AppLanguage.BENGALI
    val statusColors = LocalTerminalStatusColors.current
    val canManage = viewModel.hasPermission(AdminPermission.MANAGE_SHIFTS)
    var showCreateDialog by remember { mutableStateOf(false) }
    var editingShift by remember { mutableStateOf<ShiftEntity?>(null) }
    var pendingDeleteShift by remember { mutableStateOf<ShiftEntity?>(null) }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 840.dp)
    ) {
        if (state.shifts.isEmpty()) {
            ExecutiveEmptyState(
                icon = Icons.Filled.AccessTime,
                title = strings.noShiftsYet,
                subtitle = if (isBn) "কর্মীদের অফিস সময় নির্ধারণ করতে + বাটনে ট্যাপ করুন।" else "Tap + below to configure working hours, grace periods, and overtime thresholds.",
                modifier = Modifier.fillMaxSize()
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 88.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(state.shifts, key = { it.id }) { s ->
                    val startText = formatLocalizedHourMinute(s.startMinuteOfDay / 60, s.startMinuteOfDay % 60, language)
                    val endText = formatLocalizedHourMinute(s.endMinuteOfDay / 60, s.endMinuteOfDay % 60, language)
                    val graceText = formatLocalizedNumber(s.graceMinutes, language)
                    val otText = formatLocalizedNumber(s.overtimeThresholdMinutes, language)
                    val breakText = formatLocalizedNumber(s.expectedBreakMinutes, language)
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, statusColors.borderSubtle),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.size(44.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(Icons.Filled.AccessTime, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = s.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (s.isDefault) StatusBadge(if (isBn) "ডিফল্ট" else "DEFAULT", statusColors.verified)
                                    if (s.isOvernight) StatusBadge(if (isBn) "রাত্রিকালীন" else "OVERNIGHT", statusColors.info)
                                }
                                Text(
                                    text = if (isBn) {
                                        "$startText → $endText • ছাড় $graceText মি. • ওটি $otText মি. পর"
                                    } else {
                                        "$startText → $endText • Grace ${graceText}m • OT after ${otText}m"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (s.breakEnabled) {
                                    Text(
                                        text = if (isBn) "ব্রেক পাঞ্চ চালু ($breakText মিনিট)" else "Break punch enabled ($breakText min)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            if (canManage) {
                                IconButton(
                                    onClick = { editingShift = s },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Edit,
                                        contentDescription = if (isBn) "শিফট সম্পাদনা" else "Edit shift",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                                IconButton(
                                    onClick = { pendingDeleteShift = s },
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

        if (canManage) {
            FloatingActionButton(
                onClick = { showCreateDialog = true },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
                    .testTag("add_shift_fab")
            ) {
                Icon(Icons.Filled.Add, contentDescription = strings.addShift)
            }
        }
    }
    }

    if (showCreateDialog || editingShift != null) {
        ShiftFormDialog(
            current = editingShift,
            defaultIfEmpty = state.shifts.isEmpty(),
            isBn = isBn,
            onDismiss = {
                showCreateDialog = false
                editingShift = null
            },
            onSave = { name, startH, startM, endH, endM, grace, ot, breakEnabled, expectedBreak, isDefault ->
                val current = editingShift
                viewModel.saveShift(
                    existingId = current?.id,
                    name = name,
                    nameBn = current?.nameBn.orEmpty(),
                    startHour = startH,
                    startMinute = startM,
                    endHour = endH,
                    endMinute = endM,
                    graceMinutes = grace,
                    earlyLeaveGraceMinutes = current?.earlyLeaveGraceMinutes ?: 10,
                    breakEnabled = breakEnabled,
                    expectedBreakMinutes = expectedBreak,
                    overtimeThresholdMinutes = ot,
                    isDefault = isDefault
                ) {
                    showCreateDialog = false
                    editingShift = null
                }
            }
        )
    }
    pendingDeleteShift?.let { target ->
        ConfirmActionDialog(
            title = strings.deleteShiftConfirmTitle,
            body = "${target.name}\n\n${strings.deleteShiftConfirmBody}",
            confirmLabel = strings.delete,
            icon = Icons.Filled.Delete,
            accentColor = statusColors.danger,
            confirmContentColor = MaterialTheme.colorScheme.onError,
            onConfirm = {
                viewModel.deleteShift(target)
                pendingDeleteShift = null
            },
            onDismiss = { pendingDeleteShift = null }
        )
    }
}

@Composable
private fun ShiftFormDialog(
    current: ShiftEntity?,
    defaultIfEmpty: Boolean,
    isBn: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, Int, Int, Int, Int, Int, Int, Boolean, Int, Boolean) -> Unit
) {
    val strings = LocalAppStrings.current
    var name by remember(current?.id) { mutableStateOf(current?.name.orEmpty()) }
    var startH by remember(current?.id) { mutableIntStateOf((current?.startMinuteOfDay ?: 540) / 60) }
    var startM by remember(current?.id) { mutableIntStateOf((current?.startMinuteOfDay ?: 540) % 60) }
    var endH by remember(current?.id) { mutableIntStateOf((current?.endMinuteOfDay ?: 1080) / 60) }
    var endM by remember(current?.id) { mutableIntStateOf((current?.endMinuteOfDay ?: 1080) % 60) }
    var grace by remember(current?.id) { mutableStateOf((current?.graceMinutes ?: 15).toString()) }
    var ot by remember(current?.id) { mutableStateOf((current?.overtimeThresholdMinutes ?: 30).toString()) }
    var breakEnabled by remember(current?.id) { mutableStateOf(current?.breakEnabled ?: false) }
    var expectedBreak by remember(current?.id) { mutableStateOf((current?.expectedBreakMinutes ?: 60).toString()) }
    var isDefault by remember(current?.id) { mutableStateOf(current?.isDefault ?: defaultIfEmpty) }

    val graceVal = grace.toIntOrNull()
    val otVal = ot.toIntOrNull()
    val breakVal = expectedBreak.toIntOrNull()
    val graceValid = graceVal != null && graceVal in 0..240
    val otValid = otVal != null && otVal in 0..480
    val breakValid = !breakEnabled || (breakVal != null && breakVal in 0..240)
    val nameValid = name.trim().length >= 2
    val canSave = nameValid && graceValid && otValid && breakValid

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (current != null) (if (isBn) "শিফট সম্পাদনা" else "Edit Shift") else strings.addShift
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = if (isBn) {
                        "শেষের সময় শুরুর সময়ের আগে হলে স্বয়ংক্রিয়ভাবে নাইট শিফট হিসেবে সেট হবে।"
                    } else {
                        "End time earlier than start time automatically configures an overnight cross-midnight shift."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(40) },
                    label = { Text(if (isBn) "শিফটের নাম (যেমন Day Shift)" else "Shift Name (e.g. Day Shift)") },
                    supportingText = if (name.isNotEmpty() && !nameValid) {
                        { Text(if (isBn) "কমপক্ষে ২ অক্ষর লিখুন।" else "Enter at least 2 characters.") }
                    } else null,
                    isError = name.isNotEmpty() && !nameValid,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TimePickerButtonField(
                        label = if (isBn) "শুরুর সময়" else "Start Time",
                        hour = startH,
                        minute = startM,
                        onTimeSelected = { h, m ->
                            startH = h
                            startM = m
                        },
                        modifier = Modifier.weight(1f)
                    )
                    TimePickerButtonField(
                        label = if (isBn) "শেষের সময়" else "End Time",
                        hour = endH,
                        minute = endM,
                        onTimeSelected = { h, m ->
                            endH = h
                            endM = m
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = grace,
                        onValueChange = { if (it.all(Char::isDigit) && it.length <= 3) grace = it },
                        label = { Text(if (isBn) "ছাড় (মি.)" else "Grace (min)") },
                        isError = !graceValid,
                        supportingText = if (!graceValid) {
                            { Text(if (isBn) "০–২৪০" else "0–240") }
                        } else null,
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                    OutlinedTextField(
                        value = ot,
                        onValueChange = { if (it.all(Char::isDigit) && it.length <= 3) ot = it },
                        label = { Text(if (isBn) "ওটি (মি.)" else "OT (min)") },
                        isError = !otValid,
                        supportingText = if (!otValid) {
                            { Text(if (isBn) "০–৪৮০" else "0–480") }
                        } else null,
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                }
                ToggleLine(if (isBn) "ব্রেক OUT/IN ট্র্যাক করুন" else "Track Break OUT/IN", breakEnabled) { breakEnabled = it }
                if (breakEnabled) {
                    OutlinedTextField(
                        value = expectedBreak,
                        onValueChange = { if (it.all(Char::isDigit) && it.length <= 3) expectedBreak = it },
                        label = { Text(if (isBn) "নির্ধারিত ব্রেক সময় (মিনিট)" else "Expected Break Duration (min)") },
                        isError = !breakValid,
                        supportingText = if (!breakValid) {
                            { Text(if (isBn) "০ থেকে ২৪০ মিনিটের মধ্যে দিন।" else "Enter 0 to 240 minutes.") }
                        } else null,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                ToggleLine(if (isBn) "ডিফল্ট শিফট হিসেবে সেট করুন" else "Set as Default Shift", isDefault) { isDefault = it }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (graceVal != null && otVal != null) {
                        onSave(
                            name.trim(),
                            startH,
                            startM,
                            endH,
                            endM,
                            graceVal,
                            otVal,
                            breakEnabled,
                            if (breakEnabled) (breakVal ?: 0) else 0,
                            isDefault
                        )
                    }
                },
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
