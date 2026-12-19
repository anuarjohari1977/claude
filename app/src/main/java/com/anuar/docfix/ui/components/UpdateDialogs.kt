package com.anuar.docfix.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.anuar.docfix.data.Updater
import com.anuar.docfix.data.Updater.Stage
import com.anuar.docfix.ui.theme.Mono
import com.anuar.docfix.ui.theme.Neon

/** Popup kemas kini apps (dipaparkan di atas semua skrin). */
@Composable
fun UpdateDialogs() {
    if (!Updater.showDialog) return
    val ctx = LocalContext.current
    val r = Updater.release
    val stage = Updater.stage
    val dismiss = { Updater.showDialog = false }
    AlertDialog(
        onDismissRequest = { if (stage != Stage.DOWNLOADING) dismiss() },
        containerColor = Neon.PanelHi,
        icon = { Icon(Icons.Filled.SystemUpdate, null, tint = Neon.Green) },
        title = { Text("KEMAS KINI APPS", fontFamily = Mono, color = Neon.Green, fontSize = 16.sp) },
        text = {
            Column {
                Text("Versi semasa: build ${Updater.currentBuild}", color = Neon.Dim, fontFamily = Mono, fontSize = 12.sp)
                Spacer(Modifier.height(8.dp))
                when (stage) {
                    Stage.CHECKING -> {
                        LinearProgressIndicator(Modifier.fillMaxWidth().height(3.dp).clip(CircleShape), color = Neon.Green, trackColor = Neon.Panel)
                        Spacer(Modifier.height(6.dp))
                        Text("Menyemak kemas kini…", color = Neon.Text, fontSize = 13.sp)
                    }
                    Stage.AVAILABLE -> Text(
                        "Versi baharu tersedia: build ${r?.build} (%.0f MB).\nMuat turun dan pasang sekarang?".format((r?.size ?: 0L) / 1_048_576.0),
                        color = Neon.Text, fontSize = 13.sp
                    )
                    Stage.LATEST -> Text("✓ Apps sudah versi terkini.", color = Neon.Green, fontSize = 13.sp)
                    Stage.DOWNLOADING -> {
                        LinearProgressIndicator(
                            progress = { Updater.progress },
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                            color = Neon.Green, trackColor = Neon.Panel
                        )
                        Spacer(Modifier.height(6.dp))
                        Text("Memuat turun… ${(Updater.progress * 100).toInt()}%", color = Neon.Text, fontFamily = Mono, fontSize = 12.sp)
                    }
                    Stage.READY -> Text(
                        Updater.error ?: "Muat turun siap. Tekan PASANG jika skrin pemasangan tidak keluar.",
                        color = Neon.Text, fontSize = 13.sp
                    )
                    Stage.ERROR -> Text("✗ ${Updater.error}", color = Neon.Red, fontSize = 13.sp)
                    Stage.IDLE -> Unit
                }
            }
        },
        confirmButton = {
            when (stage) {
                Stage.AVAILABLE -> TextButton(onClick = { Updater.download(ctx) }) { Text("KEMAS KINI", color = Neon.Green, fontFamily = Mono) }
                Stage.READY -> TextButton(onClick = { Updater.install(ctx) }) { Text("PASANG", color = Neon.Green, fontFamily = Mono) }
                Stage.ERROR -> TextButton(onClick = { Updater.check(ctx, manual = true) }) { Text("CUBA LAGI", color = Neon.Amber, fontFamily = Mono) }
                else -> Unit
            }
        },
        dismissButton = {
            if (stage != Stage.DOWNLOADING) {
                TextButton(onClick = dismiss) {
                    Text(if (stage == Stage.AVAILABLE) "NANTI" else "TUTUP", color = Neon.Dim, fontFamily = Mono)
                }
            }
        }
    )
}
