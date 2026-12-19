package com.anuar.docfix.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily

object Neon {
    // Tema HIJAU GELAP futuristik
    val Bg = Color(0xFF020B06)
    val Panel = Color(0xFF061A0F)
    val PanelHi = Color(0xFF0A2817)
    val Cyan = Color(0xFF39FF88)      // aksen utama (hijau neon) — Skrin 1
    val Magenta = Color(0xFFB6FF3B)   // aksen kedua (hijau limau) — Skrin 2
    val Violet = Color(0xFF1DE9B6)    // teal
    val Blue = Color(0xFF4FC3F7)
    val Green = Color(0xFF00E676)
    val Red = Color(0xFFFF5252)
    val Amber = Color(0xFFFFD54F)
    val Text = Color(0xFFE0FFEE)
    val Dim = Color(0xFF7BA892)
    val Terminal = Color(0xFF000A04)
    val Before = Color(0xFFE8A33D)    // kotak SEBELUM (jingga)
    val After = Color(0xFF4A7FD1)     // kotak SELEPAS (biru)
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
