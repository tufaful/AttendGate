package com.example.feature.administration

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PendingActions
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.core.common.ClockIntegrityTracker
import com.example.core.database.EmployeeEntity
import com.example.core.database.EmploymentStatus
import com.example.core.database.PunchEventEntity
import com.example.core.database.PunchEventType
import com.example.core.designsystem.LocalTerminalStatusColors
import com.example.core.localization.AppLanguage
import com.example.core.localization.LocalAppLanguage
import com.example.core.localization.LocalAppStrings
import com.example.core.localization.formatLocalizedDate
import com.example.core.localization.formatLocalizedNumber
import com.example.core.localization.formatLocalizedPunchType
import com.example.core.localization.formatLocalizedTime
import com.example.core.localization.formatLocalizedVerificationMethod

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EmployeeAttendanceDetailScreen(
    employee: EmployeeEntity,
    punches: List<PunchEventEntity>,
    timezone: String = "UTC",
    onBack: () -> Unit
) {
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    val isBn = language == AppLanguage.BENGALI
    val statusColors = LocalTerminalStatusColors.current
    val zone = remember(timezone) { ClockIntegrityTracker.safeZoneId(timezone) }

    val primaryName = if (isBn && employee.fullNameBn.isNotBlank()) employee.fullNameBn else employee.fullName
    val secondaryName = if (isBn && employee.fullNameBn.isNotBlank()) employee.fullName else employee.fullNameBn

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(0.5.dp, statusColors.borderSubtle)
            ) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                    title = {
                        Column {
                            Text(
                                text = primaryName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${employee.employeeCode} • ${employee.departmentName.ifBlank { "—" }}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.cd_back)
                            )
                        }
                    }
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Employee Profile & Summary Header
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, statusColors.borderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            val initials = primaryName.trim()
                                .split(" ")
                                .filter { it.isNotBlank() }
                                .take(2)
                                .joinToString("") { it.first().uppercase() }
                                .ifBlank { employee.employeeCode.take(2) }
                            Box(
                                modifier = Modifier
                                    .size(60.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer)
                                    .border(2.dp, MaterialTheme.colorScheme.primary, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                if (!employee.photoUri.isNullOrBlank()) {
                                    AsyncImage(
                                        model = employee.photoUri,
                                        contentDescription = stringResource(R.string.cd_employee_photo),
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Text(
                                        text = initials,
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (secondaryName.isNotBlank()) "$primaryName ($secondaryName)" else primaryName,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val staffFallback = if (isBn) "কর্মী" else "Staff"
                                val generalFallback = if (isBn) "সাধারণ" else "General"
                                Text(
                                    text = "${employee.designationTitle.ifBlank { staffFallback }} • ${employee.departmentName.ifBlank { generalFallback }}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(4.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    StatusBadge(
                                        text = if (employee.status == EmploymentStatus.ACTIVE.name) strings.active else strings.inactive,
                                        color = if (employee.status == EmploymentStatus.ACTIVE.name) statusColors.verified else statusColors.danger
                                    )
                                    StatusBadge(
                                        text = if (isBn) "${localizedNumber(punches.size, language)}টি পাঞ্চ" else "${punches.size} Punches",
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Attendance Records Header
            item {
                Text(
                    text = if (isBn) "উপস্থিতি ও পাঞ্চ ইতিহাস" else "Attendance & Punch History",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                )
            }

            if (punches.isEmpty()) {
                item {
                    ExecutiveEmptyState(
                        icon = Icons.Filled.CalendarToday,
                        title = if (isBn) "কোনো হাজিরার রেকর্ড নেই" else "No Attendance Records",
                        subtitle = if (isBn) "এই কর্মীর জন্য কোনো পাঞ্চ ইভেন্ট পাওয়া যায়নি।" else "No punch events recorded for this employee yet."
                    )
                }
            } else {
                items(punches, key = { it.eventUuid }) { punch ->
                    val punchDateLabel = remember(punch.captureTimestampUtcMs, zone, language) {
                        formatLocalizedDate(punch.captureTimestampUtcMs, zone, language)
                    }
                    val punchTimeText = remember(punch.captureTimestampUtcMs, zone, language) {
                        formatLocalizedTime(punch.captureTimestampUtcMs, zone, language, withSeconds = true)
                    }
                    val isIn = punch.eventType == PunchEventType.IN.name || punch.eventType == PunchEventType.BREAK_IN.name
                    val isBreakOut = punch.eventType == PunchEventType.BREAK_OUT.name
                    val punchAccent = when {
                        isIn -> statusColors.verified
                        isBreakOut -> statusColors.warning
                        else -> MaterialTheme.colorScheme.primary
                    }
                    val punchBg = when {
                        isIn -> statusColors.verified.copy(alpha = 0.16f)
                        isBreakOut -> statusColors.warning.copy(alpha = 0.16f)
                        else -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                    }
                    val punchIcon = when {
                        isIn -> Icons.Filled.CheckCircle
                        isBreakOut -> Icons.Filled.PendingActions
                        else -> Icons.Filled.Schedule
                    }
                    val typeLabel = formatLocalizedPunchType(punch.eventType, strings)
                    val methodLabel = formatLocalizedVerificationMethod(punch.verificationMethod, strings)

                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, statusColors.borderSubtle),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = punchBg,
                                modifier = Modifier.size(42.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = punchIcon,
                                        contentDescription = null,
                                        tint = punchAccent,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = typeLabel,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = punchAccent
                                    )
                                    Text(
                                        text = punchTimeText,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = "$punchDateLabel • $methodLabel",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (punch.isLate && punch.eventType == PunchEventType.IN.name) {
                                    Spacer(Modifier.height(4.dp))
                                    val lateDigits = formatLocalizedNumber(punch.lateMinutes, language)
                                    StatusBadge(
                                        text = if (isBn) "দেরি ($lateDigits মি.)" else "Late ($lateDigits m)",
                                        color = statusColors.warning
                                    )
                                }
                                if (punch.isEarlyLeave && punch.eventType == PunchEventType.OUT.name) {
                                    Spacer(Modifier.height(4.dp))
                                    val earlyDigits = formatLocalizedNumber(punch.earlyLeaveMinutes, language)
                                    StatusBadge(
                                        text = if (isBn) "আগে প্রস্থান ($earlyDigits মি.)" else "Early Leave ($earlyDigits m)",
                                        color = statusColors.warning
                                    )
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
