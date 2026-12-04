package com.anuar.docfix.ui.image

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.InvertColors
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.anuar.docfix.Handoff
import com.anuar.docfix.image.ImageTools
import com.anuar.docfix.image.MaskItem
import com.anuar.docfix.ui.components.*
import com.anuar.docfix.ui.theme.Mono
import com.anuar.docfix.ui.theme.Neon
import com.anuar.docfix.util.CreateFileContract
import com.anuar.docfix.util.FileUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun ImageRepairScreen(onBack: () -> Unit, onSendToDoc: (String) -> Unit, vm: ImageViewModel = viewModel()) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var tab by rememberSaveable { mutableStateOf(ImageTab.REMOVE) }
    var brush by remember { mutableFloatStateOf(36f) }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.load(uri)
    }
    val save = rememberLauncherForActivityResult(CreateFileContract()) { uri ->
        if (uri != null) scope.launch {
            try {
                val bytes = vm.exportPng()
                withContext(Dispatchers.IO) { FileUtil.write(ctx, uri, bytes) }
                snackbar.showSnackbar("✓ Gambar disimpan")
            } catch (e: Exception) {
                snackbar.showSnackbar("Gagal simpan: ${e.message}")
            }
        }
    }
    val pendingUri = Handoff.imageUri
    LaunchedEffect(pendingUri) {
        if (pendingUri != null) { Handoff.imageUri = null; vm.load(pendingUri) }
    }
    val msg = vm.message
    LaunchedEffect(msg) {
        if (msg != null) { snackbar.showSnackbar(msg); vm.message = null }
    }

    val bmp = vm.bitmap
    Scaffold(
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = {
            SnackbarHost(snackbar) { data ->
                Snackbar(data, containerColor = Neon.PanelHi, contentColor = Neon.Text, actionColor = Neon.Magenta)
            }
        }
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            HudTopBar("PEMBAIKAN GAMBAR", if (bmp != null) vm.name else "Edit · Buang objek · OCR", onBack) {
                IconButton(onClick = { pick.launch(arrayOf("image/*")) }) {
                    Icon(Icons.Filled.FolderOpen, "Buka", tint = Neon.Magenta)
                }
                if (bmp != null) {
                    IconButton(onClick = { vm.undo() }, enabled = vm.canUndo) {
                        Icon(Icons.AutoMirrored.Filled.Undo, "Undo", tint = if (vm.canUndo) Neon.Magenta else Neon.Dim)
                    }
                    IconButton(onClick = { save.launch("${vm.name}_diperbaiki.png" to "image/png") }) {
                        Icon(Icons.Filled.Save, "Simpan", tint = Neon.Magenta)
                    }
                }
            }
            vm.busy?.let { BusyBar(it) }

            if (bmp == null) {
                EmptyImageState { pick.launch(arrayOf("image/*")) }
            } else {
                val brushPx = with(LocalDensity.current) { brush.dp.toPx() }
                val filter = if (tab == ImageTab.EDIT && vm.adjusting)
                    ColorFilter.colorMatrix(ColorMatrix(ImageTools.colorMatrix(vm.brightness, vm.contrast, vm.saturation).array))
                else null
                Box(
                    Modifier.weight(1f).fillMaxWidth().padding(8.dp).clip(RoundedCornerShape(12.dp))
                        .background(Color.Black.copy(alpha = 0.35f))
                        .border(1.dp, Neon.Magenta.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                ) {
                    ImageCanvas(
                        bitmap = bmp, mask = vm.mask,
                        drawEnabled = tab == ImageTab.REMOVE && vm.busy == null,
                        brushPx = brushPx, colorFilter = filter,
                        onStroke = { vm.addStroke(it) },
                        modifier = Modifier.fillMaxSize()
                    )
                    Text(
                        "${bmp.width}×${bmp.height}", color = Neon.Dim, fontFamily = Mono, fontSize = 10.sp,
                        modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)
                    )
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    NeonButton("BUANG", Modifier.weight(1f), Icons.Filled.Brush, Neon.Magenta, filled = tab == ImageTab.REMOVE, compact = true) { tab = ImageTab.REMOVE }
                    NeonButton("EDIT", Modifier.weight(1f), Icons.Filled.Tune, Neon.Cyan, filled = tab == ImageTab.EDIT, compact = true) { tab = ImageTab.EDIT }
                    NeonButton("OCR", Modifier.weight(1f), Icons.Filled.TextFields, Neon.Amber, filled = tab == ImageTab.OCR, compact = true) { tab = ImageTab.OCR }
                }
                Column(
                    Modifier.fillMaxWidth().heightIn(max = if (tab == ImageTab.OCR) 400.dp else 280.dp)
                        .verticalScroll(rememberScrollState()).padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    when (tab) {
                        ImageTab.REMOVE -> RemovePanel(vm, brush) { brush = it }
                        ImageTab.EDIT -> EditPanel(vm)
                        ImageTab.OCR -> OcrPanel(vm, onSendToDoc)
                    }
                }
            }
        }
    }
}

@Composable
private fun RemovePanel(vm: ImageViewModel, brush: Float, onBrush: (Float) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val idle = vm.busy == null
    Text("Lorek kawasan yang hendak dibuang dengan jari, atau minta Claude cari objek tersebut.", color = Neon.Dim, fontSize = 12.sp)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("BERUS", color = Neon.Magenta, fontFamily = Mono, fontSize = 11.sp, modifier = Modifier.width(56.dp))
        Slider(
            value = brush, onValueChange = onBrush, valueRange = 8f..120f, modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(thumbColor = Neon.Magenta, activeTrackColor = Neon.Magenta, inactiveTrackColor = Neon.Panel)
        )
        Text("${brush.toInt()}", color = Neon.Text, fontFamily = Mono, fontSize = 11.sp, modifier = Modifier.width(32.dp), textAlign = TextAlign.End)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        NeonButton("BUANG KAWASAN", Modifier.weight(1f), Icons.Filled.AutoFixHigh, Neon.Magenta, filled = true,
            enabled = idle && vm.mask.isNotEmpty()) { vm.inpaint() }
        NeonButton("UNDO", icon = Icons.AutoMirrored.Filled.Undo, accent = Neon.Dim, compact = true, enabled = vm.mask.isNotEmpty()) { vm.undoMask() }
        NeonButton("", icon = Icons.Filled.DeleteSweep, accent = Neon.Red, compact = true, enabled = vm.mask.isNotEmpty()) { vm.clearMask() }
    }
    OutlinedTextField(
        value = query, onValueChange = { query = it }, singleLine = true,
        label = { Text("Apa hendak dibuang? (cth: orang, tulisan, logo, kabel)") },
        colors = neonFieldColors(), modifier = Modifier.fillMaxWidth()
    )
    NeonButton("CARI DENGAN AI (CLAUDE)", Modifier.fillMaxWidth(), Icons.Filled.Search, Neon.Violet, enabled = idle) { vm.aiFind(query) }
    Text("Tip: objek kecil dengan latar ringkas memberi hasil terbaik. Tekan UNDO di atas jika tidak puas hati.", color = Neon.Dim, fontSize = 11.sp)
}

@Composable
private fun EditPanel(vm: ImageViewModel) {
    val idle = vm.busy == null
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        NeonButton("PUTAR", icon = Icons.Filled.Refresh, compact = true, enabled = idle) { vm.rotate() }
        NeonButton("FLIP", icon = Icons.Filled.Flip, compact = true, enabled = idle) { vm.flip() }
        NeonButton("KELABU", icon = Icons.Filled.InvertColors, compact = true, enabled = idle) { vm.grayscale() }
        NeonButton("TAJAM", icon = Icons.Filled.AutoFixHigh, compact = true, enabled = idle) { vm.sharpen() }
        NeonButton("IMBAS DOKUMEN", icon = Icons.Filled.DocumentScanner, accent = Neon.Amber, compact = true, enabled = idle) { vm.scanDoc() }
        NeonButton("ASAL", icon = Icons.Filled.Restore, accent = Neon.Dim, compact = true, enabled = idle) { vm.resetOriginal() }
    }
    SliderRow("CERAH", vm.brightness, -100f..100f) { vm.brightness = it }
    SliderRow("KONTRAS", vm.contrast, 0.5f..2f) { vm.contrast = it }
    SliderRow("WARNA", vm.saturation, 0f..2f) { vm.saturation = it }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        NeonButton("SET SEMULA", Modifier.weight(1f), accent = Neon.Dim, compact = true, enabled = vm.adjusting) { vm.resetAdjust() }
        NeonButton("GUNA", Modifier.weight(1f), Icons.Filled.Check, Neon.Green, filled = true, compact = true, enabled = vm.adjusting && idle) { vm.applyAdjust() }
    }
}

@Composable
private fun SliderRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Neon.Cyan, fontFamily = Mono, fontSize = 11.sp, modifier = Modifier.width(70.dp))
        Slider(
            value = value, onValueChange = onChange, valueRange = range, modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(thumbColor = Neon.Cyan, activeTrackColor = Neon.Cyan, inactiveTrackColor = Neon.Panel)
        )
        Text(String.format("%.1f", value), color = Neon.Text, fontFamily = Mono, fontSize = 11.sp, modifier = Modifier.width(44.dp), textAlign = TextAlign.End)
    }
}

@Composable
private fun OcrPanel(vm: ImageViewModel, onSendToDoc: (String) -> Unit) {
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var fix by rememberSaveable { mutableStateOf(true) }
    val idle = vm.busy == null
    val has = vm.ocrText.isNotBlank()
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        NeonButton("OCR PANTAS", Modifier.weight(1f), Icons.Filled.Bolt, Neon.Amber, compact = true, enabled = idle) { vm.ocrLocal() }
        NeonButton("OCR AI", Modifier.weight(1f), Icons.Filled.AutoAwesome, Neon.Magenta, filled = true, compact = true, enabled = idle) { vm.ocrAi(fix) }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = fix, onCheckedChange = { fix = it }, colors = CheckboxDefaults.colors(checkedColor = Neon.Magenta, uncheckedColor = Neon.Dim))
        Text("OCR AI: betulkan ejaan akibat imbasan", color = Neon.Text, fontSize = 12.sp)
    }
    OutlinedTextField(
        value = vm.ocrText, onValueChange = { vm.ocrText = it },
        label = { Text("Teks dari gambar (boleh diedit)") },
        colors = neonFieldColors(), modifier = Modifier.fillMaxWidth().heightIn(min = 150.dp)
    )
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        NeonButton("SALIN", icon = Icons.Filled.ContentCopy, compact = true, enabled = has) {
            clipboard.setText(AnnotatedString(vm.ocrText)); vm.message = "✓ Teks disalin"
        }
        NeonButton("KONGSI", icon = Icons.Filled.Share, accent = Neon.Violet, compact = true, enabled = has) { FileUtil.shareText(ctx, vm.ocrText) }
        NeonButton("SEMAK DOKUMEN", icon = Icons.AutoMirrored.Filled.Send, accent = Neon.Green, compact = true, enabled = has) { onSendToDoc(vm.ocrText) }
    }
    Text("OCR PANTAS berfungsi tanpa internet. OCR AI lebih tepat untuk tulisan tangan, jadual & gambar kabur.", color = Neon.Dim, fontSize = 11.sp)
}

@Composable
private fun EmptyImageState(onPick: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
    ) {
        Box(
            Modifier.size(110.dp).clip(CircleShape).background(Neon.Magenta.copy(alpha = 0.08f))
                .border(2.dp, Neon.Magenta.copy(alpha = 0.7f), CircleShape),
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Filled.Image, null, tint = Neon.Magenta, modifier = Modifier.size(52.dp)) }
        Spacer(Modifier.height(20.dp))
        GlowText("PILIH GAMBAR", 20.sp, Neon.Magenta)
        Spacer(Modifier.height(8.dp))
        Text(
            "Edit gambar · Buang objek dengan AI · Salin tulisan dalam gambar ke teks",
            color = Neon.Dim, textAlign = TextAlign.Center, fontSize = 13.sp
        )
        Spacer(Modifier.height(24.dp))
        NeonButton("BUKA GALERI / FAIL", Modifier.fillMaxWidth(), Icons.Filled.FolderOpen, Neon.Magenta, filled = true, onClick = onPick)
    }
}

/** Kanvas gambar dengan lapisan topeng (lorekan merah) yang boleh dilukis dengan jari. */
@Composable
private fun ImageCanvas(
    bitmap: Bitmap,
    mask: List<MaskItem>,
    drawEnabled: Boolean,
    brushPx: Float,
    colorFilter: ColorFilter?,
    onStroke: (MaskItem.MaskStroke) -> Unit,
    modifier: Modifier = Modifier
) {
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    var current by remember { mutableStateOf(listOf<Offset>()) }
    val bw = bitmap.width.toFloat()
    val bh = bitmap.height.toFloat()
    val brushState = rememberUpdatedState(brushPx)
    val strokeCb = rememberUpdatedState(onStroke)

    fun scale(): Float = if (viewSize.width == 0 || viewSize.height == 0) 1f
    else min(viewSize.width / bw, viewSize.height / bh)

    fun origin(s: Float) = Offset((viewSize.width - bw * s) / 2f, (viewSize.height - bh * s) / 2f)

    fun toBitmap(p: Offset): Offset {
        val s = scale()
        val o = origin(s)
        return Offset(((p.x - o.x) / s).coerceIn(0f, bw), ((p.y - o.y) / s).coerceIn(0f, bh))
    }

    Canvas(
        modifier
            .onSizeChanged { viewSize = it }
            .pointerInput(drawEnabled, bitmap) {
                if (!drawEnabled) return@pointerInput
                detectDragGestures(
                    onDragStart = { p -> current = listOf(toBitmap(p)) },
                    onDragEnd = {
                        if (current.isNotEmpty()) strokeCb.value(MaskItem.MaskStroke(current, brushState.value / scale()))
                        current = emptyList()
                    },
                    onDragCancel = { current = emptyList() }
                ) { change, _ ->
                    change.consume()
                    current = current + toBitmap(change.position)
                }
            }
    ) {
        val s = scale()
        val o = origin(s)
        drawImage(
            image,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(bitmap.width, bitmap.height),
            dstOffset = IntOffset(o.x.roundToInt(), o.y.roundToInt()),
            dstSize = IntSize((bw * s).roundToInt().coerceAtLeast(1), (bh * s).roundToInt().coerceAtLeast(1)),
            colorFilter = colorFilter
        )
        val maskColor = Color(0xFFFF2B5E).copy(alpha = 0.45f)
        fun map(p: Offset) = Offset(o.x + p.x * s, o.y + p.y * s)
        fun drawStroke(points: List<Offset>, width: Float) {
            if (points.isEmpty()) return
            if (points.size == 1) {
                drawCircle(maskColor, width * s / 2f, map(points[0])); return
            }
            val path = Path()
            val first = map(points[0])
            path.moveTo(first.x, first.y)
            for (k in 1 until points.size) {
                val m = map(points[k]); path.lineTo(m.x, m.y)
            }
            drawPath(path, maskColor, style = Stroke(width = width * s, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        for (item in mask) {
            when (item) {
                is MaskItem.MaskStroke -> drawStroke(item.points, item.width)
                is MaskItem.MaskBox -> {
                    val tl = map(Offset(item.rect.left, item.rect.top))
                    val sz = Size(item.rect.width * s, item.rect.height * s)
                    drawRect(maskColor, tl, sz)
                    drawRect(Neon.Magenta, tl, sz, style = Stroke(2.dp.toPx()))
                }
            }
        }
        if (current.isNotEmpty()) drawStroke(current, brushPx / s)
    }
}
