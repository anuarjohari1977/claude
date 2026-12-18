package com.anuar.inkdoc.model

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import java.util.concurrent.atomic.AtomicLong

/** Page coordinate system: every page is PAGE_W x PAGE_H units (A4 ratio). */
const val PAGE_W = 1000f
const val PAGE_H = 1414f

sealed class Element {
    abstract val id: Long
    abstract fun bounds(): RectF
    abstract fun moved(dx: Float, dy: Float): Element

    companion object {
        private val counter = AtomicLong(System.currentTimeMillis())
        fun newId(): Long = counter.incrementAndGet()
        fun ensureAbove(id: Long) {
            while (true) {
                val cur = counter.get()
                if (cur >= id || counter.compareAndSet(cur, id)) return
            }
        }
    }
}

data class InkStroke(
    override val id: Long,
    val points: List<PointF>,
    val color: Int,
    val width: Float
) : Element() {
    override fun bounds(): RectF {
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE
        var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        for (p in points) {
            if (p.x < l) l = p.x; if (p.x > r) r = p.x
            if (p.y < t) t = p.y; if (p.y > b) b = p.y
        }
        val rect = RectF(l, t, r, b)
        rect.inset(-width / 2f, -width / 2f)
        return rect
    }

    override fun moved(dx: Float, dy: Float): Element =
        copy(points = points.map { PointF(it.x + dx, it.y + dy) })
}

enum class ShapeKind { LINE, RECT, ELLIPSE }

data class ShapeEl(
    override val id: Long,
    val kind: ShapeKind,
    val x1: Float, val y1: Float,
    val x2: Float, val y2: Float,
    val color: Int,
    val width: Float
) : Element() {
    fun box(): RectF = RectF(minOf(x1, x2), minOf(y1, y2), maxOf(x1, x2), maxOf(y1, y2))

    override fun bounds(): RectF {
        val r = box()
        r.inset(-width / 2f, -width / 2f)
        return r
    }

    override fun moved(dx: Float, dy: Float): Element =
        copy(x1 = x1 + dx, y1 = y1 + dy, x2 = x2 + dx, y2 = y2 + dy)
}

data class TextEl(
    override val id: Long,
    val text: String,
    val x: Float,
    val y: Float,
    val size: Float,
    val color: Int
) : Element() {
    override fun bounds(): RectF = TextMeasure.bounds(this)
    override fun moved(dx: Float, dy: Float): Element = copy(x = x + dx, y = y + dy)
}

data class ImageEl(
    override val id: Long,
    val bitmap: Bitmap,
    val left: Float, val top: Float,
    val right: Float, val bottom: Float
) : Element() {
    fun rect(): RectF = RectF(left, top, right, bottom)
    override fun bounds(): RectF = rect()
    override fun moved(dx: Float, dy: Float): Element =
        copy(left = left + dx, top = top + dy, right = right + dx, bottom = bottom + dy)
}

object TextMeasure {
    private val paint = ThreadLocal.withInitial { Paint(Paint.ANTI_ALIAS_FLAG) }

    fun lines(text: String): List<String> = text.split('\n')

    fun bounds(e: TextEl): RectF {
        val p = paint.get()!!
        p.textSize = e.size
        var w = 0f
        val ls = lines(e.text)
        for (l in ls) w = maxOf(w, p.measureText(l))
        val h = ls.size * p.fontSpacing
        return RectF(e.x, e.y, e.x + maxOf(w, e.size * 0.5f), e.y + h)
    }
}

class InkDocument {
    val pages: MutableList<MutableList<Element>> = mutableListOf(mutableListOf())
    var language: String = "en-US"
}
