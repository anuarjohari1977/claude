package com.anuar.inkdoc.core

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import com.anuar.inkdoc.model.Element
import com.anuar.inkdoc.model.ImageEl
import com.anuar.inkdoc.model.InkStroke
import com.anuar.inkdoc.model.ShapeEl
import com.anuar.inkdoc.model.ShapeKind
import com.anuar.inkdoc.model.TextEl
import com.anuar.inkdoc.model.TextMeasure

/** Draws elements in page units. Create one instance per thread. */
class Renderer {
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val path = Path()

    fun drawAll(c: Canvas, els: List<Element>) {
        for (e in els) draw(c, e)
    }

    fun draw(c: Canvas, e: Element) {
        when (e) {
            is InkStroke -> drawStroke(c, e.points, e.color, e.width)
            is ShapeEl -> {
                strokePaint.color = e.color
                strokePaint.strokeWidth = e.width
                when (e.kind) {
                    ShapeKind.LINE -> c.drawLine(e.x1, e.y1, e.x2, e.y2, strokePaint)
                    ShapeKind.RECT -> c.drawRect(e.box(), strokePaint)
                    ShapeKind.ELLIPSE -> c.drawOval(e.box(), strokePaint)
                }
            }
            is TextEl -> {
                textPaint.color = e.color
                textPaint.textSize = e.size
                val fm = textPaint.fontMetrics
                var y = e.y - fm.ascent
                for (line in TextMeasure.lines(e.text)) {
                    c.drawText(line, e.x, y, textPaint)
                    y += textPaint.fontSpacing
                }
            }
            is ImageEl -> c.drawBitmap(e.bitmap, null, e.rect(), bmpPaint)
        }
    }

    fun drawStroke(c: Canvas, pts: List<PointF>, color: Int, width: Float) {
        if (pts.isEmpty()) return
        strokePaint.color = color
        strokePaint.strokeWidth = width
        if (pts.size == 1) {
            val f = Paint(strokePaint).apply { style = Paint.Style.FILL }
            c.drawCircle(pts[0].x, pts[0].y, width / 2f, f)
            return
        }
        path.reset()
        path.moveTo(pts[0].x, pts[0].y)
        for (i in 1 until pts.size) {
            val a = pts[i - 1]
            val b = pts[i]
            path.quadTo(a.x, a.y, (a.x + b.x) / 2f, (a.y + b.y) / 2f)
        }
        val last = pts[pts.size - 1]
        path.lineTo(last.x, last.y)
        c.drawPath(path, strokePaint)
    }

    /** Renders [els] inside [region] (page units) into a bitmap. bg = null → transparent. */
    fun renderRegion(els: List<Element>, region: RectF, pxPerUnit: Float, bg: Int?): Bitmap {
        val w = maxOf(1, (region.width() * pxPerUnit).toInt())
        val h = maxOf(1, (region.height() * pxPerUnit).toInt())
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        if (bg != null) c.drawColor(bg) else c.drawColor(Color.TRANSPARENT)
        c.scale(pxPerUnit, pxPerUnit)
        c.translate(-region.left, -region.top)
        drawAll(c, els)
        return bmp
    }
}
