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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Refresh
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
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
import kotlin.math.abs
import kotlin.math.min

enum class EnrollmentLiveTone {
    ADJUSTING,
    READY,
    LOCKED
}

enum class EnrollmentPoseTarget {
    STRAIGHT,
    SLIGHT_LEFT,
    SLIGHT_RIGHT
}

sealed interface PoseGateResult {
    data object Matched : PoseGateResult
    data class Adjust(val hintEn: String, val hintBn: String) : PoseGateResult
}

object EnrollmentPoseValidator {
    fun evaluate(
        target: EnrollmentPoseTarget,
        headYawY: Float,
        headPitchX: Float,
        headRollZ: Float,
        isFrontCamera: Boolean
    ): PoseGateResult {
        val screenYaw = if (isFrontCamera) headYawY else -headYawY
        return when (target) {
            EnrollmentPoseTarget.STRAIGHT -> when {
                abs(headYawY) > 5.5f -> PoseGateResult.Adjust(
                    hintEn = "Look straight ahead into the center",
                    hintBn = "মাঝখানে সরাসরি সোজা তাকান"
                )
                abs(headPitchX) > 9.0f -> PoseGateResult.Adjust(
                    hintEn = "Keep your chin level (don't tilt up or down)",
                    hintBn = "মুখ ওপরে বা নিচে না হেলিয়ে সোজা রাখুন"
                )
                abs(headRollZ) > 8.5f -> PoseGateResult.Adjust(
                    hintEn = "Keep your head upright and level",
                    hintBn = "মাথা সোজা ও সমান্তরাল রাখুন"
                )
                else -> PoseGateResult.Matched
            }
            EnrollmentPoseTarget.SLIGHT_LEFT -> when {
                screenYaw < 5.0f -> PoseGateResult.Adjust(
                    hintEn = if (screenYaw < -2.0f) "Turn the other way — slightly LEFT" else "Turn face slightly LEFT (5°–18°)",
                    hintBn = if (screenYaw < -2.0f) "উল্টো দিক নয় — মুখ সামান্য বামে ঘোরান" else "মুখ আরেকটু বামে ঘোরান"
                )
                screenYaw > 19.5f -> PoseGateResult.Adjust(
                    hintEn = "Turned too far left — ease back slightly",
                    hintBn = "বেশি বামে ঘুরে গেছে — সামান্য মাঝখানে আনুন"
                )
                else -> PoseGateResult.Matched
            }
            EnrollmentPoseTarget.SLIGHT_RIGHT -> when {
                screenYaw > -5.0f -> PoseGateResult.Adjust(
                    hintEn = if (screenYaw > 2.0f) "Turn the other way — slightly RIGHT" else "Turn face slightly RIGHT (5°–18°)",
                    hintBn = if (screenYaw > 2.0f) "উল্টো দিক নয় — মুখ সামান্য ডানে ঘোরান" else "মুখ আরেকটু ডানে ঘোরান"
                )
                screenYaw < -19.5f -> PoseGateResult.Adjust(
                    hintEn = "Turned too far right — ease back slightly",
                    hintBn = "বেশি ডানে ঘুরে গেছে — সামান্য মাঝখানে আনুন"
                )
                else -> PoseGateResult.Matched
            }
        }
    }
}

data class EnrollmentStepPrompt(
    val stepNumber: Int,
    val shortLabelEn: String,
    val shortLabelBn: String,
    val titleEn: String,
    val titleBn: String,
    val poseTarget: EnrollmentPoseTarget
)

val ENROLLMENT_STEP_PROMPTS = listOf(
    EnrollmentStepPrompt(
        stepNumber = 1,
        shortLabelEn = "Front",
        shortLabelBn = "সামনে",
        titleEn = "Look straight into the guide frame",
        titleBn = "ফ্রেমের মাঝখানে সোজা তাকান",
        poseTarget = EnrollmentPoseTarget.STRAIGHT
    ),
    EnrollmentStepPrompt(
        stepNumber = 2,
        shortLabelEn = "Left",
        shortLabelBn = "বামে",
        titleEn = "Turn face slightly left",
        titleBn = "মুখ সামান্য বামে ঘোরান",
        poseTarget = EnrollmentPoseTarget.SLIGHT_LEFT
    ),
    EnrollmentStepPrompt(
        stepNumber = 3,
        shortLabelEn = "Right",
        shortLabelBn = "ডানে",
        titleEn = "Turn face slightly right",
        titleBn = "মুখ সামান্য ডানে ঘোরান",
        poseTarget = EnrollmentPoseTarget.SLIGHT_RIGHT
    ),
    EnrollmentStepPrompt(
        stepNumber = 4,
        shortLabelEn = "Final",
        shortLabelBn = "চূড়ান্ত",
        titleEn = "Look straight — final verification",
        titleBn = "সোজা তাকান — চূড়ান্ত নমুনা",
        poseTarget = EnrollmentPoseTarget.STRAIGHT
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
        QualityIssue.BAD_POSE -> if (isBengali) "মুখ বেশি ঘুরে গেছে — ফ্রেমের মধ্যে রাখুন" else "Head turned too far — keep within frame"
        QualityIssue.LOW_LIGHT -> if (isBengali) "আলো কম — মুখের দিকে আলো বাড়ান" else "Low light — improve facial lighting"
        QualityIssue.OVEREXPOSED -> if (isBengali) "অতিরিক্ত আলো — তীব্র আলো কমান" else "Too bright — reduce direct glare"
        QualityIssue.BLURRY -> if (isBengali) "ছবি ঝাপসা — নড়াচড়া থামান" else "Image blurry — hold steady"
        QualityIssue.OCCLUDED_FACE -> if (isBengali) "মুখ আংশিক ঢাকা — মাস্ক বা কালো চশমা সরান" else "Face covered — remove mask or dark glasses"
    }
}

@Composable
fun EnrollmentSamplePreviewStrip(
    thumbnails: List<Bitmap?>,
    activeSlotIndex: Int?,
    capturing: Boolean,
    retakeEnabled: Boolean,
    language: AppLanguage,
    onRetakeSlot: (Int) -> Unit,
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
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ENROLLMENT_STEP_PROMPTS.forEachIndexed { index, prompt ->
                    val thumb = thumbnails.getOrNull(index)
                    val lockedThumb = if (thumb != null && !thumb.isRecycled) thumb else null
                    val isLocked = lockedThumb != null
                    val isActive = capturing && index == activeSlotIndex
                    val canTapRetake = retakeEnabled && isLocked && !isActive
                    val borderColor = when {
                        isActive -> MaterialTheme.colorScheme.primary
                        isLocked -> statusColors.verified
                        else -> statusColors.border
                    }
                    val labelColor = when {
                        isActive -> MaterialTheme.colorScheme.primary
                        isLocked -> statusColors.verified
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .then(
                                if (canTapRetake) {
                                    Modifier.clickable { onRetakeSlot(index) }
                                } else {
                                    Modifier
                                }
                            )
                            .testTag("enrollment_slot_$index"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (isActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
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
                                if (isActive) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(Color(0x8807101E)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Refresh,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                } else {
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
                                    if (canTapRetake) {
                                        Surface(
                                            color = Color(0xCC0B1322),
                                            shape = RoundedCornerShape(100.dp),
                                            modifier = Modifier
                                                .align(Alignment.BottomCenter)
                                                .padding(bottom = 4.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.Refresh,
                                                    contentDescription = null,
                                                    tint = Color.White,
                                                    modifier = Modifier.size(10.dp)
                                                )
                                                Text(
                                                    text = if (isBengali) "আবার" else "Retake",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = Color.White
                                                )
                                            }
                                        }
                                    }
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

            if (retakeEnabled && thumbnails.any { it != null && !it.isRecycled }) {
                Text(
                    text = if (isBengali) {
                        "যেকোনো থাম্বনেইলে ট্যাপ করে শুধু ওই দিকের ছবি পুনরায় নিতে পারবেন।"
                    } else {
                        "Tap any captured thumbnail to retake that specific angle."
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
fun EnrollmentReticleOverlay(
    filledSlots: List<Boolean>,
    activeSlotIndex: Int?,
    activePoseTarget: EnrollmentPoseTarget?,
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

        val totalSegments = filledSlots.size.coerceAtLeast(1)
        val segmentGapDeg = 12f
        val segmentSweep = (360f / totalSegments) - segmentGapDeg
        val ringStroke = 5.dp.toPx()
        for (index in 0 until totalSegments) {
            val startAngle = -90f + index * (360f / totalSegments) + (segmentGapDeg * 0.5f)
            val color = when {
                index == activeSlotIndex -> activeColor.copy(alpha = pulseAlpha)
                filledSlots[index] -> statusColors.verified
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

        // Directional chevron cue when user needs to turn slightly left or right
        if (activePoseTarget == EnrollmentPoseTarget.SLIGHT_LEFT || activePoseTarget == EnrollmentPoseTarget.SLIGHT_RIGHT) {
            val isLeft = activePoseTarget == EnrollmentPoseTarget.SLIGHT_LEFT
            val cy = ovalTop + ovalHeight * 0.5f
            val tipX = if (isLeft) (ovalLeft - 14.dp.toPx()).coerceAtLeast(12f) else (ovalLeft + ovalWidth + 14.dp.toPx()).coerceAtMost(w - 12f)
            val tailOffset = if (isLeft) 11.dp.toPx() else -11.dp.toPx()
            val arrowHalfH = 14.dp.toPx()
            val path = Path().apply {
                moveTo(tipX + tailOffset, cy - arrowHalfH)
                lineTo(tipX, cy)
                lineTo(tipX + tailOffset, cy + arrowHalfH)
            }
            drawPath(
                path = path,
                color = activeColor.copy(alpha = pulseAlpha),
                style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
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
        QualityIssue.BAD_POSE -> if (isBengali) "ফ্রেমে রাখুন" else "Face Frame"
        QualityIssue.BLURRY -> if (isBengali) "স্থির থাকুন" else "Hold Steady"
        QualityIssue.OCCLUDED_FACE -> if (isBengali) "মুখ ঢেকে আছে" else "Uncover Face"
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
    filledSlots: List<Boolean>,
    activeSlotIndex: Int?,
    isReviewing: Boolean,
    language: AppLanguage,
    modifier: Modifier = Modifier
) {
    val isBengali = language == AppLanguage.BENGALI
    val statusColors = LocalTerminalStatusColors.current
    val totalSamples = filledSlots.size.coerceAtLeast(1)
    val stepText = if (isReviewing) {
        if (isBengali) "সব ${toBengaliDigits(totalSamples.toString())}/${toBengaliDigits(totalSamples.toString())} নমুনা প্রস্তুত"
        else "All $totalSamples/$totalSamples samples ready"
    } else {
        val currentStepNum = (activeSlotIndex ?: filledSlots.count { it }).coerceIn(0, totalSamples - 1) + 1
        if (isBengali) {
            "ধাপ ${toBengaliDigits(currentStepNum.toString())}/${toBengaliDigits(totalSamples.toString())}"
        } else {
            "Step $currentStepNum/$totalSamples"
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .testTag("enrollment_step_indicator"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = stepText,
            style = MaterialTheme.typography.labelLarge,
            color = if (isReviewing) statusColors.verified else MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            filledSlots.forEachIndexed { idx, filled ->
                val current = idx == activeSlotIndex
                val dotColor = when {
                    current -> MaterialTheme.colorScheme.primary
                    filled -> statusColors.verified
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
