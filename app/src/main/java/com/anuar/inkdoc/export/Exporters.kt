package com.anuar.inkdoc.export

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.util.Base64
import com.anuar.inkdoc.core.Renderer
import com.anuar.inkdoc.model.Element
import com.anuar.inkdoc.model.ImageEl
import com.anuar.inkdoc.model.InkStroke
import com.anuar.inkdoc.model.PAGE_H
import com.anuar.inkdoc.model.PAGE_W
import com.anuar.inkdoc.model.ShapeEl
import com.anuar.inkdoc.model.ShapeKind
import com.anuar.inkdoc.model.TextEl
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private fun xml(s: String): String = s
    .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    .replace("\"", "&quot;").replace("'", "&apos;")

private fun hex(c: Int): String = String.format("%06X", c and 0xFFFFFF)

private fun png(b: Bitmap): ByteArray {
    val bos = ByteArrayOutputStream()
    b.compress(Bitmap.CompressFormat.PNG, 100, bos)
    return bos.toByteArray()
}

// =========================================================================
// PDF — exact copy of every page (A4)
// =========================================================================
object PdfExporter {
    fun export(pages: List<List<Element>>): ByteArray {
        val pdf = PdfDocument()
        val r = Renderer()
        pages.forEachIndexed { i, els ->
            val info = PdfDocument.PageInfo.Builder(595, 842, i + 1).create()
            val page = pdf.startPage(info)
            val c = page.canvas
            c.drawColor(Color.WHITE)
            c.scale(595f / PAGE_W, 842f / PAGE_H)
            r.drawAll(c, els)
            pdf.finishPage(page)
        }
        val out = ByteArrayOutputStream()
        pdf.writeTo(out)
        pdf.close()
        return out.toByteArray()
    }
}

// =========================================================================
// DOCX — text stays editable, drawings/images become pictures, in reading order
// =========================================================================
object DocxExporter {
    // A4 with 1" margins → text width 9026 twips = 451.3 pt for 1000 page units
    private const val PT_PER_UNIT = 451.3f / PAGE_W

    private class Media(val name: String, val rid: String, val bytes: ByteArray)

    fun export(pages: List<List<Element>>): ByteArray {
        val r = Renderer()
        val media = mutableListOf<Media>()
        val body = StringBuilder()
        var picId = 1

        pages.forEachIndexed { pi, els ->
            if (pi > 0) body.append("<w:p><w:r><w:br w:type=\"page\"/></w:r></w:p>")
            var prevBottom = 0f
            for (band in bands(els)) {
                val box = RectF(band[0].bounds())
                for (e in band) box.union(e.bounds())
                val gapPt = ((box.top - prevBottom) * PT_PER_UNIT).coerceIn(0f, 100f)
                val before = (gapPt * 20).toInt()

                if (band.all { it is TextEl }) {
                    var first = true
                    for (t in band.sortedWith(compareBy<Element>({ it.bounds().top }, { it.bounds().left }))) {
                        t as TextEl
                        body.append(textParagraph(t, if (first) before else 0))
                        first = false
                    }
                } else {
                    val region = RectF(box)
                    region.inset(-8f, -8f)
                    region.intersect(0f, 0f, PAGE_W, PAGE_H)
                    val bmp = r.renderRegion(els.filter { RectF.intersects(it.bounds(), region) }, region, 2f, Color.WHITE)
                    val n = media.size + 1
                    val m = Media("image$n.png", "rIdImg$n", png(bmp))
                    bmp.recycle()
                    media.add(m)
                    body.append(imageParagraph(m, region, picId++, before))
                }
                prevBottom = box.bottom
            }
        }

        val document = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:pic="http://schemas.openxmlformats.org/drawingml/2006/picture"><w:body>$body<w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1440" w:right="1440" w:bottom="1440" w:left="1440" w:header="708" w:footer="708" w:gutter="0"/></w:sectPr></w:body></w:document>"""

        val contentTypes = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Default Extension="png" ContentType="image/png"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>"""

        val rootRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>"""

        val docRels = StringBuilder("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
        for (m in media) docRels.append("<Relationship Id=\"${m.rid}\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/image\" Target=\"media/${m.name}\"/>")
        docRels.append("</Relationships>")

        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            fun put(name: String, bytes: ByteArray) { z.putNextEntry(ZipEntry(name)); z.write(bytes); z.closeEntry() }
            put("[Content_Types].xml", contentTypes.toByteArray())
            put("_rels/.rels", rootRels.toByteArray())
            put("word/document.xml", document.toByteArray())
            put("word/_rels/document.xml.rels", docRels.toString().toByteArray())
            for (m in media) put("word/media/${m.name}", m.bytes)
        }
        return out.toByteArray()
    }

    /** Groups elements into horizontal bands that overlap vertically. */
    private fun bands(els: List<Element>): List<List<Element>> {
        val sorted = els.sortedBy { it.bounds().top }
        val result = mutableListOf<MutableList<Element>>()
        var bottom = -1f
        for (e in sorted) {
            val b = e.bounds()
            if (result.isEmpty() || b.top > bottom + 4f) {
                result.add(mutableListOf(e)); bottom = b.bottom
            } else {
                result.last().add(e); bottom = maxOf(bottom, b.bottom)
            }
        }
        return result
    }

    private fun textParagraph(t: TextEl, beforeTwips: Int): String {
        val pt = (t.size * PT_PER_UNIT).coerceIn(7f, 96f)
        val half = (pt * 2).toInt()
        val indent = (t.x.coerceIn(0f, PAGE_W) * PT_PER_UNIT * 20).toInt()
        val runs = StringBuilder()
        t.text.split('\n').forEachIndexed { i, line ->
            if (i > 0) runs.append("<w:br/>")
            runs.append("<w:t xml:space=\"preserve\">${xml(line)}</w:t>")
        }
        return "<w:p><w:pPr><w:spacing w:before=\"$beforeTwips\" w:after=\"0\"/><w:ind w:left=\"$indent\"/></w:pPr>" +
            "<w:r><w:rPr><w:color w:val=\"${hex(t.color)}\"/><w:sz w:val=\"$half\"/><w:szCs w:val=\"$half\"/></w:rPr>$runs</w:r></w:p>"
    }

    private fun imageParagraph(m: Media, region: RectF, id: Int, beforeTwips: Int): String {
        val cx = (region.width() * PT_PER_UNIT * 12700).toLong()
        val cy = (region.height() * PT_PER_UNIT * 12700).toLong()
        val indent = (region.left * PT_PER_UNIT * 20).toInt()
        return "<w:p><w:pPr><w:spacing w:before=\"$beforeTwips\" w:after=\"0\"/><w:ind w:left=\"$indent\"/></w:pPr><w:r><w:drawing>" +
            "<wp:inline distT=\"0\" distB=\"0\" distL=\"0\" distR=\"0\"><wp:extent cx=\"$cx\" cy=\"$cy\"/>" +
            "<wp:docPr id=\"$id\" name=\"Picture $id\"/><wp:cNvGraphicFramePr><a:graphicFrameLocks noChangeAspect=\"1\"/></wp:cNvGraphicFramePr>" +
            "<a:graphic><a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/picture\"><pic:pic>" +
            "<pic:nvPicPr><pic:cNvPr id=\"$id\" name=\"${m.name}\"/><pic:cNvPicPr/></pic:nvPicPr>" +
            "<pic:blipFill><a:blip r:embed=\"${m.rid}\"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill>" +
            "<pic:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"$cx\" cy=\"$cy\"/></a:xfrm><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></pic:spPr>" +
            "</pic:pic></a:graphicData></a:graphic></wp:inline></w:drawing></w:r></w:p>"
    }
}

// =========================================================================
// draw.io — every box, circle, line and text becomes an editable draw.io object
// =========================================================================
object DrawioExporter {
    fun export(pages: List<List<Element>>, title: String): ByteArray {
        val r = Renderer()
        val sb = StringBuilder()
        sb.append("<mxfile host=\"ANUAR INKDOC\" agent=\"ANUAR INKDOC\" version=\"24.0.0\">")
        pages.forEachIndexed { pi, els ->
            sb.append("<diagram id=\"page${pi + 1}\" name=\"${xml(title)} ${pi + 1}\">")
            sb.append("<mxGraphModel dx=\"1000\" dy=\"1414\" grid=\"0\" gridSize=\"10\" guides=\"1\" tooltips=\"1\" connect=\"1\" arrows=\"1\" fold=\"1\" page=\"1\" pageScale=\"1\" pageWidth=\"1000\" pageHeight=\"1414\" math=\"0\" shadow=\"0\">")
            sb.append("<root><mxCell id=\"0\"/><mxCell id=\"1\" parent=\"0\"/>")
            var n = 2
            for (e in els) {
                val id = "c${pi + 1}_${n++}"
                when (e) {
                    is ShapeEl -> {
                        val stroke = "strokeColor=#${hex(e.color)};strokeWidth=${fmt(e.width)};"
                        if (e.kind == ShapeKind.LINE) {
                            sb.append("<mxCell id=\"$id\" value=\"\" style=\"endArrow=none;html=1;rounded=0;$stroke\" edge=\"1\" parent=\"1\">")
                            sb.append("<mxGeometry width=\"50\" height=\"50\" relative=\"1\" as=\"geometry\">")
                            sb.append("<mxPoint x=\"${fmt(e.x1)}\" y=\"${fmt(e.y1)}\" as=\"sourcePoint\"/>")
                            sb.append("<mxPoint x=\"${fmt(e.x2)}\" y=\"${fmt(e.y2)}\" as=\"targetPoint\"/>")
                            sb.append("</mxGeometry></mxCell>")
                        } else {
                            val shape = if (e.kind == ShapeKind.ELLIPSE) "ellipse;" else "rounded=0;"
                            val b = e.box()
                            sb.append("<mxCell id=\"$id\" value=\"\" style=\"${shape}whiteSpace=wrap;html=1;fillColor=none;$stroke\" vertex=\"1\" parent=\"1\">")
                            sb.append(geom(b))
                            sb.append("</mxCell>")
                        }
                    }
                    is TextEl -> {
                        val b = e.bounds()
                        val html = e.text.split('\n').joinToString("<br>") { htmlEsc(it) }
                        sb.append("<mxCell id=\"$id\" value=\"${xml(html)}\" style=\"text;html=1;whiteSpace=wrap;align=left;verticalAlign=top;spacing=0;fontSize=${fmt(e.size * 0.85f)};fontColor=#${hex(e.color)};\" vertex=\"1\" parent=\"1\">")
                        b.right += e.size * 0.3f
                        sb.append(geom(b))
                        sb.append("</mxCell>")
                    }
                    is ImageEl -> {
                        val data = Base64.encodeToString(png(e.bitmap), Base64.NO_WRAP)
                        sb.append("<mxCell id=\"$id\" value=\"\" style=\"shape=image;imageAspect=0;aspect=fixed;image=data:image/png,$data;\" vertex=\"1\" parent=\"1\">")
                        sb.append(geom(e.rect()))
                        sb.append("</mxCell>")
                    }
                    is InkStroke -> {
                        val b = e.bounds()
                        b.inset(-2f, -2f)
                        val bmp = r.renderRegion(listOf(e), b, 2f, null)
                        val data = Base64.encodeToString(png(bmp), Base64.NO_WRAP)
                        bmp.recycle()
                        sb.append("<mxCell id=\"$id\" value=\"\" style=\"shape=image;imageAspect=0;image=data:image/png,$data;\" vertex=\"1\" parent=\"1\">")
                        sb.append(geom(b))
                        sb.append("</mxCell>")
                    }
                }
            }
            sb.append("</root></mxGraphModel></diagram>")
        }
        sb.append("</mxfile>")
        return sb.toString().toByteArray()
    }

    private fun geom(b: RectF) =
        "<mxGeometry x=\"${fmt(b.left)}\" y=\"${fmt(b.top)}\" width=\"${fmt(maxOf(1f, b.width()))}\" height=\"${fmt(maxOf(1f, b.height()))}\" as=\"geometry\"/>"

    private fun fmt(f: Float) = String.format(java.util.Locale.US, "%.1f", f)

    private fun htmlEsc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
