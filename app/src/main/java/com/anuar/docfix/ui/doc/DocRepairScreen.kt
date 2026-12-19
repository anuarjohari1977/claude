package com.anuar.docfix.ui.doc

import android.annotation.SuppressLint
import android.webkit.WebView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material.icons.filled.RateReview
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Spellcheck
import androidx.compose.material.icons.filled.Summarize
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.filled.Build
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.viewmodel.compose.viewModel
import com.anuar.docfix.Handoff
import com.anuar.docfix.ai.CheckMode
import com.anuar.docfix.data.Prefs
import com.anuar.docfix.doc.CommentStatus
import com.anuar.docfix.doc.DocBlock
import com.anuar.docfix.doc.DocComment
import com.anuar.docfix.doc.DocType
import com.anuar.docfix.ui.components.*
import com.anuar.docfix.ui.theme.Mono
import com.anuar.docfix.ui.theme.Term
import com.anuar.docfix.ui.theme.Neon
import com.anuar.docfix.util.CreateFileContract
import com.anuar.docfix.util.FileUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun DocRepairScreen(onBack: () -> Unit, onSettings: () -> Unit, vm: DocViewModel = viewModel()) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var menu by remember { mutableStateOf(false) }
    var exportKind by remember { mutableIntStateOf(0) } // 0 dokumen, 1 laporan teks, 2 PDF gambar perubahan

    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.open(uri)
    }
    val refLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.openRef(uri)
    }
    val saveLauncher = rememberLauncherForActivityResult(CreateFileContract()) { uri ->
        if (uri != null) scope.launch {
            try {
                val bytes = when (exportKind) {
                    1 -> vm.report().toByteArray()
                    2 -> vm.exportSnapshotsPdf()
                    else -> vm.exportDoc()
                }
                withContext(Dispatchers.IO) { FileUtil.write(ctx, uri, bytes) }
                val note = if (exportKind == 0 && vm.doc?.type == DocType.PDF)
                    " dalam format PDF asal" else ""
                snackbar.showSnackbar("✓ Fail disimpan$note")
            } catch (e: Exception) {
                snackbar.showSnackbar("Gagal simpan: ${e.message}")
            }
        }
    }

    // Data dari skrin lain / apps lain
    val pendingUri = Handoff.docUri
    LaunchedEffect(pendingUri) {
        if (pendingUri != null) { Handoff.docUri = null; vm.open(pendingUri) }
    }
    val pendingText = Handoff.text
    LaunchedEffect(pendingText) {
        if (pendingText != null) { Handoff.text = null; vm.openText("Teks_OCR.txt", pendingText) }
    }
    val msg = vm.message
    LaunchedEffect(msg) {
        if (msg != null) { snackbar.showSnackbar(msg); vm.message = null }
    }

    var boxFor by remember { mutableIntStateOf(0) } // 0 tiada, 1 = Skrin 1, 2 = Skrin 2
    if (boxFor != 0) {
        val forRef = boxFor == 2
        BoxBrowserDialog(
            title = if (forRef) "BOX › DOKUMEN KOMEN" else "BOX › DOKUMEN DIBAIKI",
            accent = if (forRef) Neon.Magenta else Neon.Cyan,
            onDismiss = { boxFor = 0 },
            onPick = { name, path, bytes -> boxFor = 0; vm.openBytes(name, bytes, forRef, if (forRef) null else path) }
        )
    }

    var showBuild by remember { mutableStateOf(false) }
    if (showBuild && vm.doc != null) {
        BuildDialog(
            vm = vm,
            onDismiss = { showBuild = false },
            onSaveCopy = { exportKind = 0; saveLauncher.launch(vm.exportTarget()) }
        )
    }

    var askRef by remember { mutableStateOf(false) }
    LaunchedEffect(vm.doc) { if (vm.doc != null && vm.refDoc == null) askRef = true }
    if (askRef && vm.refDoc == null) {
        AlertDialog(
            onDismissRequest = { askRef = false },
            containerColor = Neon.PanelHi,
            icon = { Icon(Icons.Filled.RateReview, null, tint = Neon.Magenta) },
            title = { Text("Dokumen rujukan (Skrin 2)", fontFamily = Mono, color = Neon.Magenta, fontSize = 16.sp) },
            text = {
                Text(
                    "Muat naik dokumen komen / rujukan yang menyenaraikan perkara untuk diperbetulkan (cth. borang DRCF). " +
                        "Claude akan merujuk dokumen ini untuk membaiki dokumen di Skrin 1.",
                    color = Neon.Text, fontSize = 13.sp
                )
            },
            confirmButton = {
                Row {
                    TextButton(onClick = { askRef = false; boxFor = 2 }) {
                        Text("DARI BOX", color = Neon.Magenta, fontFamily = Mono)
                    }
                    TextButton(onClick = { askRef = false; refLauncher.launch(arrayOf("*/*")) }) {
                        Text("DARI TELEFON", color = Neon.Green, fontFamily = Mono)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { askRef = false }) { Text("NANTI", color = Neon.Dim, fontFamily = Mono) }
            }
        )
    }

    val d = vm.doc
    Scaffold(
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = {
            SnackbarHost(snackbar) { data ->
                Snackbar(data, containerColor = Neon.PanelHi, contentColor = Neon.Text, actionColor = Neon.Cyan)
            }
        }
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            HudTopBar(
                "PEMBAIKAN DOKUMEN",
                d?.let { "${it.type.label} · ${it.name}" } ?: "PDF · WORD · SLIDES · DIAGRAM",
                onBack
            ) {
                IconButton(onClick = { boxFor = 1 }) {
                    Icon(Icons.Filled.CloudDownload, "Buka dari Box", tint = Neon.Cyan)
                }
                IconButton(onClick = { openLauncher.launch(arrayOf("*/*")) }) {
                    Icon(Icons.Filled.FolderOpen, "Buka", tint = Neon.Cyan)
                }
                if (d != null) {
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Menu", tint = Neon.Cyan) }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text("Lihat dokumen lengkap & perubahan") },
                                leadingIcon = { Icon(Icons.Filled.TaskAlt, null, tint = Neon.Green) },
                                onClick = { menu = false; vm.openComplete() }
                            )
                            DropdownMenuItem(
                                text = { Text("Buka dokumen komen (Skrin 2) — telefon") },
                                leadingIcon = { Icon(Icons.Filled.RateReview, null, tint = Neon.Magenta) },
                                onClick = { menu = false; refLauncher.launch(arrayOf("*/*")) }
                            )
                            DropdownMenuItem(
                                text = { Text("Buka dokumen komen (Skrin 2) — Box") },
                                leadingIcon = { Icon(Icons.Filled.CloudDownload, null, tint = Neon.Magenta) },
                                onClick = { menu = false; boxFor = 2 }
                            )
                            DropdownMenuItem(
                                text = { Text("Simpan dokumen & laporan ke Box") },
                                leadingIcon = { Icon(Icons.Filled.CloudUpload, null, tint = Neon.Green) },
                                onClick = { menu = false; vm.saveToBox(0, 1, 2) }
                            )
                            DropdownMenuItem(
                                text = { Text("Terima semua pembetulan") },
                                leadingIcon = { Icon(Icons.Filled.CheckCircle, null, tint = Neon.Green) },
                                onClick = { menu = false; vm.acceptAll() }
                            )
                            DropdownMenuItem(
                                text = { Text("Simpan dokumen diperbaiki") },
                                leadingIcon = { Icon(Icons.Filled.Save, null, tint = Neon.Cyan) },
                                onClick = { menu = false; exportKind = 0; saveLauncher.launch(vm.exportTarget()) }
                            )
                            DropdownMenuItem(
                                text = { Text("Simpan laporan komen (.txt)") },
                                leadingIcon = { Icon(Icons.Filled.Summarize, null, tint = Neon.Violet) },
                                onClick = { menu = false; exportKind = 1; saveLauncher.launch(vm.reportName() to "text/plain") }
                            )
                            DropdownMenuItem(
                                text = { Text("Kongsi laporan komen") },
                                leadingIcon = { Icon(Icons.Filled.Share, null, tint = Neon.Magenta) },
                                onClick = { menu = false; FileUtil.shareText(ctx, vm.report()) }
                            )
                            if (vm.isDiagram) {
                                DropdownMenuItem(
                                    text = { Text("Jana diagram diperbaiki (Mermaid)") },
                                    leadingIcon = { Icon(Icons.Filled.AccountTree, null, tint = Neon.Green) },
                                    onClick = { menu = false; vm.generateMermaid() }
                                )
                            }
                        }
                    }
                }
            }

            vm.busy?.let { BusyBar(it) }

            if (d == null) {
                EmptyDocState(
                    refName = vm.refDoc?.name,
                    onOpen = { openLauncher.launch(arrayOf("*/*")) },
                    onOpenRef = { refLauncher.launch(arrayOf("*/*")) },
                    onBox = { boxFor = it },
                    onSettings = onSettings
                )
            } else {
                ActionBar(vm) { showBuild = true }
                SplitPane(
                    first = { DocumentPane(vm) },
                    second = { CommentPane(vm, onOpenRef = { refLauncher.launch(arrayOf("*/*")) }, onOpenRefBox = { boxFor = 2 }) }
                )
            }
        }
    }

    vm.mermaid?.let { code -> MermaidDialog(code) { vm.mermaid = null } }

    if (vm.showComplete && vm.doc != null) {
        CompleteDialog(
            vm = vm,
            onDismiss = { vm.showComplete = false },
            onSaveDoc = { exportKind = 0; saveLauncher.launch(vm.exportTarget()) },
            onSaveSnaps = { exportKind = 2; saveLauncher.launch(vm.snapshotsName() to "application/pdf") },
            onSaveReport = { exportKind = 1; saveLauncher.launch(vm.reportName() to "text/plain") },
            onShare = { FileUtil.shareText(ctx, vm.report()) },
            onSaveBox = { vm.saveToBox(0, 1, 2) }
        )
    }
}

@Composable
private fun ActionBar(vm: DocViewModel, onBuild: () -> Unit) {
    val enabled = vm.busy == null
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        NeonButton(
            "BAIKI IKUT KOMEN", icon = Icons.Filled.TaskAlt, accent = Neon.Green, filled = true,
            enabled = enabled && vm.refDoc != null, compact = true
        ) { vm.runCheck(CheckMode.RUJUKAN) }
        NeonButton(
            "BUILD", icon = Icons.Filled.Build, accent = Neon.After, filled = vm.changes.any { it.status != "CADANGAN" },
            enabled = enabled, compact = true
        ) { onBuild() }
        NeonButton("PANTAS", icon = Icons.Filled.Bolt, accent = Neon.Amber, enabled = enabled, compact = true) { vm.runCheck(CheckMode.QUICK) }
        NeonButton("SEMAK AYAT", icon = Icons.Filled.TextFields, accent = Neon.Cyan, enabled = enabled, compact = true) { vm.runCheck(CheckMode.AYAT) }
        NeonButton("AYAT + PERKATAAN", icon = Icons.Filled.Spellcheck, accent = Neon.Violet, enabled = enabled, compact = true) { vm.runCheck(CheckMode.AYAT_PERKATAAN) }
        NeonButton("SEMAKAN PENUH", icon = Icons.Filled.AutoAwesome, accent = Neon.Magenta, enabled = enabled, compact = true) { vm.runCheck(CheckMode.PENUH) }
        if (vm.comments.any { it.original.isNotEmpty() } || vm.blocks.any { it.text != it.original }) {
            NeonButton("DOKUMEN LENGKAP", icon = Icons.Filled.Description, accent = Neon.Green, enabled = enabled, compact = true) { vm.openComplete() }
        }
        if (vm.isDiagram) {
            NeonButton("MERMAID", icon = Icons.Filled.AccountTree, accent = Neon.Green, enabled = enabled, compact = true) { vm.generateMermaid() }
        }
    }
}

/** Dwi-skrin: sebelah-menyebelah (tablet/landskap) atau atas-bawah dengan pemisah boleh diseret (telefon). */
@Composable
private fun SplitPane(first: @Composable () -> Unit, second: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        var frac by remember { mutableFloatStateOf(0.55f) }
        val wide = maxWidth > 720.dp
        val totalPx = if (wide) constraints.maxWidth.toFloat() else constraints.maxHeight.toFloat()
        val handle = Modifier.pointerInput(wide, totalPx) {
            detectDragGestures { change, drag ->
                change.consume()
                val delta = if (wide) drag.x else drag.y
                frac = (frac + delta / totalPx).coerceIn(0.15f, 0.85f)
            }
        }
        if (wide) {
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.weight(frac).fillMaxHeight()) { first() }
                Box(handle.fillMaxHeight().width(18.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.width(4.dp).height(56.dp).clip(CircleShape).background(Neon.Cyan.copy(alpha = 0.7f)))
                }
                Box(Modifier.weight(1f - frac).fillMaxHeight()) { second() }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(frac).fillMaxWidth()) { first() }
                Box(handle.fillMaxWidth().height(20.dp), contentAlignment = Alignment.Center) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.width(40.dp).height(4.dp).clip(CircleShape).background(Neon.Cyan.copy(alpha = 0.7f)))
                        Text("  SERET  ", color = Neon.Dim, fontFamily = Mono, fontSize = 9.sp)
                        Box(Modifier.width(40.dp).height(4.dp).clip(CircleShape).background(Neon.Magenta.copy(alpha = 0.7f)))
                    }
                }
                Box(Modifier.weight(1f - frac).fillMaxWidth()) { second() }
            }
        }
    }
}

@Composable
private fun PaneFrame(
    title: String,
    subtitle: String,
    accent: Color,
    trailing: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 4.dp).glass(shape)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(accent))
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    title.lowercase().replaceFirstChar { it.uppercase() }.replace("skrin", "Skrin"),
                    color = Neon.Text, fontFamily = Mono, fontWeight = FontWeight.SemiBold, fontSize = 14.sp
                )
                Text(subtitle, color = Neon.Dim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            trailing()
        }
        Column(Modifier.fillMaxSize(), content = content)
    }
}

// ============================================================ SKRIN 1 · DOKUMEN
@Composable
private fun DocumentPane(vm: DocViewModel) {
    val d = vm.doc ?: return
    // 0 = ASAL, 1 = TEKS (edit), 2 = BAHARU, 3 = BANDING (sebelum/selepas)
    var mode by remember(d) { mutableIntStateOf(if (d.needsOcr && d.type != DocType.PDF) 1 else 0) }
    var compareIndex by remember(d) { mutableIntStateOf(0) }
    var showList by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<DocBlock?>(null) }
    val listState = rememberLazyListState()
    val pendingByBlock = vm.comments.filter { it.status == CommentStatus.PENDING }.groupBy { it.blockId }
    val selected = vm.comments.firstOrNull { it.id == vm.selectedCommentId }
    val changes = vm.changes
    val applied = changes.filter { it.status != "CADANGAN" }
    val changesByBlock = applied.groupBy { it.blockId }

    LaunchedEffect(vm.selectedCommentId) {
        val c = selected ?: return@LaunchedEffect
        val idx = vm.blocks.indexOfFirst { it.id == c.blockId }
        if (idx >= 0) {
            mode = 1
            listState.animateScrollToItem(idx)
        }
    }

    // Penanda kotak untuk mod ASAL (jingga) dan BAHARU (biru)
    val pendingMarks = vm.comments.filter { it.status == CommentStatus.PENDING && it.original.isNotEmpty() }.map {
        val pm = vm.pdfMarks["p${it.id}"]
        MarkSpec("p${it.id}", it.original, 0, pm?.first ?: -1, pm?.second ?: emptyList())
    }
    val beforeMarks = applied.map {
        val pm = vm.pdfMarks["c${it.id}"]
        MarkSpec("c${it.id}", it.before, 1, pm?.first ?: it.page, pm?.second ?: emptyList())
    }
    val afterMarks = applied.map {
        val pm = vm.pdfMarks["c${it.id}"]
        MarkSpec("c${it.id}", it.after, 2, pm?.first ?: it.page, pm?.second ?: emptyList())
    }

    PaneFrame(
        "SKRIN 1 · DOKUMEN DIBAIKI",
        "${d.name} · ${applied.size} perubahan" + if (vm.builtBusy) " · mengira…" else "",
        Neon.Cyan
    ) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically
        ) {
            NeonChip("ASAL", mode == 0) { mode = 0 }
            NeonChip("TEKS", mode == 1) { mode = 1 }
            NeonChip("BAHARU", mode == 2, Neon.After) { mode = 2 }
            NeonChip("BANDING ${if (changes.isNotEmpty()) "(${changes.size})" else ""}", mode == 3, Neon.Before) { mode = 3 }
            NeonChip("≡ SENARAI PERUBAHAN", false, Neon.Green) { showList = true }
        }
        when (mode) {
            0 -> OriginalDocView(d.type, d.bytes, d.blocks, d.previews, marks = pendingMarks + beforeMarks)
            2 -> {
                val nb = vm.built
                when {
                    nb == null && vm.builtBusy -> BusyBar("Menjana dokumen selepas dibaiki…")
                    nb == null -> Text("Gagal menjana pratonton dokumen baharu.", color = Neon.Red, modifier = Modifier.padding(16.dp))
                    else -> OriginalDocView(d.type, nb, vm.blocks.toList(), d.previews, marks = afterMarks)
                }
            }
            3 -> ChangeCompare(vm, compareIndex) { compareIndex = it }
            else -> if (vm.blocks.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                    Text(
                        if (d.needsOcr || d.type == DocType.DIAGRAM_IMAGE)
                            "Teks belum dibaca.\nTekan SEMAKAN PENUH — Claude akan membaca dan menyemak."
                        else "Tiada teks dalam dokumen ini.",
                        color = Neon.Dim, textAlign = TextAlign.Center, fontSize = 13.sp
                    )
                }
            } else LazyColumn(
                state = listState, modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(vm.blocks, key = { _, b -> b.id }) { _, b ->
                    BlockCard(b, pendingByBlock[b.id].orEmpty(), changesByBlock[b.id].orEmpty(), selected) { editing = b }
                }
            }
        }
    }

    if (showList) {
        ChangeListDialog(changes, onDismiss = { showList = false }) { idx ->
            showList = false; compareIndex = idx; mode = 3
        }
    }

    editing?.let { b ->
        val current = vm.blocks.firstOrNull { it.id == b.id } ?: b
        EditBlockDialog(
            block = current,
            onDismiss = { editing = null },
            onSave = { vm.editBlock(b.id, it); editing = null },
            onRestore = { vm.editBlock(b.id, current.original); editing = null }
        )
    }
}

/** Senarai semua perubahan — tekan untuk lihat SEBELUM/SELEPAS. */
@Composable
private fun ChangeListDialog(changes: List<com.anuar.docfix.doc.Change>, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxWidth(0.95f).fillMaxHeight(0.88f).clip(RoundedCornerShape(16.dp))
                .background(Neon.Panel).border(1.dp, Neon.Green.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
        ) {
            HudTopBar("SENARAI PERUBAHAN", "${changes.size} perubahan · tekan untuk banding", onDismiss)
            if (changes.isEmpty()) {
                Text("Belum ada perubahan.", color = Neon.Dim, modifier = Modifier.padding(16.dp))
            }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(changes, key = { _, c -> c.id }) { i, c ->
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Neon.Bg.copy(alpha = 0.6f))
                            .border(1.dp, (if (c.status == "CADANGAN") Neon.Before else Neon.After).copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                            .clickable { onPick(i) }.padding(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${i + 1}.", color = Neon.Green, fontFamily = Mono, fontSize = 12.sp)
                            Spacer(Modifier.width(6.dp))
                            TagPill(c.title, Neon.Green)
                            Spacer(Modifier.width(6.dp))
                            TagPill(c.status, when (c.status) { "DITERIMA" -> Neon.After; "MANUAL" -> Neon.Violet; else -> Neon.Before })
                            Spacer(Modifier.weight(1f))
                            Text(c.label, color = Neon.Dim, fontFamily = Mono, fontSize = 10.sp, maxLines = 1)
                        }
                        Spacer(Modifier.height(6.dp))
                        DiffTerminal(c.label, c.before, c.after)
                    }
                }
            }
        }
    }
}

@Composable
private fun BlockCard(
    b: DocBlock,
    pending: List<DocComment>,
    applied: List<com.anuar.docfix.doc.Change>,
    selected: DocComment?,
    onClick: () -> Unit
) {
    val isSel = selected?.blockId == b.id
    val modified = b.text != b.original
    val accent = when {
        isSel -> Neon.Amber
        pending.isNotEmpty() -> Neon.Before
        modified -> Neon.After
        else -> Neon.Cyan.copy(alpha = 0.6f)
    }
    // Kotak: jingga = perlu dibaiki (belum diterima), biru = telah ditukar
    val boxes = remember(b.text, pending, applied, selected?.id) {
        val out = mutableListOf<Triple<Int, Int, Color>>()
        for (c in pending) {
            if (c.original.isEmpty()) continue
            var i = b.text.indexOf(c.original)
            if (i < 0) i = b.text.indexOf(c.original, ignoreCase = true)
            if (i >= 0) out += Triple(i, i + c.original.length, if (c.id == selected?.id) Neon.Amber else Neon.Before)
        }
        for (ch in applied) {
            if (ch.after.isEmpty()) continue
            val i = b.text.indexOf(ch.after)
            if (i >= 0) out += Triple(i, i + ch.after.length, Neon.After)
        }
        out
    }
    HudCard(Modifier.fillMaxWidth(), accent = accent, selected = isSel, onClick = onClick, contentPadding = 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(b.label.uppercase(), color = Neon.Cyan, fontFamily = Mono, fontSize = 10.sp)
            Spacer(Modifier.weight(1f))
            if (pending.isNotEmpty()) TagPill("${pending.size} ISU", Neon.Before)
            if (modified) { Spacer(Modifier.width(4.dp)); TagPill("DITUKAR", Neon.After) }
        }
        Spacer(Modifier.height(4.dp))
        BoxedText(b.text, boxes)
    }
}

/** Teks dengan kotak penanda di sekeliling julat tertentu (seperti penanda dalam dokumen). */
@Composable
private fun BoxedText(text: String, boxes: List<Triple<Int, Int, Color>>) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(
        text, color = Neon.Text, fontSize = 14.sp, lineHeight = 21.sp,
        onTextLayout = { layout = it },
        modifier = Modifier.drawBehind {
            val l = layout ?: return@drawBehind
            val stroke = 2.dp.toPx()
            for ((s, e, c) in boxes) {
                if (s < 0 || e > text.length || s >= e) continue
                for (line in l.getLineForOffset(s)..l.getLineForOffset(e - 1)) {
                    val ls = maxOf(s, l.getLineStart(line))
                    val le = minOf(e, l.getLineEnd(line, visibleEnd = true))
                    if (le <= ls) continue
                    val x1 = l.getHorizontalPosition(ls, true)
                    val x2 = l.getHorizontalPosition(le, true)
                    val top = l.getLineTop(line)
                    val bottom = l.getLineBottom(line)
                    val tl = Offset(minOf(x1, x2) - 3f, top)
                    val sz = Size(kotlin.math.abs(x2 - x1) + 6f, bottom - top)
                    drawRect(c.copy(alpha = 0.16f), tl, sz)
                    drawRect(c, tl, sz, style = Stroke(stroke))
                }
            }
        }
    )
}

private fun highlight(text: String, pending: List<DocComment>, selected: DocComment?): AnnotatedString =
    buildAnnotatedString {
        append(text)
        for (c in pending) {
            if (c.original.isEmpty()) continue
            var i = text.indexOf(c.original)
            if (i < 0) i = text.indexOf(c.original, ignoreCase = true)
            if (i < 0) continue
            val sel = c.id == selected?.id
            addStyle(
                SpanStyle(
                    background = (if (sel) Neon.Amber else Neon.Magenta).copy(alpha = if (sel) 0.45f else 0.22f),
                    textDecoration = TextDecoration.Underline
                ),
                i, i + c.original.length
            )
        }
    }

@Composable
private fun EditBlockDialog(block: DocBlock, onDismiss: () -> Unit, onSave: (String) -> Unit, onRestore: () -> Unit) {
    var t by remember(block.id) { mutableStateOf(block.text) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Neon.PanelHi,
        title = { Text(block.label, fontFamily = Mono, color = Neon.Cyan, fontSize = 16.sp) },
        text = {
            Column {
                OutlinedTextField(
                    value = t, onValueChange = { t = it }, colors = neonFieldColors(),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp, max = 380.dp)
                )
                if (block.text != block.original) {
                    Spacer(Modifier.height(8.dp))
                    Text("Asal: ${block.original}", color = Neon.Dim, fontSize = 11.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(t) }) { Text("SIMPAN", color = Neon.Green, fontFamily = Mono) } },
        dismissButton = {
            Row {
                TextButton(onClick = onRestore) { Text("PULIH ASAL", color = Neon.Amber, fontFamily = Mono) }
                TextButton(onClick = onDismiss) { Text("BATAL", color = Neon.Dim, fontFamily = Mono) }
            }
        }
    )
}

// ============================================================ SKRIN 2 · DOKUMEN KOMEN + PEMBETULAN
@Composable
private fun CommentPane(vm: DocViewModel, onOpenRef: () -> Unit, onOpenRefBox: () -> Unit) {
    var tab by remember(vm.refDoc) { mutableIntStateOf(if (vm.comments.isEmpty()) 1 else 0) } // 0 = pembetulan, 1 = dokumen komen
    LaunchedEffect(vm.comments.size) { if (vm.comments.isNotEmpty()) tab = 0 }
    var statusFilter by remember { mutableIntStateOf(0) }
    var catFilter by remember { mutableStateOf<String?>(null) }
    val ref = vm.refDoc
    val all = vm.comments.toList()
    val pending = all.count { it.status == CommentStatus.PENDING }
    val accepted = all.count { it.status == CommentStatus.ACCEPTED }
    val cats = all.map { if (it.ref.isNotEmpty()) "KOMEN" else it.category }.distinct().sorted()
    val shown = all.filter {
        val st = when (statusFilter) {
            1 -> it.status == CommentStatus.PENDING
            2 -> it.status == CommentStatus.ACCEPTED
            3 -> it.status == CommentStatus.REJECTED
            else -> true
        }
        st && (catFilter == null || it.category == catFilter)
    }.sortedWith(
        compareBy<DocComment>({ it.status != CommentStatus.PENDING }, { it.ref.toIntOrNull() ?: Int.MAX_VALUE })
            .thenBy { severityRank(it.severity) }.thenBy { it.blockId }
    )

    PaneFrame(
        "SKRIN 2 · DOKUMEN KOMEN",
        ref?.let { "${it.name} · $pending perlu dibaiki · $accepted diterima" } ?: "Muat naik dokumen komen / rujukan",
        Neon.Magenta,
        trailing = {
            if (ref != null) {
                NeonChip("PEMBETULAN", tab == 0, Neon.Magenta) { tab = 0 }
                Spacer(Modifier.width(4.dp))
                NeonChip("KOMEN", tab == 1, Neon.Magenta) { tab = 1 }
            }
            IconButton(onClick = onOpenRef, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Filled.RateReview, "Buka dokumen komen", tint = Neon.Magenta)
            }
        }
    ) {
        if (ref == null && all.isEmpty()) {
            RefEmptyState(onOpenRef, onOpenRefBox)
            return@PaneFrame
        }
        if (tab == 1 && ref != null) {
            RefDocView(ref)
            return@PaneFrame
        }
        LazyColumn(
            Modifier.fillMaxSize(), contentPadding = PaddingValues(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (vm.summary.isNotBlank()) item {
                HudCard(Modifier.fillMaxWidth(), accent = Neon.Violet, contentPadding = 12.dp) {
                    SectionLabel("RUMUSAN AI", Neon.Violet)
                    Spacer(Modifier.height(4.dp))
                    Text(vm.summary, color = Neon.Text, fontSize = 13.sp, lineHeight = 18.sp)
                }
            }
            if (all.isNotEmpty()) item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("SEMUA", "BELUM", "DITERIMA", "DITOLAK").forEachIndexed { i, s ->
                        NeonChip(s, statusFilter == i, Neon.Magenta) { statusFilter = i }
                    }
                }
            }
            if (cats.size > 1) item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    NeonChip("SEMUA JENIS", catFilter == null, Neon.Cyan) { catFilter = null }
                    cats.forEach { c -> NeonChip(c, catFilter == c, categoryColor(c)) { catFilter = if (catFilter == c) null else c } }
                }
            }
            if (shown.isEmpty()) item {
                Text(
                    if (all.isEmpty())
                        "Dokumen komen sedia.\n\nTekan BAIKI IKUT KOMEN — Claude akan membaca setiap komen di Skrin 2 dan membaiki dokumen di Skrin 1.\n\nSemak setiap pembetulan, kemudian TERIMA atau TOLAK. Akhir sekali simpan dokumen dan laporan maklum balas (menu ⋮)."
                    else "Tiada item untuk penapis ini.",
                    color = Neon.Dim, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(8.dp)
                )
            }
            items(shown, key = { it.id }) { c ->
                CommentCard(
                    c = c,
                    blockLabel = vm.blocks.firstOrNull { it.id == c.blockId }?.label ?: "Umum",
                    selected = vm.selectedCommentId == c.id,
                    onSelect = { vm.selectedCommentId = c.id },
                    onAccept = { vm.accept(c.id) },
                    onReject = { vm.reject(c.id) },
                    onReopen = { vm.reopen(c.id) },
                    onAddWord = { vm.addToDictionary(c.original) }
                )
            }
        }
    }
}

@Composable
private fun RefEmptyState(onOpenRef: () -> Unit, onOpenRefBox: () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
    ) {
        Icon(Icons.Filled.RateReview, null, tint = Neon.Magenta, modifier = Modifier.size(44.dp))
        Spacer(Modifier.height(10.dp))
        Text(
            "Muat naik DOKUMEN KOMEN (cth. borang Document Review Comment Form / DRCF) — senarai perkara yang perlu dibaiki.",
            color = Neon.Text, fontSize = 13.sp, textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(12.dp))
        NeonButton("BUKA DOKUMEN KOMEN", icon = Icons.Filled.FolderOpen, accent = Neon.Magenta, filled = true, onClick = onOpenRef)
        Spacer(Modifier.height(8.dp))
        NeonButton("DARI BOX SYARIKAT", icon = Icons.Filled.CloudDownload, accent = Neon.Magenta, onClick = onOpenRefBox)
        Spacer(Modifier.height(12.dp))
        Text(
            "Tanpa dokumen komen, butang semakan AI biasa (SEMAK AYAT, AYAT + PERKATAAN, SEMAKAN PENUH) masih boleh digunakan.",
            color = Neon.Dim, fontSize = 11.sp, textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun RefDocView(ref: com.anuar.docfix.doc.LoadedDoc) {
    var original by remember(ref) { mutableStateOf(true) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            NeonChip("ASAL", original, Neon.Magenta) { original = true }
            if (ref.blocks.isNotEmpty()) NeonChip("TEKS", !original, Neon.Magenta) { original = false }
        }
        if (original) {
            OriginalDocView(ref.type, ref.bytes, ref.blocks, ref.previews)
        } else {
            LazyColumn(
                Modifier.fillMaxSize(), contentPadding = PaddingValues(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(ref.blocks, key = { it.id }) { b ->
                    Column {
                        Text(b.label.uppercase(), color = Neon.Magenta, fontFamily = Mono, fontSize = 9.sp)
                        Text(b.text, color = Neon.Text, fontSize = 13.sp, lineHeight = 18.sp)
                    }
                }
            }
        }
    }
}

private fun severityRank(s: String) = when (s) { "tinggi" -> 0; "sederhana" -> 1; else -> 2 }

fun categoryColor(c: String): Color = when (c) {
    "EJAAN", "PERKATAAN" -> Neon.Amber
    "TATABAHASA", "AYAT" -> Neon.Cyan
    "TANDA_BACA" -> Neon.Violet
    "GAYA" -> Neon.Magenta
    "STRUKTUR", "FORMAT", "KONSISTENSI" -> Neon.Blue
    "FAKTA" -> Neon.Red
    "DIAGRAM" -> Neon.Green
    else -> Neon.Dim
}

@Composable
private fun CommentCard(
    c: DocComment,
    blockLabel: String,
    selected: Boolean,
    onSelect: () -> Unit,
    onAccept: () -> Unit,
    onReject: () -> Unit,
    onReopen: () -> Unit,
    onAddWord: () -> Unit = {}
) {
    val color = categoryColor(c.category)
    val sevColor = when (c.severity) { "tinggi" -> Neon.Red; "sederhana" -> Neon.Amber; else -> Neon.Green }
    HudCard(
        Modifier.fillMaxWidth(), accent = if (selected) Neon.Amber else color, selected = selected,
        onClick = onSelect, contentPadding = 12.dp
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TagPill(if (c.ref.isNotEmpty()) "KOMEN #${c.ref}" else c.category, if (c.ref.isNotEmpty()) Neon.Green else color)
            Spacer(Modifier.width(6.dp))
            Box(Modifier.size(8.dp).clip(CircleShape).background(sevColor))
            Spacer(Modifier.width(4.dp))
            Text(c.severity.uppercase(), color = Neon.Dim, fontFamily = Mono, fontSize = 10.sp)
            if (c.source == "PANTAS") { Spacer(Modifier.width(6.dp)); TagPill("OFFLINE", Neon.Dim) }
            if (c.refStatus.isNotEmpty()) {
                Spacer(Modifier.width(6.dp))
                TagPill(c.refStatus, when (c.refStatus) { "DONE" -> Neon.Green; "NO CHANGES" -> Neon.Red; else -> Neon.Amber })
            }
            Spacer(Modifier.weight(1f))
            Text(blockLabel, color = Neon.Dim, fontFamily = Mono, fontSize = 10.sp, maxLines = 1)
        }
        if (c.ref.isNotEmpty() && c.explanation.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text("KOMEN PENYEMAK", color = Neon.Magenta, fontFamily = Mono, fontSize = 9.sp)
            Text(c.explanation, color = Neon.Text, fontSize = 12.sp, lineHeight = 17.sp)
        }
        if (c.original.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            DiffTerminal(blockLabel, c.original, c.suggestion)
        }
        if (c.ref.isEmpty() && c.explanation.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(c.explanation, color = Neon.Dim, fontSize = 12.sp, lineHeight = 17.sp)
        }
        if (c.action.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text("TINDAKAN / MAKLUM BALAS", color = Neon.Cyan, fontFamily = Mono, fontSize = 9.sp)
            Text(c.action, color = Neon.Dim, fontSize = 12.sp, lineHeight = 17.sp)
        }
        Spacer(Modifier.height(10.dp))
        when (c.status) {
            CommentStatus.PENDING -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NeonButton(if (c.original.isNotEmpty()) "TERIMA" else "OK", icon = Icons.Filled.Check, accent = Neon.Green, compact = true, onClick = onAccept)
                NeonButton("TOLAK", icon = Icons.Filled.Close, accent = Neon.Red, compact = true, onClick = onReject)
                NeonButton("LIHAT", icon = Icons.Filled.MyLocation, accent = Neon.Cyan, compact = true, onClick = onSelect)
            }
            else -> Unit
        }
        if (c.status == CommentStatus.PENDING && c.source == "KAMUS") {
            Spacer(Modifier.height(6.dp))
            NeonButton("TAMBAH KE KAMUS", icon = Icons.Filled.LibraryAdd, accent = Neon.Violet, compact = true, onClick = onAddWord)
        }
        when (c.status) {
            CommentStatus.PENDING -> Unit
            CommentStatus.ACCEPTED -> Text("✓ DITERIMA", color = Neon.Green, fontFamily = Mono, fontSize = 11.sp)
            CommentStatus.REJECTED -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text("✗ DITOLAK", color = Neon.Red, fontFamily = Mono, fontSize = 11.sp)
                Spacer(Modifier.width(10.dp))
                NeonButton("BUKA SEMULA", icon = Icons.AutoMirrored.Filled.Undo, accent = Neon.Dim, compact = true, onClick = onReopen)
            }
        }
    }
}


// ============================================================ TERMINAL PERUBAHAN PERKATAAN
private enum class Op { SAME, DEL, ADD }

/** Diff peringkat perkataan (LCS) supaya hanya perkataan yang ditukar ditonjolkan. */
private fun wordDiff(a: String, b: String): Pair<List<Pair<Op, String>>, List<Pair<Op, String>>> {
    val x = a.split(Regex("(?<=\\s)|(?=\\s)")).filter { it.isNotEmpty() }
    val y = b.split(Regex("(?<=\\s)|(?=\\s)")).filter { it.isNotEmpty() }
    if (x.size * y.size > 250_000) return listOf(Op.DEL to a) to listOf(Op.ADD to b)
    val dp = Array(x.size + 1) { IntArray(y.size + 1) }
    for (i in x.indices.reversed()) for (j in y.indices.reversed()) {
        dp[i][j] = if (x[i] == y[j]) dp[i + 1][j + 1] + 1 else maxOf(dp[i + 1][j], dp[i][j + 1])
    }
    val left = mutableListOf<Pair<Op, String>>()
    val right = mutableListOf<Pair<Op, String>>()
    var i = 0
    var j = 0
    while (i < x.size && j < y.size) {
        when {
            x[i] == y[j] -> { left += Op.SAME to x[i]; right += Op.SAME to y[j]; i++; j++ }
            dp[i + 1][j] >= dp[i][j + 1] -> { left += Op.DEL to x[i]; i++ }
            else -> { right += Op.ADD to y[j]; j++ }
        }
    }
    while (i < x.size) { left += Op.DEL to x[i]; i++ }
    while (j < y.size) { right += Op.ADD to y[j]; j++ }
    return left to right
}

private fun visible(s: String) = s.replace("\n\n", " ⏎ ").replace("\n", " ⏎ ")

@Composable
private fun DiffTerminal(label: String, original: String, suggestion: String) {
    val (left, right) = remember(original, suggestion) { wordDiff(original, suggestion) }
    val delColor = Neon.Red
    val addColor = Neon.Green
    val oldLine = buildAnnotatedString {
        withStyle(SpanStyle(color = delColor, fontWeight = FontWeight.Bold)) { append("- ") }
        for ((op, w) in left) {
            if (op == Op.DEL && w.isNotBlank()) {
                withStyle(SpanStyle(color = Color.White, background = delColor.copy(alpha = 0.55f), textDecoration = TextDecoration.LineThrough)) { append(visible(w)) }
            } else {
                withStyle(SpanStyle(color = delColor.copy(alpha = 0.75f))) { append(visible(w)) }
            }
        }
    }
    val newLine = buildAnnotatedString {
        withStyle(SpanStyle(color = addColor, fontWeight = FontWeight.Bold)) { append("+ ") }
        if (suggestion.isEmpty()) withStyle(SpanStyle(color = addColor)) { append("(dipadam)") }
        for ((op, w) in right) {
            if (op == Op.ADD && w.isNotBlank()) {
                withStyle(SpanStyle(color = Neon.Bg, background = addColor, fontWeight = FontWeight.Bold)) { append(visible(w)) }
            } else {
                withStyle(SpanStyle(color = addColor.copy(alpha = 0.75f))) { append(visible(w)) }
            }
        }
    }
    val removed = left.count { it.first == Op.DEL && it.second.isNotBlank() }
    val added = right.count { it.first == Op.ADD && it.second.isNotBlank() }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Neon.Terminal)
            .border(1.dp, Neon.Green.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
    ) {
        Row(
            Modifier.fillMaxWidth().background(Neon.Green.copy(alpha = 0.10f)).padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(Neon.Red))
            Spacer(Modifier.width(4.dp))
            Box(Modifier.size(7.dp).clip(CircleShape).background(Neon.Amber))
            Spacer(Modifier.width(4.dp))
            Box(Modifier.size(7.dp).clip(CircleShape).background(Neon.Green))
            Spacer(Modifier.width(8.dp))
            Text("root@docfix:~$ diff ${label.lowercase().replace(' ', '_')}", color = Neon.Green, fontFamily = Term, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text("-$removed +$added", color = Neon.Dim, fontFamily = Term, fontSize = 10.sp)
        }
        Column(Modifier.padding(10.dp)) {
            Text(oldLine, fontFamily = Term, fontSize = 12.sp, lineHeight = 18.sp)
            Spacer(Modifier.height(4.dp))
            Text(newLine, fontFamily = Term, fontSize = 12.sp, lineHeight = 18.sp)
            Text("█", color = Neon.Green, fontFamily = Term, fontSize = 11.sp)
        }
    }
}

// ============================================================ KEADAAN KOSONG
@Composable
private fun EmptyDocState(refName: String?, onOpen: () -> Unit, onOpenRef: () -> Unit, onBox: (Int) -> Unit, onSettings: () -> Unit) {
    val ctx = LocalContext.current
    val hasKey = remember { Prefs(ctx).apiKey.isNotBlank() }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(12.dp))
        Box(
            Modifier.size(96.dp).clip(CircleShape).background(Neon.Cyan.copy(alpha = 0.08f))
                .border(2.dp, Neon.Cyan.copy(alpha = 0.7f), CircleShape),
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Filled.Description, null, tint = Neon.Cyan, modifier = Modifier.size(46.dp)) }
        Spacer(Modifier.height(16.dp))
        GlowText("BAIKI DOKUMEN IKUT KOMEN", 18.sp)
        Spacer(Modifier.height(16.dp))

        HudCard(Modifier.fillMaxWidth(), accent = Neon.Cyan) {
            SectionLabel("LANGKAH 1 · SKRIN 1")
            Text("Dokumen yang hendak dibaiki (cth. CADANGAN_DRP). Paling baik guna fail .docx asal supaya format dikekalkan.", color = Neon.Text, fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
            NeonButton("BUKA DOKUMEN DIBAIKI", Modifier.fillMaxWidth(), Icons.Filled.FolderOpen, filled = true, compact = true, onClick = onOpen)
            Spacer(Modifier.height(6.dp))
            NeonButton("DARI BOX SYARIKAT", Modifier.fillMaxWidth(), Icons.Filled.CloudDownload, compact = true) { onBox(1) }
        }
        Spacer(Modifier.height(12.dp))
        HudCard(Modifier.fillMaxWidth(), accent = Neon.Magenta) {
            SectionLabel("LANGKAH 2 · SKRIN 2", Neon.Magenta)
            Text("Dokumen komen / rujukan (cth. borang DRCF) yang menyenaraikan perkara perlu dibaiki.", color = Neon.Text, fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
            if (refName != null) {
                Text("✓ $refName", color = Neon.Green, fontFamily = Mono, fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
            }
            NeonButton(if (refName == null) "BUKA DOKUMEN KOMEN" else "TUKAR DOKUMEN KOMEN", Modifier.fillMaxWidth(), Icons.Filled.RateReview, Neon.Magenta, compact = true, onClick = onOpenRef)
            Spacer(Modifier.height(6.dp))
            NeonButton("DARI BOX SYARIKAT", Modifier.fillMaxWidth(), Icons.Filled.CloudDownload, Neon.Magenta, compact = true) { onBox(2) }
        }
        Spacer(Modifier.height(12.dp))
        HudCard(Modifier.fillMaxWidth(), accent = Neon.Green) {
            SectionLabel("LANGKAH 3", Neon.Green)
            Text("Tekan BAIKI IKUT KOMEN. Claude merujuk setiap komen di Skrin 2 dan membaiki kandungan Skrin 1. Terima / tolak setiap pembetulan, kemudian simpan dokumen & laporan maklum balas.", color = Neon.Text, fontSize = 13.sp)
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            listOf("DOCX", "PPTX", "PDF", "TXT", "PNG/JPG", "DRAWIO", "SVG").forEach { TagPill(it, Neon.Cyan) }
        }
        if (!hasKey) {
            Spacer(Modifier.height(16.dp))
            HudCard(Modifier.fillMaxWidth(), accent = Neon.Red) {
                Text("Claude API key belum ditetapkan.", color = Neon.Text, fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                NeonButton("BUKA TETAPAN", accent = Neon.Red, compact = true, onClick = onSettings)
            }
        }
    }
}

// ============================================================ POPUP DOKUMEN LENGKAP
@Composable
private fun CompleteDialog(
    vm: DocViewModel,
    onDismiss: () -> Unit,
    onSaveDoc: () -> Unit,
    onSaveSnaps: () -> Unit,
    onSaveReport: () -> Unit,
    onShare: () -> Unit,
    onSaveBox: () -> Unit
) {
    val d = vm.doc ?: return
    var tab by remember { mutableIntStateOf(0) }
    val changed = vm.blocks.count { it.text != it.original }
    val accepted = vm.comments.count { it.status == CommentStatus.ACCEPTED && it.original.isNotEmpty() }
    val report = remember(vm.comments.toList(), vm.blocks.toList()) { vm.report() }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxWidth(0.97f).fillMaxHeight(0.94f).clip(RoundedCornerShape(16.dp))
                .background(Neon.Panel).border(1.dp, Neon.Green.copy(alpha = 0.7f), RoundedCornerShape(16.dp))
        ) {
            HudTopBar("DOKUMEN LENGKAP", "${d.name} · $changed blok diubah · $accepted pembetulan diterima", onDismiss)
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                NeonChip("DOKUMEN", tab == 0, Neon.Green) { tab = 0 }
                NeonChip("PERUBAHAN (${vm.snapshots.size})", tab == 1, Neon.Green) { tab = 1 }
                NeonChip("MAKLUM BALAS", tab == 2, Neon.Green) { tab = 2 }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (tab) {
                    0 -> LazyColumn(
                        Modifier.fillMaxSize(), contentPadding = PaddingValues(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(vm.blocks.toList(), key = { it.id }) { b ->
                            val mod = b.text != b.original
                            Column(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                                    .background(if (mod) Neon.Green.copy(alpha = 0.06f) else Color.Transparent)
                                    .border(1.dp, if (mod) Neon.Green.copy(alpha = 0.6f) else Neon.Cyan.copy(alpha = 0.12f), RoundedCornerShape(8.dp))
                                    .padding(10.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(b.label.uppercase(), color = Neon.Cyan, fontFamily = Mono, fontSize = 9.sp)
                                    if (mod) { Spacer(Modifier.width(6.dp)); TagPill("DIUBAH", Neon.Green) }
                                }
                                Text(diffHighlight(b.original, b.text), color = Neon.Text, fontSize = 14.sp, lineHeight = 20.sp)
                            }
                        }
                    }
                    1 -> Column(Modifier.fillMaxSize()) {
                        if (vm.snapBusy) BusyBar("Menjana gambar bahagian yang ditukar…")
                        if (!vm.snapBusy && vm.snapshots.isEmpty()) {
                            Text(
                                "Tiada perubahan untuk dipaparkan. Terima pembetulan di Skrin 2 dahulu.",
                                color = Neon.Dim, fontSize = 13.sp, modifier = Modifier.padding(16.dp)
                            )
                        }
                        LazyColumn(
                            Modifier.fillMaxSize(), contentPadding = PaddingValues(10.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            items(vm.snapshots.toList(), key = { it.commentId }) { snap ->
                                Column(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                        .border(1.dp, Neon.Green.copy(alpha = 0.5f), RoundedCornerShape(10.dp)).padding(8.dp)
                                ) {
                                    Text(snap.title, color = Neon.Green, fontFamily = Mono, fontSize = 11.sp)
                                    Spacer(Modifier.height(6.dp))
                                    snap.crop?.let { c ->
                                        val img = remember(c) { c.asImageBitmap() }
                                        Text("LOKASI DALAM DOKUMEN ASAL", color = Neon.Dim, fontFamily = Mono, fontSize = 9.sp)
                                        Image(img, null, contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)))
                                        Spacer(Modifier.height(6.dp))
                                    }
                                    val card = remember(snap.card) { snap.card.asImageBitmap() }
                                    Image(card, null, contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)))
                                }
                            }
                        }
                    }
                    else -> SelectionContainer(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)) {
                        Text(report, color = Neon.Text, fontFamily = Mono, fontSize = 11.sp, lineHeight = 16.sp)
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                NeonButton("SIMPAN DOKUMEN", icon = Icons.Filled.Save, accent = Neon.Cyan, filled = true, compact = true, onClick = onSaveDoc)
                NeonButton("SIMPAN GAMBAR PERUBAHAN (PDF)", icon = Icons.Filled.PhotoLibrary, accent = Neon.Magenta, compact = true,
                    enabled = vm.snapshots.isNotEmpty() && !vm.snapBusy, onClick = onSaveSnaps)
                NeonButton("SIMPAN MAKLUM BALAS", icon = Icons.Filled.Summarize, accent = Neon.Violet, compact = true, onClick = onSaveReport)
                NeonButton("SIMPAN KE BOX", icon = Icons.Filled.CloudUpload, accent = Neon.Green, compact = true, onClick = onSaveBox)
                NeonButton("KONGSI", icon = Icons.Filled.Share, accent = Neon.Amber, compact = true, onClick = onShare)
            }
        }
    }
}

/** Tonjolkan bahagian teks yang berubah (hijau) berbanding teks asal. */
private fun diffHighlight(orig: String, now: String): AnnotatedString = buildAnnotatedString {
    append(now)
    if (orig == now) return@buildAnnotatedString
    var p = 0
    while (p < orig.length && p < now.length && orig[p] == now[p]) p++
    var s = 0
    while (s < orig.length - p && s < now.length - p && orig[orig.length - 1 - s] == now[now.length - 1 - s]) s++
    val end = now.length - s
    if (end > p) addStyle(SpanStyle(background = Neon.Green.copy(alpha = 0.28f), color = Neon.Green), p, end)
}

// ============================================================ BUILD
@Composable
private fun BuildDialog(vm: DocViewModel, onDismiss: () -> Unit, onSaveCopy: () -> Unit) {
    val d = vm.doc ?: return
    val applied = vm.changes.filter { it.status != "CADANGAN" }
    val src = vm.source
    val idle = vm.busy == null && !vm.builtBusy
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Neon.PanelHi,
        icon = { Icon(Icons.Filled.Build, null, tint = Neon.After) },
        title = { Text("BUILD DOKUMEN", fontFamily = Mono, color = Neon.After, fontSize = 16.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "${applied.size} perubahan akan dimasukkan ke dalam ${d.name}. Format fail kekal (${d.type.label}).",
                    color = Neon.Text, fontSize = 13.sp
                )
                if (applied.isEmpty()) Text("Belum ada perubahan diterima — terima pembetulan di Skrin 2 dahulu.", color = Neon.Amber, fontSize = 12.sp)
                Text(
                    "Lokasi fail asal: " + when {
                        src?.uri != null -> "telefon"
                        src?.boxPath != null -> "Box › ${src.boxPath}"
                        else -> "tiada (fail dikongsi / teks OCR)"
                    },
                    color = Neon.Dim, fontFamily = Mono, fontSize = 11.sp
                )
                NeonButton(
                    "GANTI FAIL ASAL", Modifier.fillMaxWidth(), Icons.Filled.Build, Neon.After, filled = true,
                    enabled = src != null && applied.isNotEmpty() && idle
                ) { onDismiss(); vm.buildReplaceOriginal() }
                NeonButton("SIMPAN SALINAN BAHARU", Modifier.fillMaxWidth(), Icons.Filled.Save, Neon.Cyan, enabled = applied.isNotEmpty() && idle) {
                    onDismiss(); onSaveCopy()
                }
                NeonButton("SIMPAN KE BOX", Modifier.fillMaxWidth(), Icons.Filled.CloudUpload, Neon.Green, enabled = applied.isNotEmpty() && idle) {
                    onDismiss(); vm.saveToBox(0)
                }
                if (vm.buildBackup != null) {
                    NeonButton("PULIHKAN FAIL ASAL (BATAL BUILD)", Modifier.fillMaxWidth(), Icons.AutoMirrored.Filled.Undo, Neon.Amber, enabled = idle) {
                        onDismiss(); vm.undoBuild()
                    }
                }
                Text(
                    "GANTI FAIL ASAL menulis terus ke fail asal, kemudian fail itu menjadi dokumen ASAL baharu. " +
                        "Salinan sebelum BUILD disimpan dalam apps supaya boleh dipulihkan.",
                    color = Neon.Dim, fontSize = 11.sp, lineHeight = 15.sp
                )
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("TUTUP", color = Neon.Dim, fontFamily = Mono) } }
    )
}

// ============================================================ MERMAID
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun MermaidDialog(code: String, onDismiss: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    var showCode by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxWidth(0.96f).fillMaxHeight(0.9f).clip(RoundedCornerShape(16.dp))
                .background(Neon.Panel).border(1.dp, Neon.Green.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
        ) {
            HudTopBar("DIAGRAM DIPERBAIKI", "Mermaid · dijana Claude", onDismiss) {
                IconButton(onClick = { clipboard.setText(AnnotatedString(code)) }) {
                    Icon(Icons.Filled.ContentCopy, "Salin", tint = Neon.Green)
                }
            }
            Row(Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                NeonChip("PRATONTON", !showCode, Neon.Green) { showCode = false }
                NeonChip("KOD", showCode, Neon.Green) { showCode = true }
            }
            if (showCode) {
                SelectionContainer(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)) {
                    Text(code, color = Neon.Text, fontFamily = Term, fontSize = 12.sp)
                }
            } else {
                val html = remember(code) {
                    val esc = code.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                    """<!DOCTYPE html><html><head><meta name="viewport" content="width=device-width, initial-scale=1">
<style>body{background:#061A0F;color:#E0FFEE;margin:0;padding:12px;font-family:sans-serif}</style>
<script src="https://cdn.jsdelivr.net/npm/mermaid@11/dist/mermaid.min.js"></script></head>
<body><pre class="mermaid">$esc</pre>
<script>mermaid.initialize({startOnLoad:true,theme:'dark'});</script></body></html>"""
                }
                AndroidView(
                    factory = { c ->
                        WebView(c).apply {
                            settings.javaScriptEnabled = true
                            settings.builtInZoomControls = true
                            settings.displayZoomControls = false
                            setBackgroundColor(android.graphics.Color.TRANSPARENT)
                            loadDataWithBaseURL("https://cdn.jsdelivr.net/", html, "text/html", "UTF-8", null)
                        }
                    },
                    modifier = Modifier.fillMaxSize().padding(8.dp)
                )
            }
        }
    }
}
