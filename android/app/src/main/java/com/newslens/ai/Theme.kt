package com.newslens.ai

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** The same identity as the web page: paper, deep green ink, one amber accent. */
object Palette {
    val Paper = Color(0xFFF7F3EA)
    val Panel = Color(0xFFFFFDF8)
    val Ink = Color(0xFF14231F)
    val Muted = Color(0xFF5D6B64)
    val Line = Color(0xFFDED7C8)
    val Green = Color(0xFF123B33)
    val Green2 = Color(0xFF1C5A4D)
    val Amber = Color(0xFFB87517)
    val AmberBg = Color(0xFFFBF0DC)
    val Red = Color(0xFFA3342A)
    val RedBg = Color(0xFFFBEAE6)
    val Ok = Color(0xFF1F6448)
    val OkBg = Color(0xFFE8F1EA)
}

private val colors = lightColorScheme(
    primary = Palette.Green,
    onPrimary = Color(0xFFFFFDF8),
    secondary = Palette.Amber,
    background = Palette.Paper,
    onBackground = Palette.Ink,
    surface = Palette.Panel,
    onSurface = Palette.Ink,
    surfaceVariant = Color(0xFFF1ECE0),
    onSurfaceVariant = Palette.Muted,
    outline = Palette.Line,
    error = Palette.Red,
)

private val type = Typography(
    headlineLarge = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 27.sp,
        lineHeight = 34.sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 27.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 16.sp,
        lineHeight = 24.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 14.sp,
        lineHeight = 21.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 11.sp,
        letterSpacing = 1.sp,
    ),
)

@Composable
fun NewsLensTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, typography = type, content = content)
}
