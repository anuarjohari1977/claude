package com.anuar.docfix.ui.doc

import android.app.Application
import android.net.Uri
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.anuar.docfix.ai.CheckMode
import com.anuar.docfix.ai.Prompts
import com.anuar.docfix.data.ClaudeClient
import com.anuar.docfix.data.Prefs
import com.anuar.docfix.data.str
import com.anuar.docfix.doc.*
import com.anuar.docfix.util.FileUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

class DocViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = Prefs(app)
    private val ctx get() = getApplication<Application>()

    var doc by mutableStateOf<LoadedDoc?>(null)

        private set
    val blocks = mutableStateListOf<DocBlock>()
    val comments = mutableStateListOf<DocComment>()
    var summary by mutableStateOf("")
        private set
    var busy by mutableStateOf<String?>(null)
        private set
    var message by mutableStateOf<String?>(null)
    var selectedCommentId by mutableStateOf<Int?>(null)
    var mermaid by mutableStateOf<String?>(null)
    private var nextId = 1

    /** Dokumen komen / rujukan (Skrin 2). */
    var refDoc by mutableStateOf<LoadedDoc?>(null)
        private set

    val isDiagram get() = doc?.type == DocType.DIAGRAM_IMAGE || doc?.type == DocType.DIAGRAM_TEXT

    fun open(uri: Uri) {
        viewModelScope.launch {
            busy = "Membuka dokumen…"
            try {
                val loaded = withContext(Dispatchers.IO) {
                    val name = FileUtil.displayName(ctx, uri)
                    val mime = FileUtil.mime(ctx, uri) ?: ""
                    DocLoader.load(ctx, name, mime, FileUtil.readBytes(ctx, uri))
                }
                loadDoc(loaded)
                message = when {
                    loaded.needsOcr -> "PDF ini imej imbasan. Tekan butang semakan AI — Claude akan membaca teksnya dahulu."
                    loaded.type == DocType.DIAGRAM_IMAGE -> "Diagram dimuatkan. Tekan SEMAKAN PENUH untuk analisis AI."
                    else -> "${loaded.blocks.size} blok teks dimuatkan."
                }
            } catch (e: Exception) {
                message = "Gagal buka: ${e.message}"
            } finally {
                busy = null
            }
        }
    }

    fun openRef(uri: Uri) {
        viewModelScope.launch {
            busy = "Membuka dokumen komen…"
            try {
                val loaded = withContext(Dispatchers.IO) {
                    val name = FileUtil.displayName(ctx, uri)
                    val mime = FileUtil.mime(ctx, uri) ?: ""
                    DocLoader.load(ctx, name, mime, FileUtil.readBytes(ctx, uri))
                }
                refDoc = loaded
                message = if (doc == null) "Dokumen komen dimuatkan. Sekarang buka dokumen yang hendak dibaiki (Skrin 1)."
                else "Dokumen komen dimuatkan. Tekan BAIKI IKUT KOMEN."
            } catch (e: Exception) {
                message = "Gagal buka dokumen komen: ${e.message}"
            } finally {
                busy = null
            }
        }
    }

    fun openText(name: String, text: String) {
        loadDoc(DocLoader.fromText(name, text))
        message = "Teks dimuatkan — sedia untuk disemak."
    }

    private fun loadDoc(d: LoadedDoc) {
        doc = d
        blocks.clear(); blocks.addAll(d.blocks)
        comments.clear()
        summary = ""; mermaid = null; selectedCommentId = null
    }

    // ------------------------------------------------------------------ SEMAKAN
    fun runCheck(mode: CheckMode) {
        val d = doc ?: return
        if (mode == CheckMode.RUJUKAN) { runRefFix(); return }
        if (mode == CheckMode.QUICK) {
            if (blocks.isEmpty()) { message = "Tiada teks untuk disemak. Guna semakan AI dahulu."; return }
            val found = QuickCheck.run(blocks.toList()) { nextId++ }
            comments.removeAll { it.status == CommentStatus.PENDING && it.source == "PANTAS" }
            comments.addAll(found)
            message = if (found.isEmpty()) "Semakan pantas: tiada isu asas dijumpai." else "Semakan pantas: ${found.size} isu dijumpai."
            return
        }
        val client = clientOrNull() ?: return
        viewModelScope.launch {
            try {
                if (d.needsOcr && blocks.isEmpty()) {
                    busy = "Claude sedang membaca PDF imbasan…"
                    val tb = transcribePdf(client, d)
                    if (tb.isEmpty()) throw Exception("Tiada teks dapat dibaca daripada PDF.")
                    blocks.clear(); blocks.addAll(tb)
                }
                val newComments = mutableListOf<DocComment>()
                val sums = mutableListOf<String>()
                if (d.type == DocType.DIAGRAM_IMAGE) {
                    busy = "Claude sedang menganalisis diagram…"
                    val b64 = withContext(Dispatchers.Default) { FileUtil.bitmapToBase64(d.previews.first(), 1568, 90) }
                    val content = JSONArray()
                        .put(ClaudeClient.image(b64))
                        .put(ClaudeClient.text(Prompts.diagramImage(d, mode)))
                    val raw = client.send(Prompts.system(prefs.language), content, 8000)
                    val json = ClaudeClient.parseJsonLenient(raw) as? JSONObject
                        ?: throw Exception("Format jawapan AI tidak sah")
                    val transcript = json.str("transcript")
                    if (transcript.isNotBlank()) {
                        blocks.clear()
                        blocks.add(DocBlock(0, "Teks dalam diagram", transcript, transcript))
                    }
                    val (cs, s) = parseComments(json)
                    newComments += cs; if (s.isNotBlank()) sums += s
                } else {
                    val chunks = Prompts.chunk(blocks.toList())
                    chunks.forEachIndexed { i, chunk ->
                        busy = "Claude sedang menyemak (${mode.title})… ${i + 1}/${chunks.size}"
                        val raw = client.send(
                            Prompts.system(prefs.language),
                            JSONArray().put(ClaudeClient.text(Prompts.userBlocks(d, mode, chunk))),
                            8000
                        )
                        val (cs, s) = parseComments(ClaudeClient.parseJsonLenient(raw))
                        newComments += cs; if (s.isNotBlank()) sums += s
                    }
                }
                comments.removeAll { it.status == CommentStatus.PENDING }
                comments.addAll(newComments)
                summary = sums.joinToString("\n\n")
                selectedCommentId = null
                message = "${mode.title}: ${newComments.size} komen diterima."
            } catch (e: Exception) {
                message = "Ralat: ${e.message}"
            } finally {
                busy = null
            }
        }
    }

    // ------------------------------------------------------------------ BAIKI IKUT DOKUMEN KOMEN
    private fun runRefFix() {
        val d = doc ?: run { message = "Buka dokumen yang hendak dibaiki di Skrin 1 dahulu."; return }
        val r = refDoc ?: run { message = "Buka dokumen komen di Skrin 2 dahulu."; return }
        val client = clientOrNull() ?: return
        viewModelScope.launch {
            try {
                if (d.needsOcr && blocks.isEmpty()) {
                    busy = "Claude sedang membaca PDF imbasan (Skrin 1)…"
                    val tb = transcribePdf(client, d)
                    if (tb.isEmpty()) throw Exception("Tiada teks dapat dibaca daripada dokumen Skrin 1.")
                    blocks.clear(); blocks.addAll(tb)
                }
                if (blocks.isEmpty()) throw Exception("Dokumen Skrin 1 tiada teks untuk dibaiki.")
                busy = "Menyediakan dokumen komen…"
                // Dokumen komen: PDF/gambar dihantar terus (jadual lebih jelas), lain-lain sebagai teks
                val base = mutableListOf<JSONObject>()
                var refText: String? = r.blocks.joinToString("\n") { it.text }
                when {
                    r.type == DocType.PDF && r.bytes.size < 20 * 1024 * 1024 -> {
                        val b64 = withContext(Dispatchers.Default) { Base64.encodeToString(r.bytes, Base64.NO_WRAP) }
                        base += ClaudeClient.pdf(b64); refText = null
                    }
                    r.type == DocType.DIAGRAM_IMAGE && r.previews.isNotEmpty() -> {
                        val b64 = withContext(Dispatchers.Default) { FileUtil.bitmapToBase64(r.previews.first(), 1568, 92) }
                        base += ClaudeClient.image(b64); refText = null
                    }
                }
                if (refText != null && refText.isBlank()) throw Exception("Dokumen komen tiada teks yang boleh dibaca.")

                val chunks = Prompts.chunk(blocks.toList(), 100_000)
                val found = mutableListOf<DocComment>()
                val sums = mutableListOf<String>()
                chunks.forEachIndexed { i, chunk ->
                    busy = "Claude sedang membaiki dokumen ikut komen… ${i + 1}/${chunks.size} (boleh ambil beberapa minit)"
                    val part = if (chunks.size > 1) " — bahagian ${i + 1} daripada ${chunks.size}; hanya edit blok dalam bahagian ini" else ""
                    val content = JSONArray()
                    base.forEach { content.put(it) }
                    content.put(ClaudeClient.text(Prompts.refUser(d, r.name, refText, chunk, part)))
                    val raw = client.send(Prompts.refSystem(prefs.language), content, 16000)
                    val json = ClaudeClient.parseJsonLenient(raw)
                    val (cs, s) = parseRefItems(json)
                    found += cs; if (s.isNotBlank()) sums += s
                }
                // Buang nota berganda: jika komen ada suntingan, nota "tiada edit" bagi komen sama dibuang
                val withEdits = found.filter { it.original.isNotEmpty() }.map { it.ref }.toSet()
                val seenNotes = mutableSetOf<String>()
                val merged = found.filter { c ->
                    when {
                        c.original.isNotEmpty() -> true
                        c.ref in withEdits -> false
                        else -> seenNotes.add(c.ref)
                    }
                }
                comments.removeAll { it.status == CommentStatus.PENDING }
                comments.addAll(merged)
                summary = sums.joinToString("\n\n")
                selectedCommentId = null
                val refs = merged.map { it.ref }.distinct().size
                message = "Siap: $refs komen diproses, ${merged.count { it.original.isNotEmpty() }} pembetulan sedia untuk diterima."
            } catch (e: Exception) {
                message = "Ralat: ${e.message}"
            } finally {
                busy = null
            }
        }
    }

    private fun parseRefItems(json: Any): Pair<List<DocComment>, String> {
        val items: JSONArray
        val summaryText: String
        when (json) {
            is JSONObject -> { items = json.optJSONArray("items") ?: JSONArray(); summaryText = json.str("summary") }
            is JSONArray -> { items = json; summaryText = "" }
            else -> throw Exception("Format jawapan AI tidak dikenali")
        }
        val out = mutableListOf<DocComment>()
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            val ref = item.str("ref").ifBlank { "${i + 1}" }
            val comment = item.str("comment")
            val status = item.str("status").uppercase().trim().ifBlank { "DONE" }
            val action = item.str("action")
            val sev = item.str("severity").lowercase().trim().ifBlank { "sederhana" }
            val edits = item.optJSONArray("edits") ?: JSONArray()
            var added = 0
            for (j in 0 until edits.length()) {
                val e = edits.optJSONObject(j) ?: continue
                val original = e.str("original")
                if (original.isEmpty()) continue
                var bid = e.optInt("blockId", -1)
                val blk = blocks.firstOrNull { b -> b.id == bid }
                if (blk == null || !blk.text.contains(original, true)) {
                    bid = blocks.firstOrNull { b -> b.text.contains(original) }?.id ?: bid
                }
                out += DocComment(
                    id = nextId++, blockId = bid, category = "KOMEN", severity = sev,
                    original = original, suggestion = e.str("suggestion"), explanation = comment,
                    source = "RUJUKAN", ref = ref, action = action, refStatus = status
                )
                added++
            }
            if (added == 0) {
                out += DocComment(
                    id = nextId++, blockId = -1, category = "KOMEN", severity = sev,
                    original = "", suggestion = "", explanation = comment,
                    source = "RUJUKAN", ref = ref, action = action, refStatus = status
                )
            }
        }
        return out to summaryText
    }

    private fun clientOrNull(): ClaudeClient? {
        val key = prefs.apiKey
        if (key.isBlank()) {
            message = "Sila masukkan Claude API key di Tetapan dahulu."
            return null
        }
        return ClaudeClient(key, prefs.model)
    }

    private fun parseComments(json: Any): Pair<List<DocComment>, String> {
        val arr: JSONArray
        val summaryText: String
        when (json) {
            is JSONObject -> { arr = json.optJSONArray("comments") ?: JSONArray(); summaryText = json.str("summary") }
            is JSONArray -> { arr = json; summaryText = "" }
            else -> throw Exception("Format jawapan AI tidak dikenali")
        }
        val list = mutableListOf<DocComment>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val original = o.str("original")
            var bid = o.optInt("blockId", -1)
            if (blocks.none { it.id == bid } || (original.isNotEmpty() && blocks.firstOrNull { it.id == bid }?.text?.contains(original, true) == false)) {
                bid = blocks.firstOrNull { original.isNotEmpty() && it.text.contains(original) }?.id ?: bid
            }
            list += DocComment(
                id = nextId++,
                blockId = bid,
                category = o.str("category").uppercase().trim().ifBlank { "LAIN" },
                severity = o.str("severity").lowercase().trim().ifBlank { "sederhana" },
                original = original,
                suggestion = o.str("suggestion"),
                explanation = o.str("explanation")
            )
        }
        return list to summaryText
    }

    private suspend fun transcribePdf(client: ClaudeClient, d: LoadedDoc): List<DocBlock> {
        if (d.bytes.size > 20 * 1024 * 1024) throw Exception("PDF terlalu besar untuk dibaca AI (maks ~20MB).")
        val b64 = withContext(Dispatchers.Default) { Base64.encodeToString(d.bytes, Base64.NO_WRAP) }
        val raw = client.send(
            "Anda ialah enjin OCR yang sangat tepat.",
            JSONArray().put(ClaudeClient.pdf(b64)).put(ClaudeClient.text(Prompts.TRANSCRIBE)),
            16000
        )
        val json = ClaudeClient.parseJsonLenient(raw) as? JSONObject ?: throw Exception("Transkripsi gagal")
        val pages = json.optJSONArray("pages") ?: JSONArray()
        val out = mutableListOf<DocBlock>()
        var id = 1
        for (i in 0 until pages.length()) {
            val p = pages.optJSONObject(i) ?: continue
            val pg = p.optInt("page", i + 1)
            val paras = p.optJSONArray("paragraphs") ?: continue
            for (j in 0 until paras.length()) {
                val t = paras.optString(j).trim()
                if (t.isNotEmpty()) out += DocBlock(id++, "Hlm $pg", t, t, "page", pg)
            }
        }
        return out
    }

    // ------------------------------------------------------------------ KOMEN
    fun accept(id: Int, silent: Boolean = false): Boolean {
        val i = comments.indexOfFirst { it.id == id }
        if (i < 0) return false
        val c = comments[i]
        if (c.original.isEmpty()) {
            comments[i] = c.copy(status = CommentStatus.ACCEPTED); return true
        }
        val bi = blocks.indexOfFirst { it.id == c.blockId }
        if (bi < 0) {
            if (!silent) message = "Blok asal tidak dijumpai."
            return false
        }
        val b = blocks[bi]
        var pos = b.text.indexOf(c.original)
        if (pos < 0) pos = b.text.indexOf(c.original, ignoreCase = true)
        if (pos < 0) {
            if (!silent) message = "Teks asal tidak dijumpai (mungkin sudah diubah). Tekan blok untuk edit manual."
            return false
        }
        blocks[bi] = b.copy(text = b.text.substring(0, pos) + c.suggestion + b.text.substring(pos + c.original.length))
        comments[i] = c.copy(status = CommentStatus.ACCEPTED)
        return true
    }

    fun reject(id: Int) {
        val i = comments.indexOfFirst { it.id == id }
        if (i >= 0) comments[i] = comments[i].copy(status = CommentStatus.REJECTED)
    }

    fun reopen(id: Int) {
        val i = comments.indexOfFirst { it.id == id }
        if (i >= 0 && comments[i].status == CommentStatus.REJECTED) comments[i] = comments[i].copy(status = CommentStatus.PENDING)
    }

    fun acceptAll() {
        val ids = comments.filter { it.status == CommentStatus.PENDING && it.original.isNotEmpty() }.map { it.id }
        if (ids.isEmpty()) { message = "Tiada pembetulan untuk diterima."; return }
        var ok = 0
        var fail = 0
        ids.forEach { if (accept(it, silent = true)) ok++ else fail++ }
        message = "$ok pembetulan diterima" + if (fail > 0) " · $fail perlu edit manual" else ""
    }

    fun editBlock(id: Int, text: String) {
        val i = blocks.indexOfFirst { it.id == id }
        if (i >= 0) blocks[i] = blocks[i].copy(text = text)
    }

    // ------------------------------------------------------------------ EKSPORT
    fun exportTarget(): Pair<String, String> = DocExporter.target(doc!!)
    fun reportName(): String = DocExporter.reportName(doc!!)

    suspend fun exportDoc(): ByteArray {
        val d = doc ?: throw Exception("Tiada dokumen")
        val snapshot = blocks.toList()
        return withContext(Dispatchers.Default) { DocExporter.export(d, snapshot) }
    }

    fun report(): String = DocExporter.report(doc!!, blocks.toList(), comments.toList(), summary)

    // ------------------------------------------------------------------ DIAGRAM
    fun generateMermaid() {
        val d = doc ?: return
        val client = clientOrNull() ?: return
        viewModelScope.launch {
            busy = "Claude sedang melukis semula diagram…"
            try {
                val content = JSONArray()
                if (d.type == DocType.DIAGRAM_IMAGE && d.previews.isNotEmpty()) {
                    val b64 = withContext(Dispatchers.Default) { FileUtil.bitmapToBase64(d.previews.first(), 1568, 90) }
                    content.put(ClaudeClient.image(b64))
                }
                content.put(ClaudeClient.text(Prompts.mermaid(blocks.toList(), comments.toList())))
                val raw = client.send("Anda pakar diagram dan sintaks Mermaid.", content, 4000)
                mermaid = raw.replace(Regex("```(?:mermaid)?"), "").trim()
            } catch (e: Exception) {
                message = "Ralat: ${e.message}"
            } finally {
                busy = null
            }
        }
    }
}
