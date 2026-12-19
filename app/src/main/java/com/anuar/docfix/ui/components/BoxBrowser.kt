package com.anuar.docfix.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.anuar.docfix.data.Box
import com.anuar.docfix.data.Prefs
import com.anuar.docfix.ui.theme.Mono
import com.anuar.docfix.ui.theme.Neon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Pelayar fail Box syarikat: pilih fail untuk dibuka dalam apps. */
@Composable
fun BoxBrowserDialog(
    title: String,
    accent: Color,
    onDismiss: () -> Unit,
    onPick: (name: String, path: String, bytes: ByteArray) -> Unit
) {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    val scope = rememberCoroutineScope()
    var path by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf<List<Box.Entry>>(emptyList()) }
    var busy by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }

    LaunchedEffect(path, reload) {
        busy = "Membaca folder Box…"; error = null
        try {
            entries = withContext(Dispatchers.IO) { Box.list(prefs.boxLink, prefs.boxPass, path) }
        } catch (e: Exception) {
            entries = emptyList(); error = e.message
        } finally {
            busy = null
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxWidth(0.95f).fillMaxHeight(0.85f).clip(RoundedCornerShape(16.dp))
                .background(Neon.Panel).border(1.dp, accent.copy(alpha = 0.7f), RoundedCornerShape(16.dp))
        ) {
            HudTopBar(title, "Box › /" + path, onDismiss) {
                IconButton(onClick = { reload++ }) { Icon(Icons.Filled.Refresh, "Muat semula", tint = accent) }
            }
            busy?.let { BusyBar(it) }
            error?.let {
                Text("✗ $it", color = Neon.Red, fontSize = 12.sp, modifier = Modifier.padding(12.dp))
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (path.isNotEmpty()) item {
                    BoxRow(Icons.AutoMirrored.Filled.ArrowBack, ".. (kembali)", "", accent) {
                        path = path.substringBeforeLast('/', "")
                    }
                }
                items(entries, key = { it.path }) { e ->
                    BoxRow(
                        if (e.isDir) Icons.Filled.Folder else Icons.Filled.Description,
                        e.name,
                        if (e.isDir) "folder" else "%.1f KB".format(e.size / 1024.0),
                        if (e.isDir) Neon.Amber else accent
                    ) {
                        if (busy != null) return@BoxRow
                        if (e.isDir) path = e.path
                        else scope.launch {
                            busy = "Memuat turun ${e.name}…"; error = null
                            try {
                                val bytes = withContext(Dispatchers.IO) { Box.download(prefs.boxLink, prefs.boxPass, e.path) }
                                onPick(e.name, e.path, bytes)
                            } catch (ex: Exception) {
                                error = ex.message
                            } finally {
                                busy = null
                            }
                        }
                    }
                }
                if (busy == null && error == null && entries.isEmpty()) item {
                    Text("Folder kosong.", color = Neon.Dim, fontSize = 12.sp, modifier = Modifier.padding(12.dp))
                }
            }
        }
    }
}

@Composable
private fun BoxRow(icon: androidx.compose.ui.graphics.vector.ImageVector, name: String, info: String, color: Color, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Neon.Bg.copy(alpha = 0.5f))
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = color, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(name, color = Neon.Text, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (info.isNotEmpty()) Text(info, color = Neon.Dim, fontFamily = Mono, fontSize = 10.sp)
    }
}
