package com.anuar.inkdoc.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.PointF
import android.util.Base64
import com.anuar.inkdoc.model.Element
import com.anuar.inkdoc.model.ImageEl
import com.anuar.inkdoc.model.InkDocument
import com.anuar.inkdoc.model.InkStroke
import com.anuar.inkdoc.model.ShapeEl
import com.anuar.inkdoc.model.ShapeKind
import com.anuar.inkdoc.model.TextEl
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File

/** Autosaves the working document so nothing is lost when the app closes. */
object DocStore {
    private const val FILE = "current_doc.json"

    fun save(ctx: Context, pages: List<List<Element>>, language: String) {
        val root = JSONObject()
        root.put("lang", language)
        val pa = JSONArray()
        for (page in pages) {
            val arr = JSONArray()
            for (e in page) arr.put(toJson(e))
            pa.put(arr)
        }
        root.put("pages", pa)
        val tmp = File(ctx.filesDir, "$FILE.tmp")
        tmp.writeText(root.toString())
        tmp.renameTo(File(ctx.filesDir, FILE))
    }

    fun load(ctx: Context): InkDocument? {
        val f = File(ctx.filesDir, FILE)
        if (!f.exists()) return null
        return try {
            val root = JSONObject(f.readText())
            val doc = InkDocument()
            doc.language = root.optString("lang", "en-US")
            doc.pages.clear()
            val pa = root.getJSONArray("pages")
            for (i in 0 until pa.length()) {
                val arr = pa.getJSONArray(i)
                val list = mutableListOf<Element>()
                for (j in 0 until arr.length()) fromJson(arr.getJSONObject(j))?.let { list.add(it) }
                doc.pages.add(list)
            }
            if (doc.pages.isEmpty()) doc.pages.add(mutableListOf())
            doc
        } catch (e: Exception) { null }
    }

    private fun toJson(e: Element): JSONObject {
        val o = JSONObject()
        o.put("id", e.id)
        when (e) {
            is InkStroke -> {
                o.put("t", "ink"); o.put("c", e.color); o.put("w", e.width.toDouble())
                val p = JSONArray()
                for (pt in e.points) { p.put(pt.x.toDouble()); p.put(pt.y.toDouble()) }
                o.put("p", p)
            }
            is ShapeEl -> {
                o.put("t", "shape"); o.put("k", e.kind.name); o.put("c", e.color); o.put("w", e.width.toDouble())
                o.put("x1", e.x1.toDouble()); o.put("y1", e.y1.toDouble())
                o.put("x2", e.x2.toDouble()); o.put("y2", e.y2.toDouble())
            }
            is TextEl -> {
                o.put("t", "text"); o.put("s", e.text); o.put("c", e.color); o.put("z", e.size.toDouble())
                o.put("x", e.x.toDouble()); o.put("y", e.y.toDouble())
            }
            is ImageEl -> {
                o.put("t", "img")
                val bos = ByteArrayOutputStream()
                e.bitmap.compress(Bitmap.CompressFormat.PNG, 100, bos)
                o.put("b", Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP))
                o.put("l", e.left.toDouble()); o.put("tp", e.top.toDouble())
                o.put("r", e.right.toDouble()); o.put("bt", e.bottom.toDouble())
            }
        }
        return o
    }

    private fun fromJson(o: JSONObject): Element? {
        val id = o.optLong("id", Element.newId())
        Element.ensureAbove(id)
        fun f(k: String) = o.getDouble(k).toFloat()
        return when (o.optString("t")) {
            "ink" -> {
                val p = o.getJSONArray("p")
                val pts = ArrayList<PointF>(p.length() / 2)
                var i = 0
                while (i + 1 < p.length()) { pts.add(PointF(p.getDouble(i).toFloat(), p.getDouble(i + 1).toFloat())); i += 2 }
                InkStroke(id, pts, o.getInt("c"), f("w"))
            }
            "shape" -> ShapeEl(id, ShapeKind.valueOf(o.getString("k")), f("x1"), f("y1"), f("x2"), f("y2"), o.getInt("c"), f("w"))
            "text" -> TextEl(id, o.getString("s"), f("x"), f("y"), f("z"), o.getInt("c"))
            "img" -> {
                val bytes = Base64.decode(o.getString("b"), Base64.NO_WRAP)
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
                ImageEl(id, bmp, f("l"), f("tp"), f("r"), f("bt"))
            }
            else -> null
        }
    }
}
