package com.anuar.docfix.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily

object Neon {
    // Tema KACA HIJAU (gaya papan pemuka moden): latar gelap, aksen hijau pudina
    val Bg = Color(0xFF060E0A)
    val Panel = Color(0xFF0D1A13)
    val PanelHi = Color(0xFF13241B)
    val Cyan = Color(0xFF7EE2A0)      // aksen utama (hijau pudina) — Skrin 1
    val Magenta = Color(0xFFC6EE7C)   // aksen kedua (hijau limau lembut) — Skrin 2
    val Violet = Color(0xFF5ED6C0)    // teal
    val Blue = Color(0xFF6FB6FF)
    val Green = Color(0xFF4ADE80)
    val Red = Color(0xFFFF6B6B)
    val Amber = Color(0xFFFFD166)
    val Text = Color(0xFFE9F4EE)
    val Dim = Color(0xFF8BA597)
    val Terminal = Color(0xFF020805)
    val Before = Color(0xFFE8A33D)    // kotak SEBELUM (jingga)
    val After = Color(0xFF4A7FD1)     // kotak SELEPAS (biru)
    val Glass = Color(0x0FFFFFFF)     // isi kad kaca
    val GlassHi = Color(0x1AFFFFFF)
    val GlassLine = Color(0x1FFFFFFF) // garis tepi kaca
}

/** Fon label (sans moden, seperti papan pemuka). */
val Mono = FontFamily.Default

/** Fon terminal (monospace) untuk paparan perubahan & kod. */
val Term = FontFamily.Monospace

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
