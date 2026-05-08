package com.sparkdecision.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Custom Material 3 fallback palette for devices that can't use Material You (SDK < 31).
 * Picked for outdoor readability — high contrast on white, deep neutrals in dark mode.
 */
private val Light = lightColorScheme(
    primary = Color(0xFF0B6A3A),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCFF6DA),
    onPrimaryContainer = Color(0xFF062A17),

    secondary = Color(0xFF1F5BBF),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDDE6FB),
    onSecondaryContainer = Color(0xFF0B244F),

    tertiary = Color(0xFFB45309),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFE4B8),
    onTertiaryContainer = Color(0xFF3A1E00),

    error = Color(0xFFB42318),
    onError = Color.White,
    errorContainer = Color(0xFFFEE4E2),
    onErrorContainer = Color(0xFF3A0A04),

    background = Color(0xFFF7F8FA),
    onBackground = Color(0xFF0B1220),
    surface = Color.White,
    onSurface = Color(0xFF0B1220),
    surfaceVariant = Color(0xFFEEF1F4),
    onSurfaceVariant = Color(0xFF455065),
    outline = Color(0xFFD0D5DD),
    outlineVariant = Color(0xFFE5E8EE),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF7CD9A1),
    onPrimary = Color(0xFF003918),
    primaryContainer = Color(0xFF0E5230),
    onPrimaryContainer = Color(0xFFCFF6DA),

    secondary = Color(0xFFB6CCFF),
    onSecondary = Color(0xFF062555),
    secondaryContainer = Color(0xFF143A85),
    onSecondaryContainer = Color(0xFFE0E9FF),

    tertiary = Color(0xFFFFB871),
    onTertiary = Color(0xFF402100),
    tertiaryContainer = Color(0xFF6B3A00),
    onTertiaryContainer = Color(0xFFFFE4C2),

    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),

    background = Color(0xFF0B0F19),
    onBackground = Color(0xFFE8ECF2),
    surface = Color(0xFF121826),
    onSurface = Color(0xFFE8ECF2),
    surfaceVariant = Color(0xFF1E2535),
    onSurfaceVariant = Color(0xFFC1C8D6),
    outline = Color(0xFF3D4759),
    outlineVariant = Color(0xFF2A3142),
)

private val AppTypography = Typography(
    displayMedium = TextStyle(fontSize = 36.sp, fontWeight = FontWeight.Bold),
    headlineLarge = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.Bold),
    headlineMedium = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp),
    bodyMedium = TextStyle(fontSize = 14.sp),
    labelLarge = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
)

/**
 * Semantic colors layered on top of Material 3 — used for the decision pill so its meaning is
 * obvious at a glance. Picked to contrast cleanly on both light and dark surfaces.
 */
data class DecisionColors(
    val acceptBg: Color,
    val onAccept: Color,
    val maybeBg: Color,
    val onMaybe: Color,
    val rejectBg: Color,
    val onReject: Color,
    val reviewBg: Color,
    val onReview: Color,
    val bestAccent: Color,
)

val LightDecision = DecisionColors(
    acceptBg = Color(0xFFCFF6DA),
    onAccept = Color(0xFF053D1E),
    maybeBg = Color(0xFFFEF3C7),
    onMaybe = Color(0xFF6E3A00),
    rejectBg = Color(0xFFFEE4E2),
    onReject = Color(0xFF7A1306),
    reviewBg = Color(0xFFE5E7EB),
    onReview = Color(0xFF374151),
    bestAccent = Color(0xFF0B6A3A),
)

val DarkDecision = DecisionColors(
    acceptBg = Color(0xFF0E5230),
    onAccept = Color(0xFFB6F0CA),
    maybeBg = Color(0xFF6B3A00),
    onMaybe = Color(0xFFFFD691),
    rejectBg = Color(0xFF7A1306),
    onReject = Color(0xFFFFC8C2),
    reviewBg = Color(0xFF2A3142),
    onReview = Color(0xFFD1D5DB),
    bestAccent = Color(0xFF7CD9A1),
)

@Composable
fun decisionColors(): DecisionColors =
    if (isSystemInDarkTheme()) DarkDecision else LightDecision

@Composable
fun SparkDecisionTheme(
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val dark = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val scheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> Dark
        else -> Light
    }
    MaterialTheme(colorScheme = scheme, typography = AppTypography, content = content)
}
