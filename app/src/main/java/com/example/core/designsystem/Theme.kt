package com.example.core.designsystem

import android.app.Activity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.example.core.localization.AppLanguage
import com.example.core.localization.LocalAppLanguage
import com.example.core.localization.LocalAppStrings
import com.example.core.localization.stringsFor

@Immutable
data class TerminalStatusColors(
    val verified: Color = VerifiedEmerald,
    val verifiedContainer: Color = VerifiedEmeraldContainer,
    val verifiedOnContainer: Color = VerifiedEmeraldLight,
    val warning: Color = AlertAmber,
    val warningContainer: Color = AlertAmberContainer,
    val warningOnContainer: Color = AlertAmberLight,
    val danger: Color = DangerCrimson,
    val dangerContainer: Color = DangerCrimsonContainer,
    val dangerOnContainer: Color = DangerCrimsonLight,
    val info: Color = InfoSky,
    val infoContainer: Color = InfoSkyContainer,
    val border: Color = TerminalBorder,
    val borderSubtle: Color = TerminalBorderSubtle
)

private val DarkStatusColors = TerminalStatusColors()

private val LightStatusColors = TerminalStatusColors(
    verified = VerifiedGreenLight,
    verifiedContainer = VerifiedGreenLightContainer,
    verifiedOnContainer = VerifiedGreenLightOnContainer,
    warning = AlertAmberLightMode,
    warningContainer = AlertAmberLightContainer,
    warningOnContainer = AlertAmberLightOnContainer,
    danger = DangerRedLightMode,
    dangerContainer = DangerRedLightContainer,
    dangerOnContainer = DangerRedLightOnContainer,
    info = InfoBlueLightMode,
    infoContainer = InfoBlueLightContainer,
    border = AdminBorder,
    borderSubtle = AdminBorderSubtle
)

val LocalTerminalStatusColors = staticCompositionLocalOf { DarkStatusColors }

private val AttendGateDarkColorScheme = darkColorScheme(
    primary = BrandSteelDark,
    onPrimary = TerminalVoid,
    primaryContainer = BrandSteelDarkContainer,
    onPrimaryContainer = BrandSteelDarkLight,
    secondary = VerifiedEmerald,
    onSecondary = TerminalVoid,
    secondaryContainer = VerifiedEmeraldContainer,
    onSecondaryContainer = VerifiedEmeraldLight,
    tertiary = AlertAmber,
    onTertiary = TerminalVoid,
    tertiaryContainer = AlertAmberContainer,
    onTertiaryContainer = AlertAmberLight,
    error = DangerCrimson,
    onError = Color.White,
    errorContainer = DangerCrimsonContainer,
    onErrorContainer = DangerCrimsonLight,
    background = TerminalVoid,
    onBackground = TerminalTextPrimary,
    surface = TerminalSurface,
    onSurface = TerminalTextPrimary,
    surfaceVariant = TerminalSurfaceElevated,
    onSurfaceVariant = TerminalTextSecondary,
    surfaceContainerLowest = TerminalVoid,
    surfaceContainerLow = TerminalSurface,
    surfaceContainer = TerminalSurfaceElevated,
    surfaceContainerHigh = TerminalSurfaceHigh,
    surfaceContainerHighest = TerminalSurfaceHighest,
    outline = TerminalBorder,
    outlineVariant = TerminalBorderSubtle
)

private val AttendGateLightColorScheme = lightColorScheme(
    primary = BrandSteelLight,
    onPrimary = Color.White,
    primaryContainer = BrandSteelLightContainer,
    onPrimaryContainer = BrandSteelLightOnContainer,
    secondary = VerifiedGreenLight,
    onSecondary = Color.White,
    secondaryContainer = VerifiedGreenLightContainer,
    onSecondaryContainer = VerifiedGreenLightOnContainer,
    tertiary = AlertAmberLightMode,
    onTertiary = Color.White,
    tertiaryContainer = AlertAmberLightContainer,
    onTertiaryContainer = AlertAmberLightOnContainer,
    error = DangerRedLightMode,
    onError = Color.White,
    errorContainer = DangerRedLightContainer,
    onErrorContainer = DangerRedLightOnContainer,
    background = AdminCanvas,
    onBackground = AdminTextPrimary,
    surface = AdminSurface,
    onSurface = AdminTextPrimary,
    surfaceVariant = AdminSurfaceContainer,
    onSurfaceVariant = AdminTextSecondary,
    surfaceContainerLowest = AdminSurface,
    surfaceContainerLow = AdminSurfaceLow,
    surfaceContainer = AdminSurfaceContainer,
    surfaceContainerHigh = AdminSurfaceHigh,
    surfaceContainerHighest = AdminSurfaceHighest,
    outline = AdminBorder,
    outlineVariant = AdminBorderSubtle
)

private val AttendGateShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(6.dp),
    medium = RoundedCornerShape(10.dp),
    large = RoundedCornerShape(12.dp),
    extraLarge = RoundedCornerShape(16.dp)
)

@Composable
fun AttendGateTheme(
    language: AppLanguage = AppLanguage.ENGLISH,
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val isBengali = language == AppLanguage.BENGALI
    val colorScheme = if (darkTheme) AttendGateDarkColorScheme else AttendGateLightColorScheme
    val statusColors = if (darkTheme) DarkStatusColors else LightStatusColors

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    CompositionLocalProvider(
        LocalTerminalStatusColors provides statusColors,
        LocalAppLanguage provides language,
        LocalAppStrings provides stringsFor(language)
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = buildTerminalTypography(isBengali),
            shapes = AttendGateShapes,
            content = content
        )
    }
}
