package com.anuar.docfix.doc

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.text.StaticLayout
import android.text.TextPaint
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Satu "screenshot" perubahan: potongan halaman asal (jika PDF) + kad ASAL → BAHARU. */
class ChangeSnap(val commentId: Int, val title: String, val crop: Bitmap?, val card: Bitmap)

object ChangeSnapshots {

    private const val W = 1000

    fun build(ctx: Context, d: LoadedDoc, blocks: List<DocBlock>, comments: List<DocComment>): List<ChangeSnap> {
        val withText = comments.filter { it.original.isNotEmpty() && it.status != CommentStatus.REJECTED }
        val accepted = withText.filter { it.status == CommentStatus.ACCEPTED }
        val list = accepted.ifEmpty { withText }.take(120)
        if (list.isEmpty()) return emptyList()

        val blockOf = blocks.associateBy { it.id }
        val pages = if (d.type == DocType.PDF && !d.needsOcr) {
            list.mapNotNull { blockOf[it.blockId]?.takeIf { b -> b.part == "page" }?.index }.toSet()
        } else emptySet()
        val pageTexts = if (pages.isNotEmpty()) {
            try { PdfLocator.extract(d.bytes, pages) } catch (_: Throwable) { emptyMap() }
        } else emptyMap()
        val renderer = if (pageTexts.isNotEmpty()) {
            try { PdfPageRenderer(ctx, d.bytes) } catch (_: Throwable) { null }
        } else null
        val pageCache = HashMap<Int, Bitmap?>()

        try {
            return list.map { c ->
                val b = blockOf[c.blockId]
                var crop: Bitmap? = null
                if (renderer != null && b != null && b.part == "page") {
                    val pt = pageTexts[b.index]
                    val box = pt?.let { PdfLocator.find(it, c.original) }
                    if (pt != null && box != null) {
                        val page = pageCache.getOrPut(b.index) { renderer.render(b.index - 1, W) }
                        if (page != null) crop = cropHighlight(page, box, W / pt.width)
                    }
                }
                val title = (if (c.ref.isNotEmpty()) "KOMEN #${c.ref}" else c.category) + "  ·  " + (b?.label ?: "Umum") +
                    if (c.status == CommentStatus.ACCEPTED) "  ·  DITERIMA" else "  ·  CADANGAN"
                ChangeSnap(c.id, title, crop, diffCard(title, c))
            }
        } finally {
            renderer?.close()
        }
    }

    private fun cropHighlight(page: Bitmap, box: RectF, s: Float): Bitmap {
        val r = RectF(box.left * s, box.top * s, box.right * s, box.bottom * s)
        val pad = 80
        val top = (r.top - pad).toInt().coerceIn(0, page.height - 1)
        val bottom = (r.bottom + pad).toInt().coerceIn(top + 1, page.height)
        val out = Bitmap.createBitmap(page, 0, top, page.width, bottom - top).copy(Bitmap.Config.ARGB_8888, true)
        val c = Canvas(out)
        val rr = RectF(r.left - 8, r.top - top - 6, r.right + 8, r.bottom - top + 6)
        c.drawRect(rr, Paint().apply { color = Color.argb(55, 255, 43, 94) })
        c.drawRect(rr, Paint().apply { style = Paint.Style.STROKE; strokeWidth = 4f; color = Color.rgb(255, 43, 94) })
        return out
    }

    private fun tp(size: Float, color: Int, bold: Boolean = false, strike: Boolean = false) =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size; this.color = color; isFakeBoldText = bold; isStrikeThruText = strike
        }

    private fun diffCard(title: String, c: DocComment): Bitmap {
        val pad = 28f
        val inner = (W - 2 * pad).toInt()
        fun lay(t: String, p: TextPaint): StaticLayout =
            StaticLayout.Builder.obtain(t, 0, t.length, p, inner).setLineSpacing(4f, 1f).build()
        val red = Color.rgb(200, 30, 60)
        val green = Color.rgb(0, 125, 75)
        val parts = mutableListOf<StaticLayout>()
        parts += lay(title, tp(28f, Color.rgb(11, 20, 48), bold = true))
        if (c.ref.isNotEmpty() && c.explanation.isNotBlank()) parts += lay("Komen: " + c.explanation.take(600), tp(22f, Color.DKGRAY))
        parts += lay("ASAL", tp(20f, red, bold = true))
        parts += lay(c.original.take(1500), tp(25f, red, strike = true))
        parts += lay("BAHARU", tp(20f, green, bold = true))
        parts += lay(c.suggestion.ifBlank { "(dipadam)" }.take(2500), tp(25f, green))
        if (c.action.isNotBlank()) parts += lay("Tindakan: " + c.action.take(600), tp(21f, Color.GRAY))
        val gap = 10f
        val h = (pad * 2 + parts.sumOf { it.height.toDouble() }.toFloat() + gap * (parts.size - 1)).toInt()
        val bmp = Bitmap.createBitmap(W, h.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        cv.drawColor(Color.WHITE)
        cv.drawRect(2f, 2f, W - 2f, h - 2f, Paint().apply { style = Paint.Style.STROKE; strokeWidth = 4f; color = Color.rgb(0, 229, 255) })
        var y = pad
        for (l in parts) {
            cv.save(); cv.translate(pad, y); l.draw(cv); cv.restore()
            y += l.height + gap
        }
        return bmp
    }

    /** Laporan perubahan (PDF) mengandungi semua gambar perubahan. */
    fun toPdf(docName: String, snaps: List<ChangeSnap>): ByteArray {
        val pdf = PdfDocument()
        val pw = 595
        val ph = 842
        val m = 36f
        val cw = pw - 2 * m
        var pageNo = 1
        var page = pdf.startPage(PdfDocument.PageInfo.Builder(pw, ph, pageNo).create())
        var canvas = page.canvas
        var y = m
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        fun newPage() {
            pdf.finishPage(page); pageNo++
            page = pdf.startPage(PdfDocument.PageInfo.Builder(pw, ph, pageNo).create())
            canvas = page.canvas; y = m
        }
        val head = tp(14f, Color.BLACK, bold = true)
        val sub = tp(9f, Color.DKGRAY)
        canvas.drawText("LAPORAN PERUBAHAN DOKUMEN", m, y + 12f, head)
        canvas.drawText("$docName  ·  ${snaps.size} perubahan  ·  ${SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date())}", m, y + 28f, sub)
        y += 44f
        for (s in snaps) {
            for (bmp in listOfNotNull(s.crop, s.card)) {
                var w = cw
                var h = bmp.height * cw / bmp.width
                val maxH = ph - 2 * m
                if (h > maxH) { w = w * maxH / h; h = maxH }
                if (y + h > ph - m) newPage()
                canvas.drawBitmap(bmp, null, RectF(m, y, m + w, y + h), paint)
                y += h + 6f
            }
            y += 14f
        }
        pdf.finishPage(page)
        val bos = ByteArrayOutputStream()
        pdf.writeTo(bos)
        pdf.close()
        return bos.toByteArray()
    }
}
