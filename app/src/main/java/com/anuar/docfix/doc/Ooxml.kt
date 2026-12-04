package com.anuar.docfix.doc

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Pembaca/penulis ringan untuk DOCX & PPTX (Office Open XML).
 * Teks diubah terus di dalam XML asal — format, gambar & jadual lain tidak disentuh.
 */
object Ooxml {

    class XRun(val openStart: Int, val openEnd: Int, val contentEnd: Int, val seg: Int)
    class XPara(val runs: List<XRun>, val text: String, val fallback: Boolean, val start: Int, val end: Int)
    private class Rep(val start: Int, val end: Int, val text: String)

    private val TAG = Regex("<(/?)([A-Za-z_][\\w:.\\-]*)([^>]*)>")

    fun readZip(bytes: ByteArray): LinkedHashMap<String, ByteArray> {
        val map = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            var e = zis.nextEntry
            while (e != null) {
                if (!e.isDirectory) map[e.name] = zis.readBytes()
                e = zis.nextEntry
            }
        }
        if (map.isEmpty()) throw Exception("Fail rosak atau bukan format Office (.docx/.pptx)")
        return map
    }

    fun writeZip(entries: Map<String, ByteArray>): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { z ->
            val keys = entries.keys.sortedBy { if (it == "[Content_Types].xml") 0 else 1 }
            for (k in keys) {
                z.putNextEntry(ZipEntry(k))
                z.write(entries.getValue(k))
                z.closeEntry()
            }
        }
        return bos.toByteArray()
    }

    private class Building(val fallback: Boolean, val start: Int) {
        val runs = mutableListOf<XRun>()
        val sb = StringBuilder()
        var seg = 0
    }

    /** Imbas semua perenggan (<w:p> atau <a:p>) dalam XML. */
    fun scanParagraphs(xml: String, prefix: String): List<XPara> {
        val pTag = "$prefix:p"
        val tTag = "$prefix:t"
        val tabTag = "$prefix:tab"
        val brTag = "$prefix:br"
        val runTag = "$prefix:r"
        val tClose = "</$tTag>"
        val stack = ArrayList<String>()
        val building = ArrayList<Building>()
        val result = mutableListOf<XPara>()
        var m = TAG.find(xml)
        while (m != null) {
            val closing = m.groupValues[1] == "/"
            val name = m.groupValues[2]
            val selfClose = m.groupValues[3].endsWith("/")
            if (!closing) {
                if (name == tTag && !selfClose) {
                    val close = xml.indexOf(tClose, m.range.last + 1)
                    if (close < 0) break
                    building.lastOrNull()?.let { b ->
                        b.runs += XRun(m!!.range.first, m!!.range.last + 1, close, b.seg)
                        b.sb.append(xmlUnescape(xml.substring(m!!.range.last + 1, close)))
                    }
                    m = TAG.find(xml, close + tClose.length)
                    continue
                }
                if (name == pTag) {
                    if (!selfClose) {
                        building += Building(stack.contains("mc:Fallback"), m.range.first)
                        stack += name
                    }
                } else if (!selfClose) {
                    stack += name
                } else if (name == tabTag || name == brTag) {
                    val inRun = prefix != "w" || stack.lastOrNull() == runTag
                    if (inRun) building.lastOrNull()?.let { b ->
                        b.sb.append(if (name == tabTag) '\t' else '\n'); b.seg++
                    }
                }
            } else {
                val idx = stack.lastIndexOf(name)
                if (idx >= 0) {
                    while (stack.size > idx) stack.removeAt(stack.lastIndex)
                }
                if (name == pTag) {
                    val b = building.removeLastOrNull()
                    if (b != null) result += XPara(b.runs.toList(), b.sb.toString(), b.fallback, b.start, m.range.last + 1)
                }
            }
            m = m.next()
        }
        return result
    }

    /** Ganti teks perenggan mengikut indeks. Format run pertama setiap segmen dikekalkan. */
    fun replaceParagraphs(xml: String, prefix: String, edits: Map<Int, String>): String {
        val paras = scanParagraphs(xml, prefix)
        val reps = mutableListOf<Rep>()

        fun rep(r: XRun, txt: String) {
            var openTag = xml.substring(r.openStart, r.openEnd)
            if (prefix == "w" && !openTag.contains("xml:space")) {
                openTag = openTag.removeSuffix(">") + " xml:space=\"preserve\">"
            }
            reps += Rep(r.openStart, r.contentEnd, openTag + xmlEscape(txt))
        }

        for ((idx, fullText) in edits) {
            val p = paras.getOrNull(idx) ?: continue
            if (p.runs.isEmpty()) continue
            // "\n\n" = perenggan baharu selepas perenggan ini (format perenggan asal disalin)
            val parts = fullText.split("\n\n")
            val newText = parts[0]
            val segs = newText.split('\t', '\n')
            val origSegCount = p.text.count { it == '\t' || it == '\n' } + 1
            val bySeg = p.runs.groupBy { it.seg }
            val segmentFits = segs.size == origSegCount &&
                segs.indices.all { i -> segs[i].isEmpty() || bySeg[i] != null }
            if (segmentFits) {
                for (r in p.runs) {
                    val first = bySeg[r.seg]?.firstOrNull() === r
                    rep(r, if (first) segs[r.seg] else "")
                }
            } else {
                val flat = newText.replace('\t', ' ').replace('\n', ' ')
                p.runs.forEachIndexed { k, r -> rep(r, if (k == 0) flat else "") }
            }
            if (parts.size > 1) {
                val template = xml.substring(p.start, p.end)
                val extra = StringBuilder()
                for (part in parts.drop(1)) {
                    if (part.isBlank()) continue
                    extra.append(replaceParagraphs(template, prefix, mapOf(0 to part.trim('\n'))))
                }
                if (extra.isNotEmpty()) reps += Rep(p.end, p.end, extra.toString())
            }
        }
        val sb = StringBuilder(xml)
        reps.sortedByDescending { it.start }.forEach { sb.replace(it.start, it.end, it.text) }
        return sb.toString()
    }
}

fun xmlEscape(s: String): String =
    s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

fun xmlAttrEscape(s: String): String =
    xmlEscape(s).replace("\"", "&quot;").replace("\n", "&#xa;")

fun xmlUnescape(s: String): String {
    if (!s.contains('&')) return s
    val numeric = Regex("&#(x?)([0-9a-fA-F]+);").replace(s) { m ->
        val code = if (m.groupValues[1] == "x") m.groupValues[2].toIntOrNull(16) else m.groupValues[2].toIntOrNull()
        code?.let { String(Character.toChars(it)) } ?: m.value
    }
    return numeric.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
        .replace("&apos;", "'").replace("&amp;", "&")
}
