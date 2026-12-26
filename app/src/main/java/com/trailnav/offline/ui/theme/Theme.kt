package com.trailnav.offline.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val TrailBlack = Color(0xFF070A0D)
val TrailSurface = Color(0xFF10161D)
val TrailSurfaceElevated = Color(0xFF1A232E)
val TrailBorder = Color(0xFF2D3B4B)
val TrailAmber = Color(0xFFFFB300)
val TrailLime = Color(0xFF76FF03)
val TrailCyan = Color(0xFF00E5FF)
val TrailRed = Color(0xFFFF3D00)
val TrailTextPrimary = Color(0xFFF5F8FA)
val TrailTextSecondary = Color(0xFFA7B7C7)

private val TrailDarkColorScheme = darkColorScheme(
    primary = TrailAmber,
    onPrimary = TrailBlack,
    secondary = TrailLime,
    onSecondary = TrailBlack,
    tertiary = TrailCyan,
    onTertiary = TrailBlack,
    background = TrailBlack,
    onBackground = TrailTextPrimary,
    surface = TrailSurface,
    onSurface = TrailTextPrimary,
    surfaceVariant = TrailSurfaceElevated,
    onSurfaceVariant = TrailTextSecondary,
    error = TrailRed,
    onError = Color.White,
    outline = TrailBorder
)

private val TrailTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        fontSize = 30.sp,
        lineHeight = 34.sp
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 26.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 10.sp,
        lineHeight = 14.sp
    )
)

@Composable
fun TrailNavTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = TrailDarkColorScheme,
        typography = TrailTypography,
        content = content
    )
}
