package my.com.fhsb.legals

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Penulis PDF ringkas dengan pemisahan halaman automatik. */
class PdfWriter {
    private val doc = PdfDocument()
    private val w = 595
    private val h = 842
    private val margin = 48f
    private var page: PdfDocument.Page? = null
    private var y = 0f
    private var pageNo = 0

    private fun newPage() {
        page?.let { doc.finishPage(it) }
        pageNo++
        page = doc.startPage(PdfDocument.PageInfo.Builder(w, h, pageNo).create())
        y = margin
        val p = TextPaint().apply { textSize = 8f; color = Color.GRAY; isAntiAlias = true }
        page!!.canvas.drawText("LEGALS · FHSB Contract Search · Halaman $pageNo", margin, h - 24f, p)
    }

    fun text(s: String, size: Float = 10f, bold: Boolean = false, color: Int = Color.rgb(18, 23, 43), indent: Float = 0f, after: Float = 6f) {
        if (s.isBlank()) return
        if (page == null) newPage()
        val paint = TextPaint().apply {
            textSize = size; this.color = color; isAntiAlias = true
            typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
        val width = (w - margin * 2 - indent).toInt()
        val layout = StaticLayout.Builder.obtain(s, 0, s.length, paint, width)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(0f, 1.15f).build()
        for (i in 0 until layout.lineCount) {
            val lh = (layout.getLineBottom(i) - layout.getLineTop(i)).toFloat()
            if (y + lh > h - margin) newPage()
            val line = s.substring(layout.getLineStart(i), layout.getLineEnd(i)).trimEnd('\n')
            page!!.canvas.drawText(line, margin + indent, y - layout.getLineAscent(i).toFloat(), paint)
            y += lh
        }
        y += after
    }

    fun rule() {
        if (page == null) newPage()
        if (y + 12 > h - margin) newPage()
        val p = android.graphics.Paint().apply { color = Color.rgb(218, 216, 208); strokeWidth = 1f }
        page!!.canvas.drawLine(margin, y + 4, w - margin, y + 4, p)
        y += 14
    }

    fun save(f: File) {
        page?.let { doc.finishPage(it) }
        page = null
        f.outputStream().use { doc.writeTo(it) }
        doc.close()
    }
}

object Report {
    private val navy = Color.rgb(30, 42, 85)
    private val muted = Color.rgb(91, 96, 114)
    private fun riskColor(r: String) = when (r) {
        "Tinggi" -> Color.rgb(145, 32, 24); "Sederhana" -> Color.rgb(147, 55, 13); else -> Color.rgb(8, 93, 58)
    }

    private fun now() = SimpleDateFormat("d MMM yyyy, HH:mm", Locale("ms", "MY")).format(Date())
    private fun stamp() = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())

    private fun header(pw: PdfWriter, title: String, sub: String, by: String) {
        pw.text("FHSB CONTRACT SEARCH · JABATAN UNDANG-UNDANG", 8f, true, muted, after = 2f)
        pw.text(title, 18f, true, navy, after = 4f)
        pw.text(sub, 10f, color = muted, after = 2f)
        pw.text("Tarikh laporan: ${now()}" + if (by.isNotBlank()) " · Disediakan oleh: $by" else "", 9f, color = muted)
        pw.rule()
    }

    fun analysisPdf(ctx: Context, a: Analysis, docName: String, by: String): File {
        val pw = PdfWriter()
        header(pw, "Laporan Semakan Kontrak", a.contractTitle.ifBlank { docName }, by)
        pw.text("Fail: $docName", 9f, color = muted)
        if (a.parties.isNotEmpty()) pw.text("Pihak: " + a.parties.joinToString("; "), 10f)
        pw.text("Skor risiko: ${a.score}/100  ·  Tinggi ${a.count("Tinggi")}  ·  Sederhana ${a.count("Sederhana")}  ·  Rendah ${a.count("Rendah")}", 11f, true)
        pw.text("Ringkasan", 12f, true, navy, after = 2f)
        pw.text(a.summary, 10f)
        pw.rule()
        a.clauses.forEach { c ->
            pw.text("Klausa ${c.no} · ${c.title}", 12f, true, after = 1f)
            pw.text("Risiko ${c.risk}", 9f, true, riskColor(c.risk), after = 4f)
            pw.text("Teks asal:", 9f, true, muted, after = 1f)
            pw.text(c.original, 10f, indent = 10f)
            pw.text("Isu:", 9f, true, muted, after = 1f)
            pw.text(c.issue, 10f, indent = 10f)
            pw.text("Cadangan pindaan:", 9f, true, muted, after = 1f)
            pw.text(c.suggestion, 10f, indent = 10f)
            if (c.basis.isNotBlank()) {
                pw.text("Asas:", 9f, true, muted, after = 1f)
                pw.text(c.basis, 10f, indent = 10f)
            }
            pw.rule()
        }
        pw.text("Laporan ini dijana secara automatik untuk semakan awal dan perlu disahkan oleh peguam.", 8f, color = muted)
        return out(ctx, "Laporan_Semakan_${stamp()}.pdf").also { pw.save(it) }
    }

    fun searchPdf(ctx: Context, r: SearchResult, docName: String, by: String): File {
        val pw = PdfWriter()
        header(pw, "Laporan Carian Isu", "Isu: ${r.query}", by)
        pw.text("Kontrak: $docName", 10f)
        if (r.answer.isNotBlank()) {
            pw.text("Jawapan", 12f, true, navy, after = 2f)
            pw.text(r.answer, 11f)
        }
        if (r.terms.isNotEmpty()) {
            pw.text("Istilah berkaitan", 12f, true, navy, after = 2f)
            pw.text(r.terms.joinToString(" · "), 10f)
        }
        pw.text("Ringkasan kedudukan", 12f, true, navy, after = 2f)
        pw.text(r.summary, 10f)
        if (r.steps.isNotEmpty()) {
            pw.text("Langkah dicadang", 12f, true, navy, after = 2f)
            r.steps.forEachIndexed { i, s -> pw.text("${i + 1}. $s", 10f, indent = 6f, after = 3f) }
        }
        pw.rule()
        pw.text("Klausa berkaitan (${r.clauses.size})", 12f, true, navy)
        r.clauses.forEach { c ->
            pw.text("${c.no} · ${c.title}  [${c.role}]", 11f, true, after = 2f)
            pw.text("“${c.quote}”", 10f, indent = 10f)
            pw.text(c.explanation, 10f, color = muted, indent = 10f)
            pw.rule()
        }
        pw.text("Laporan ini dijana secara automatik untuk semakan awal dan perlu disahkan oleh peguam.", 8f, color = muted)
        return out(ctx, "Laporan_Carian_${stamp()}.pdf").also { pw.save(it) }
    }

    private fun out(ctx: Context, name: String): File {
        val dir = File(ctx.cacheDir, "reports").apply { mkdirs() }
        return File(dir, name)
    }

    fun share(ctx: Context, f: File) {
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", f)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, f.nameWithoutExtension.replace('_', ' '))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(send, "Kongsi laporan").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Simpan ke folder Download/LEGALS. Pulangkan lokasi untuk dipaparkan. */
    fun download(ctx: Context, f: File): String {
        if (Build.VERSION.SDK_INT >= 29) {
            val v = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, f.name)
                put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/LEGALS")
            }
            val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)
                ?: throw Exception("Tidak dapat simpan ke Download")
            ctx.contentResolver.openOutputStream(uri)!!.use { o -> f.inputStream().use { it.copyTo(o) } }
            return "Download/LEGALS/${f.name}"
        } else {
            val dir = File(ctx.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), "LEGALS").apply { mkdirs() }
            val dst = File(dir, f.name)
            f.copyTo(dst, overwrite = true)
            return dst.absolutePath
        }
    }
}
