package com.anuar.inkdoc.core

import android.graphics.PointF
import com.anuar.inkdoc.model.Element
import com.anuar.inkdoc.model.ShapeEl
import com.anuar.inkdoc.model.ShapeKind
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * Turns a rough hand-drawn stroke into a clean line, rectangle or ellipse.
 * Returns null when the stroke doesn't look like one of these shapes.
 */
object ShapeRecognizer {

    /**
     * @param minSize smallest shape (page units) that may be converted.
     * @param strict  stricter thresholds (AUTO mode, so handwritten letters stay as handwriting).
     */
    fun recognize(raw: List<PointF>, color: Int, width: Float, minSize: Float, strict: Boolean): ShapeEl? {
        if (raw.size < 4) return null
        val pts = smooth(raw, 3)

        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE
        var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        for (p in pts) {
            if (p.x < l) l = p.x
            if (p.x > r) r = p.x
            if (p.y < t) t = p.y
            if (p.y > b) b = p.y
        }
        val w = r - l
        val h = b - t
        val maxSide = maxOf(w, h)
        val minSide = minOf(w, h)
        val first = pts.first()
        val last = pts.last()
        val gap = dist(first, last)

        // ---------- straight line: every point stays close to the chord ----------
        if (gap >= (if (strict) minSize * 1.6f else minSize)) {
            var maxDev = 0f
            for (p in pts) maxDev = maxOf(maxDev, segDist(p, first, last))
            if (maxDev / gap < (if (strict) 0.05f else 0.07f)) {
                var x2 = last.x
                var y2 = last.y
                val ang = Math.toDegrees(atan2((y2 - first.y).toDouble(), (x2 - first.x).toDouble()))
                val a = ((ang % 180.0) + 180.0) % 180.0
                if (a < 8.0 || a > 172.0) y2 = first.y            // snap horizontal
                else if (abs(a - 90.0) < 8.0) x2 = first.x       // snap vertical
                return ShapeEl(Element.newId(), ShapeKind.LINE, first.x, first.y, x2, y2, color, width)
            }
        }

        // ---------- closed shapes ----------
        var len = 0f
        for (i in 1 until pts.size) len += dist(pts[i - 1], pts[i])
        val closed = gap < 0.30f * maxSide && len > 1.8f * maxSide
        if (!closed) return null
        if (maxSide < minSize || minSide < minSize * 0.5f) return null
        if (minSide < 0.12f * maxSide) return null

        // how well the stroke hugs the bounding box (rectangle fit)
        var edgeSum = 0f
        for (p in pts) {
            edgeSum += minOf(minOf(abs(p.x - l), abs(p.x - r)), minOf(abs(p.y - t), abs(p.y - b)))
        }
        val edgeScore = edgeSum / pts.size / minSide

        // does the stroke reach all 4 corners?
        val corners = arrayOf(PointF(l, t), PointF(r, t), PointF(r, b), PointF(l, b))
        var worstCorner = 0f
        for (c in corners) {
            var best = Float.MAX_VALUE
            for (p in pts) { val d = dist(c, p); if (d < best) best = d }
            worstCorner = maxOf(worstCorner, best / minSide)
        }

        // ellipse fit: normalised radius stays close to 1
        val cx = (l + r) / 2f
        val cy = (t + b) / 2f
        val rx = w / 2f
        val ry = h / 2f
        var dev = 0f
        for (p in pts) {
            val nx = (p.x - cx) / rx
            val ny = (p.y - cy) / ry
            dev += abs(sqrt(nx * nx + ny * ny) - 1f)
        }
        val ellScore = dev / pts.size

        val limit = if (strict) 0.10f else 0.13f

        if (worstCorner < 0.2f && edgeScore < limit && edgeScore * 1.5f < ellScore) {
            var rr = r; var bb = b
            if (abs(w - h) < 0.08f * maxSide) { val s = (w + h) / 2f; rr = l + s; bb = t + s }
            return ShapeEl(Element.newId(), ShapeKind.RECT, l, t, rr, bb, color, width)
        }
        if (ellScore < limit && ellScore < edgeScore * 2.5f) {
            var ex = rx; var ey = ry
            if (abs(rx - ry) < 0.12f * maxOf(rx, ry)) { val s = (rx + ry) / 2f; ex = s; ey = s }
            return ShapeEl(Element.newId(), ShapeKind.ELLIPSE, cx - ex, cy - ey, cx + ex, cy + ey, color, width)
        }
        return null
    }

    /** Moving-average smoothing; keeps the real start and end points. */
    private fun smooth(p: List<PointF>, k: Int): List<PointF> {
        val n = p.size
        val out = ArrayList<PointF>(n)
        for (i in 0 until n) {
            val a = maxOf(0, i - k)
            val e = minOf(n - 1, i + k)
            var sx = 0f; var sy = 0f
            for (j in a..e) { sx += p[j].x; sy += p[j].y }
            val c = (e - a + 1).toFloat()
            out.add(PointF(sx / c, sy / c))
        }
        out[0] = PointF(p[0].x, p[0].y)
        out[n - 1] = PointF(p[n - 1].x, p[n - 1].y)
        return out
    }

    private fun segDist(p: PointF, a: PointF, b: PointF): Float {
        val dx = b.x - a.x; val dy = b.y - a.y
        val len2 = dx * dx + dy * dy
        if (len2 == 0f) return dist(p, a)
        val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / len2).coerceIn(0f, 1f)
        return hypot(p.x - (a.x + t * dx), p.y - (a.y + t * dy))
    }

    private fun dist(a: PointF, b: PointF): Float = hypot(a.x - b.x, a.y - b.y)
}
