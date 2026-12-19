package com.anuar.docfix.ui.doc

import android.app.Application
import android.net.Uri
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.anuar.docfix.ai.CheckMode
import com.anuar.docfix.ai.Prompts
import com.anuar.docfix.data.Box
import com.anuar.docfix.data.ClaudeClient
import com.anuar.docfix.data.ClaudeException
import com.anuar.docfix.data.Prefs
import com.anuar.docfix.data.Stats
import com.anuar.docfix.data.str
import com.anuar.docfix.doc.*
import com.anuar.docfix.util.FileUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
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

    /** Popup "Dokumen Lengkap" & gambar perubahan. */
    var showComplete by mutableStateOf(false)
    val snapshots = mutableStateListOf<ChangeSnap>()
    var snapBusy by mutableStateOf(false)
        private set

    // ------------------------------------------------------------------ PERUBAHAN & BUILD
    /** Semua perubahan semasa (dikira semula secara automatik). */
    var changes by mutableStateOf<List<Change>>(emptyList())
        private set
    /** Fail selepas dibaiki (format sama dengan asal). */
    var built by mutableStateOf<ByteArray?>(null)
        private set
    var builtBusy by mutableStateOf(false)
        private set
    /** Kotak PDF: "c<id>" = perubahan, "p<id>" = komen belum diterima → (halaman, kotak). */
    var pdfMarks by mutableStateOf<Map<String, Pair<Int, List<android.graphics.RectF>>>>(emptyMap())
        private set
    var buildBackup by mutableStateOf<ByteArray?>(null)
        private set

    init {
        viewModelScope.launch {
            snapshotFlow { Triple(doc, blocks.toList(), comments.toList()) }
                .collectLatest { (d, bl, cs) ->
                    if (d == null) { changes = emptyList(); built = null; pdfMarks = emptyMap(); return@collectLatest }
                    delay(300)
                    builtBusy = true
                    try {
                        val ch = withContext(Dispatchers.Default) { Changes.collect(bl, cs) }
                        changes = ch
                        val anyChange = bl.any { it.text != it.original }
                        built = if (anyChange) withContext(Dispatchers.Default) {
                            try { DocExporter.export(d, bl) } catch (_: Throwable) { null }
                        } else d.bytes
                        if (d.type == DocType.PDF && !d.needsOcr) {
                            val byId = bl.associateBy { it.id }
                            val q = ch.map { Triple("c${it.id}", it.page, it.before) } +
                                cs.filter { it.status == CommentStatus.PENDING && it.original.isNotEmpty() }
                                    .map { Triple("p${it.id}", Changes.pageOf(byId[it.blockId]), it.original) }
                            pdfMarks = withContext(Dispatchers.IO) {
                                try { Changes.locatePdf(d.bytes, q) } catch (_: Throwable) { emptyMap() }
                            }
                        } else pdfMarks = emptyMap()
                    } finally {
                        builtBusy = false
                    }
                }
        }
    }

    /** BUILD: tulis fail yang telah dibaiki ke lokasi asal (telefon atau Box), kemudian jadikan ia dokumen asal baharu. */
    fun buildReplaceOriginal() {
        val d = doc ?: return
        val src = source ?: run { message = "Fail ini tiada lokasi asal. Guna SIMPAN SALINAN BAHARU atau SIMPAN KE BOX."; return }
        viewModelScope.launch {
            busy = "BUILD: mengemas kini fail asal…"
            try {
                val bytes = exportDoc()
                withContext(Dispatchers.IO) { writeTo(src, bytes, d.mime) }
                buildBackup = d.bytes
                rebase(bytes)
                Stats.built()
                message = "✓ BUILD siap — fail asal dikemas kini (${if (src.uri != null) "telefon" else "Box: ${src.boxPath}"})."
            } catch (e: Exception) {
                message = "BUILD gagal: ${e.message}. Cuba SIMPAN SALINAN BAHARU."
            } finally {
                busy = null
            }
        }
    }

    /** Pulihkan fail asal sebelum BUILD terakhir. */
    fun undoBuild() {
        val backup = buildBackup ?: return
        val d = doc ?: return
        val src = source ?: return
        viewModelScope.launch {
            busy = "Memulihkan fail asal…"
            try {
                withContext(Dispatchers.IO) { writeTo(src, backup, d.mime) }
                buildBackup = null
                rebase(backup)
                message = "✓ Fail asal dipulihkan."
            } catch (e: Exception) {
                message = "Gagal pulihkan: ${e.message}"
            } finally {
                busy = null
            }
        }
    }

    private fun writeTo(src: Source, bytes: ByteArray, mime: String) {
        val uri = src.uri
        if (uri != null) {
            val os = try { ctx.contentResolver.openOutputStream(uri, "wt") } catch (_: Exception) { null }
                ?: ctx.contentResolver.openOutputStream(uri, "w")
                ?: throw Exception("Tiada kebenaran menulis ke fail asal")
            os.use { it.write(bytes) }
        } else if (src.boxPath != null) {
            Box.upload(prefs.boxLink, prefs.boxPass, src.boxPath, bytes, mime)
        }
    }

    /** Jadikan [bytes] dokumen asal baharu; sejarah komen dikekalkan sebagai rekod. */
    private suspend fun rebase(bytes: ByteArray) {
        val d = doc ?: return
        val nd = withContext(Dispatchers.IO) {
            if (d.type == DocType.PDF) {
                // PDF: teks lama masih tersembunyi di bawah kotak putih, jadi kekalkan blok semasa sebagai asal baharu
                LoadedDoc(d.name, d.type, bytes, d.mime, blocks.map { it.copy(original = it.text) }, d.previews, d.needsOcr)
            } else DocLoader.load(ctx, d.name, d.mime, bytes)
        }
        val history = comments.map { it.copy(blockId = -1) }
        doc = nd
        blocks.clear(); blocks.addAll(nd.blocks)
        comments.clear(); comments.addAll(history.filter { it.status != CommentStatus.PENDING })
        selectedCommentId = null
    }

    /** Dokumen komen / rujukan (Skrin 2). */
    var refDoc by mutableStateOf<LoadedDoc?>(null)
        private set

    val isDiagram get() = doc?.type == DocType.DIAGRAM_IMAGE || doc?.type == DocType.DIAGRAM_TEXT

    fun open(uri: Uri) = load(false, Source(uri, null)) {
        Triple(FileUtil.displayName(ctx, uri), FileUtil.mime(ctx, uri) ?: "", FileUtil.readBytes(ctx, uri))
    }

    fun openRef(uri: Uri) = load(true) {
        Triple(FileUtil.displayName(ctx, uri), FileUtil.mime(ctx, uri) ?: "", FileUtil.readBytes(ctx, uri))
    }

    /** Buka fail yang dimuat turun dari Box. [ref] = true untuk Skrin 2 (dokumen komen). */
    fun openBytes(name: String, bytes: ByteArray, ref: Boolean, boxPath: String? = null) =
        load(ref, if (ref) null else Source(null, boxPath)) { Triple(name, "", bytes) }

    /** Lokasi asal fail Skrin 1 (untuk BUILD: ganti fail asal). */
    data class Source(val uri: Uri?, val boxPath: String?)
    var source by mutableStateOf<Source?>(null)
        private set

    private fun load(ref: Boolean, src: Source? = null, source: () -> Triple<String, String, ByteArray>) {
        viewModelScope.launch {
            busy = if (ref) "Membuka dokumen komen…" else "Membuka dokumen…"
            try {
                val loaded = withContext(Dispatchers.IO) {
                    val (name, mime, bytes) = source()
                    DocLoader.load(ctx, name, mime, bytes)
                }
                if (ref) {
                    refDoc = loaded
                    message = if (doc == null) "Dokumen komen dimuatkan. Sekarang buka dokumen yang hendak dibaiki (Skrin 1)."
                    else "Dokumen komen dimuatkan. Tekan BAIKI IKUT KOMEN."
                } else {
                    loadDoc(loaded)
                    Stats.docOpened(loaded.name, loaded.type.label)
                    this@DocViewModel.source = src
                    buildBackup = null
                    message = when {
                        loaded.needsOcr -> "PDF ini imej imbasan. Tekan butang semakan AI — Claude akan membaca teksnya dahulu."
                        loaded.type == DocType.DIAGRAM_IMAGE -> "Diagram dimuatkan. Tekan SEMAKAN PENUH untuk analisis AI."
                        else -> "${loaded.blocks.size} blok teks dimuatkan."
                    }
                }
            } catch (e: Exception) {
                message = (if (ref) "Gagal buka dokumen komen: " else "Gagal buka: ") + e.message
            } finally {
                busy = null
            }
        }
    }

    // ------------------------------------------------------------------ BOX
    /** Simpan ke Box: [kind] 0 = dokumen diperbaiki, 1 = laporan maklum balas, 2 = PDF gambar perubahan. */
    fun saveToBox(vararg kinds: Int) {
        val d = doc ?: return
        viewModelScope.launch {
            val done = mutableListOf<String>()
            try {
                val month = java.text.SimpleDateFormat("yyyy-MM", java.util.Locale.getDefault()).format(java.util.Date())
                val base = d.name.substringBeforeLast('.').replace(Regex("[\\\\/:*?\"<>|]"), "_")
                for (kind in kinds) {
                    if (kind == 2 && snapshots.isEmpty()) continue
                    busy = "Menyimpan ke Box… (${done.size + 1}/${kinds.size})"
                    val (name, mime) = when (kind) {
                        1 -> reportName() to "text/plain"
                        2 -> snapshotsName() to "application/pdf"
                        else -> exportTarget()
                    }
                    val bytes = when (kind) {
                        1 -> report().toByteArray()
                        2 -> exportSnapshotsPdf()
                        else -> exportDoc()
                    }
                    val path = "${prefs.boxFolder}/$month/$base/$name"
                    done += withContext(Dispatchers.IO) { Box.upload(prefs.boxLink, prefs.boxPass, path, bytes, mime) }
                }
                message = "✓ Disimpan ke Box: " + done.joinToString(" · ")
            } catch (e: Exception) {
                message = "Gagal simpan ke Box: ${e.message}" + if (done.isNotEmpty()) " (berjaya: ${done.size})" else ""
            } finally {
                busy = null
            }
        }
    }


    fun openText(name: String, text: String) {
        source = null
        loadDoc(DocLoader.fromText(name, text))
        message = "Teks dimuatkan — sedia untuk disemak."
    }

    private fun loadDoc(d: LoadedDoc) {
        doc = d
        blocks.clear(); blocks.addAll(d.blocks)
        comments.clear()
        summary = ""; mermaid = null; selectedCommentId = null
        showComplete = false; snapshots.clear()
    }

    // ------------------------------------------------------------------ SEMAKAN
    fun runCheck(mode: CheckMode) {
        val d = doc ?: return
        if (mode == CheckMode.RUJUKAN) { runRefFix(); return }
        if (mode == CheckMode.QUICK) {
            if (blocks.isEmpty()) { message = "Tiada teks untuk disemak. Guna semakan AI dahulu."; return }
            val snapshot = blocks.toList()
            viewModelScope.launch {
                try {
                    busy = "Memuatkan kamus Bahasa Melayu & English…"
                    val kamus = withContext(Dispatchers.IO) { Kamus.get(ctx) }
                    kamus.custom = prefs.customWords
                    busy = "Semakan pantas (offline) + kamus BM/EN…"
                    val found = withContext(Dispatchers.Default) {
                        QuickCheck.run(snapshot, { synchronized(this@DocViewModel) { nextId++ } }, d.type == DocType.PDF, kamus)
                    }
                    comments.removeAll { it.status == CommentStatus.PENDING && (it.source == "PANTAS" || it.source == "KAMUS") }
                    comments.addAll(found)
                    val k = found.count { it.source == "KAMUS" }
                    message = if (found.isEmpty()) "Semakan pantas: tiada isu dijumpai."
                    else "Semakan pantas: ${found.size} isu (termasuk $k perkataan tiada dalam kamus)."
                } catch (e: Throwable) {
                    message = "Ralat semakan pantas: ${e.message}"
                } finally {
                    busy = null
                }
            }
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
    private class RefComment(val ref: String, val location: String, val text: String)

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

                // LANGKAH 1: ekstrak senarai komen dari Skrin 2
                busy = "Langkah 1/2: Claude membaca senarai komen di Skrin 2…"
                val content = JSONArray()
                var refText: String? = r.blocks.joinToString("\n") { it.text }
                when {
                    r.type == DocType.PDF && r.bytes.size < 20 * 1024 * 1024 -> {
                        val b64 = withContext(Dispatchers.Default) { Base64.encodeToString(r.bytes, Base64.NO_WRAP) }
                        content.put(ClaudeClient.pdf(b64)); refText = null
                    }
                    r.type == DocType.DIAGRAM_IMAGE && r.previews.isNotEmpty() -> {
                        val b64 = withContext(Dispatchers.Default) { FileUtil.bitmapToBase64(r.previews.first(), 1568, 92) }
                        content.put(ClaudeClient.image(b64)); refText = null
                    }
                }
                if (refText != null && refText.isBlank()) throw Exception("Dokumen komen tiada teks yang boleh dibaca.")
                content.put(ClaudeClient.text(Prompts.extractComments(r.name, refText)))
                val rawList = client.send("Anda pembantu yang mengekstrak komen semakan dokumen dengan tepat dan lengkap.", content, 16000)
                val refs = parseCommentList(rawList)
                if (refs.isEmpty()) throw Exception("Tiada komen dijumpai dalam dokumen Skrin 2.")

                // LANGKAH 2: baiki ikut kumpulan kecil komen (elak jawapan terpotong)
                val chunks = Prompts.chunk(blocks.toList(), 100_000)
                val found = mutableListOf<DocComment>()
                val queue = ArrayDeque(refs.chunked(4))
                var done = 0
                while (queue.isNotEmpty()) {
                    val batch = queue.removeFirst()
                    busy = "Langkah 2/2: membaiki ikut komen ${batch.first().ref}–${batch.last().ref} ($done/${refs.size} siap)…"
                    val res = try {
                        fixBatch(client, d, r.name, batch, chunks)
                    } catch (e: Exception) {
                        if (e is ClaudeException && e.message?.contains("API key") == true) throw e
                        null
                    }
                    if (res == null) {
                        if (batch.size > 1) {
                            val half = batch.size / 2
                            queue.addFirst(batch.subList(half, batch.size))
                            queue.addFirst(batch.subList(0, half))
                        } else {
                            val one = batch.first()
                            found += DocComment(
                                id = nextId++, blockId = -1, category = "KOMEN", severity = "sederhana",
                                original = "", suggestion = "", explanation = one.text.take(400),
                                source = "RUJUKAN", ref = one.ref,
                                action = "Gagal diproses secara automatik — sila semak dan baiki secara manual.",
                                refStatus = "NO CHANGES"
                            )
                            done++
                        }
                        continue
                    }
                    found += res
                    done += batch.size
                }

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
                val nEdits = merged.count { it.original.isNotEmpty() }
                summary = "Dokumen komen: ${r.name}\n${refs.size} komen dikenal pasti · $nEdits pembetulan dicadangkan · " +
                    "${merged.count { it.original.isEmpty() }} komen perlu tindakan manual / maklum balas sahaja."
                selectedCommentId = null
                message = "Siap: ${refs.size} komen diproses, $nEdits pembetulan sedia untuk diterima."
            } catch (e: Exception) {
                message = "Ralat: ${e.message}"
            } finally {
                busy = null
            }
        }
    }

    /** Baca senarai komen format "@@KOMEN n | lokasi" (kalis ralat petikan & jawapan terpotong). */
    private fun parseCommentList(raw: String): List<RefComment> {
        val header = Regex("(?m)^\\s*@@\\s*KOMEN\\s*([^|\\n]*?)\\s*(?:\\|\\s*(.*))?$")
        val ms = header.findAll(raw).toList()
        val out = mutableListOf<RefComment>()
        ms.forEachIndexed { i, m ->
            val end = if (i + 1 < ms.size) ms[i + 1].range.first else raw.length
            val body = raw.substring(m.range.last + 1, end).trim()
            if (body.isNotEmpty()) {
                out += RefComment(m.groupValues[1].trim().trimEnd('.').ifBlank { "${i + 1}" }, m.groupValues[2].trim(), body)
            }
        }
        if (out.isNotEmpty()) return out
        // sandaran: jika Claude tetap jawab JSON
        return try {
            val j = ClaudeClient.parseJsonLenient(raw)
            val arr = (j as? JSONObject)?.optJSONArray("comments") ?: (j as? JSONArray) ?: JSONArray()
            (0 until arr.length()).mapNotNull { k ->
                val o = arr.optJSONObject(k) ?: return@mapNotNull null
                val t = o.str("text")
                if (t.isBlank()) null else RefComment(o.str("ref").ifBlank { "${k + 1}" }, o.str("location"), t)
            }
        } catch (_: Exception) { emptyList() }
    }

    private suspend fun fixBatch(
        client: ClaudeClient, d: LoadedDoc, refName: String,
        batch: List<RefComment>, chunks: List<List<DocBlock>>
    ): List<DocComment> {
        val text = batch.joinToString("\n\n") {
            "Komen No. ${it.ref}" + (if (it.location.isNotBlank()) " (lokasi: ${it.location})" else "") + ":\n" + it.text
        }
        val out = mutableListOf<DocComment>()
        chunks.forEachIndexed { i, chunk ->
            val part = if (chunks.size > 1) " — bahagian ${i + 1} daripada ${chunks.size}; hanya edit blok dalam bahagian ini" else ""
            val raw = client.send(
                Prompts.refSystem(prefs.language),
                JSONArray().put(ClaudeClient.text(Prompts.refUser(d, refName, text, chunk, part))),
                16000
            )
            if (client.lastStopReason == "max_tokens" && batch.size > 1) throw Exception("Jawapan terpotong")
            out += parseRefItems(ClaudeClient.parseJsonLenient(raw)).first
        }
        return out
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
        Stats.accepted()
        if (!silent) checkComplete()
        return true
    }

    fun reject(id: Int) {
        val i = comments.indexOfFirst { it.id == id }
        if (i >= 0) {
            comments[i] = comments[i].copy(status = CommentStatus.REJECTED)
            Stats.rejected()
        }
        checkComplete()
    }

    /** Buka popup secara automatik apabila semua pembetulan telah diterima / ditolak. */
    private fun checkComplete() {
        val hasEdits = comments.any { it.original.isNotEmpty() }
        val pendingEdits = comments.any { it.status == CommentStatus.PENDING && it.original.isNotEmpty() }
        if (hasEdits && !pendingEdits && !showComplete) openComplete()
    }

    fun openComplete() {
        showComplete = true
        buildSnapshots()
    }

    fun buildSnapshots() {
        val d = doc ?: return
        val bl = blocks.toList()
        val cs = comments.toList()
        snapBusy = true
        viewModelScope.launch {
            try {
                val list = withContext(Dispatchers.Default) { ChangeSnapshots.build(ctx, d, bl, cs) }
                snapshots.clear(); snapshots.addAll(list)
            } catch (e: Throwable) {
                message = "Gagal jana gambar perubahan: ${e.message}"
            } finally {
                snapBusy = false
            }
        }
    }

    fun snapshotsName(): String = (doc?.name?.substringBeforeLast('.') ?: "dokumen") + "_laporan_perubahan.pdf"

    suspend fun exportSnapshotsPdf(): ByteArray {
        val name = doc?.name ?: "dokumen"
        val list = snapshots.toList()
        if (list.isEmpty()) throw Exception("Tiada gambar perubahan")
        return withContext(Dispatchers.Default) { ChangeSnapshots.toPdf(name, list) }
    }

    /** Tambah perkataan ke kamus pengguna dan buang tanda bagi perkataan itu. */
    fun addToDictionary(word: String) {
        val w = word.lowercase().trim()
        if (w.isEmpty()) return
        prefs.customWords = prefs.customWords + w
        comments.removeAll { it.source == "KAMUS" && it.status == CommentStatus.PENDING && it.original.equals(word, ignoreCase = true) }
        message = "\"$w\" ditambah ke kamus."
    }

    fun reopen(id: Int) {
        val i = comments.indexOfFirst { it.id == id }
        if (i >= 0 && comments[i].status == CommentStatus.REJECTED) comments[i] = comments[i].copy(status = CommentStatus.PENDING)
    }

    fun acceptAll() {
        val ids = comments.filter { it.status == CommentStatus.PENDING && it.original.isNotEmpty() && it.original != it.suggestion }.map { it.id }
        if (ids.isEmpty()) { message = "Tiada pembetulan untuk diterima."; return }
        var ok = 0
        var fail = 0
        ids.forEach { if (accept(it, silent = true)) ok++ else fail++ }
        message = "$ok pembetulan diterima" + if (fail > 0) " · $fail perlu edit manual" else ""
        checkComplete()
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
