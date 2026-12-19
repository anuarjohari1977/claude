package com.anuar.docfix.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.anuar.docfix.Screen
import com.anuar.docfix.data.Prefs
import com.anuar.docfix.data.Updater
import com.anuar.docfix.ui.components.GlowText
import com.anuar.docfix.ui.components.HudCard
import com.anuar.docfix.ui.theme.Mono
import com.anuar.docfix.ui.theme.Neon

@Composable
fun HomeScreen(onOpen: (Screen) -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    val hasKey = prefs.apiKey.isNotBlank()
    val t = rememberInfiniteTransition(label = "pulse")
    LaunchedEffect(Unit) { Updater.autoCheck(ctx) }
    val pulse by t.animateFloat(0.35f, 1f, infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "p")

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)
    ) {
        Text("// AI REPAIR STATION", color = Neon.Dim, fontFamily = Mono, fontSize = 12.sp, letterSpacing = 2.sp)
        Spacer(Modifier.height(8.dp))
        GlowText("ANUAR", 42.sp, Neon.Cyan)
        GlowText("DOCFIX", 42.sp, Neon.Magenta)
        Spacer(Modifier.height(6.dp))
        Text("Pembaikan dokumen & gambar dikuasakan Claude AI", color = Neon.Text.copy(alpha = 0.8f), fontSize = 14.sp)
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(10.dp).alpha(pulse).clip(CircleShape)
                    .background(if (hasKey) Neon.Green else Neon.Red)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                if (hasKey) "SISTEM SEDIA · CLAUDE API: ${prefs.model}" else "API KEY BELUM DITETAPKAN — buka Tetapan",
                color = if (hasKey) Neon.Green else Neon.Red, fontFamily = Mono, fontSize = 11.sp
            )
        }
        Spacer(Modifier.height(24.dp))

        ModuleCard(
            "MODUL 01", "PEMBAIKAN DOKUMEN",
            "PDF · WORD · SLIDES · DIAGRAM\nDwi-skrin: dokumen + senarai komen\nSemak ayat · Semak ayat & perkataan · Semakan penuh",
            Icons.Filled.Description, Neon.Cyan
        ) { onOpen(Screen.DOC) }
        Spacer(Modifier.height(14.dp))
        ModuleCard(
            "MODUL 02", "PEMBAIKAN GAMBAR",
            "Edit gambar · Buang objek (AI + lorek)\nSalin tulisan dalam gambar ke teks (OCR)",
            Icons.Filled.Image, Neon.Magenta
        ) { onOpen(Screen.IMAGE) }
        Spacer(Modifier.height(14.dp))
        ModuleCard(
            "SISTEM", "TETAPAN & PANDUAN API",
            "Masukkan Claude API key, pilih model, uji sambungan",
            Icons.Filled.Settings, Neon.Violet
        ) { onOpen(Screen.SETTINGS) }

        Spacer(Modifier.height(28.dp))
        Text(
            "build ${Updater.currentBuild} · KHAIRUL ANUAR JOHARI", color = Neon.Dim.copy(alpha = 0.7f), fontFamily = Mono,
            fontSize = 10.sp, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun ModuleCard(code: String, title: String, desc: String, icon: ImageVector, accent: Color, onClick: () -> Unit) {
    HudCard(Modifier.fillMaxWidth(), accent = accent, onClick = onClick, contentPadding = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(54.dp).clip(CircleShape).background(accent.copy(alpha = 0.12f))
                    .border(1.dp, accent.copy(alpha = 0.7f), CircleShape),
                contentAlignment = Alignment.Center
            ) { Icon(icon, null, tint = accent, modifier = Modifier.size(28.dp)) }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(code, color = accent, fontFamily = Mono, fontSize = 11.sp, letterSpacing = 1.5.sp)
                Text(title, color = Neon.Text, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Spacer(Modifier.height(4.dp))
                Text(desc, color = Neon.Dim, fontSize = 12.sp, lineHeight = 17.sp)
            }
            Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = accent)
        }
    }
}
