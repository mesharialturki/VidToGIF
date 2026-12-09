package com.videoeditor.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** The app's dark-blue palette. */
object AppColors {
    val Background = Color(0xFF050B1E)
    val Surface = Color(0xFF0C1734)
    val SurfaceHigh = Color(0xFF132249)
    val Line = Color(0xFF203569)
    val Text = Color(0xFFEEF3FF)
    val TextDim = Color(0xFF93A3C8)
    val Accent = Color(0xFF38BDF8)
    val Blue = Color(0xFF3B82F6)
    val Indigo = Color(0xFF6366F1)
    val Danger = Color(0xFFFF8FA3)
    val Recording = Color(0xFFFF4D6D)

    // Timeline track colours
    val TextTrack = Color(0xFF8B5CF6)
    val StickerTrack = Color(0xFFF59E0B)
    val OverlayTrack = Color(0xFF10B981)
    val MusicTrack = Color(0xFF06B6D4)
    val VoiceTrack = Color(0xFFEC4899)

    val Gradient = Brush.linearGradient(listOf(Color(0xFF22D3EE), Blue, Indigo))
    val PageGlow = Brush.verticalGradient(listOf(Color(0xFF0F2A6B), Color(0xFF081638), Background))
}

private val colorScheme = darkColorScheme(
    primary = AppColors.Blue,
    onPrimary = Color.White,
    secondary = AppColors.Accent,
    onSecondary = Color(0xFF04122B),
    tertiary = AppColors.Indigo,
    background = AppColors.Background,
    onBackground = AppColors.Text,
    surface = AppColors.Surface,
    onSurface = AppColors.Text,
    surfaceVariant = AppColors.SurfaceHigh,
    onSurfaceVariant = AppColors.TextDim,
    surfaceContainer = AppColors.Surface,
    surfaceContainerHigh = AppColors.SurfaceHigh,
    surfaceContainerHighest = AppColors.SurfaceHigh,
    surfaceContainerLow = AppColors.Surface,
    outline = AppColors.Line,
    outlineVariant = AppColors.Line,
    error = AppColors.Danger,
)

private val typography = Typography(
    headlineMedium = TextStyle(fontWeight = FontWeight.Black, fontSize = 28.sp, letterSpacing = (-0.5).sp),
    titleLarge = TextStyle(fontWeight = FontWeight.ExtraBold, fontSize = 20.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.Bold, fontSize = 16.sp),
    bodyMedium = TextStyle(fontSize = 14.sp),
    labelMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 12.sp),
    labelSmall = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 11.sp),
)

@Composable
fun VideoEditorTheme(content: @Composable () -> Unit) {
    @Suppress("UNUSED_VARIABLE") val dark = isSystemInDarkTheme() // always dark: video editing UI
    MaterialTheme(colorScheme = colorScheme, typography = typography, content = content)
}
