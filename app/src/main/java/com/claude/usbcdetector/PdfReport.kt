package com.claude.usbcdetector

import android.content.ContentValues
import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A simple project report: cover page (fields + summary) then one section per command/test. */
class Report(
    val title: String,
    val fields: List<Pair<String, String>>,
    val summary: List<String>,
    val sections: List<Pair<String, String>>,
    /** Claude's analysis: (heading, text with "### ", "- " and ``` blocks). Printed before the command output. */
    val analysis: List<Pair<String, String>> = emptyList(),
    val analysisNote: String = ""
)

object PdfReport {
    private const val W = 595; private const val H = 842; private const val M = 40f   // A4 in points

    // 0 mono, 1 title, 2 heading, 3 key/value, 4 summary, 5 gap, 6 prose, 7 sub-heading, 8 small gap, 9 note
    private class Ln(val text: String, val kind: Int, val indent: Float = 0f, val color: Int = 0)
    private fun heightOf(k: Int) = when (k) { 1 -> 26f; 2 -> 20f; 3 -> 13f; 4 -> 12f; 5 -> 8f; 6 -> 12.5f; 7 -> 16f; 8 -> 4f; 9 -> 11f; else -> 9.6f }

    fun write(r: Report, out: OutputStream) {
        val mono = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.MONOSPACE; textSize = 7.6f; color = 0xFF111111.toInt() }
        val bold = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD); color = 0xFF0B3D2A.toInt() }
        val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.SANS_SERIF; textSize = 9.5f; color = 0xFF111111.toInt() }
        val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.SANS_SERIF; textSize = 7.5f; color = 0xFF555555.toInt() }
        val rule = Paint().apply { color = 0xFF0E9E63.toInt(); strokeWidth = 0.8f }

        val cols = ((W - 2 * M) / mono.measureText("M")).toInt()
        val lines = ArrayList<Ln>()
        lines += Ln(r.title, 1)
        lines += Ln("Generated " + SimpleDateFormat("d MMM yyyy, HH:mm", Locale.US).format(Date()) + " by Anuar-TUNNEL", 4)
        lines += Ln("", 5)
        r.fields.filter { it.second.isNotBlank() }.forEach { lines += Ln(it.first + "\u0000" + it.second, 3) }
        if (r.summary.isNotEmpty()) {
            lines += Ln("", 5); lines += Ln("Summary", 2)
            r.summary.forEach { s -> wrap(s, 100).forEach { lines += Ln(it, 4) } }
        }
        if (r.analysis.isNotEmpty()) {
            val width = W - 2 * M
            r.analysis.forEachIndexed { ai, (head, text) ->
                lines += Ln("", 5); lines += Ln(head.uppercase(Locale.ROOT), 2)
                if (ai == 0 && r.analysisNote.isNotBlank()) { lines += Ln(r.analysisNote, 9); lines += Ln("", 8) }
                var code = false
                for (raw in text.replace("\t", "    ").lines()) {
                    val l = raw.trimEnd()
                    when {
                        l.trim().startsWith("```") -> code = !code
                        code -> wrap(l, cols).forEach { lines += Ln(it, 0) }
                        l.isBlank() -> lines += Ln("", 8)
                        l.startsWith("### ") -> lines += Ln(l.removePrefix("### ").trim(), 7)
                        l.trimStart().startsWith("- ") || l.trimStart().startsWith("* ") -> {
                            val t = l.trimStart().drop(2).trim()
                            val col = when {
                                t.startsWith("[HIGH]") -> 0xFFB3261E.toInt(); t.startsWith("[MEDIUM]") -> 0xFFB26A00.toInt()
                                t.startsWith("[LOW]") -> 0xFF1F6E43.toInt(); else -> 0
                            }
                            wrapPx(t, body, width - 12f).forEachIndexed { k, part -> lines += Ln((if (k == 0) "•\u0000" else "\u0000") + part, 6, 12f, col) }
                        }
                        else -> wrapPx(l.trim(), body, width).forEach { lines += Ln(it, 6) }
                    }
                }
            }
        }
        lines += Ln("", 5); lines += Ln("Contents", 2)
        r.sections.forEachIndexed { i, s -> lines += Ln("${i + 1}. ${s.first}", 4) }
        r.sections.forEachIndexed { i, s ->
            lines += Ln("", 5); lines += Ln("${i + 1}. ${s.first}", 2)
            s.second.replace("\t", "    ").lines().forEach { l -> wrap(l, cols).forEach { lines += Ln(it, 0) } }
        }

        // paginate
        val pages = ArrayList<List<Ln>>()
        var cur = ArrayList<Ln>(); var y = 0f
        val avail = H - 2 * M - 30f
        for (l in lines) {
            val h = heightOf(l.kind)
            // keep a heading with at least a few lines of its body
            val need = if (l.kind == 2) h + 4 * 9.6f else if (l.kind == 7) h + 2 * 12.5f else h
            if (y + need > avail && cur.isNotEmpty()) { pages += cur; cur = ArrayList(); y = 0f; if (l.kind == 5) continue }
            cur += l; y += h
        }
        if (cur.isNotEmpty()) pages += cur

        val doc = PdfDocument()
        pages.forEachIndexed { pi, pl ->
            val page = doc.startPage(PdfDocument.PageInfo.Builder(W, H, pi + 1).create())
            val c = page.canvas
            // header + footer
            c.drawText("ANUAR-TUNNEL  ·  " + r.title, M, M - 14f, small)
            c.drawLine(M, M - 10f, W - M, M - 10f, rule)
            c.drawLine(M, H - M + 6f, W - M, H - M + 6f, rule)
            val pg = "Page ${pi + 1} of ${pages.size}"
            c.drawText(pg, W - M - small.measureText(pg), H - M + 18f, small)
            c.drawText(r.fields.firstOrNull { it.first.equals("Project", true) }?.second ?: "", M, H - M + 18f, small)
            var yy = M + 8f
            for (l in pl) {
                val h = heightOf(l.kind)
                when (l.kind) {
                    1 -> { bold.textSize = 17f; c.drawText(l.text, M, yy + 16f, bold) }
                    2 -> { bold.textSize = 11f; c.drawText(l.text, M, yy + 13f, bold); c.drawLine(M, yy + 16f, W - M, yy + 16f, rule) }
                    3 -> {
                        val (k, v) = l.text.split('\u0000', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
                        bold.textSize = 9.5f; c.drawText(k, M, yy + 10f, bold); c.drawText(v, M + 110f, yy + 10f, body)
                    }
                    4 -> c.drawText(l.text, M, yy + 9.5f, body)
                    0 -> c.drawText(l.text, M, yy + 7.8f, mono)
                    6 -> {
                        val bullet = l.text.substringBefore('\u0000', "")
                        val t = l.text.substringAfter('\u0000')
                        val old = body.color
                        if (l.color != 0) body.color = l.color
                        if (bullet.isNotEmpty()) c.drawText(bullet, M + 2f, yy + 9.5f, body)
                        c.drawText(t, M + l.indent, yy + 9.5f, body)
                        body.color = old
                    }
                    7 -> { bold.textSize = 10f; c.drawText(l.text, M, yy + 12f, bold) }
                    9 -> { val o = small.textSize; small.textSize = 8f; c.drawText(l.text, M, yy + 8.5f, small); small.textSize = o }
                }
                yy += h
            }
            doc.finishPage(page)
        }
        doc.writeTo(out)
        doc.close()
    }

    /** Word-wraps [s] to [maxW] points using [p]'s metrics. */
    private fun wrapPx(s: String, p: Paint, maxW: Float): List<String> {
        if (p.measureText(s) <= maxW) return listOf(s)
        val out = ArrayList<String>(); var line = StringBuilder()
        for (w in s.split(' ')) {
            val t = if (line.isEmpty()) w else "$line $w"
            if (p.measureText(t) <= maxW) { line = StringBuilder(t); continue }
            if (line.isNotEmpty()) out += line.toString()
            var word = w
            while (p.measureText(word) > maxW) {   // very long token (URL, hash)
                var n = word.length; while (n > 1 && p.measureText(word, 0, n) > maxW) n--
                out += word.substring(0, n); word = word.substring(n)
            }
            line = StringBuilder(word)
        }
        if (line.isNotEmpty()) out += line.toString()
        return out
    }

    private fun wrap(s: String, n: Int): List<String> {
        if (s.length <= n) return listOf(s)
        val out = ArrayList<String>(); var i = 0
        while (i < s.length) { out += (if (i == 0) "" else "  ") + s.substring(i, minOf(s.length, i + n - (if (i == 0) 0 else 2))); i += n - (if (i == 0) 0 else 2) }
        return out
    }

    /** Saves bytes to Downloads/Anuar-TUNNEL (visible in the Files app). Returns (uri, human path). */
    fun saveToDownloads(ctx: Context, name: String, mime: String, write: (OutputStream) -> Unit): Pair<Uri?, String> {
        if (Build.VERSION.SDK_INT >= 29) {
            val cv = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Anuar-TUNNEL")
            }
            val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv) ?: throw IllegalStateException("cannot create file in Downloads")
            ctx.contentResolver.openOutputStream(uri)!!.use(write)
            return uri to "Download/Anuar-TUNNEL/$name"
        }
        val dir = File(ctx.getExternalFilesDir(null), "reports").apply { mkdirs() }
        val f = File(dir, name)
        f.outputStream().use(write)
        return null to f.absolutePath
    }
}
