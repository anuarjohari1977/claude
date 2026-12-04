package com.anuar.docfix.doc

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import java.io.ByteArrayOutputStream

/**
 * Simpan PDF dalam bentuk ASAL: susun atur, jadual, logo & rajah dikekalkan.
 * Teks lama ditutup (kotak putih) dan teks baharu ditulis di lokasi yang sama.
 * Jika teks baharu terlalu panjang, saiz fon dikecilkan; baki dimasukkan ke halaman "Lampiran Pindaan".
 */
object PdfEditor {

    class Replace(val page: Int, val label: String, val oldText: String, val newText: String)

    /** Kira bahagian yang berubah bagi setiap blok (diperluas ke sempadan perkataan). */
    fun replacements(blocks: List<DocBlock>): List<Replace> = blocks
        .filter { it.part == "page" && it.text != it.original }
        .mapNotNull { b ->
            val o = b.original
            val n = b.text
            var p = 0
            while (p < o.length && p < n.length && o[p] == n[p]) p++
            var s = 0
            while (s < o.length - p && s < n.length - p && o[o.length - 1 - s] == n[n.length - 1 - s]) s++
            var st = p
            while (st > 0 && !o[st - 1].isWhitespace()) st--
            var en = o.length - s
            while (en < o.length && !o[en].isWhitespace()) en++
            while (en - st < 14 && st > 0) {
                st--
                while (st > 0 && !o[st - 1].isWhitespace()) st--
            }
            while (en - st < 14 && en < o.length) {
                en++
                while (en < o.length && !o[en].isWhitespace()) en++
            }
            val oldSeg = o.substring(st, en)
            val newEnd = n.length - (o.length - en)
            if (oldSeg.isBlank() || newEnd < st) null
            else Replace(b.index, b.label, oldSeg, n.substring(st, newEnd))
        }

    fun apply(bytes: ByteArray, blocks: List<DocBlock>): ByteArray {
        val reps = replacements(blocks)
        if (reps.isEmpty()) return bytes
        val texts = PdfLocator.extract(bytes, reps.map { it.page }.toSet())
        val overflow = mutableListOf<Pair<String, String>>()
        return PDDocument.load(bytes).use { pd ->
            pd.isAllSecurityToBeRemoved = true
            val font: PDFont = PDType1Font.HELVETICA
            for ((pg, list) in reps.groupBy { it.page }) {
                val pt = texts[pg]
                if (pt == null || pg < 1 || pg > pd.numberOfPages) {
                    list.forEach { overflow += it.label to it.newText }
                    continue
                }
                val page = pd.getPage(pg - 1)
                val ph = page.mediaBox.height
                PDPageContentStream(pd, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                    for (r in list) {
                        val lines = PdfLocator.findLines(pt, r.oldText)
                        if (lines == null) { overflow += r.label to r.newText; continue }
                        // 1) tutup teks lama
                        cs.setNonStrokingColor(1f, 1f, 1f)
                        for (ln in lines) {
                            val rc = ln.rect
                            cs.addRect(rc.left - 1f, ph - rc.bottom - 1f, rc.width() + 2f, rc.height() + 2f)
                        }
                        cs.fill()
                        // 2) tulis teks baharu di lokasi sama
                        val rest = writeInto(cs, font, safe(font, r.newText), lines, ph)
                        if (rest.isNotBlank()) overflow += r.label to rest
                    }
                }
            }
            if (overflow.isNotEmpty()) addAppendix(pd, font, overflow)
            val bos = ByteArrayOutputStream()
            pd.save(bos)
            bos.toByteArray()
        }
    }

    /** Tulis teks mengikut baris yang ada; cuba saiz fon asal dan kecilkan sehingga muat. Pulangkan baki yang tidak muat. */
    private fun writeInto(cs: PDPageContentStream, font: PDFont, text: String, lines: List<PdfLocator.LineBox>, ph: Float): String {
        val base = (lines.maxOf { it.fontSize }.takeIf { it > 3f } ?: (lines.first().rect.height() / 1.5f)).coerceIn(5f, 24f)
        var size = base
        var layout: Pair<List<Triple<Float, Float, String>>, String> = layoutText(font, text, lines, size)
        while (layout.second.isNotBlank() && size > 5f) {
            size = (size - 0.5f).coerceAtLeast(5f)
            layout = layoutText(font, text, lines, size)
        }
        cs.setNonStrokingColor(0f, 0f, 0f)
        for ((x, yTop, str) in layout.first) {
            if (str.isBlank()) continue
            cs.beginText()
            cs.setFont(font, size)
            cs.newLineAtOffset(x, ph - yTop)
            cs.showText(str)
            cs.endText()
        }
        return layout.second
    }

    /** Susun perkataan ke dalam "slot" baris. Pulangkan (x, baseline-atas, teks) dan baki. */
    private fun layoutText(font: PDFont, text: String, lines: List<PdfLocator.LineBox>, size: Float): Pair<List<Triple<Float, Float, String>>, String> {
        val lead = size * 1.18f
        val slots = mutableListOf<Triple<Float, Float, Float>>() // x, baseline, lebar
        for (ln in lines) {
            val rc = ln.rect
            val n = maxOf(1, ((rc.height() + 2f) / lead).toInt())
            for (j in 0 until n) slots += Triple(rc.left, rc.top + (j + 1) * lead - size * 0.22f, rc.width() + 2f)
        }
        val tokens = text.replace("\r", "").split("\n").flatMapIndexed { i, para ->
            (if (i > 0) listOf("\n") else emptyList()) + para.split(' ').filter { it.isNotEmpty() }
        }
        val out = mutableListOf<Triple<Float, Float, String>>()
        var t = 0
        for ((x, y, w) in slots) {
            if (t >= tokens.size) break
            while (t < tokens.size && tokens[t] == "\n") t++
            val sb = StringBuilder()
            while (t < tokens.size && tokens[t] != "\n") {
                val cand = if (sb.isEmpty()) tokens[t] else "$sb ${tokens[t]}"
                if (width(font, cand, size) <= w || sb.isEmpty() && width(font, cand, size) <= w * 1.05f) {
                    sb.setLength(0); sb.append(cand); t++
                } else break
            }
            if (sb.isEmpty() && t < tokens.size && tokens[t] != "\n") break
            out += Triple(x, y, sb.toString())
        }
        val rest = tokens.drop(t).joinToString(" ").replace(" \n ", "\n").trim()
        return out to rest
    }

    private fun width(font: PDFont, s: String, size: Float): Float =
        try { font.getStringWidth(s) / 1000f * size } catch (_: Exception) { s.length * size * 0.5f }

    /** Gantikan aksara yang tiada dalam fon standard (WinAnsi). */
    private fun safe(font: PDFont, s: String): String {
        val map = mapOf('≤' to "<=", '≥' to ">=", '≈' to "~", '→' to "->", '←' to "<-", '✓' to "v", '\t' to " ", ' ' to " ")
        val sb = StringBuilder()
        for (ch in s) {
            if (ch == '\n') { sb.append('\n'); continue }
            val m = map[ch]
            if (m != null) { sb.append(m); continue }
            val ok = try { font.encode(ch.toString()); true } catch (_: Exception) { false }
            sb.append(if (ok) ch else '?')
        }
        return sb.toString()
    }

    private fun addAppendix(pd: PDDocument, font: PDFont, items: List<Pair<String, String>>) {
        val bold: PDFont = PDType1Font.HELVETICA_BOLD
        val w = PDRectangle.A4.width
        val h = PDRectangle.A4.height
        val m = 50f
        var page = PDPage(PDRectangle.A4).also { pd.addPage(it) }
        var cs = PDPageContentStream(pd, page)
        var y = h - m
        fun line(text: String, f: PDFont, size: Float) {
            if (y < m) {
                cs.close()
                page = PDPage(PDRectangle.A4).also { pd.addPage(it) }
                cs = PDPageContentStream(pd, page); y = h - m
            }
            cs.beginText(); cs.setFont(f, size); cs.newLineAtOffset(m, y); cs.showText(text); cs.endText()
            y -= size * 1.35f
        }
        fun wrapped(text: String, f: PDFont, size: Float) {
            for (para in safe(f, text).split("\n")) {
                val sb = StringBuilder()
                for (word in para.split(' ').filter { it.isNotEmpty() }) {
                    val cand = if (sb.isEmpty()) word else "$sb $word"
                    if (width(f, cand, size) > w - 2 * m && sb.isNotEmpty()) { line(sb.toString(), f, size); sb.setLength(0); sb.append(word) }
                    else { sb.setLength(0); sb.append(cand) }
                }
                if (sb.isNotEmpty()) line(sb.toString(), f, size)
            }
        }
        line("LAMPIRAN PINDAAN", bold, 14f)
        wrapped("Teks pindaan berikut tidak muat di lokasi asal dan dilampirkan di sini.", font, 10f)
        y -= 8f
        items.forEachIndexed { i, (label, text) ->
            line("${i + 1}. $label", bold, 10f)
            wrapped(text, font, 10f)
            y -= 6f
        }
        cs.close()
    }
}
