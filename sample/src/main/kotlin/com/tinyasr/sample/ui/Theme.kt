package com.tinyasr.sample.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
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

// Neo-minimal palette inspired by Claude/Anthropic: warm paper, ink and a single terracotta accent.
private val LightColors = lightColorScheme(
    primary = Color(0xFFC6613F),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFF3E4DA),
    onPrimaryContainer = Color(0xFF3E1C0D),
    secondary = Color(0xFF7B6A5B),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFEFE8DE),
    onSecondaryContainer = Color(0xFF2C231A),
    tertiary = Color(0xFF5E6B4F),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFE6EBDD),
    onTertiaryContainer = Color(0xFF1D2715),
    background = Color(0xFFF7F4ED),
    onBackground = Color(0xFF1F1E1C),
    surface = Color(0xFFF7F4ED),
    onSurface = Color(0xFF1F1E1C),
    surfaceVariant = Color(0xFFEFE9DF),
    onSurfaceVariant = Color(0xFF6D665C),
    surfaceContainerLowest = Color(0xFFFCFAF6),
    surfaceContainerLow = Color(0xFFF2EDE4),
    surfaceContainer = Color(0xFFEDE7DC),
    surfaceContainerHigh = Color(0xFFE7E0D4),
    surfaceContainerHighest = Color(0xFFDFD7C9),
    outline = Color(0xFFD7CEC0),
    outlineVariant = Color(0xFFE6DED3),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF8E3DF),
    onErrorContainer = Color(0xFF4A0F0A),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFE39A7B),
    onPrimary = Color(0xFF33170B),
    primaryContainer = Color(0xFF3C281F),
    onPrimaryContainer = Color(0xFFF8DDD0),
    secondary = Color(0xFFD2C4B7),
    onSecondary = Color(0xFF2E251D),
    secondaryContainer = Color(0xFF2A2621),
    onSecondaryContainer = Color(0xFFE8E0D6),
    tertiary = Color(0xFFB8C6A8),
    onTertiary = Color(0xFF1E2B15),
    tertiaryContainer = Color(0xFF313F26),
    onTertiaryContainer = Color(0xFFDCE8D0),
    background = Color(0xFF151412),
    onBackground = Color(0xFFF2EDE5),
    surface = Color(0xFF151412),
    onSurface = Color(0xFFF2EDE5),
    surfaceVariant = Color(0xFF211F1C),
    onSurfaceVariant = Color(0xFFB8B0A4),
    surfaceContainerLowest = Color(0xFF100F0E),
    surfaceContainerLow = Color(0xFF1B1A17),
    surfaceContainer = Color(0xFF201E1B),
    surfaceContainerHigh = Color(0xFF282521),
    surfaceContainerHighest = Color(0xFF312D28),
    outline = Color(0xFF423D36),
    outlineVariant = Color(0xFF2E2B26),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF4A1A15),
    onErrorContainer = Color(0xFFF9DEDC),
)

val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(10.dp),
    large = RoundedCornerShape(14.dp),
    extraLarge = RoundedCornerShape(18.dp),
)

private val AppTypography = Typography(
    displayLarge = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Medium, fontSize = 36.sp, lineHeight = 42.sp, letterSpacing = (-0.5).sp),
    headlineLarge = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Medium, fontSize = 25.sp, lineHeight = 32.sp),
    titleLarge = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Medium, fontSize = 19.sp, lineHeight = 25.sp),
    titleMedium = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 21.sp),
    bodyLarge = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Normal, fontSize = 14.5.sp, lineHeight = 21.sp),
    bodyMedium = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.5.sp),
    bodySmall = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = 0.2.sp),
    labelMedium = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.3.sp),
    labelSmall = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Medium, fontSize = 10.5.sp, lineHeight = 14.sp, letterSpacing = 0.7.sp),
)

val LocalDarkTheme = staticCompositionLocalOf { false }

/** Custom neo-minimal theme: warm paper, ink and terracotta; Material components are only used as primitives. */
@Composable
fun TinyAsrTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalDarkTheme provides darkTheme) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            shapes = AppShapes,
            typography = AppTypography,
            content = content,
        )
    }
}
