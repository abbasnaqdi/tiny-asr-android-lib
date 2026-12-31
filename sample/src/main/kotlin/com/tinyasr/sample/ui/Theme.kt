package com.tinyasr.sample.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tinyasr.sample.R

val Vazirmatn = FontFamily(
    Font(R.font.vazirmatn_regular, FontWeight.Normal),
    Font(R.font.vazirmatn_medium, FontWeight.Medium),
    Font(R.font.vazirmatn_medium, FontWeight.SemiBold),
    Font(R.font.vazirmatn_medium, FontWeight.Bold),
)

// Warm, Claude-inspired palette: cream paper, ink text and terracotta accents.
private val LightColors = lightColorScheme(
    primary = Color(0xFFC6613F),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFF7E3D9),
    onPrimaryContainer = Color(0xFF43200F),
    secondary = Color(0xFF7B6A5C),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFEFE6DA),
    onSecondaryContainer = Color(0xFF2C231B),
    tertiary = Color(0xFF5E6B4F),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFE4EAD9),
    onTertiaryContainer = Color(0xFF1D2715),
    background = Color(0xFFFAF7F2),
    onBackground = Color(0xFF1F1D1A),
    surface = Color(0xFFFAF7F2),
    onSurface = Color(0xFF1F1D1A),
    surfaceVariant = Color(0xFFF0EAE0),
    onSurfaceVariant = Color(0xFF6E665C),
    surfaceContainerLowest = Color(0xFFFFFDF9),
    surfaceContainerLow = Color(0xFFF5F0E7),
    surfaceContainer = Color(0xFFF0EAE0),
    surfaceContainerHigh = Color(0xFFE9E1D5),
    surfaceContainerHighest = Color(0xFFE1D8CA),
    outline = Color(0xFFD6CCBE),
    outlineVariant = Color(0xFFE5DDD2),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFE59A7B),
    onPrimary = Color(0xFF3D1B0D),
    primaryContainer = Color(0xFF4B2A1D),
    onPrimaryContainer = Color(0xFFF8DCCF),
    secondary = Color(0xFFD4C5B7),
    onSecondary = Color(0xFF372B21),
    secondaryContainer = Color(0xFF2E2924),
    onSecondaryContainer = Color(0xFFE9E0D6),
    tertiary = Color(0xFFB7C6A6),
    onTertiary = Color(0xFF233018),
    tertiaryContainer = Color(0xFF39482C),
    onTertiaryContainer = Color(0xFFDDE9CF),
    background = Color(0xFF171614),
    onBackground = Color(0xFFF3EEE6),
    surface = Color(0xFF171614),
    onSurface = Color(0xFFF3EEE6),
    surfaceVariant = Color(0xFF24221F),
    onSurfaceVariant = Color(0xFFBBB2A6),
    surfaceContainerLowest = Color(0xFF11100F),
    surfaceContainerLow = Color(0xFF1E1C19),
    surfaceContainer = Color(0xFF23211E),
    surfaceContainerHigh = Color(0xFF2C2925),
    surfaceContainerHighest = Color(0xFF36322D),
    outline = Color(0xFF4B453E),
    outlineVariant = Color(0xFF37332D),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF8C1D18),
    onErrorContainer = Color(0xFFF9DEDC),
)

/** Refined expressive shape scale: present but not overly round. */
val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(7.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(26.dp),
)

private val AppTypography = Typography(
    displayLarge = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Medium, fontSize = 38.sp, lineHeight = 44.sp, letterSpacing = (-0.5).sp),
    headlineLarge = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Medium, fontSize = 26.sp, lineHeight = 34.sp),
    titleLarge = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Medium, fontSize = 20.sp, lineHeight = 27.sp),
    titleMedium = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 22.sp),
    bodyLarge = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Normal, fontSize = 13.5.sp, lineHeight = 19.sp),
    bodySmall = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Normal, fontSize = 12.5.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Medium, fontSize = 13.5.sp, lineHeight = 19.sp, letterSpacing = 0.2.sp),
    labelMedium = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Medium, fontSize = 12.5.sp, lineHeight = 17.sp, letterSpacing = 0.2.sp),
    labelSmall = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Medium, fontSize = 11.5.sp, lineHeight = 15.sp, letterSpacing = 0.4.sp),
)

val LocalDarkTheme = staticCompositionLocalOf { false }

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TinyAsrTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalDarkTheme provides darkTheme) {
        MaterialExpressiveTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            // Standard motion keeps interactions snappy; the expressive components/shapes are still used.
            motionScheme = MotionScheme.standard(),
            shapes = AppShapes,
            typography = AppTypography,
            content = content,
        )
    }
}
