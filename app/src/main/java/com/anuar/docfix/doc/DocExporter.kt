package com.anuar.docfix.doc

import android.graphics.Color
import android.graphics.pdf.PdfDocument
import android.text.StaticLayout
import android.text.TextPaint
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object DocExporter {

    fun target(d: LoadedDoc): Pair<String, String> {
        val base = d.name.substringBeforeLast('.')
        val ext = d.name.substringAfterLast('.', "txt")
        return when (d.type) {
            DocType.PDF -> "${base}_diperbaiki.pdf" to "application/pdf"
            DocType.DOCX -> "${base}_diperbaiki.docx" to d.mime
            DocType.PPTX -> "${base}_diperbaiki.pptx" to d.mime
            DocType.TEXT -> "${base}_diperbaiki.$ext" to "text/plain"
            DocType.DIAGRAM_TEXT -> "${base}_diperbaiki.$ext" to "application/octet-stream"
            DocType.DIAGRAM_IMAGE -> "${base}_teks_diperbaiki.txt" to "text/plain"
        }
    }

    fun reportName(d: LoadedDoc) = d.name.substringBeforeLast('.') + "_laporan_komen.txt"

    fun export(d: LoadedDoc, blocks: List<DocBlock>): ByteArray {
        val changed = blocks.filter { it.text != it.original }
        return when (d.type) {
            DocType.DOCX, DocType.PPTX -> {
                val entries = Ooxml.readZip(d.bytes)
                val prefix = if (d.type == DocType.DOCX) "w" else "a"
                changed.groupBy { it.part }.forEach { (part, bs) ->
                    val raw = entries[part] ?: return@forEach
                    val xml = String(raw, Charsets.UTF_8)
                    entries[part] = Ooxml.replaceParagraphs(xml, prefix, bs.associate { it.index to it.text })
                        .toByteArray(Charsets.UTF_8)
                }
                Ooxml.writeZip(entries)
            }
            DocType.PDF -> if (!d.needsOcr) {
                try { PdfEditor.apply(d.bytes, blocks) } catch (_: Throwable) { textPdf(blocks) }
            } else textPdf(blocks)
            DocType.TEXT -> applyLines(String(d.bytes, Charsets.UTF_8), blocks).toByteArray(Charsets.UTF_8)
            DocType.DIAGRAM_TEXT -> {
                val src = String(d.bytes, Charsets.UTF_8)
                val out = if (blocks.any { it.part.startsWith("range:") }) applyRanges(src, changed) else applyLines(src, blocks)
                out.toByteArray(Charsets.UTF_8)
            }
            DocType.DIAGRAM_IMAGE -> blocks.joinToString("\n") { it.text }.toByteArray(Charsets.UTF_8)
        }
    }

    private fun applyLines(src: String, blocks: List<DocBlock>): String {
        val lines = src.split("\n").toMutableList()
        blocks.filter { it.part == "line" }.forEach { b ->
            if (b.index < lines.size) {
                val cr = lines[b.index].endsWith("\r")
                lines[b.index] = b.text + if (cr) "\r" else ""
            }
        }
        return lines.joinToString("\n")
    }

    private fun applyRanges(src: String, changed: List<DocBlock>): String {
        val sb = StringBuilder(src)
        changed.filter { it.part.startsWith("range:") }.sortedByDescending { it.index }.forEach { b ->
            val len = b.part.removePrefix("range:").toIntOrNull() ?: return@forEach
            sb.replace(b.index, b.index + len, xmlAttrEscape(b.text))
        }
        return sb.toString()
    }

    /** Jana PDF baharu (A4) daripada teks yang telah diperbaiki. Pecahan halaman asal dikekalkan. */
    private fun textPdf(blocks: List<DocBlock>): ByteArray {
        val pdf = PdfDocument()
        val pageW = 595
        val pageH = 842
        val margin = 50f
        val width = (pageW - 2 * margin).toInt()
        val paint = TextPaint().apply { textSize = 11f; color = Color.BLACK; isAntiAlias = true }
        var pageNo = 1
        var page = pdf.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNo).create())
        var canvas = page.canvas
        var y = margin
        var lastSrcPage = blocks.firstOrNull()?.index ?: 0

        fun newPage() {
            pdf.finishPage(page)
            pageNo++
            page = pdf.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNo).create())
            canvas = page.canvas
            y = margin
        }

        for (b in blocks) {
            if (b.part == "page" && b.index != lastSrcPage) {
                lastSrcPage = b.index
                if (y > margin) newPage()
            }
            val text = b.text
            if (text.isEmpty()) continue
            val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
                .setLineSpacing(2f, 1f).build()
            for (line in 0 until layout.lineCount) {
                val lineH = (layout.getLineBottom(line) - layout.getLineTop(line)).toFloat()
                if (y + lineH > pageH - margin) newPage()
                val s = layout.getLineStart(line)
                val e = layout.getLineEnd(line)
                val baseline = y + (layout.getLineBaseline(line) - layout.getLineTop(line))
                canvas.drawText(text.substring(s, e).trimEnd('\n'), margin, baseline, paint)
                y += lineH
            }
            y += 8f
        }
        pdf.finishPage(page)
        val bos = ByteArrayOutputStream()
        pdf.writeTo(bos)
        pdf.close()
        return bos.toByteArray()
    }

    fun report(d: LoadedDoc, blocks: List<DocBlock>, comments: List<DocComment>, summary: String): String = buildString {
        val acc = comments.count { it.status == CommentStatus.ACCEPTED }
        val rej = comments.count { it.status == CommentStatus.REJECTED }
        val pen = comments.count { it.status == CommentStatus.PENDING }
        appendLine("LAPORAN SEMAKAN DOKUMEN — ANUAR DOCFIX")
        appendLine("Dokumen : ${d.name}")
        appendLine("Jenis   : ${d.type.label}")
        appendLine("Tarikh  : ${SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date())}")
        appendLine("Komen   : ${comments.size} (Diterima $acc · Ditolak $rej · Belum $pen)")
        if (summary.isNotBlank()) {
            appendLine()
            appendLine("RUMUSAN:")
            appendLine(summary)
        }
        val refComments = comments.filter { it.source == "RUJUKAN" }
        if (refComments.isNotEmpty()) {
            appendLine()
            appendLine("=".repeat(48))
            appendLine("MAKLUM BALAS KEPADA DOKUMEN KOMEN")
            appendLine("(salin ke ruangan Status / Remarks dalam borang komen)")
            appendLine("=".repeat(48))
            refComments.groupBy { it.ref }
                .toSortedMap(compareBy<String>({ it.toIntOrNull() ?: Int.MAX_VALUE }, { it }))
                .forEach { (ref, list) ->
                    val first = list.first()
                    val edits = list.filter { it.original.isNotEmpty() }
                    val acc = edits.count { it.status == CommentStatus.ACCEPTED }
                    val status = when {
                        edits.isEmpty() -> first.refStatus.ifBlank { "NO CHANGES" }
                        acc == 0 -> "NO CHANGES"
                        acc < edits.size -> "PARTIALLY UPDATED"
                        else -> first.refStatus.ifBlank { "DONE" }
                    }
                    appendLine("Komen No. $ref  —  STATUS: $status")
                    if (first.explanation.isNotBlank()) appendLine("   Komen    : ${first.explanation}")
                    if (first.action.isNotBlank()) appendLine("   Tindakan : ${first.action}")
                    if (edits.isNotEmpty()) appendLine("   Pembetulan diterima: $acc daripada ${edits.size}")
                    appendLine()
                }
        }
        appendLine()
        appendLine("=".repeat(48))
        appendLine("SENARAI PEMBETULAN TERPERINCI")
        comments.forEachIndexed { i, c ->
            val label = blocks.firstOrNull { it.id == c.blockId }?.label ?: "Umum"
            val st = when (c.status) {
                CommentStatus.ACCEPTED -> "DITERIMA"
                CommentStatus.REJECTED -> "DITOLAK"
                CommentStatus.PENDING -> "BELUM"
            }
            val tag = if (c.ref.isNotEmpty()) "KOMEN #${c.ref}" else c.category
            appendLine("${i + 1}. [$tag | ${c.severity}] $label — $st")
            if (c.original.isNotEmpty()) appendLine("   Asal     : ${c.original}")
            if (c.suggestion.isNotEmpty()) appendLine("   Cadangan : ${c.suggestion}")
            if (c.explanation.isNotEmpty()) appendLine("   Sebab    : ${c.explanation}")
            if (c.action.isNotEmpty() && c.original.isNotEmpty()) appendLine("   Tindakan : ${c.action}")
            appendLine()
        }
    }
}
