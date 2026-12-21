package com.example.feature.enrollment

import android.graphics.Bitmap
import android.graphics.RectF
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.biometric.QualityIssue
import com.example.core.designsystem.LocalTerminalStatusColors
import com.example.core.localization.AppLanguage
import com.example.core.localization.toBengaliDigits
import kotlin.math.min

enum class EnrollmentLiveTone {
    ADJUSTING,
    READY,
    LOCKED
}

data class EnrollmentStepPrompt(
    val stepNumber: Int,
    val shortLabelEn: String,
    val shortLabelBn: String,
    val titleEn: String,
    val titleBn: String,
    val requiresSubtleTurn: Boolean = false
)

val ENROLLMENT_STEP_PROMPTS = listOf(
    EnrollmentStepPrompt(
        stepNumber = 1,
        shortLabelEn = "Front",
        shortLabelBn = "সামনে",
        titleEn = "Look straight into the guide frame",
        titleBn = "ফ্রেমের মাঝখানে সোজা তাকান"
    ),
    EnrollmentStepPrompt(
        stepNumber = 2,
        shortLabelEn = "Left",
        shortLabelBn = "বামে",
        titleEn = "Turn face slightly left",
        titleBn = "মুখ সামান্য বামে ঘোরান",
        requiresSubtleTurn = true
    ),
    EnrollmentStepPrompt(
        stepNumber = 3,
        shortLabelEn = "Right",
        shortLabelBn = "ডানে",
        titleEn = "Turn face slightly right",
        titleBn = "মুখ সামান্য ডানে ঘোরান",
        requiresSubtleTurn = true
    ),
    EnrollmentStepPrompt(
        stepNumber = 4,
        shortLabelEn = "Final",
        shortLabelBn = "চূড়ান্ত",
        titleEn = "Look straight — final verification",
        titleBn = "সোজা তাকান — চূড়ান্ত নমুনা"
    )
)

fun enrollmentQualityMessage(issue: QualityIssue?, isBengali: Boolean): String {
    return when (issue) {
        null -> if (isBengali) "মুখ সুন্দরভাবে অবস্থিত — স্থির থাকুন" else "Position looks great — hold steady"
        QualityIssue.NO_FACE -> if (isBengali) "ক্যামেরার সামনে মুখ রাখুন" else "Place your face in front of the camera"
        QualityIssue.MULTIPLE_FACES -> if (isBengali) "একবারে কেবল একজন সামনে থাকুন" else "Only one person should be in frame"
        QualityIssue.TOO_FAR -> if (isBengali) "ক্যামেরার আরও কাছে আসুন" else "Move closer to the camera"
        QualityIssue.TOO_CLOSE -> if (isBengali) "সামান্য পিছনে যান" else "Move slightly farther back"
        QualityIssue.OFF_CENTER -> if (isBengali) "মুখ ডিম্বাকৃতি ফ্রেমের মাঝখানে আনুন" else "Center your face inside the oval guide"
        QualityIssue.BAD_POSE -> if (isBengali) "মুখ সোজা ও স্থির রাখুন" else "Keep your head level and facing forward"
        QualityIssue.LOW_LIGHT -> if (isBengali) "আলো কম — মুখের দিকে আলো বাড়ান" else "Low light — improve facial lighting"
        QualityIssue.OVEREXPOSED -> if (isBengali) "অতিরিক্ত আলো — তীব্র আলো কমান" else "Too bright — reduce direct glare"
        QualityIssue.BLURRY -> if (isBengali) "ছবি ঝাপসা — নড়াচড়া থামান" else "Image blurry — hold steady"
    }
}

@Composable
fun EnrollmentSamplePreviewStrip(
    thumbnails: List<Bitmap?>,
    capturedCount: Int,
    capturing: Boolean,
    language: AppLanguage,
    modifier: Modifier = Modifier
) {
    val isBengali = language == AppLanguage.BENGALI
    val statusColors = LocalTerminalStatusColors.current

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, statusColors.borderSubtle),
        modifier = modifier
            .fillMaxWidth()
            .testTag("enrollment_sample_preview_strip")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ENROLLMENT_STEP_PROMPTS.forEachIndexed { index, prompt ->
                val thumb = thumbnails.getOrNull(index)
                val lockedThumb = if (index < capturedCount && thumb != null && !thumb.isRecycled) thumb else null
                val isLocked = lockedThumb != null
                val isActive = capturing && index == capturedCount
                val borderColor = when {
                    isLocked -> statusColors.verified
                    isActive -> MaterialTheme.colorScheme.primary
                    else -> statusColors.border
                }
                val labelColor = when {
                    isLocked -> statusColors.verified
                    isActive -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (isActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                            )
                            .border(
                                width = if (isLocked || isActive) 2.dp else 1.dp,
                                color = borderColor,
                                shape = RoundedCornerShape(12.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (lockedThumb != null) {
                            Image(
                                bitmap = lockedThumb.asImageBitmap(),
                                contentDescription = if (isBengali) prompt.shortLabelBn else prompt.shortLabelEn,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(4.dp)
                                    .size(18.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xCC06110C)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CheckCircle,
                                    contentDescription = null,
                                    tint = statusColors.verified,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        } else {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Face,
                                    contentDescription = null,
                                    tint = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = if (isBengali) toBengaliDigits(prompt.stepNumber.toString()) else prompt.stepNumber.toString(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = labelColor,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                    Text(
                        text = if (isBengali) prompt.shortLabelBn else prompt.shortLabelEn,
                        style = MaterialTheme.typography.labelSmall,
                        color = labelColor,
                        fontWeight = if (isLocked || isActive) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
fun EnrollmentReticleOverlay(
    capturedCount: Int,
    totalSamples: Int,
    liveTone: EnrollmentLiveTone,
    detectedBox: RectF?,
    modifier: Modifier = Modifier
) {
    val statusColors = LocalTerminalStatusColors.current
    val activeColor by animateColorAsState(
        targetValue = when (liveTone) {
            EnrollmentLiveTone.LOCKED -> statusColors.verified
            EnrollmentLiveTone.READY -> MaterialTheme.colorScheme.primary
            EnrollmentLiveTone.ADJUSTING -> statusColors.warning
        },
        label = "enrollment_reticle_color"
    )
    val pulseTransition = rememberInfiniteTransition(label = "enrollment_pulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "enrollment_pulse_alpha"
    )

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val minDim = min(w, h)
        val ovalWidth = minDim * 0.62f
        val ovalHeight = minDim * 0.78f
        val ovalLeft = (w - ovalWidth) * 0.5f
        val ovalTop = (h - ovalHeight) * 0.46f

        val bracketLen = minDim * 0.085f
        val bracketStroke = 3.dp.toPx()
        val pad = minDim * 0.06f
        val left = (ovalLeft - pad).coerceAtLeast(14f)
        val top = (ovalTop - pad * 0.6f).coerceAtLeast(14f)
        val right = (ovalLeft + ovalWidth + pad).coerceAtMost(w - 14f)
        val bottom = (ovalTop + ovalHeight + pad * 0.6f).coerceAtMost(h - 14f)

        val bracketColor = activeColor.copy(alpha = 0.85f)
        drawLine(bracketColor, Offset(left, top + bracketLen), Offset(left, top), bracketStroke, StrokeCap.Round)
        drawLine(bracketColor, Offset(left, top), Offset(left + bracketLen, top), bracketStroke, StrokeCap.Round)
        drawLine(bracketColor, Offset(right - bracketLen, top), Offset(right, top), bracketStroke, StrokeCap.Round)
        drawLine(bracketColor, Offset(right, top), Offset(right, top + bracketLen), bracketStroke, StrokeCap.Round)
        drawLine(bracketColor, Offset(left, bottom - bracketLen), Offset(left, bottom), bracketStroke, StrokeCap.Round)
        drawLine(bracketColor, Offset(left, bottom), Offset(left + bracketLen, bottom), bracketStroke, StrokeCap.Round)
        drawLine(bracketColor, Offset(right - bracketLen, bottom), Offset(right, bottom), bracketStroke, StrokeCap.Round)
        drawLine(bracketColor, Offset(right, bottom), Offset(right, bottom - bracketLen), bracketStroke, StrokeCap.Round)

        drawOval(
            color = Color.White.copy(alpha = 0.22f),
            topLeft = Offset(ovalLeft, ovalTop),
            size = Size(ovalWidth, ovalHeight),
            style = Stroke(width = 2.dp.toPx())
        )

        val segmentGapDeg = 12f
        val totalSegments = totalSamples.coerceAtLeast(1)
        val segmentSweep = (360f / totalSegments) - segmentGapDeg
        val ringStroke = 5.dp.toPx()
        for (index in 0 until totalSegments) {
            val startAngle = -90f + index * (360f / totalSegments) + (segmentGapDeg * 0.5f)
            val color = when {
                index < capturedCount -> statusColors.verified
                index == capturedCount -> activeColor.copy(alpha = pulseAlpha)
                else -> Color.White.copy(alpha = 0.24f)
            }
            drawArc(
                color = color,
                startAngle = startAngle,
                sweepAngle = segmentSweep,
                useCenter = false,
                topLeft = Offset(ovalLeft, ovalTop),
                size = Size(ovalWidth, ovalHeight),
                style = Stroke(width = ringStroke, cap = StrokeCap.Round)
            )
        }

        if (detectedBox != null) {
            val bx = detectedBox.left * w
            val by = detectedBox.top * h
            val bw = detectedBox.width() * w
            val bh = detectedBox.height() * h
            drawRoundRect(
                color = activeColor.copy(alpha = 0.45f),
                topLeft = Offset(bx, by),
                size = Size(bw, bh),
                cornerRadius = CornerRadius(18.dp.toPx(), 18.dp.toPx()),
                style = Stroke(width = 1.5.dp.toPx())
            )
        }
    }
}

@Composable
fun EnrollmentQualityPills(
    lastIssue: QualityIssue?,
    language: AppLanguage,
    modifier: Modifier = Modifier
) {
    val isBengali = language == AppLanguage.BENGALI
    val statusColors = LocalTerminalStatusColors.current

    val lightOk = lastIssue != QualityIssue.LOW_LIGHT &&
        lastIssue != QualityIssue.OVEREXPOSED &&
        lastIssue != QualityIssue.NO_FACE
    val framingOk = lastIssue == null

    val lightLabel = when {
        lastIssue == QualityIssue.LOW_LIGHT -> if (isBengali) "আলো কম" else "Low Light"
        lastIssue == QualityIssue.OVEREXPOSED -> if (isBengali) "আলো বেশি" else "Glare"
        lastIssue == QualityIssue.NO_FACE -> if (isBengali) "আলো অপেক্ষমাণ" else "Waiting Light"
        else -> if (isBengali) "আলো ঠিক আছে" else "Light OK"
    }

    val framingLabel = when (lastIssue) {
        null -> if (isBengali) "ফ্রেমিং ঠিক আছে" else "Framing OK"
        QualityIssue.TOO_FAR -> if (isBengali) "কাছে আসুন" else "Closer"
        QualityIssue.TOO_CLOSE -> if (isBengali) "পিছনে যান" else "Step Back"
        QualityIssue.OFF_CENTER -> if (isBengali) "মাঝখানে আনুন" else "Center Face"
        QualityIssue.BAD_POSE -> if (isBengali) "সোজা তাকান" else "Look Straight"
        QualityIssue.BLURRY -> if (isBengali) "স্থির থাকুন" else "Hold Steady"
        QualityIssue.MULTIPLE_FACES -> if (isBengali) "একাধিক মুখ" else "1 Face Only"
        QualityIssue.NO_FACE -> if (isBengali) "মুখ খুঁজছে…" else "Detecting…"
        QualityIssue.LOW_LIGHT, QualityIssue.OVEREXPOSED -> if (isBengali) "অবস্থান ঠিক আছে" else "Framed"
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .testTag("enrollment_quality_pills"),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        QualityStatusChip(
            icon = Icons.Filled.WbSunny,
            label = lightLabel,
            isPositive = lightOk,
            verifiedColor = statusColors.verified,
            warningColor = statusColors.warning,
            modifier = Modifier.weight(1f)
        )
        QualityStatusChip(
            icon = Icons.Filled.CenterFocusStrong,
            label = framingLabel,
            isPositive = framingOk,
            verifiedColor = statusColors.verified,
            warningColor = statusColors.warning,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun QualityStatusChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    isPositive: Boolean,
    verifiedColor: Color,
    warningColor: Color,
    modifier: Modifier = Modifier
) {
    val tint = if (isPositive) verifiedColor else warningColor
    Surface(
        color = tint.copy(alpha = 0.14f),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.45f)),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = if (isPositive) Icons.Filled.CheckCircle else icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(15.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = tint,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun EnrollmentStepDotsBar(
    capturedCount: Int,
    totalSamples: Int,
    language: AppLanguage,
    modifier: Modifier = Modifier
) {
    val isBengali = language == AppLanguage.BENGALI
    val statusColors = LocalTerminalStatusColors.current
    val stepIndex = (capturedCount + 1).coerceAtMost(totalSamples)
    val stepCountText = if (isBengali) {
        "ধাপ ${toBengaliDigits(stepIndex.toString())}/${toBengaliDigits(totalSamples.toString())}"
    } else {
        "Step $stepIndex/$totalSamples"
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .testTag("enrollment_step_indicator"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = stepCountText,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            for (idx in 0 until totalSamples) {
                val filled = idx < capturedCount
                val current = idx == capturedCount
                val dotColor = when {
                    filled -> statusColors.verified
                    current -> MaterialTheme.colorScheme.primary
                    else -> statusColors.border
                }
                Box(
                    modifier = Modifier
                        .height(10.dp)
                        .width(if (current) 24.dp else 10.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
            }
        }
    }
}
