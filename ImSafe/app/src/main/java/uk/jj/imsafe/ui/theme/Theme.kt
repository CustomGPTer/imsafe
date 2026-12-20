// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import uk.jj.imsafe.R
import uk.jj.imsafe.data.ThemeChoice

val Inter = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold),
    Font(R.font.inter_extrabold, FontWeight.ExtraBold),
)

/** Colours that carry meaning, kept the same in light and dark so they're never confused. */
@Immutable
data class SafetyColors(
    val alert: Color,
    val onAlert: Color,
    val warn: Color,
    val onWarn: Color,
    val ok: Color,
    val onOk: Color,
    val alertSoft: Color,
    val warnSoft: Color,
    val okSoft: Color,
    val card: Color,
    val cardRaised: Color,
    val hairline: Color,
    val muted: Color,
)

private val DarkSafety = SafetyColors(
    alert = Color(0xFFFF4D4F), onAlert = Color.White,
    warn = Color(0xFFFFB224), onWarn = Color(0xFF1C1300),
    ok = Color(0xFF3DD68C), onOk = Color(0xFF00210F),
    alertSoft = Color(0x29FF4D4F), warnSoft = Color(0x26FFB224), okSoft = Color(0x243DD68C),
    card = Color(0xFF151A21), cardRaised = Color(0xFF1C222B), hairline = Color(0xFF262D37),
    muted = Color(0xFF98A2B3),
)

private val LightSafety = SafetyColors(
    alert = Color(0xFFD92D20), onAlert = Color.White,
    warn = Color(0xFFB54708), onWarn = Color.White,
    ok = Color(0xFF067647), onOk = Color.White,
    alertSoft = Color(0x1AD92D20), warnSoft = Color(0x1AB54708), okSoft = Color(0x1A067647),
    card = Color(0xFFFFFFFF), cardRaised = Color(0xFFF2F4F7), hairline = Color(0xFFE4E7EC),
    muted = Color(0xFF5D6B82),
)

val LocalSafety = staticCompositionLocalOf { DarkSafety }

private val DarkScheme: ColorScheme = darkColorScheme(
    primary = Color(0xFFFF4D4F),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF3A1416),
    onPrimaryContainer = Color(0xFFFFDAD8),
    secondary = Color(0xFFE9EDF2),
    onSecondary = Color(0xFF0B0D11),
    background = Color(0xFF0B0D11),
    onBackground = Color(0xFFF4F6F8),
    surface = Color(0xFF0B0D11),
    onSurface = Color(0xFFF4F6F8),
    surfaceVariant = Color(0xFF151A21),
    onSurfaceVariant = Color(0xFFB4BCC8),
    surfaceContainer = Color(0xFF151A21),
    surfaceContainerHigh = Color(0xFF1C222B),
    surfaceContainerHighest = Color(0xFF232A34),
    surfaceContainerLow = Color(0xFF11151B),
    outline = Color(0xFF3A4350),
    outlineVariant = Color(0xFF262D37),
    error = Color(0xFFFF6B6B),
)

private val LightScheme: ColorScheme = lightColorScheme(
    primary = Color(0xFFD92D20),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFEE4E2),
    onPrimaryContainer = Color(0xFF55160C),
    secondary = Color(0xFF101828),
    onSecondary = Color.White,
    background = Color(0xFFF7F8FA),
    onBackground = Color(0xFF101828),
    surface = Color(0xFFF7F8FA),
    onSurface = Color(0xFF101828),
    surfaceVariant = Color(0xFFFFFFFF),
    onSurfaceVariant = Color(0xFF475467),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFF2F4F7),
    surfaceContainerHighest = Color(0xFFEAECF0),
    surfaceContainerLow = Color(0xFFFFFFFF),
    outline = Color(0xFFD0D5DD),
    outlineVariant = Color(0xFFE4E7EC),
)

private fun t(size: Int, weight: FontWeight, line: Int, spacing: Double = 0.0) = TextStyle(
    fontFamily = Inter, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp, letterSpacing = spacing.sp,
)

private val AppTypography = Typography(
    displayLarge = t(44, FontWeight.ExtraBold, 50, -1.0),
    displayMedium = t(36, FontWeight.ExtraBold, 42, -0.8),
    displaySmall = t(30, FontWeight.Bold, 36, -0.6),
    headlineLarge = t(28, FontWeight.Bold, 34, -0.5),
    headlineMedium = t(24, FontWeight.Bold, 30, -0.4),
    headlineSmall = t(21, FontWeight.SemiBold, 27, -0.3),
    titleLarge = t(19, FontWeight.SemiBold, 25, -0.2),
    titleMedium = t(16, FontWeight.SemiBold, 22, -0.1),
    titleSmall = t(14, FontWeight.SemiBold, 20),
    bodyLarge = t(16, FontWeight.Normal, 24),
    bodyMedium = t(14, FontWeight.Normal, 21),
    bodySmall = t(13, FontWeight.Normal, 19),
    labelLarge = t(15, FontWeight.SemiBold, 20),
    labelMedium = t(13, FontWeight.Medium, 18),
    labelSmall = t(11, FontWeight.SemiBold, 15, 0.4),
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun isDark(choice: ThemeChoice): Boolean = when (choice) {
    ThemeChoice.DARK -> true
    ThemeChoice.LIGHT -> false
    ThemeChoice.SYSTEM -> isSystemInDarkTheme()
}

@Composable
fun ImSafeTheme(choice: ThemeChoice, content: @Composable () -> Unit) {
    val dark = isDark(choice)
    CompositionLocalProvider(LocalSafety provides if (dark) DarkSafety else LightSafety) {
        val scheme = if (dark) DarkScheme else LightScheme
        MaterialTheme(colorScheme = scheme, typography = AppTypography, shapes = AppShapes) {
            // Text outside a Scaffold or Surface would otherwise default to black, unreadable on the dark theme.
            CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides scheme.onBackground, content = content)
        }
    }
}

object Safety {
    val colors: SafetyColors @Composable get() = LocalSafety.current
}
