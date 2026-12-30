package com.tinyasr.sample

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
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
    primaryContainer = Color(0xFFDCEAE4),
    onPrimaryContainer = Color(0xFF17352D),
    secondary = Color(0xFF6B6763),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFEFECE6),
    onSecondaryContainer = Color(0xFF2B2926),
    background = Color(0xFFFAF9F6),
    onBackground = Color(0xFF1C1B1A),
    surface = Color(0xFFFAF9F6),
    onSurface = Color(0xFF1C1B1A),
    surfaceVariant = Color(0xFFF1EFEA),
    onSurfaceVariant = Color(0xFF6B6763),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF4F2EE),
    surfaceContainerHigh = Color(0xFFEBE8E2),
    outline = Color(0xFFE4E1DB),
    outlineVariant = Color(0xFFD8D4CD),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF8FC7B6),
    onPrimary = Color(0xFF0B2B23),
    primaryContainer = Color(0xFF24413A),
    onPrimaryContainer = Color(0xFFC9E8DD),
    secondary = Color(0xFFA9A5A0),
    onSecondary = Color(0xFF1B1B1A),
    secondaryContainer = Color(0xFF242422),
    onSecondaryContainer = Color(0xFFE5E1DB),
    background = Color(0xFF121211),
    onBackground = Color(0xFFF2F0EC),
    surface = Color(0xFF121211),
    onSurface = Color(0xFFF2F0EC),
    surfaceVariant = Color(0xFF242422),
    onSurfaceVariant = Color(0xFFA9A5A0),
    surfaceContainer = Color(0xFF1B1B1A),
    surfaceContainerLow = Color(0xFF181817),
    surfaceContainerHigh = Color(0xFF262523),
    outline = Color(0xFF2C2B29),
    outlineVariant = Color(0xFF383633),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF8C1D18),
    onErrorContainer = Color(0xFFF9DEDC),
)

private val AppTypography = Typography(
    displayLarge = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Medium, fontSize = 40.sp, lineHeight = 48.sp, letterSpacing = (-0.5).sp),
    headlineLarge = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Medium, fontSize = 28.sp, lineHeight = 36.sp),
    titleLarge = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Medium, fontSize = 20.sp, lineHeight = 28.sp),
    titleMedium = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Medium, fontSize = 17.sp, lineHeight = 24.sp),
    bodyLarge = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.2.sp),
    labelMedium = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = 0.2.sp),
    labelSmall = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.6.sp),
)

@Composable
fun TinyAsrTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = AppTypography,
        content = content,
    )
}
