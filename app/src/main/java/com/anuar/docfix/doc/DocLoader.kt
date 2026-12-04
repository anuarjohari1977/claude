package com.anuar.docfix.doc

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.anuar.docfix.util.FileUtil
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File

object DocLoader {

    private const val MIME_DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    private const val MIME_PPTX = "application/vnd.openxmlformats-officedocument.presentationml.presentation"

    fun detectType(name: String, mime: String): DocType? {
        val ext = name.substringAfterLast('.', "").lowercase()
        return when {
            ext == "pdf" || mime == "application/pdf" -> DocType.PDF
            ext == "docx" || mime == MIME_DOCX -> DocType.DOCX
            ext == "pptx" || mime == MIME_PPTX -> DocType.PPTX
            ext in setOf("drawio", "svg", "mmd", "mermaid", "puml", "plantuml", "dot", "gv") -> DocType.DIAGRAM_TEXT
            ext in setOf("png", "jpg", "jpeg", "webp", "bmp") || mime.startsWith("image/") -> DocType.DIAGRAM_IMAGE
            ext in setOf("txt", "md", "csv", "log") || mime.startsWith("text/") -> DocType.TEXT
            else -> null
        }
    }

    fun load(ctx: Context, name: String, mime: String, bytes: ByteArray): LoadedDoc {
        val ext = name.substringAfterLast('.', "").lowercase()
        if (ext in setOf("doc", "ppt", "xls", "xlsx")) {
            throw Exception("Format .$ext tidak disokong. Simpan semula sebagai .docx / .pptx / PDF dahulu.")
        }
        val type = detectType(name, mime)
            ?: throw Exception("Format tidak disokong. Gunakan PDF, DOCX, PPTX, TXT, gambar diagram (PNG/JPG) atau .drawio/.svg/.mmd")
        return when (type) {
            DocType.PDF -> loadPdf(ctx, name, bytes)
            DocType.DOCX -> loadDocx(name, bytes)
            DocType.PPTX -> loadPptx(name, bytes)
            DocType.TEXT -> fromText(name, String(bytes, Charsets.UTF_8))
            DocType.DIAGRAM_TEXT -> loadDiagramText(name, bytes)
            DocType.DIAGRAM_IMAGE -> LoadedDoc(
                name, type, bytes, mime.ifBlank { "image/*" }, emptyList(),
                listOf(FileUtil.decodeBitmapBytes(bytes, 2400))
            )
        }
    }

    // ---------------- TEKS ----------------
    fun fromText(name: String, text: String, type: DocType = DocType.TEXT): LoadedDoc {
        return LoadedDoc(name, type, text.toByteArray(Charsets.UTF_8), "text/plain", lineBlocks(text))
    }

    private fun lineBlocks(text: String): List<DocBlock> {
        var id = 1
        val out = mutableListOf<DocBlock>()
        text.split("\n").forEachIndexed { i, raw ->
            val t = raw.trimEnd('\r')
            if (t.isNotBlank()) out += DocBlock(id++, "Baris ${i + 1}", t, t, "line", i)
        }
        return out
    }

    // ---------------- WORD ----------------
    private fun loadDocx(name: String, bytes: ByteArray): LoadedDoc {
        val entries = Ooxml.readZip(bytes)
        if (!entries.containsKey("word/document.xml")) throw Exception("Fail Word tidak sah")
        val parts = listOf("word/document.xml") + entries.keys.filter {
            Regex("word/(header|footer)\\d*\\.xml|word/(footnotes|endnotes)\\.xml").matches(it)
        }.sorted()
        val blocks = mutableListOf<DocBlock>()
        var id = 1
        for (part in parts) {
            val xml = String(entries.getValue(part), Charsets.UTF_8)
            val label = when {
                part.contains("header") -> "Header"
                part.contains("footer") -> "Footer"
                part.contains("footnotes") -> "Nota kaki"
                part.contains("endnotes") -> "Nota akhir"
                else -> "Perenggan"
            }
            var n = 0
            Ooxml.scanParagraphs(xml, "w").forEachIndexed { i, p ->
                if (!p.fallback && p.text.isNotBlank()) {
                    n++
                    blocks += DocBlock(id++, if (label == "Perenggan") "Perenggan $n" else "$label $n", p.text, p.text, part, i)
                }
            }
        }
        return LoadedDoc(name, DocType.DOCX, bytes, MIME_DOCX, blocks)
    }

    // ---------------- SLIDES ----------------
    private fun loadPptx(name: String, bytes: ByteArray): LoadedDoc {
        val entries = Ooxml.readZip(bytes)
        val slideRe = Regex("ppt/slides/slide(\\d+)\\.xml")
        val slides = entries.keys.mapNotNull { k -> slideRe.matchEntire(k)?.let { k to it.groupValues[1].toInt() } }
            .sortedBy { it.second }
        if (slides.isEmpty()) throw Exception("Tiada slaid dijumpai dalam fail")
        val blocks = mutableListOf<DocBlock>()
        var id = 1
        for ((part, num) in slides) {
            val xml = String(entries.getValue(part), Charsets.UTF_8)
            Ooxml.scanParagraphs(xml, "a").forEachIndexed { i, p ->
                if (!p.fallback && p.text.isNotBlank()) blocks += DocBlock(id++, "Slaid $num", p.text, p.text, part, i)
            }
        }
        return LoadedDoc(name, DocType.PPTX, bytes, MIME_PPTX, blocks)
    }

    // ---------------- PDF ----------------
    private fun loadPdf(ctx: Context, name: String, bytes: ByteArray): LoadedDoc {
        val blocks = mutableListOf<DocBlock>()
        try {
            PDDocument.load(bytes).use { pd ->
                val stripper = PDFTextStripper()
                var id = 1
                for (pg in 1..pd.numberOfPages) {
                    stripper.startPage = pg
                    stripper.endPage = pg
                    pdfParagraphs(stripper.getText(pd)).forEach { t ->
                        blocks += DocBlock(id++, "Hlm $pg", t, t, "page", pg)
                    }
                }
            }
        } catch (e: Exception) {
            val msg = e.message ?: ""
            if (msg.contains("password", true) || msg.contains("decrypt", true)) {
                throw Exception("PDF dikunci kata laluan. Buka kunci dahulu.")
            }
            throw Exception("Gagal baca PDF: $msg")
        }
        val previews = try { renderPdf(ctx, bytes) } catch (_: Exception) { emptyList() }
        return LoadedDoc(name, DocType.PDF, bytes, "application/pdf", blocks, previews, needsOcr = blocks.isEmpty())
    }

    private fun pdfParagraphs(raw: String): List<String> {
        val out = mutableListOf<String>()
        val sb = StringBuilder()
        fun flush() {
            if (sb.isNotBlank()) out += sb.toString().trim()
            sb.clear()
        }
        val bullet = Regex("^([•\\-–▪●○*]|\\d{1,3}[.)]|[a-zA-Z][.)])\\s+.*")
        for (line in raw.lines()) {
            val l = line.trim()
            if (l.isEmpty()) { flush(); continue }
            if (bullet.matches(l)) flush()
            if (sb.isNotEmpty()) sb.append(' ')
            sb.append(l)
            if (l.endsWith('.') || l.endsWith('?') || l.endsWith('!') || l.endsWith(':') || sb.length > 700) flush()
        }
        flush()
        return out
    }

    fun renderPdf(ctx: Context, bytes: ByteArray, max: Int = 15, width: Int = 900): List<Bitmap> {
        val f = File(ctx.cacheDir, "preview.pdf")
        f.writeBytes(bytes)
        val out = mutableListOf<Bitmap>()
        val pfd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
        try {
            val renderer = PdfRenderer(pfd)
            try {
                for (i in 0 until minOf(renderer.pageCount, max)) {
                    val page = renderer.openPage(i)
                    try {
                        val h = (width.toFloat() * page.height / page.width).toInt().coerceAtLeast(1)
                        val bmp = Bitmap.createBitmap(width, h, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        out += bmp
                    } finally {
                        page.close()
                    }
                }
            } finally {
                renderer.close()
            }
        } finally {
            pfd.close()
        }
        return out
    }

    // ---------------- DIAGRAM (teks) ----------------
    private fun loadDiagramText(name: String, bytes: ByteArray): LoadedDoc {
        val text = String(bytes, Charsets.UTF_8)
        val ext = name.substringAfterLast('.', "").lowercase()
        val blocks: List<DocBlock> = when (ext) {
            "drawio" -> {
                val b = rangeBlocks(text, Regex("\\bvalue=\"([^\"]*)\""))
                if (b.isEmpty() && text.contains("<diagram")) {
                    throw Exception("Fail draw.io ini dimampatkan. Dalam draw.io: File › Properties › nyahtanda 'Compressed', atau eksport sebagai PNG.")
                }
                b
            }
            "svg" -> rangeBlocks(text, Regex("<(?:text|tspan)\\b[^>]*>([^<]+)</(?:text|tspan)>"))
            else -> lineBlocks(text)
        }
        return LoadedDoc(name, DocType.DIAGRAM_TEXT, bytes, "text/plain", blocks)
    }

    private fun rangeBlocks(text: String, re: Regex): List<DocBlock> {
        val out = mutableListOf<DocBlock>()
        var id = 1
        re.findAll(text).forEach { m ->
            val g = m.groups[1] ?: return@forEach
            if (g.value.isBlank()) return@forEach
            val t = xmlUnescape(g.value)
            out += DocBlock(id, "Label $id", t, t, "range:${g.value.length}", g.range.first)
            id++
        }
        return out
    }
}
