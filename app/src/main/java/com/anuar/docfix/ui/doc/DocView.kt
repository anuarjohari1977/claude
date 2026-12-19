package com.anuar.docfix.ui.doc

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.anuar.docfix.doc.DocBlock
import com.anuar.docfix.doc.DocType
import com.anuar.docfix.doc.PdfPageRenderer
import com.anuar.docfix.ui.theme.Mono
import com.anuar.docfix.ui.theme.Neon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Paparan dokumen ASAL (rupa sebenar fail):
 * PDF → setiap halaman dipapar; Word → susun atur dokumen (mammoth, offline);
 * gambar → gambar; Slides/teks → kad halaman putih.
 */
@Composable
fun OriginalDocView(
    type: DocType,
    bytes: ByteArray,
    blocks: List<DocBlock>,
    previews: List<Bitmap>,
    modifier: Modifier = Modifier
) {
    when (type) {
        DocType.PDF -> PdfPagesView(bytes, modifier)
        DocType.DOCX -> DocxWebView(bytes, modifier)
        DocType.DIAGRAM_IMAGE -> LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(8.dp)) {
            items(previews) { bmp ->
                val img = remember(bmp) { bmp.asImageBitmap() }
                Image(img, null, contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)))
            }
        }
        else -> PaperTextView(type, blocks, modifier)
    }
}

/** Semua halaman PDF, dipapar ketika ditatal (jimat memori). */
@Composable
private fun PdfPagesView(bytes: ByteArray, modifier: Modifier) {
    val ctx = LocalContext.current
    val renderer = remember(bytes) {
        try { PdfPageRenderer(ctx, bytes) } catch (_: Throwable) { null }
    }
    DisposableEffect(renderer) { onDispose { renderer?.close() } }
    if (renderer == null) {
        Box(modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
            Text("PDF tidak dapat dipaparkan.", color = Neon.Dim)
        }
        return
    }
    val count = remember(renderer) { renderer.pageCount }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(count) { idx ->
            val aspect = remember(renderer, idx) { renderer.aspect(idx) }
            val bmp by produceState<Bitmap?>(null, renderer, idx) {
                value = withContext(Dispatchers.IO) { renderer.render(idx, 1100) }
            }
            Box(
                Modifier.fillMaxWidth().aspectRatio(1f / aspect).clip(RoundedCornerShape(6.dp)).background(Color.White),
                contentAlignment = Alignment.BottomEnd
            ) {
                bmp?.let { b ->
                    val img = remember(b) { b.asImageBitmap() }
                    Image(img, null, contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxSize())
                }
                Text(
                    "${idx + 1}/$count", color = Color.White, fontFamily = Mono, fontSize = 10.sp,
                    modifier = Modifier.padding(6.dp).clip(RoundedCornerShape(4.dp)).background(Color(0x99000000)).padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
    }
}

/** Dokumen Word dipapar seperti asal menggunakan mammoth.js (dibungkus dalam apps, tanpa internet). */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun DocxWebView(bytes: ByteArray, modifier: Modifier) {
    val b64 = remember(bytes) { Base64.encodeToString(bytes, Base64.NO_WRAP) }
    val html = """<!DOCTYPE html><html><head><meta name="viewport" content="width=device-width, initial-scale=1">
<style>
body{margin:0;background:#0b1f14;font-family:'Times New Roman',serif}
#page{background:#fff;color:#111;margin:10px;padding:28px 24px;border-radius:6px;line-height:1.45;font-size:15px}
table{border-collapse:collapse;width:100%;margin:8px 0}td,th{border:1px solid #999;padding:4px 6px;vertical-align:top}
img{max-width:100%;height:auto}h1,h2,h3{color:#1f3864}p{margin:6px 0}
#msg{color:#7BA892;font-family:monospace;padding:16px}
</style>
<script src="file:///android_asset/mammoth.browser.min.js"></script></head>
<body><div id="msg">Memaparkan dokumen Word…</div><div id="page" style="display:none"></div>
<script>
function b64ToBuf(b){var s=atob(b),n=s.length,a=new Uint8Array(n);for(var i=0;i<n;i++)a[i]=s.charCodeAt(i);return a.buffer;}
try{
 mammoth.convertToHtml({arrayBuffer:b64ToBuf(Doc.data())}).then(function(r){
  var p=document.getElementById('page');p.innerHTML=r.value;p.style.display='block';document.getElementById('msg').style.display='none';
 }).catch(function(e){document.getElementById('msg').innerText='Gagal papar: '+e;});
}catch(e){document.getElementById('msg').innerText='Gagal papar: '+e;}
</script></body></html>"""
    AndroidView(
        factory = { c ->
            WebView(c).apply {
                settings.javaScriptEnabled = true
                settings.allowFileAccess = true
                settings.builtInZoomControls = true
                settings.displayZoomControls = false
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                webViewClient = WebViewClient()
                addJavascriptInterface(DocxBridge(b64), "Doc")
                loadDataWithBaseURL("file:///android_asset/", html, "text/html", "UTF-8", null)
            }
        },
        update = { wv ->
            val tag = b64.hashCode()
            if (wv.tag != tag) {
                if (wv.tag != null) {
                    wv.removeJavascriptInterface("Doc")
                    wv.addJavascriptInterface(DocxBridge(b64), "Doc")
                    wv.loadDataWithBaseURL("file:///android_asset/", html, "text/html", "UTF-8", null)
                }
                wv.tag = tag
            }
        },
        modifier = modifier.fillMaxSize()
    )
}

private class DocxBridge(private val b64: String) {
    @JavascriptInterface
    fun data(): String = b64
}

/** Slides / teks: kad "kertas" putih, dikumpul ikut slaid atau halaman. */
@Composable
private fun PaperTextView(type: DocType, blocks: List<DocBlock>, modifier: Modifier) {
    val groups = remember(blocks) {
        if (type == DocType.PPTX) blocks.groupBy { it.label }.toList() else listOf("" to blocks)
    }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(groups) { (label, bs) ->
            Column(
                Modifier.fillMaxWidth()
                    .then(if (type == DocType.PPTX) Modifier.aspectRatio(16f / 9f) else Modifier)
                    .clip(RoundedCornerShape(6.dp)).background(Color.White).padding(14.dp)
            ) {
                if (label.isNotEmpty()) Text(label.uppercase(), color = Color(0xFF1F3864), fontFamily = Mono, fontSize = 10.sp)
                bs.forEachIndexed { i, b ->
                    Text(
                        b.text, color = Color(0xFF111111),
                        fontSize = if (type == DocType.PPTX && i == 0) 17.sp else 13.sp,
                        fontWeight = if (type == DocType.PPTX && i == 0) FontWeight.Bold else FontWeight.Normal,
                        fontFamily = if (type == DocType.TEXT || type == DocType.DIAGRAM_TEXT) Mono else null,
                        modifier = Modifier.padding(vertical = 2.dp)
                    )
                }
            }
        }
    }
}
