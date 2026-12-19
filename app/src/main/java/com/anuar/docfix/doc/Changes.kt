package com.anuar.docfix.doc

import android.graphics.RectF

/**
 * Satu perubahan dalam dokumen: teks SEBELUM → SELEPAS.
 * status: DITERIMA (pembetulan diterima), MANUAL (edit sendiri), CADANGAN (belum diterima — pratonton).
 */
data class Change(
    val id: Int,
    val blockId: Int,
    val label: String,
    val page: Int,
    val before: String,
    val after: String,
    val title: String,
    val note: String,
    val status: String
)

object Changes {

    fun pageOf(b: DocBlock?): Int = if (b != null && b.part == "page") b.index else -1

    /** Kumpul semua perubahan bagi setiap blok (ikut susunan dokumen). */
    fun collect(blocks: List<DocBlock>, comments: List<DocComment>): List<Change> {
        val out = mutableListOf<Change>()
        var id = 1
        val accepted = comments
            .filter { it.status == CommentStatus.ACCEPTED && it.original.isNotEmpty() && it.original != it.suggestion }
            .groupBy { it.blockId }
        for (b in blocks) {
            var t = b.original
            for (c in accepted[b.id].orEmpty().sortedBy { it.id }) {
                var pos = t.indexOf(c.original)
                if (pos < 0) pos = t.indexOf(c.original, ignoreCase = true)
                if (pos >= 0) t = t.substring(0, pos) + c.suggestion + t.substring(pos + c.original.length)
                out += Change(id++, b.id, b.label, pageOf(b), c.original, c.suggestion, titleOf(c), noteOf(c), "DITERIMA")
            }
            if (t != b.text) {
                val (o, n) = segment(t, b.text)
                out += Change(id++, b.id, b.label, pageOf(b), o, n, "EDIT MANUAL", "Disunting sendiri dalam mod TEKS.", "MANUAL")
            }
        }
        if (out.isEmpty()) {
            val byId = blocks.associateBy { it.id }
            comments.filter { it.status == CommentStatus.PENDING && it.original.isNotEmpty() && it.original != it.suggestion }
                .forEach { c ->
                    val b = byId[c.blockId]
                    out += Change(id++, c.blockId, b?.label ?: "Umum", pageOf(b), c.original, c.suggestion, titleOf(c), noteOf(c), "CADANGAN")
                }
        }
        return out
    }

    private fun titleOf(c: DocComment) = if (c.ref.isNotEmpty()) "KOMEN #${c.ref}" else c.category

    private fun noteOf(c: DocComment) = listOf(c.explanation, c.action).filter { it.isNotBlank() }.joinToString(" — ")

    /** Bahagian yang berubah antara [o] dan [n], diperluas ke sempadan perkataan (min ~14 aksara). */
    fun segment(o: String, n: String): Pair<String, String> {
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
        val newEnd = (n.length - (o.length - en)).coerceAtLeast(st)
        return o.substring(st, en) to n.substring(st.coerceAtMost(n.length), newEnd.coerceAtMost(n.length))
    }

    /** Cari kotak (unit point, atas-kiri) bagi setiap teks dalam halaman PDF. kunci → (halaman, kotak). */
    fun locatePdf(bytes: ByteArray, queries: List<Triple<String, Int, String>>): Map<String, Pair<Int, List<RectF>>> {
        val pages = queries.map { it.second }.filter { it > 0 }.toSet()
        if (pages.isEmpty()) return emptyMap()
        val texts = PdfLocator.extract(bytes, pages)
        val out = HashMap<String, Pair<Int, List<RectF>>>()
        for ((key, pg, q) in queries) {
            val pt = texts[pg] ?: continue
            val lines = PdfLocator.findLines(pt, q)?.map { it.rect }
                ?: PdfLocator.find(pt, q)?.let { listOf(it) }
                ?: continue
            out[key] = pg to lines
        }
        return out
    }
}
