package com.tinyasr.sample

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

val Vazirmatn = FontFamily(
    Font(R.font.vazirmatn_regular, FontWeight.Normal),
    Font(R.font.vazirmatn_medium, FontWeight.Medium),
    Font(R.font.vazirmatn_medium, FontWeight.SemiBold),
    Font(R.font.vazirmatn_medium, FontWeight.Bold),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF2F5D50),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD7EFE6),
    onPrimaryContainer = Color(0xFF0E2E26),
    secondary = Color(0xFF6C6258),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFF2E8DD),
    onSecondaryContainer = Color(0xFF2B2118),
    tertiary = Color(0xFF3E6478),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFD3EAF5),
    onTertiaryContainer = Color(0xFF0F2B38),
    background = Color(0xFFFAF9F6),
    onBackground = Color(0xFF1C1B1A),
    surface = Color(0xFFFAF9F6),
    onSurface = Color(0xFF1C1B1A),
    surfaceVariant = Color(0xFFF1EFEA),
    onSurfaceVariant = Color(0xFF6B6763),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF5F3EF),
    surfaceContainer = Color(0xFFFEFDFB),
    surfaceContainerHigh = Color(0xFFECE9E3),
    surfaceContainerHighest = Color(0xFFE5E2DB),
    outline = Color(0xFFD8D4CD),
    outlineVariant = Color(0xFFE4E1DB),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF9AD6C3),
    onPrimary = Color(0xFF0B2B23),
    primaryContainer = Color(0xFF234139),
    onPrimaryContainer = Color(0xFFC9E8DD),
    secondary = Color(0xFFD5C6B8),
    onSecondary = Color(0xFF362A1F),
    secondaryContainer = Color(0xFF2B2622),
    onSecondaryContainer = Color(0xFFE8DFD5),
    tertiary = Color(0xFFA8CEE0),
    onTertiary = Color(0xFF0D2C3B),
    tertiaryContainer = Color(0xFF253E4B),
    onTertiaryContainer = Color(0xFFD3EAF5),
    background = Color(0xFF111210),
    onBackground = Color(0xFFF2F0EC),
    surface = Color(0xFF111210),
    onSurface = Color(0xFFF2F0EC),
    surfaceVariant = Color(0xFF242422),
    onSurfaceVariant = Color(0xFFB8B4AE),
    surfaceContainerLowest = Color(0xFF0C0D0B),
    surfaceContainerLow = Color(0xFF161715),
    surfaceContainer = Color(0xFF1C1D1B),
    surfaceContainerHigh = Color(0xFF252623),
    surfaceContainerHighest = Color(0xFF2E2F2C),
    outline = Color(0xFF3B3A36),
    outlineVariant = Color(0xFF2C2B29),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF8C1D18),
    onErrorContainer = Color(0xFFF9DEDC),
)

/** Expressive Material 3 shape scale: generous rounded corners with a pill-like large size. */
val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(12.dp),
    small = RoundedCornerShape(16.dp),
    medium = RoundedCornerShape(24.dp),
    large = RoundedCornerShape(32.dp),
    extraLarge = RoundedCornerShape(40.dp),
)

private val AppTypography = Typography(
    displayLarge = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Medium, fontSize = 44.sp, lineHeight = 52.sp, letterSpacing = (-0.6).sp),
    headlineLarge = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Medium, fontSize = 30.sp, lineHeight = 38.sp),
    titleLarge = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Medium, fontSize = 22.sp, lineHeight = 30.sp),
    titleMedium = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Medium, fontSize = 17.sp, lineHeight = 24.sp),
    bodyLarge = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 19.sp),
    labelLarge = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.2.sp),
    labelMedium = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = 0.2.sp),
    labelSmall = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.5.sp),
)

val LocalDarkTheme = staticCompositionLocalOf { false }

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TinyAsrTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalDarkTheme provides darkTheme) {
        MaterialExpressiveTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            motionScheme = MotionScheme.expressive(),
            shapes = AppShapes,
            typography = AppTypography,
            content = content,
        )
    }
}
