package com.example.feature.administration

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.automirrored.filled.FactCheck
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.PendingActions
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.common.ClockIntegrityTracker
import com.example.core.database.CorrectionStatus
import com.example.core.database.EmploymentStatus
import com.example.core.database.TerminalPunchMode
import com.example.core.designsystem.LocalTerminalStatusColors
import com.example.core.localization.AppLanguage
import com.example.core.localization.LocalAppLanguage
import com.example.core.localization.LocalAppStrings
import com.example.core.localization.formatLocalizedDate
import com.example.core.localization.formatLocalizedNumber
import java.time.LocalDate

@Composable
fun OverviewTab(state: AdminUiState, viewModel: AdminViewModel) {
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    val isBn = language == AppLanguage.BENGALI
    val statusColors = LocalTerminalStatusColors.current
    val zone = remember(state.config.organizationTimezone) {
        ClockIntegrityTracker.safeZoneId(state.config.organizationTimezone)
    }
    val today = remember(zone) { LocalDate.now(zone).toString() }
    val todayDateLabel = remember(zone, language) {
        formatLocalizedDate(System.currentTimeMillis(), zone, language)
    }
    val todayPunches = remember(state.recentPunches, today) {
        state.recentPunches.filter { it.attendanceDateLocal == today }
    }
    val activeEmployees = remember(state.employees) {
        state.employees.filter { it.status == EmploymentStatus.ACTIVE.name }
    }
    val activeCount = activeEmployees.size
    val enrolledFaceCount = state.enrolledEmployeeIds.size
    val enrolledFpCount = remember(activeEmployees) {
        activeEmployees.count { !it.fingerprintTemplateHash.isNullOrBlank() && it.fingerprintEnabled }
    }
    val pendingCorrections = remember(state.corrections) {
        state.corrections.count { it.status == CorrectionStatus.PENDING.name }
    }
    val faceCoverage = if (activeCount > 0) (enrolledFaceCount.toFloat() / activeCount).coerceIn(0f, 1f) else 0f
    val fpCoverage = if (activeCount > 0) (enrolledFpCount.toFloat() / activeCount).coerceIn(0f, 1f) else 0f

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, statusColors.border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                    Color.Transparent
                                )
                            )
                        )
                        .padding(16.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = state.config.terminalName.ifBlank { strings.appName },
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${state.config.terminalId} • $todayDateLabel",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            val modeLabel = when (state.config.terminalPunchMode) {
                                TerminalPunchMode.IN_ONLY -> if (isBn) "প্রবেশ" else "IN ONLY"
                                TerminalPunchMode.OUT_ONLY -> if (isBn) "প্রস্থান" else "OUT ONLY"
                                TerminalPunchMode.AUTO -> if (isBn) "অটো মোড" else "AUTO MODE"
                            }
                            StatusBadge(modeLabel, MaterialTheme.colorScheme.primary)
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            CoverageProgressRow(
                                label = if (isBn) "ফেস এনরোলমেন্ট" else "Face Enrollment",
                                countText = "${localizedNumber(enrolledFaceCount, language)} / ${localizedNumber(activeCount, language)}",
                                progress = faceCoverage,
                                color = MaterialTheme.colorScheme.primary
                            )
                            CoverageProgressRow(
                                label = if (isBn) "ফিঙ্গারপ্রিন্ট এনরোলমেন্ট" else "Fingerprint Enrollment",
                                countText = "${localizedNumber(enrolledFpCount, language)} / ${localizedNumber(activeCount, language)}",
                                progress = fpCoverage,
                                color = statusColors.verified
                            )
                        }
                    }
                }
            }
        }

        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                KpiCard(
                    title = if (isBn) "সক্রিয় কর্মী" else "Active Staff",
                    value = localizedNumber(activeCount, language),
                    icon = Icons.Filled.Groups,
                    accent = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                KpiCard(
                    title = if (isBn) "নিবন্ধিত মুখ" else "Enrolled Faces",
                    value = localizedNumber(enrolledFaceCount, language),
                    icon = Icons.Filled.Face,
                    accent = statusColors.verified,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                KpiCard(
                    title = if (isBn) "আজকের পাঞ্চ" else "Today's Punches",
                    value = localizedNumber(todayPunches.size, language),
                    icon = Icons.AutoMirrored.Filled.FactCheck,
                    accent = statusColors.info,
                    modifier = Modifier.weight(1f)
                )
                KpiCard(
                    title = if (isBn) "অপেক্ষমান সংশোধন" else "Pending Review",
                    value = localizedNumber(pendingCorrections, language),
                    icon = Icons.Filled.PendingActions,
                    accent = statusColors.warning,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            ExecutiveSectionCard(
                title = if (isBn) "টার্মিনাল প্রস্তুত অবস্থা" else "Terminal Readiness",
                subtitle = if (isBn) "অফলাইন ডেটাবেজ, মডেল ও হার্ডওয়্যার" else "Offline database, model & hardware checks",
                icon = Icons.Filled.HealthAndSafety,
                accent = statusColors.verified
            ) {
                ReadinessRow(
                    label = if (isBn) "ফেস রিকগনিশন মডেল" else "Biometric TFLite Model",
                    ok = state.modelInfo.isAvailable,
                    value = if (state.modelInfo.isAvailable) {
                        "${state.modelInfo.modelId} (${state.modelInfo.embeddingDim}d)"
                    } else {
                        strings.modelStatusMissing
                    }
                )
                ReadinessRow(
                    label = if (isBn) "USB ফিঙ্গারপ্রিন্ট স্ক্যানার" else "USB Fingerprint Scanner",
                    ok = state.isUsbConnected,
                    value = if (state.isUsbConnected) {
                        state.usbDeviceName ?: (if (isBn) "সংযুক্ত" else "Connected")
                    } else {
                        if (isBn) "অপেক্ষমান (OTG)" else "Standby (OTG)"
                    }
                )
                ReadinessRow(
                    label = if (isBn) "লোকাল রুম ডেটাবেজ" else "Local Room Database",
                    ok = true,
                    value = if (isBn) {
                        "সক্রিয় • ${localizedNumber(state.recentPunches.size, language)} লগ"
                    } else {
                        "Active • ${state.recentPunches.size} recent logs"
                    }
                )
                ReadinessRow(
                    label = if (isBn) "অপেক্ষমান সংশোধন" else "Pending Corrections",
                    ok = pendingCorrections == 0,
                    value = if (isBn) {
                        "${localizedNumber(pendingCorrections, language)}টি পর্যালোচনার অপেক্ষায়"
                    } else {
                        "$pendingCorrections awaiting review"
                    }
                )
                state.deviceHealth?.let { h ->
                    val batteryText = if (h.batteryPercent >= 0) {
                        "${formatLocalizedNumber(h.batteryPercent, language)}%"
                    } else {
                        if (isBn) "পাওয়া যায়নি" else "N/A"
                    }
                    val storageText = if (isBn) {
                        "${formatLocalizedNumber(h.freeStorageMb, language)} এমবি"
                    } else {
                        "${h.freeStorageMb} MB"
                    }
                    ReadinessRow(
                        label = if (isBn) "ব্যাটারি ও স্টোরেজ" else "Battery & Storage",
                        ok = h.batteryPercent !in 0..19 && h.freeStorageMb > 250,
                        value = "$batteryText${if (h.isCharging) " ⚡" else ""} • $storageText"
                    )
                }

                HorizontalDivider(color = statusColors.borderSubtle)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { viewModel.selectSection(AdminSection.EMPLOYEES) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Filled.Groups, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.navEmployees, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = { viewModel.selectSection(AdminSection.SETTINGS) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Filled.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.navSettings, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun CoverageProgressRow(
    label: String,
    countText: String,
    progress: Float,
    color: Color
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
            Text(text = countText, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = color)
        }
        LinearProgressIndicator(
            progress = { progress },
            color = color,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            strokeCap = StrokeCap.Round,
            modifier = Modifier
                .fillMaxWidth()
                .height(7.dp)
                .clip(RoundedCornerShape(4.dp))
        )
    }
}

@Composable
private fun KpiCard(
    title: String,
    value: String,
    icon: ImageVector,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, LocalTerminalStatusColors.current.borderSubtle),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = accent.copy(alpha = 0.16f),
                    modifier = Modifier.size(34.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                    }
                }
                Text(text = value, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = accent)
            }
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ReadinessRow(label: String, ok: Boolean, value: String) {
    val statusColors = LocalTerminalStatusColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp)
        ) {
            Icon(
                imageVector = if (ok) Icons.Filled.CheckCircle else Icons.Filled.WarningAmber,
                contentDescription = null,
                tint = if (ok) statusColors.verified else statusColors.warning,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall,
            color = if (ok) statusColors.verifiedOnContainer else statusColors.warningOnContainer,
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}
