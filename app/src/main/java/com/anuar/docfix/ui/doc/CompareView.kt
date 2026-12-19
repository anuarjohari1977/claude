package com.anuar.docfix.ui.doc

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.anuar.docfix.doc.Change
import com.anuar.docfix.doc.DocType
import com.anuar.docfix.doc.LoadedDoc
import com.anuar.docfix.ui.components.BusyBar
import com.anuar.docfix.ui.theme.Mono
import com.anuar.docfix.ui.theme.Neon

/**
 * Paparan BANDING: setiap perubahan dipapar SEBELUM (kotak jingga) dan SELEPAS (kotak biru),
 * dengan butang ◄ ► untuk bergerak antara perubahan.
 */
@Composable
fun ChangeCompare(vm: DocViewModel, index: Int, onIndex: (Int) -> Unit) {
    val d = vm.doc ?: return
    val list = vm.changes
    if (list.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
            Text(
                if (vm.builtBusy) "Mengira perubahan…"
                else "Belum ada perubahan.\nTerima pembetulan di Skrin 2 atau edit blok dalam mod TEKS — setiap perubahan akan dipapar di sini.",
                color = Neon.Dim, fontSize = 13.sp, textAlign = TextAlign.Center
            )
        }
        return
    }
    val i = index.coerceIn(0, list.size - 1)
    val c = list[i]
    var fullView by remember { mutableStateOf<Int?>(null) } // 1 = sebelum, 2 = selepas (skrin penuh)

    Column(Modifier.fillMaxSize()) {
        // Pengepala ◄ nama · PERUBAHAN i/N ►
        Row(
            Modifier.fillMaxWidth().padding(8.dp).border(1.dp, Neon.Dim.copy(alpha = 0.4f), RoundedCornerShape(4.dp)).padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            NavBox("◄", enabled = i > 0) { onIndex(i - 1) }
            Column(Modifier.weight(1f).padding(horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(d.name, color = Neon.Text, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${c.status} ${i + 1}/${list.size} · ${c.title} · ${c.label}",
                    color = Neon.Dim, fontFamily = Mono, fontSize = 10.sp, letterSpacing = 1.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            NavBox("►", enabled = i < list.size - 1) { onIndex(i + 1) }
        }
        if (c.note.isNotBlank()) {
            Text(
                c.note, color = Neon.Dim, fontSize = 11.sp, lineHeight = 15.sp, maxLines = 3, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 12.dp)
            )
        }
        if (vm.builtBusy) BusyBar("Menjana dokumen selepas dibaiki…")
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(6.dp)) {
            val wide = maxWidth > 560.dp
            if (wide) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ComparePane(Modifier.weight(1f), vm, d, c, after = false) { fullView = 1 }
                    ComparePane(Modifier.weight(1f), vm, d, c, after = true) { fullView = 2 }
                }
            } else {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ComparePane(Modifier.weight(1f), vm, d, c, after = false) { fullView = 1 }
                    ComparePane(Modifier.weight(1f), vm, d, c, after = true) { fullView = 2 }
                }
            }
        }
    }

    fullView?.let { which ->
        Dialog(onDismissRequest = { fullView = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxWidth(0.98f).fillMaxHeight(0.95f).clip(RoundedCornerShape(10.dp)).background(Neon.Panel)) {
                ComparePane(Modifier.fillMaxSize(), vm, d, c, after = which == 2, closeLabel = "TUTUP") { fullView = null }
            }
        }
    }
}

@Composable
private fun NavBox(label: String, enabled: Boolean, onClick: () -> Unit) {
    val c = if (enabled) Neon.Before else Neon.Dim.copy(alpha = 0.4f)
    Box(
        Modifier.size(width = 52.dp, height = 40.dp).clip(CutCornerShape(topEnd = 10.dp, bottomStart = 10.dp))
            .border(1.5.dp, c, CutCornerShape(topEnd = 10.dp, bottomStart = 10.dp))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Text(label, color = c, fontSize = 16.sp) }
}

/** Satu panel SEBELUM / SELEPAS dengan butang BUKA (skrin penuh). */
@Composable
private fun ComparePane(
    modifier: Modifier,
    vm: DocViewModel,
    d: LoadedDoc,
    c: Change,
    after: Boolean,
    closeLabel: String = "BUKA",
    onOpen: () -> Unit
) {
    val accent = if (after) Neon.After else Neon.Before
    val shape = RoundedCornerShape(4.dp)
    Column(modifier.border(1.dp, accent.copy(alpha = 0.6f), shape).background(Neon.Bg.copy(alpha = 0.6f), shape)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(width = 4.dp, height = 20.dp).background(accent))
            Spacer(Modifier.width(8.dp))
            Text(
                if (after) "SELEPAS PEMBAIKAN" else "SEBELUM PEMBAIKAN",
                color = accent, fontFamily = Mono, fontSize = 13.sp, letterSpacing = 2.sp, modifier = Modifier.weight(1f)
            )
            Box(
                Modifier.clip(CutCornerShape(topEnd = 8.dp, bottomStart = 8.dp))
                    .border(1.5.dp, accent, CutCornerShape(topEnd = 8.dp, bottomStart = 8.dp))
                    .clickable(onClick = onOpen).padding(horizontal = 14.dp, vertical = 6.dp)
            ) { Text(closeLabel, color = accent, fontFamily = Mono, fontSize = 12.sp, letterSpacing = 1.sp) }
        }
        val bytes = if (after) vm.built else d.bytes
        val pdf = vm.pdfMarks["c${c.id}"]
        val mark = MarkSpec(
            key = "c${c.id}", text = if (after) c.after else c.before, kind = if (after) 2 else 1,
            page = pdf?.first ?: c.page, rects = pdf?.second ?: emptyList()
        )
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp)) {
            when {
                bytes == null -> Text("Menjana…", color = Neon.Dim, modifier = Modifier.padding(12.dp))
                d.type == DocType.PDF -> OriginalDocView(
                    d.type, bytes, emptyList(), d.previews, marks = listOf(mark), focusKey = mark.key,
                    onlyPage = (pdf?.first ?: c.page).takeIf { it > 0 }
                )
                d.type == DocType.DOCX -> OriginalDocView(d.type, bytes, emptyList(), d.previews, marks = listOf(mark), focusKey = mark.key)
                else -> {
                    // Slides / teks: papar blok yang terlibat sahaja
                    val blk = (if (after) vm.blocks.toList() else d.blocks).filter { it.id == c.blockId }
                    OriginalDocView(d.type, bytes, blk, d.previews, marks = listOf(mark), focusKey = mark.key)
                }
            }
        }
    }
}
