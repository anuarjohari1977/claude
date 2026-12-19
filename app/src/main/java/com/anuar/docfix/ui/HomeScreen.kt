package com.anuar.docfix.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.anuar.docfix.Screen
import com.anuar.docfix.data.Prefs
import com.anuar.docfix.data.Stats
import com.anuar.docfix.data.Updater
import com.anuar.docfix.ui.components.*
import com.anuar.docfix.ui.theme.Mono
import com.anuar.docfix.ui.theme.Neon
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Papan pemuka (Ringkasan): sapaan, statistik beranimasi, aktiviti dan dokumen terkini. */
@Composable
fun HomeScreen(onOpen: (Screen) -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    LaunchedEffect(Unit) { Updater.autoCheck(ctx) }
    @Suppress("UNUSED_VARIABLE") val v = Stats.version // paparan semula apabila statistik berubah
    val days = remember(Stats.version) { Stats.days(14) }
    val recent = remember(Stats.version) { Stats.recent() }
    val hasKey = prefs.apiKey.isNotBlank()
    val ms = Locale("ms", "MY")
    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    val greet = when (hour) { in 5..11 -> "Selamat pagi"; in 12..14 -> "Selamat tengah hari"; in 15..18 -> "Selamat petang"; else -> "Selamat malam" }

    val week = days.takeLast(7)
    val accepted14 = days.sumOf { it.accepted }
    val rejected14 = days.sumOf { it.rejected }
    val openedWeek = week.sumOf { it.opened }
    val buildsWeek = week.sumOf { it.builds }
    val today = days.last()
    val rate = if (accepted14 + rejected14 == 0) 0f else accepted14.toFloat() / (accepted14 + rejected14)

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth > 760.dp
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 16.dp)) {
            // ---------- Sapaan
            Row(Modifier.fillMaxWidth().enterAnim(0), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(SimpleDateFormat("EEEE, d MMMM", ms).format(Date()), color = Neon.Dim, fontSize = 13.sp)
                    Text("$greet, ${prefs.userName}", color = Neon.Text, fontWeight = FontWeight.SemiBold, fontSize = 28.sp, fontFamily = Mono)
                    Text(
                        if (openedWeek > 0) "$openedWeek dokumen diproses minggu ini · $buildsWeek BUILD"
                        else "Sedia membaiki dokumen anda hari ini.",
                        color = Neon.Dim, fontSize = 13.sp
                    )
                }
                if (wide) {
                    NeonButton("Pembaikan gambar", icon = Icons.Filled.Image) { onOpen(Screen.IMAGE) }
                    Spacer(Modifier.width(8.dp))
                    NeonButton("Buka dokumen", icon = Icons.Filled.FolderOpen, filled = true) { onOpen(Screen.DOC) }
                }
            }
            if (!wide) {
                Spacer(Modifier.height(12.dp))
                Row(Modifier.enterAnim(1), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NeonButton("Buka dokumen", Modifier.weight(1f), Icons.Filled.FolderOpen, filled = true) { onOpen(Screen.DOC) }
                    NeonButton("Gambar", Modifier.weight(1f), Icons.Filled.Image) { onOpen(Screen.IMAGE) }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.enterAnim(1), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(if (hasKey) Neon.Green else Neon.Red))
                Spacer(Modifier.width(6.dp))
                Text(
                    if (hasKey) "Claude sedia · ${prefs.model}" else "API key belum ditetapkan — buka Tetapan",
                    color = Neon.Dim, fontSize = 12.sp, modifier = if (hasKey) Modifier else Modifier.clickable { onOpen(Screen.SETTINGS) }
                )
            }
            Spacer(Modifier.height(16.dp))

            // ---------- Kad statistik
            val main: @Composable (Modifier) -> Unit = { m ->
                HudCard(m.enterAnim(2)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Pembetulan diterima", color = Neon.Dim, fontSize = 13.sp)
                            Text("14 hari terakhir", color = Neon.Dim.copy(alpha = 0.7f), fontSize = 11.sp)
                        }
                        TagPill("+${today.accepted} hari ini", Neon.Green)
                    }
                    Spacer(Modifier.height(6.dp))
                    AnimatedNumber(accepted14, 38.sp)
                    Spacer(Modifier.height(8.dp))
                    Sparkline(days.map { it.accepted }, Modifier.fillMaxWidth().height(90.dp))
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth()) {
                        Kpi("Dokumen", openedWeek, Modifier.weight(1f))
                        Kpi("BUILD", buildsWeek, Modifier.weight(1f))
                        Kpi("Ditolak", week.sumOf { it.rejected }, Modifier.weight(1f))
                    }
                }
            }
            val ring: @Composable (Modifier) -> Unit = { m ->
                HudCard(m.enterAnim(3)) {
                    Text("Kadar penerimaan", color = Neon.Dim, fontSize = 13.sp)
                    Text("Diterima berbanding ditolak", color = Neon.Dim.copy(alpha = 0.7f), fontSize = 11.sp)
                    Spacer(Modifier.height(12.dp))
                    RingProgress(rate, Modifier.size(130.dp).align(Alignment.CenterHorizontally), label = "diterima")
                    Spacer(Modifier.height(12.dp))
                    Legend(Neon.Cyan, "Diterima", accepted14)
                    Legend(Color.White.copy(alpha = 0.25f), "Ditolak", rejected14)
                }
            }
            val bars: @Composable (Modifier) -> Unit = { m ->
                HudCard(m.enterAnim(4)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Aktiviti", color = Neon.Dim, fontSize = 13.sp)
                            Text("Dokumen dibuka + pembetulan, 14 hari", color = Neon.Dim.copy(alpha = 0.7f), fontSize = 11.sp)
                        }
                        TagPill("Hari ini ${today.opened + today.accepted}", Neon.Cyan)
                    }
                    Spacer(Modifier.height(10.dp))
                    val dayLbl = remember(days) {
                        days.map { d -> SimpleDateFormat("d", Locale.US).format(SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(d.date) ?: Date()) }
                    }
                    AnimatedBars(days.map { it.opened + it.accepted }, Modifier.fillMaxWidth().height(150.dp), dayLbl)
                }
            }
            val recentCard: @Composable (Modifier) -> Unit = { m ->
                HudCard(m.enterAnim(5)) {
                    Text("Dokumen terkini", color = Neon.Dim, fontSize = 13.sp)
                    Spacer(Modifier.height(8.dp))
                    if (recent.isEmpty()) {
                        Text("Belum ada dokumen dibuka.", color = Neon.Dim.copy(alpha = 0.7f), fontSize = 12.sp)
                    }
                    recent.take(5).forEach { r ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onOpen(Screen.DOC) }.padding(vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(Neon.Cyan.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                                Icon(Icons.Filled.Description, null, tint = Neon.Cyan, modifier = Modifier.size(18.dp))
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(r.name, color = Neon.Text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(ago(r.time), color = Neon.Dim, fontSize = 11.sp)
                            }
                            TagPill(r.type, Neon.Cyan)
                        }
                    }
                }
            }
            val modules: @Composable (Modifier) -> Unit = { m ->
                Column(m, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ModuleCard("Pembaikan dokumen", "PDF · Word · Slides · Diagram — baiki ikut komen, semak ayat & perkataan, BUILD",
                        Icons.Filled.Description, Neon.Cyan, Modifier.enterAnim(6)) { onOpen(Screen.DOC) }
                    ModuleCard("Pembaikan gambar", "Edit · buang objek · salin tulisan dalam gambar (OCR)",
                        Icons.Filled.Image, Neon.Magenta, Modifier.enterAnim(7)) { onOpen(Screen.IMAGE) }
                }
            }

            if (wide) {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    main(Modifier.weight(1.6f))
                    ring(Modifier.weight(1f))
                }
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    bars(Modifier.weight(1.6f))
                    recentCard(Modifier.weight(1f))
                }
                Spacer(Modifier.height(14.dp))
                modules(Modifier.fillMaxWidth())
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    main(Modifier.fillMaxWidth())
                    modules(Modifier.fillMaxWidth())
                    bars(Modifier.fillMaxWidth())
                    ring(Modifier.fillMaxWidth())
                    recentCard(Modifier.fillMaxWidth())
                }
            }
            Spacer(Modifier.height(18.dp))
            Text(
                "build ${Updater.currentBuild} · KHAIRUL ANUAR JOHARI", color = Neon.Dim.copy(alpha = 0.6f),
                fontSize = 10.sp, modifier = Modifier.align(Alignment.CenterHorizontally)
            )
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun Kpi(label: String, value: Int, modifier: Modifier) {
    Column(modifier) {
        Text(label, color = Neon.Dim, fontSize = 11.sp)
        AnimatedNumber(value, 18.sp)
    }
}

@Composable
private fun Legend(color: Color, label: String, value: Int) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(8.dp))
        Text(label, color = Neon.Dim, fontSize = 12.sp, modifier = Modifier.weight(1f))
        Text("$value", color = Neon.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun ModuleCard(title: String, desc: String, icon: ImageVector, accent: Color, modifier: Modifier, onClick: () -> Unit) {
    HudCard(modifier.fillMaxWidth(), onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) { Icon(icon, null, tint = accent, modifier = Modifier.size(24.dp)) }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = Neon.Text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Text(desc, color = Neon.Dim, fontSize = 12.sp, lineHeight = 16.sp)
            }
            Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = Neon.Dim)
        }
    }
}

private fun ago(t: Long): String {
    val m = (System.currentTimeMillis() - t) / 60000
    return when {
        m < 1 -> "baru sahaja"
        m < 60 -> "$m minit lalu"
        m < 1440 -> "${m / 60} jam lalu"
        else -> "${m / 1440} hari lalu"
    }
}
