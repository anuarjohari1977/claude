package com.anuar.docfix.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.anuar.docfix.R
import com.anuar.docfix.Screen
import com.anuar.docfix.data.Prefs
import com.anuar.docfix.ui.theme.Mono
import com.anuar.docfix.ui.theme.Neon

private data class NavItem(val screen: Screen, val label: String, val icon: ImageVector)

private val NAV = listOf(
    NavItem(Screen.HOME, "Ringkasan", Icons.Filled.Dashboard),
    NavItem(Screen.DOC, "Dokumen", Icons.Filled.Description),
    NavItem(Screen.IMAGE, "Gambar", Icons.Filled.Image),
    NavItem(Screen.SETTINGS, "Tetapan", Icons.Filled.Settings)
)

/**
 * Rangka apps: menu sisi (tablet/landskap) atau bar bawah (telefon), dengan penanda pil
 * yang meluncur ke item terpilih.
 */
@Composable
fun AppShell(screen: Screen, onNavigate: (Screen) -> Unit, content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth >= 840.dp) {
            Row(Modifier.fillMaxSize()) {
                Sidebar(screen, onNavigate)
                Box(Modifier.weight(1f).fillMaxHeight()) { content() }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxWidth()) { content() }
                BottomNav(screen, onNavigate)
            }
        }
    }
}

@Composable
private fun Sidebar(screen: Screen, onNavigate: (Screen) -> Unit) {
    val ctx = LocalContext.current
    val name = remember(screen) { Prefs(ctx).userName }
    val hasKey = remember(screen) { Prefs(ctx).apiKey.isNotBlank() }
    val idx = NAV.indexOfFirst { it.screen == screen }.coerceAtLeast(0)
    val itemH = 46.dp
    val gap = 6.dp
    val pillY by animateDpAsState((itemH + gap) * idx, spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow), label = "pill")
    Column(
        Modifier.width(232.dp).fillMaxHeight().padding(12.dp).glass(RoundedCornerShape(24.dp)).padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(
                painterResource(R.drawable.app_logo), null, contentScale = ContentScale.Crop,
                modifier = Modifier.size(40.dp).clip(RoundedCornerShape(12.dp))
            )
            Spacer(Modifier.width(10.dp))
            Column {
                Text("ANUAR DOCFIX", color = Neon.Text, fontWeight = FontWeight.Bold, fontSize = 14.sp, fontFamily = Mono)
                Text("AI repair station", color = Neon.Dim, fontSize = 11.sp)
            }
        }
        Spacer(Modifier.height(26.dp))
        Box {
            Box(
                Modifier.offset(y = pillY).fillMaxWidth().height(itemH)
                    .clip(RoundedCornerShape(14.dp)).background(Neon.Cyan)
            )
            Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                NAV.forEach { item ->
                    val sel = item.screen == screen
                    val fg by animateColorAsState(if (sel) Color(0xFF07130D) else Neon.Text.copy(alpha = 0.8f), tween(250), label = "navfg")
                    Row(
                        Modifier.fillMaxWidth().height(itemH).clip(RoundedCornerShape(14.dp))
                            .clickable { onNavigate(item.screen) }.padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(item.icon, null, tint = fg, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(12.dp))
                        Text(item.label, color = fg, fontSize = 14.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal)
                    }
                }
            }
        }
        Spacer(Modifier.weight(1f))
        Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(16.dp)).padding(12.dp)) {
            Text("Status Claude", color = Neon.Dim, fontSize = 11.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(if (hasKey) Neon.Green else Neon.Red))
                Spacer(Modifier.width(6.dp))
                Text(if (hasKey) "Sedia" else "Tiada API key", color = Neon.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(34.dp).clip(CircleShape).background(Neon.Cyan.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center
            ) { Text(name.take(1).uppercase(), color = Neon.Cyan, fontWeight = FontWeight.Bold) }
            Spacer(Modifier.width(10.dp))
            Column {
                Text(name, color = Neon.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text("Pengguna", color = Neon.Dim, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun BottomNav(screen: Screen, onNavigate: (Screen) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)
            .glass(RoundedCornerShape(50), strong = true).padding(6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        NAV.forEach { item ->
            val sel = item.screen == screen
            val bg by animateColorAsState(if (sel) Neon.Cyan else Color.Transparent, tween(300), label = "nbg")
            val fg by animateColorAsState(if (sel) Color(0xFF07130D) else Neon.Text.copy(alpha = 0.75f), tween(300), label = "nfg")
            Row(
                Modifier.clip(RoundedCornerShape(50)).background(bg).clickable { onNavigate(item.screen) }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(item.icon, item.label, tint = fg, modifier = Modifier.size(20.dp))
                AnimatedVisibility(sel, enter = expandHorizontally() + fadeIn(), exit = shrinkHorizontally() + fadeOut()) {
                    Text(item.label, color = fg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 8.dp))
                }
            }
        }
    }
}
