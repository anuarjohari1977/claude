package com.anuar.docfix.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily

object Neon {
    val Bg = Color(0xFF050A18)
    val Panel = Color(0xFF0B1430)
    val PanelHi = Color(0xFF121E44)
    val Cyan = Color(0xFF00E5FF)
    val Magenta = Color(0xFFFF2BD6)
    val Violet = Color(0xFF8B5CFF)
    val Blue = Color(0xFF4DA3FF)
    val Green = Color(0xFF00FF9C)
    val Red = Color(0xFFFF4D6D)
    val Amber = Color(0xFFFFC857)
    val Text = Color(0xFFE6F7FF)
    val Dim = Color(0xFF7F9BB8)
}

val Mono = FontFamily.Monospace

@Composable
fun DocFixTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Neon.Cyan, onPrimary = Neon.Bg,
            secondary = Neon.Magenta, onSecondary = Neon.Bg,
            tertiary = Neon.Violet,
            background = Neon.Bg, onBackground = Neon.Text,
            surface = Neon.PanelHi, onSurface = Neon.Text,
            surfaceVariant = Neon.Panel, onSurfaceVariant = Neon.Dim,
            error = Neon.Red, outline = Neon.Cyan.copy(alpha = 0.4f)
        ),
        typography = Typography(),
        content = content
    )
}
