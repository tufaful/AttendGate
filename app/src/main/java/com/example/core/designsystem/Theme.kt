package com.example.core.designsystem

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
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

val LocalTerminalStatusColors = staticCompositionLocalOf { TerminalStatusColors() }

private val AttendGateDarkColorScheme = darkColorScheme(
    primary = BiometricCyan,
    onPrimary = TerminalVoid,
    primaryContainer = BiometricCyanContainer,
    onPrimaryContainer = BiometricCyanLight,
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
    surfaceContainerHighest = Color(0xFF223656),
    outline = TerminalBorder,
    outlineVariant = TerminalBorderSubtle
)

private val AttendGateShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun AttendGateTheme(
    language: AppLanguage = AppLanguage.ENGLISH,
    content: @Composable () -> Unit
) {
    val isBengali = language == AppLanguage.BENGALI
    CompositionLocalProvider(
        LocalTerminalStatusColors provides TerminalStatusColors(),
        LocalAppLanguage provides language,
        LocalAppStrings provides stringsFor(language)
    ) {
        MaterialTheme(
            colorScheme = AttendGateDarkColorScheme,
            typography = buildTerminalTypography(isBengali),
            shapes = AttendGateShapes,
            content = content
        )
    }
}
