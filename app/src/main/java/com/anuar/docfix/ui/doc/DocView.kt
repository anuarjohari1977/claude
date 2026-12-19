package com.anuar.docfix.ui.doc

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.RectF
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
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
import org.json.JSONArray
import org.json.JSONObject

/**
 * Penanda kotak pada dokumen.
 * [text] = teks yang ditanda (Word/teks); [page] + [rects] = kotak pada halaman PDF (unit point).
 * [kind]: 0 = belum diterima (jingga putus-putus), 1 = SEBELUM (jingga), 2 = SELEPAS (biru).
 */
data class MarkSpec(
    val key: String,
    val text: String,
    val kind: Int,
    val page: Int = -1,
    val rects: List<RectF> = emptyList()
)

private fun markColor(kind: Int) = if (kind == 2) Neon.After else Neon.Before

/**
 * Paparan dokumen ASAL (rupa sebenar fail) dengan penanda kotak.
 * PDF → setiap halaman; Word → mammoth.js (offline); gambar → gambar; Slides/teks → kertas putih.
 * [onlyPage] (PDF) = papar satu halaman sahaja (untuk paparan BANDING).
 */
@Composable
fun OriginalDocView(
    type: DocType,
    bytes: ByteArray,
    blocks: List<DocBlock>,
    previews: List<Bitmap>,
    modifier: Modifier = Modifier,
    marks: List<MarkSpec> = emptyList(),
    focusKey: String? = null,
    onlyPage: Int? = null
) {
    when (type) {
        DocType.PDF -> PdfPagesView(bytes, marks, focusKey, onlyPage, modifier)
        DocType.DOCX -> MarkedWebView(docxB64 = remember(bytes) { Base64.encodeToString(bytes, Base64.NO_WRAP) }, bodyHtml = null, marks = marks, focusKey = focusKey, modifier = modifier)
        DocType.DIAGRAM_IMAGE -> LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(8.dp)) {
            items(previews) { bmp ->
                val img = remember(bmp) { bmp.asImageBitmap() }
                Image(img, null, contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)))
            }
        }
        else -> MarkedWebView(docxB64 = null, bodyHtml = remember(blocks, type) { paperHtml(type, blocks) }, marks = marks, focusKey = focusKey, modifier = modifier)
    }
}

/** Halaman PDF (dipapar ketika ditatal) dengan kotak penanda dilukis di atas halaman. */
@Composable
private fun PdfPagesView(bytes: ByteArray, marks: List<MarkSpec>, focusKey: String?, onlyPage: Int?, modifier: Modifier) {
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
    val pages = remember(count, onlyPage) {
        if (onlyPage != null && onlyPage in 1..count) listOf(onlyPage - 1) else (0 until count).toList()
    }
    val byPage = remember(marks) { marks.filter { it.page > 0 && it.rects.isNotEmpty() }.groupBy { it.page - 1 } }
    val listState = rememberLazyListState()
    LaunchedEffect(focusKey, pages) {
        val m = marks.firstOrNull { it.key == focusKey } ?: return@LaunchedEffect
        val idx = pages.indexOf(m.page - 1)
        if (idx >= 0) listState.animateScrollToItem(idx)
    }
    LazyColumn(modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(pages) { idx ->
            val aspect = remember(renderer, idx) { renderer.aspect(idx) }
            val pw = remember(renderer, idx) { renderer.pageWidth(idx) }
            val bmp by produceState<Bitmap?>(null, renderer, idx) {
                value = withContext(Dispatchers.IO) { renderer.render(idx, 1100) }
            }
            val pageMarks = byPage[idx].orEmpty()
            Box(
                Modifier.fillMaxWidth().aspectRatio(1f / aspect).clip(RoundedCornerShape(6.dp)).background(Color.White),
                contentAlignment = Alignment.BottomEnd
            ) {
                bmp?.let { b ->
                    val img = remember(b) { b.asImageBitmap() }
                    Image(img, null, contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxSize())
                }
                if (pageMarks.isNotEmpty()) {
                    Canvas(Modifier.matchParentSize()) {
                        val s = size.width / pw
                        val stroke = 2.5.dp.toPx()
                        for (m in pageMarks) {
                            val c = markColor(m.kind)
                            val focused = m.key == focusKey
                            for (r in m.rects) {
                                val tl = Offset((r.left - 3f) * s, (r.top - 2f) * s)
                                val sz = Size((r.width() + 6f) * s, (r.height() + 4f) * s)
                                drawRect(c.copy(alpha = if (focused) 0.22f else 0.12f), tl, sz)
                                drawRect(c, tl, sz, style = Stroke(if (focused) stroke * 1.6f else stroke))
                            }
                        }
                    }
                }
                Text(
                    "${idx + 1}/$count", color = Color.White, fontFamily = Mono, fontSize = 10.sp,
                    modifier = Modifier.padding(6.dp).clip(RoundedCornerShape(4.dp)).background(Color(0x99000000)).padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
    }
}

private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

/** HTML "kertas" untuk Slides / teks. */
private fun paperHtml(type: DocType, blocks: List<DocBlock>): String = buildString {
    if (type == DocType.PPTX) {
        blocks.groupBy { it.label }.forEach { (label, bs) ->
            append("<div class='slide'><div class='lbl'>").append(esc(label.uppercase())).append("</div>")
            bs.forEachIndexed { i, b ->
                append(if (i == 0) "<h3>" else "<p>").append(esc(b.text).replace("\n", "<br>")).append(if (i == 0) "</h3>" else "</p>")
            }
            append("</div>")
        }
    } else {
        append("<div class='paper mono'>")
        blocks.forEach { b -> append("<p>").append(esc(b.text).replace("\n", "<br>")).append("</p>") }
        append("</div>")
    }
}

/**
 * WebView yang memaparkan Word (mammoth.js, offline) atau HTML "kertas",
 * kemudian membalut teks bertanda dengan kotak jingga/biru dan menatal ke penanda fokus.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun MarkedWebView(docxB64: String?, bodyHtml: String?, marks: List<MarkSpec>, focusKey: String?, modifier: Modifier) {
    val marksJson = remember(marks) {
        JSONArray().apply {
            marks.filter { it.text.isNotBlank() }.forEach {
                put(JSONObject().put("t", it.text).put("c", "m${it.kind}").put("k", it.key))
            }
        }.toString()
    }
    val html = remember(docxB64 != null, bodyHtml) {
        """<!DOCTYPE html><html><head><meta name="viewport" content="width=device-width, initial-scale=1">
<style>
body{margin:0;background:#0b1f14;font-family:'Times New Roman',serif}
#page{background:#fff;color:#111;margin:10px;padding:26px 22px;border-radius:6px;line-height:1.5;font-size:15px}
table{border-collapse:collapse;width:100%;margin:8px 0}td,th{border:1px solid #999;padding:4px 6px;vertical-align:top}
img{max-width:100%;height:auto}h1,h2,h3{color:#1f3864}p{margin:6px 0}
.slide{background:#fff;color:#111;margin:0 0 12px;padding:16px;border-radius:6px;aspect-ratio:16/9;overflow:auto}
.lbl{font:10px monospace;color:#1f3864;margin-bottom:6px}.mono p{font-family:monospace;font-size:13px}
.m0{outline:2px dashed #E8A33D;background:rgba(232,163,61,.12);border-radius:2px}
.m1{outline:2.5px solid #E8A33D;background:rgba(232,163,61,.18);border-radius:2px}
.m2{outline:2.5px solid #4A7FD1;background:rgba(74,127,209,.16);border-radius:2px}
.focus{outline-width:4px;box-shadow:0 0 0 6px rgba(74,127,209,.25)}
#msg{color:#7BA892;font-family:monospace;padding:16px}
</style>
<script src="file:///android_asset/mammoth.browser.min.js"></script></head>
<body><div id="msg">Memaparkan dokumen…</div><div id="page" style="display:none"></div>
<script>
function b64ToBuf(b){var s=atob(b),n=s.length,a=new Uint8Array(n);for(var i=0;i<n;i++)a[i]=s.charCodeAt(i);return a.buffer;}
function norm(s){return s.replace(/\s+/g,' ').trim();}
function boxText(root,snippet,cls){
 var q=norm(snippet);if(!q)return null;
 var w=document.createTreeWalker(root,NodeFilter.SHOW_TEXT,null),text='',map=[];
 while(w.nextNode()){var n=w.currentNode,v=n.nodeValue;
  if(n.parentNode&&n.parentNode.className&&(''+n.parentNode.className).indexOf('m')===0)continue;
  for(var i=0;i<v.length;i++){var ch=v[i];
   if(/\s/.test(ch)){if(text.length&&text[text.length-1]!==' '){text+=' ';map.push([n,i]);}}
   else{text+=ch;map.push([n,i]);}}}
 var lt=text.toLowerCase(),idx=lt.indexOf(q.toLowerCase());
 if(idx<0&&q.length>30){q=q.substring(0,30);idx=lt.indexOf(q.toLowerCase());}
 if(idx<0)return null;
 var s=map[idx],e=map[idx+q.length-1];
 try{var r=document.createRange();r.setStart(s[0],s[1]);r.setEnd(e[0],e[1]+1);
  var sp=document.createElement('span');sp.className=cls;sp.appendChild(r.extractContents());r.insertNode(sp);return sp;}catch(err){return null;}
}
function applyMarks(){
 var p=document.getElementById('page');p.style.display='block';document.getElementById('msg').style.display='none';
 var ms=JSON.parse(Doc.marks()),fk=Doc.focus(),target=null;
 for(var i=0;i<ms.length;i++){var el=boxText(p,ms[i].t,ms[i].c);if(el&&ms[i].k===fk){el.className+=' focus';target=el;}}
 if(target)setTimeout(function(){target.scrollIntoView({block:'center'});},120);
}
try{
 if(Doc.isDocx()){
  mammoth.convertToHtml({arrayBuffer:b64ToBuf(Doc.data())}).then(function(r){document.getElementById('page').innerHTML=r.value;applyMarks();})
  .catch(function(e){document.getElementById('msg').innerText='Gagal papar: '+e;});
 }else{document.getElementById('page').innerHTML=Doc.data();document.getElementById('page').style.background='transparent';document.getElementById('page').style.padding='0';applyMarks();}
}catch(e){document.getElementById('msg').innerText='Gagal papar: '+e;}
</script></body></html>"""
    }
    val bridge = remember(docxB64, bodyHtml, marksJson, focusKey) { DocBridge(docxB64, bodyHtml ?: "", marksJson, focusKey ?: "") }
    AndroidView(
        factory = { c ->
            WebView(c).apply {
                settings.javaScriptEnabled = true
                settings.allowFileAccess = true
                settings.builtInZoomControls = true
                settings.displayZoomControls = false
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                webViewClient = WebViewClient()
            }
        },
        update = { wv ->
            if (wv.tag !== bridge) {
                wv.tag = bridge
                wv.removeJavascriptInterface("Doc")
                wv.addJavascriptInterface(bridge, "Doc")
                wv.loadDataWithBaseURL("file:///android_asset/", html, "text/html", "UTF-8", null)
            }
        },
        modifier = modifier.fillMaxSize()
    )
}

private class DocBridge(private val docx: String?, private val body: String, private val marks: String, private val focus: String) {
    @JavascriptInterface fun isDocx(): Boolean = docx != null
    @JavascriptInterface fun data(): String = docx ?: body
    @JavascriptInterface fun marks(): String = marks
    @JavascriptInterface fun focus(): String = focus
}
