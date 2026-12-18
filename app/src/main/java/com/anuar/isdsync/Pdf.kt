package com.anuar.isdsync

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Jana PDF jadual analisis (A4 landskap) daripada JSON {title, sub, sections:[{title, head:[], rows:[[]]}]}. */
object Pdf {
    private const val W = 842; private const val H = 595; private const val M = 30f

    fun build(a: Activity, spec: JSONObject): File {
        val doc = PdfDocument()
        val title = Paint().apply { textSize = 16f; typeface = Typeface.DEFAULT_BOLD; color = Color.parseColor("#0f2a4a"); isAntiAlias = true }
        val sub = Paint().apply { textSize = 9f; color = Color.DKGRAY; isAntiAlias = true }
        val sec = Paint().apply { textSize = 12f; typeface = Typeface.DEFAULT_BOLD; color = Color.parseColor("#1a73c8"); isAntiAlias = true }
        val th = Paint().apply { textSize = 8.5f; typeface = Typeface.DEFAULT_BOLD; color = Color.WHITE; isAntiAlias = true }
        val td = Paint().apply { textSize = 8.5f; color = Color.BLACK; isAntiAlias = true }
        val fill = Paint()
        var pageNo = 0
        var page: PdfDocument.Page? = null
        var y = 0f

        fun newPage() {
            page?.let { doc.finishPage(it) }
            pageNo++
            page = doc.startPage(PdfDocument.PageInfo.Builder(W, H, pageNo).create())
            val cv = page!!.canvas
            y = M + 6
            if (pageNo == 1) {
                cv.drawText(spec.optString("title"), M, y + 10, title)
                cv.drawText(spec.optString("sub"), M, y + 24, sub)
                y += 38
            }
            cv.drawText("Muka ${pageNo}", W - M - 40, H - 14f, sub)
        }
        fun fit(s: String, p: Paint, w: Float): String {
            if (p.measureText(s) <= w) return s
            var t = s
            while (t.isNotEmpty() && p.measureText("$t…") > w) t = t.dropLast(1)
            return "$t…"
        }

        newPage()
        val secs = spec.optJSONArray("sections")
        for (i in 0 until (secs?.length() ?: 0)) {
            val s = secs!!.getJSONObject(i)
            val head = s.getJSONArray("head").let { h -> (0 until h.length()).map { h.getString(it) } }
            val rows = s.getJSONArray("rows").let { r -> (0 until r.length()).map { k -> r.getJSONArray(k).let { x -> (0 until x.length()).map { x.optString(it) } } } }
            // lebar lajur ikut kandungan
            val avail = W - 2 * M
            val want = head.indices.map { c -> maxOf(td.measureText(head[c]) + 10, rows.take(80).maxOfOrNull { td.measureText(it.getOrElse(c) { "" }) + 10 } ?: 0f).coerceIn(34f, 260f) }
            val scale = avail / want.sum()
            val cw = want.map { it * scale }
            val rh = 15f
            if (y + 40 > H - M) newPage()
            page!!.canvas.drawText(s.optString("title"), M, y + 12, sec); y += 20
            fun header() {
                val cv = page!!.canvas
                fill.color = Color.parseColor("#1a3a5f"); cv.drawRect(M, y, M + avail, y + rh, fill)
                var x = M
                head.forEachIndexed { c, h -> cv.drawText(fit(h, th, cw[c] - 6), x + 3, y + 10.5f, th); x += cw[c] }
                y += rh
            }
            header()
            rows.forEachIndexed { ri, r ->
                if (y + rh > H - M) { newPage(); header() }
                val cv = page!!.canvas
                if (ri % 2 == 1) { fill.color = Color.parseColor("#eef3f9"); cv.drawRect(M, y, M + avail, y + rh, fill) }
                var x = M
                r.forEachIndexed { c, v ->
                    if (c < cw.size) {
                        val p = if (v == "OPEN") Paint(td).apply { color = Color.parseColor("#c62828"); typeface = Typeface.DEFAULT_BOLD }
                                else if (v == "CLOSE") Paint(td).apply { color = Color.parseColor("#2e7d32"); typeface = Typeface.DEFAULT_BOLD } else td
                        cv.drawText(fit(v, p, cw[c] - 6), x + 3, y + 10.5f, p); x += cw[c]
                    }
                }
                y += rh
            }
            y += 16
        }
        page?.let { doc.finishPage(it) }
        val dir = File(a.cacheDir, "pdf").apply { mkdirs() }
        val f = File(dir, spec.optString("file", "ISD_Analisis").replace(Regex("[^A-Za-z0-9_-]"), "_") + "_" + SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date()) + ".pdf")
        f.outputStream().use { doc.writeTo(it) }
        doc.close()
        return f
    }

    fun share(a: Activity, f: File) {
        val uri = FileProvider.getUriForFile(a, a.packageName + ".files", f)
        a.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"; putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, f.nameWithoutExtension)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }, "Kongsi PDF"))
    }
}
