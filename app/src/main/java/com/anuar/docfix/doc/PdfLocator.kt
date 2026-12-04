package com.anuar.docfix.doc

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.Closeable
import java.io.File

/** Cari kedudukan teks dalam halaman PDF (untuk "screenshot" bahagian yang ditukar). */
object PdfLocator {

    class PageText(val text: String, val boxes: List<RectF>, val width: Float)

    private class Collector : PDFTextStripper() {
        val sb = StringBuilder()
        val boxes = mutableListOf<RectF>()

        override fun writeString(text: String?, textPositions: MutableList<TextPosition>?) {
            textPositions?.forEach { tp ->
                val u = tp.unicode ?: return@forEach
                val top = tp.yDirAdj - tp.heightDir * 1.25f
                val box = RectF(tp.xDirAdj, top, tp.xDirAdj + tp.widthDirAdj, tp.yDirAdj + tp.heightDir * 0.3f)
                for (ch in u) { sb.append(ch); boxes += box }
            }
            sb.append(' '); boxes += RectF()
        }
    }

    fun extract(bytes: ByteArray, pagesWanted: Set<Int>): Map<Int, PageText> {
        val out = HashMap<Int, PageText>()
        PDDocument.load(bytes).use { pd ->
            for (pg in pagesWanted) {
                if (pg < 1 || pg > pd.numberOfPages) continue
                val c = Collector()
                c.sortByPosition = true
                c.startPage = pg
                c.endPage = pg
                c.getText(pd)
                out[pg] = PageText(c.sb.toString(), c.boxes.toList(), pd.getPage(pg - 1).mediaBox.width)
            }
        }
        return out
    }

    private fun normalize(s: String): Pair<String, IntArray> {
        val sb = StringBuilder()
        val map = ArrayList<Int>()
        var lastSpace = true
        s.forEachIndexed { i, ch ->
            if (ch.isWhitespace()) {
                if (!lastSpace) { sb.append(' '); map += i; lastSpace = true }
            } else {
                sb.append(ch); map += i; lastSpace = false
            }
        }
        return sb.toString() to map.toIntArray()
    }

    fun find(pt: PageText, query: String): RectF? {
        val (norm, map) = normalize(pt.text)
        val q = normalize(query).first.trim()
        if (q.isEmpty()) return null
        var i = norm.indexOf(q, ignoreCase = true)
        var len = q.length
        if (i < 0 && q.length > 25) {
            val q2 = q.take(25)
            i = norm.indexOf(q2, ignoreCase = true); len = q2.length
        }
        if (i < 0) return null
        val u = RectF()
        var any = false
        for (k in i until minOf(i + len, map.size)) {
            val bx = pt.boxes.getOrNull(map[k]) ?: continue
            if (bx.width() <= 0f) continue
            if (!any) { u.set(bx); any = true } else u.union(bx)
        }
        return if (any) u else null
    }
}

/** Pemapar halaman PDF berulang (fail dibuka sekali). */
class PdfPageRenderer(ctx: Context, bytes: ByteArray) : Closeable {
    private val file = File(ctx.cacheDir, "snap.pdf").apply { writeBytes(bytes) }
    private val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer = PdfRenderer(pfd)

    fun render(index: Int, width: Int): Bitmap? {
        if (index < 0 || index >= renderer.pageCount) return null
        val page = renderer.openPage(index)
        try {
            val h = (width.toFloat() * page.height / page.width).toInt().coerceAtLeast(1)
            val bmp = Bitmap.createBitmap(width, h, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.WHITE)
            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            return bmp
        } finally {
            page.close()
        }
    }

    override fun close() {
        try { renderer.close() } catch (_: Exception) {}
        try { pfd.close() } catch (_: Exception) {}
    }
}
