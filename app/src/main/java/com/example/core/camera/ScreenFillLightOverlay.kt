package com.example.core.camera

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val WarmFillWhite = Color(0xFFFFFCF5)
private val SoftInnerHalo = Color(0xFFFFF7E6)
private val AccentRimTint = Color(0x66FFE2A8)

/**
 * Full-perimeter soft ring-light overlay for low-light front camera capture.
 * Uses a thick, even warm-white outer frame with a rounded inner cutout and soft feather glow
 * so it illuminates the user's face effectively while harmonizing with the rounded terminal UI.
 * Temporarily boosts window brightness while active and restores it on dispose.
 */
@Composable
fun ScreenFillLightOverlay(
    active: Boolean,
    modifier: Modifier = Modifier,
    outerCornerRadius: Dp = 0.dp,
    innerCornerRadius: Dp = 32.dp,
    minThickness: Dp = 28.dp,
    maxThickness: Dp = 44.dp,
    thicknessFraction: Float = 0.09f
) {
    val context = LocalContext.current

    DisposableEffect(active, context) {
        val window = if (active) context.findActivity()?.window else null
        val previousBrightness = window?.attributes?.screenBrightness
        if (window != null) {
            runCatching {
                val attrs = window.attributes
                attrs.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL
                window.attributes = attrs
            }
        }
        onDispose {
            if (window != null && previousBrightness != null) {
                runCatching {
                    val attrs = window.attributes
                    attrs.screenBrightness = previousBrightness
                    window.attributes = attrs
                }
            }
        }
    }

    AnimatedVisibility(
        visible = active,
        enter = fadeIn(animationSpec = tween(220)),
        exit = fadeOut(animationSpec = tween(180)),
        modifier = modifier.fillMaxSize()
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .testTag("screen_fill_light_overlay")
        ) {
            val minSide = if (maxWidth < maxHeight) maxWidth else maxHeight
            val ringThickness = (minSide * thicknessFraction).coerceIn(minThickness, maxThickness)

            Canvas(modifier = Modifier.fillMaxSize()) {
                val tPx = ringThickness.toPx().coerceAtMost(size.minDimension * 0.24f)
                val outerR = outerCornerRadius.toPx().coerceAtLeast(0f)
                val innerR = innerCornerRadius.toPx().coerceAtLeast(0f)
                val innerLeft = tPx
                val innerTop = tPx
                val innerRight = (size.width - tPx).coerceAtLeast(innerLeft + 1f)
                val innerBottom = (size.height - tPx).coerceAtLeast(innerTop + 1f)
                val innerW = innerRight - innerLeft
                val innerH = innerBottom - innerTop

                // Soft multi-band feather glow pouring inward onto the face area
                val glowLayers = listOf(
                    22.dp.toPx() to 0.14f,
                    12.dp.toPx() to 0.24f,
                    5.dp.toPx() to 0.36f
                )
                glowLayers.forEach { (spread, alpha) ->
                    val half = spread / 2f
                    val glowRadius = (innerR - half * 0.3f).coerceAtLeast(4f)
                    drawRoundRect(
                        color = SoftInnerHalo.copy(alpha = alpha),
                        topLeft = Offset(innerLeft + half, innerTop + half),
                        size = Size((innerW - spread).coerceAtLeast(1f), (innerH - spread).coerceAtLeast(1f)),
                        cornerRadius = CornerRadius(glowRadius, glowRadius),
                        style = Stroke(width = spread)
                    )
                }

                // Thick, even luminous outer ring with rounded inner cutout
                val framePath = Path().apply {
                    fillType = PathFillType.EvenOdd
                    addRoundRect(
                        RoundRect(
                            rect = Rect(0f, 0f, size.width, size.height),
                            cornerRadius = CornerRadius(outerR, outerR)
                        )
                    )
                    addRoundRect(
                        RoundRect(
                            rect = Rect(innerLeft, innerTop, innerRight, innerBottom),
                            cornerRadius = CornerRadius(innerR, innerR)
                        )
                    )
                }
                drawPath(path = framePath, color = WarmFillWhite.copy(alpha = 0.96f))

                // Subtle warm-amber inner rim harmonizing with the active light-boost button
                drawRoundRect(
                    color = AccentRimTint,
                    topLeft = Offset(innerLeft, innerTop),
                    size = Size(innerW, innerH),
                    cornerRadius = CornerRadius(innerR, innerR),
                    style = Stroke(width = 1.5.dp.toPx())
                )
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
