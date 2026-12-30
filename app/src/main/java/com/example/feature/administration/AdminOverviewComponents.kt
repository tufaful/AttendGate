package com.example.feature.administration

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.database.PunchEventEntity
import com.example.core.database.PunchEventType
import com.example.core.designsystem.LocalTerminalStatusColors
import com.example.core.localization.AppLanguage
import com.example.core.localization.formatLocalizedDateText
import com.example.core.localization.formatLocalizedTime
import java.time.ZoneId

internal data class DailyPunchBucket(
    val dateKey: String,
    val shortLabel: String,
    val fullDateLabel: String,
    val totalCount: Int,
    val inCount: Int,
    val outCount: Int,
    val lateCount: Int,
    val overtimeCount: Int,
    val isToday: Boolean
)

internal enum class OverviewActivityFilter {
    ALL,
    IN,
    OUT,
    LATE
}

@Composable
internal fun InteractiveKpiMetricCell(
    value: String,
    label: String,
    subtext: String?,
    valueColor: Color,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .heightIn(min = 84.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag(testTag),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.displayMedium,
                fontWeight = FontWeight.SemiBold,
                color = valueColor,
                maxLines = 1
            )
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                modifier = Modifier.size(18.dp)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (!subtext.isNullOrBlank()) {
            Text(
                text = subtext,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun InteractiveWeeklyPunchChart(
    buckets: List<DailyPunchBucket>,
    selectedDateKey: String,
    language: AppLanguage,
    onSelectDay: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val isBn = language == AppLanguage.BENGALI
    val primaryColor = MaterialTheme.colorScheme.primary
    val mutedBarColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val statusColors = LocalTerminalStatusColors.current
    val maxCount = (buckets.maxOfOrNull { it.totalCount } ?: 0).coerceAtLeast(1)
    val selectedBucket = buckets.firstOrNull { it.dateKey == selectedDateKey } ?: buckets.lastOrNull()

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            buckets.forEach { bucket ->
                val isSelected = bucket.dateKey == selectedDateKey
                val barColor by animateColorAsState(
                    targetValue = when {
                        bucket.totalCount == 0 -> mutedBarColor
                        isSelected -> primaryColor
                        bucket.isToday -> primaryColor.copy(alpha = 0.72f)
                        else -> primaryColor.copy(alpha = 0.38f)
                    },
                    animationSpec = tween(160),
                    label = "overview_bar_color"
                )
                val bgTint = if (isSelected) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                } else {
                    Color.Transparent
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(bgTint)
                        .clickable { onSelectDay(bucket.dateKey) }
                        .padding(vertical = 8.dp, horizontal = 2.dp)
                        .testTag("overview_chart_day_${bucket.dateKey}"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = localizedNumber(bucket.totalCount, language),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                        color = if (isSelected) primaryColor else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(74.dp)
                    ) {
                        val barW = (size.width * 0.54f).coerceAtMost(26.dp.toPx())
                        val centerX = size.width / 2f
                        val baselineY = size.height
                        val ratio = bucket.totalCount.toFloat() / maxCount.toFloat()
                        val minBarH = if (bucket.totalCount > 0) 6.dp.toPx() else 2.dp.toPx()
                        val barH = (ratio * (size.height - 4.dp.toPx())).coerceAtLeast(minBarH)
                        drawRoundRect(
                            color = barColor,
                            topLeft = Offset(centerX - barW / 2f, baselineY - barH),
                            size = Size(barW, barH),
                            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                        )
                    }
                    Text(
                        text = bucket.shortLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (isSelected || bucket.isToday) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (isSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        if (selectedBucket != null) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("overview_selected_day_summary")
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val heading = if (selectedBucket.isToday) {
                            if (isBn) "আজ • ${selectedBucket.fullDateLabel}" else "Today • ${selectedBucket.fullDateLabel}"
                        } else {
                            selectedBucket.fullDateLabel
                        }
                        Text(
                            text = heading,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (isBn) {
                                "মোট ${localizedNumber(selectedBucket.totalCount, language)}"
                            } else {
                                "Total ${selectedBucket.totalCount}"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        DayStatPill(
                            label = if (isBn) "প্রবেশ" else "IN",
                            value = localizedNumber(selectedBucket.inCount, language),
                            color = statusColors.verified,
                            modifier = Modifier.weight(1f)
                        )
                        DayStatPill(
                            label = if (isBn) "প্রস্থান" else "OUT",
                            value = localizedNumber(selectedBucket.outCount, language),
                            color = statusColors.warning,
                            modifier = Modifier.weight(1f)
                        )
                        DayStatPill(
                            label = if (isBn) "বিলম্ব" else "Late",
                            value = localizedNumber(selectedBucket.lateCount, language),
                            color = statusColors.danger,
                            modifier = Modifier.weight(1f)
                        )
                        DayStatPill(
                            label = if (isBn) "ওটি" else "OT",
                            value = localizedNumber(selectedBucket.overtimeCount, language),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DayStatPill(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = color
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
internal fun ClickableCoverageRow(
    label: String,
    countText: String,
    percentText: String,
    progress: Float,
    color: Color,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "$countText ($percentText)",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        LinearProgressIndicator(
            progress = { progress },
            color = color,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            strokeCap = StrokeCap.Round,
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
        )
    }
}

@Composable
internal fun InteractiveReadinessRow(
    label: String,
    ok: Boolean,
    value: String,
    onClick: (() -> Unit)? = null
) {
    val statusColors = LocalTerminalStatusColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .let { base -> if (onClick != null) base.clickable(onClick = onClick) else base }
            .padding(vertical = 4.dp),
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
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.labelSmall,
                color = if (ok) statusColors.verifiedOnContainer else statusColors.warningOnContainer,
                textAlign = TextAlign.End,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (onClick != null) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
internal fun RecentPunchActivityRow(
    punch: PunchEventEntity,
    zoneId: ZoneId,
    language: AppLanguage,
    onClick: () -> Unit
) {
    val isBn = language == AppLanguage.BENGALI
    val statusColors = LocalTerminalStatusColors.current
    val isIn = punch.eventType == PunchEventType.IN.name || punch.eventType == PunchEventType.BREAK_IN.name
    val typeLabel = when (punch.eventType) {
        PunchEventType.IN.name -> if (isBn) "প্রবেশ" else "IN"
        PunchEventType.OUT.name -> if (isBn) "প্রস্থান" else "OUT"
        PunchEventType.BREAK_IN.name -> if (isBn) "বিরতি শেষে" else "BRK IN"
        PunchEventType.BREAK_OUT.name -> if (isBn) "বিরতি" else "BRK OUT"
        else -> punch.eventType
    }
    val employeeName = if (isBn && punch.employeeNameBnSnapshot.isNotBlank()) {
        punch.employeeNameBnSnapshot
    } else {
        punch.employeeNameSnapshot
    }
    val timeText = formatLocalizedTime(punch.captureTimestampUtcMs, zoneId, language, withSeconds = false)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp)
            .testTag("overview_recent_punch_${punch.eventUuid}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(30.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(if (isIn) statusColors.verified else statusColors.warning)
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = employeeName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (punch.isLate) {
                    StatusBadge(
                        text = if (isBn) "বিলম্ব" else "LATE",
                        color = statusColors.danger
                    )
                }
            }
            Text(
                text = "${punch.employeeCodeSnapshot} • ${formatLocalizedDateText(punch.attendanceDateLocal, language)} • $timeText",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        StatusBadge(
            text = typeLabel,
            color = if (isIn) statusColors.verified else statusColors.warning
        )
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
            modifier = Modifier.size(16.dp)
        )
    }
}
