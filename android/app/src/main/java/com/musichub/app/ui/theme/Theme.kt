package com.musichub.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Same palette as the desktop app, plus the icon's neon sunset colours
val Accent = Color(0xFF7C5CFF)
val Neon = Color(0xFFFF5CA8)
val Gold = Color(0xFFFFD666)
val Success = Color(0xFF3DD68C)
val Danger = Color(0xFFE5484D)

data class Extra(val muted: Color, val card: Color, val cardHover: Color, val bar: Color)
val LocalExtra = staticCompositionLocalOf { Extra(Color.Gray, Color.DarkGray, Color.DarkGray, Color.Black) }

val SunsetBrush = Brush.linearGradient(listOf(Accent, Neon))

private val Dark = darkColorScheme(
    primary = Accent, onPrimary = Color.White, secondary = Neon, onSecondary = Color.White, tertiary = Gold,
    background = Color(0xFF121216), onBackground = Color(0xFFEDEDF2),
    surface = Color(0xFF121216), onSurface = Color(0xFFEDEDF2),
    surfaceVariant = Color(0xFF1C1C23), onSurfaceVariant = Color(0xFF9A9AA8),
    surfaceContainer = Color(0xFF16161C), surfaceContainerHigh = Color(0xFF1C1C23),
    surfaceContainerHighest = Color(0xFF26262F), surfaceContainerLow = Color(0xFF141419),
    outline = Color(0xFF3A3A46), outlineVariant = Color(0xFF2A2A33), error = Danger,
    secondaryContainer = Color(0xFF2E2654), onSecondaryContainer = Color(0xFFE6E0FF),
)
private val Light = lightColorScheme(
    primary = Accent, onPrimary = Color.White, secondary = Neon, onSecondary = Color.White, tertiary = Color(0xFFB8860B),
    background = Color(0xFFF4F4F7), onBackground = Color(0xFF16161C),
    surface = Color(0xFFF4F4F7), onSurface = Color(0xFF16161C),
    surfaceVariant = Color(0xFFFFFFFF), onSurfaceVariant = Color(0xFF6B6B78),
    surfaceContainer = Color(0xFFEDEDF3), surfaceContainerHigh = Color(0xFFFFFFFF),
    surfaceContainerHighest = Color(0xFFE7E7EE), surfaceContainerLow = Color(0xFFF0F0F5),
    outline = Color(0xFFCFCFDA), outlineVariant = Color(0xFFE2E2EA), error = Danger,
    secondaryContainer = Color(0xFFE6E0FF), onSecondaryContainer = Color(0xFF2E2654),
)

private val Type = Typography(
    headlineMedium = TextStyle(fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 32.sp),
    titleLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 14.sp),
)

@Composable
fun MusicHubTheme(theme: String, content: @Composable () -> Unit) {
    val dark = when (theme) { "light" -> false; "system" -> isSystemInDarkTheme(); else -> true }
    val extra = if (dark) Extra(Color(0xFF9A9AA8), Color(0xFF1C1C23), Color(0xFF26262F), Color(0xFF0B0B0E))
                else Extra(Color(0xFF6B6B78), Color.White, Color(0xFFEDEDF3), Color(0xFFE7E7EE))
    CompositionLocalProvider(LocalExtra provides extra) {
        MaterialTheme(colorScheme = if (dark) Dark else Light, typography = Type, content = content)
    }
}
