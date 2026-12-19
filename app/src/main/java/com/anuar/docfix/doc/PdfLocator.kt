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

    class PageText(val text: String, val boxes: List<RectF>, val width: Float, val sizes: List<Float> = emptyList(), val height: Float = 0f)

    /** Satu baris teks yang dijumpai: kotak (koordinat atas-kiri, unit point) + saiz fon asal. */
    class LineBox(val rect: RectF, val fontSize: Float)

    private class Collector : PDFTextStripper() {
        val sb = StringBuilder()
        val boxes = mutableListOf<RectF>()
        val sizes = mutableListOf<Float>()

        override fun writeString(text: String?, textPositions: MutableList<TextPosition>?) {
            textPositions?.forEach { tp ->
                val u = tp.unicode ?: return@forEach
                val top = tp.yDirAdj - tp.heightDir * 1.25f
                val box = RectF(tp.xDirAdj, top, tp.xDirAdj + tp.widthDirAdj, tp.yDirAdj + tp.heightDir * 0.3f)
                val fs = tp.fontSizeInPt.takeIf { it > 0f } ?: tp.heightDir * 1.4f
                for (ch in u) { sb.append(ch); boxes += box; sizes += fs }
            }
            sb.append(' '); boxes += RectF(); sizes += 0f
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
                val mb = pd.getPage(pg - 1).mediaBox
                out[pg] = PageText(c.sb.toString(), c.boxes.toList(), mb.width, c.sizes.toList(), mb.height)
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

    /** Indeks aksara asal (dalam pt.text) yang sepadan dengan [query]; null jika tidak dijumpai. */
    private fun matchIndices(pt: PageText, query: String, allowPartial: Boolean): List<Int>? {
        val (norm, map) = normalize(pt.text)
        val q = normalize(query).first.trim()
        if (q.isEmpty()) return null
        var i = norm.indexOf(q, ignoreCase = true)
        var len = q.length
        if (i < 0 && allowPartial && q.length > 25) {
            val q2 = q.take(25)
            i = norm.indexOf(q2, ignoreCase = true); len = q2.length
        }
        if (i < 0) return null
        return (i until minOf(i + len, map.size)).map { map[it] }
    }

    fun find(pt: PageText, query: String): RectF? {
        val idx = matchIndices(pt, query, true) ?: return null
        val u = RectF()
        var any = false
        for (k in idx) {
            val bx = pt.boxes.getOrNull(k) ?: continue
            if (bx.width() <= 0f) continue
            if (!any) { u.set(bx); any = true } else u.union(bx)
        }
        return if (any) u else null
    }

    /** Kotak bagi setiap baris yang diliputi [query] (padanan penuh sahaja). */
    fun findLines(pt: PageText, query: String): List<LineBox>? {
        val idx = matchIndices(pt, query, false) ?: return null
        val lines = mutableListOf<LineBox>()
        var cur: RectF? = null
        var curSize = 0f
        for (k in idx) {
            val bx = pt.boxes.getOrNull(k) ?: continue
            if (bx.width() <= 0f) continue
            val fs = pt.sizes.getOrNull(k) ?: 0f
            val c = cur
            val sameLine = c != null && kotlin.math.abs(bx.centerY() - c.centerY()) < c.height() * 0.5f && bx.left >= c.left - 2f
            if (c == null || !sameLine) {
                if (c != null) lines += LineBox(RectF(c), curSize)
                cur = RectF(bx); curSize = fs
            } else {
                c.union(bx); if (fs > curSize) curSize = fs
            }
        }
        cur?.let { lines += LineBox(RectF(it), curSize) }
        return lines.ifEmpty { null }
    }
}

/** Pemapar halaman PDF berulang (fail dibuka sekali). */
class PdfPageRenderer(ctx: Context, bytes: ByteArray) : Closeable {
    private val file = File.createTempFile("pdfview", ".pdf", ctx.cacheDir).apply { writeBytes(bytes) }
    private val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer = PdfRenderer(pfd)
    @Volatile
    private var closed = false

    val pageCount: Int get() = renderer.pageCount

    /** Lebar halaman dalam unit point (untuk skala kotak penanda). */
    @Synchronized
    fun pageWidth(index: Int): Float {
        if (closed || index < 0 || index >= renderer.pageCount) return 595f
        val p = renderer.openPage(index)
        try { return p.width.toFloat() } finally { p.close() }
    }

    /** Nisbah tinggi/lebar halaman (untuk ruang letak sebelum dipapar). */
    @Synchronized
    fun aspect(index: Int): Float {
        if (closed || index < 0 || index >= renderer.pageCount) return 1.414f
        val p = renderer.openPage(index)
        try { return p.height.toFloat() / p.width } finally { p.close() }
    }

    @Synchronized
    fun render(index: Int, width: Int): Bitmap? {
        if (closed || index < 0 || index >= renderer.pageCount) return null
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

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        try { renderer.close() } catch (_: Exception) {}
        try { pfd.close() } catch (_: Exception) {}
        file.delete()
    }
}
