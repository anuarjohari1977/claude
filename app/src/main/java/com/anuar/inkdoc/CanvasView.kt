package com.anuar.inkdoc

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import com.anuar.inkdoc.core.HandwritingRecognizer
import com.anuar.inkdoc.core.Renderer
import com.anuar.inkdoc.core.ShapeRecognizer
import com.anuar.inkdoc.model.Element
import com.anuar.inkdoc.model.ImageEl
import com.anuar.inkdoc.model.InkDocument
import com.anuar.inkdoc.model.InkStroke
import com.anuar.inkdoc.model.PAGE_H
import com.anuar.inkdoc.model.PAGE_W
import com.anuar.inkdoc.model.ShapeEl
import com.anuar.inkdoc.model.ShapeKind
import com.anuar.inkdoc.model.TextEl
import kotlin.math.abs
import kotlin.math.hypot

class CanvasView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    enum class Mode { AUTO, HANDWRITE, SHAPE, FREE, SELECT, ERASE, TYPE }

    interface Listener {
        fun onEditText(existing: TextEl?, x: Float, y: Float)
        fun onStatus(msg: String)
        fun onDocChanged()
    }

    var listener: Listener? = null
    var recognizer: HandwritingRecognizer? = null
    var doc = InkDocument()
        private set
    var pageIndex = 0
        private set

    var mode = Mode.AUTO
        set(v) {
            if (field != v) { convertPendingNow(); selectedId = null }
            field = v
            invalidate()
        }
    var penColor = Color.BLACK
    var penWidth = 4f
    var convertDelayMs = 1300L

    private val elements: MutableList<Element> get() = doc.pages[pageIndex]

    // ---------- history ----------
    private data class Snapshot(val page: Int, val els: List<Element>)
    private val undoStack = ArrayDeque<Snapshot>()
    private val redoStack = ArrayDeque<Snapshot>()

    // ---------- handwriting pending ----------
    private val pending = mutableListOf<Long>()
    private val uiHandler = Handler(Looper.getMainLooper())
    private val convertRunnable = Runnable { convertPending() }

    // ---------- view transform ----------
    private val density = resources.displayMetrics.density
    private var baseScale = 1f
    private var scale = 1f
    private var ox = 0f
    private var oy = 0f

    // ---------- gesture state ----------
    private var current: MutableList<PointF>? = null
    private var selectedId: Long? = null
    private var dragMode = 0 // 0 none, 1 move, 2 resize
    private var wasSelected = false
    private var lastX = 0f
    private var lastY = 0f
    private var downSx = 0f
    private var downSy = 0f
    private var moved = false
    private var historyPushed = false
    private var multi = false
    private var lastFx = 0f
    private var lastFy = 0f

    private val renderer = Renderer()
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#3300E5FF") }
    private val pagePaint = Paint().apply { color = Color.WHITE }
    private val selPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#00B8D4")
    }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#00B8D4") }
    private val pendingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1A7C4DFF") }

    private val scaleDetector = ScaleGestureDetector(context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean {
                val ns = (scale * d.scaleFactor).coerceIn(baseScale * 0.5f, baseScale * 6f)
                val f = ns / scale
                ox = d.focusX - (d.focusX - ox) * f
                oy = d.focusY - (d.focusY - oy) * f
                scale = ns
                invalidate()
                return true
            }
        })

    // =====================================================================
    // Public API
    // =====================================================================

    fun loadDocument(d: InkDocument) {
        uiHandler.removeCallbacks(convertRunnable)
        doc = d
        if (doc.pages.isEmpty()) doc.pages.add(mutableListOf())
        pageIndex = 0
        pending.clear()
        undoStack.clear(); redoStack.clear()
        selectedId = null
        invalidate()
    }

    fun pageCount() = doc.pages.size

    fun goToPage(i: Int) {
        if (i !in doc.pages.indices) return
        convertPendingNow()
        pageIndex = i
        selectedId = null
        invalidate()
    }

    fun addPage() {
        convertPendingNow()
        doc.pages.add(pageIndex + 1, mutableListOf())
        pageIndex += 1
        undoStack.clear(); redoStack.clear()
        selectedId = null
        invalidate()
        listener?.onDocChanged()
    }

    fun deletePage() {
        uiHandler.removeCallbacks(convertRunnable)
        pending.clear()
        if (doc.pages.size <= 1) {
            pushHistory(); elements.clear()
        } else {
            doc.pages.removeAt(pageIndex)
            if (pageIndex >= doc.pages.size) pageIndex = doc.pages.size - 1
            undoStack.clear(); redoStack.clear()
        }
        selectedId = null
        invalidate()
        listener?.onDocChanged()
    }

    fun undo() {
        val s = undoStack.removeLastOrNull() ?: return
        if (s.page !in doc.pages.indices) return
        redoStack.addLast(Snapshot(s.page, doc.pages[s.page].toList()))
        restore(s)
    }

    fun redo() {
        val s = redoStack.removeLastOrNull() ?: return
        if (s.page !in doc.pages.indices) return
        undoStack.addLast(Snapshot(s.page, doc.pages[s.page].toList()))
        restore(s)
    }

    private fun restore(s: Snapshot) {
        uiHandler.removeCallbacks(convertRunnable)
        pending.clear()
        val list = doc.pages[s.page]
        list.clear(); list.addAll(s.els)
        pageIndex = s.page
        selectedId = null
        invalidate()
        listener?.onDocChanged()
    }

    fun hasSelection() = selected() != null

    fun deleteSelected(): Boolean {
        val e = selected() ?: return false
        pushHistory()
        elements.removeAll { it.id == e.id }
        selectedId = null
        invalidate()
        listener?.onDocChanged()
        return true
    }

    /** Places a bitmap centred on the visible part of the page and selects it. */
    fun addImage(bmp: Bitmap) {
        val maxSide = 760f
        val ratio = bmp.height.toFloat() / bmp.width.toFloat()
        var w = maxSide; var h = maxSide * ratio
        if (h > maxSide) { h = maxSide; w = maxSide / ratio }
        val c = visibleCenter()
        val l = (c.x - w / 2f).coerceIn(0f, maxOf(0f, PAGE_W - w))
        val t = (c.y - h / 2f).coerceIn(0f, maxOf(0f, PAGE_H - h))
        val img = ImageEl(Element.newId(), bmp, l, t, l + w, t + h)
        pushHistory()
        elements.add(img)
        mode = Mode.SELECT
        selectedId = img.id
        invalidate()
        listener?.onDocChanged()
    }

    fun addOrUpdateText(existing: TextEl?, text: String, x: Float, y: Float, size: Float) {
        pushHistory()
        if (existing != null) {
            val idx = elements.indexOfFirst { it.id == existing.id }
            if (text.isBlank()) { if (idx >= 0) elements.removeAt(idx) }
            else if (idx >= 0) elements[idx] = existing.copy(text = text)
        } else if (text.isNotBlank()) {
            elements.add(TextEl(Element.newId(), text, x, y, size, penColor))
        }
        invalidate()
        listener?.onDocChanged()
    }

    /** Pastes clipboard text in the middle of the visible page. */
    fun pasteText(text: String) {
        val c = visibleCenter()
        addOrUpdateText(null, text, maxOf(20f, c.x - 300f), c.y, 36f)
    }

    /** Recolours the selected element with the current pen colour. */
    fun recolorSelected(color: Int) {
        val e = selected() ?: return
        val n: Element = when (e) {
            is InkStroke -> e.copy(color = color)
            is ShapeEl -> e.copy(color = color)
            is TextEl -> e.copy(color = color)
            is ImageEl -> return
        }
        pushHistory(); replace(e, n); invalidate(); listener?.onDocChanged()
    }

    /** Converts all handwriting on the page (or the selected stroke) to text right now. */
    fun convertAllInkOnPage() {
        val inks = elements.filterIsInstance<InkStroke>().map { it.id }
        pending.clear(); pending.addAll(inks)
        convertPendingNow()
    }

    /** Tries to beautify every freehand stroke on the page into shapes. */
    fun beautifyShapesOnPage() {
        var changed = false
        val snap = elements.toList()
        for (i in elements.indices) {
            val e = elements[i]
            if (e is InkStroke) {
                val s = ShapeRecognizer.recognize(e.points, e.color, e.width, 25f, false)
                if (s != null) {
                    if (!changed) { undoStack.addLast(Snapshot(pageIndex, snap)); redoStack.clear(); changed = true }
                    elements[i] = s
                }
            }
        }
        if (changed) { invalidate(); listener?.onDocChanged() }
        else listener?.onStatus("Tiada lakaran yang dikenali sebagai garisan/kotak/bulatan")
    }

    fun convertPendingNow() {
        uiHandler.removeCallbacks(convertRunnable)
        convertPending()
    }

    fun resetZoom() { fitPage(); invalidate() }

    // =====================================================================
    // Layout & drawing
    // =====================================================================

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        fitPage()
    }

    private fun fitPage() {
        if (width == 0 || height == 0) return
        val pad = 10f * density
        baseScale = minOf((width - 2 * pad) / PAGE_W, (height - 2 * pad) / PAGE_H)
        scale = baseScale
        ox = (width - PAGE_W * scale) / 2f
        oy = (height - PAGE_H * scale) / 2f
    }

    private fun toPage(sx: Float, sy: Float) = PointF((sx - ox) / scale, (sy - oy) / scale)

    private fun visibleCenter(): PointF {
        val c = toPage(width / 2f, height / 2f)
        return PointF(c.x.coerceIn(0f, PAGE_W), c.y.coerceIn(0f, PAGE_H))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.parseColor("#070B18"))
        canvas.save()
        canvas.translate(ox, oy)
        canvas.scale(scale, scale)

        val glow = 6f / scale
        canvas.drawRect(-glow, -glow, PAGE_W + glow, PAGE_H + glow, shadowPaint)
        canvas.drawRect(0f, 0f, PAGE_W, PAGE_H, pagePaint)

        canvas.save()
        canvas.clipRect(0f, 0f, PAGE_W, PAGE_H)

        // soft highlight behind handwriting waiting to be converted
        if (pending.isNotEmpty()) {
            for (e in elements) if (e is InkStroke && e.id in pending) {
                val b = e.bounds(); b.inset(-6f, -6f)
                canvas.drawRoundRect(b, 8f, 8f, pendingPaint)
            }
        }
        renderer.drawAll(canvas, elements)
        current?.let { renderer.drawStroke(canvas, it, if (mode == Mode.ERASE) Color.LTGRAY else penColor, penWidth) }
        canvas.restore()

        selected()?.let { drawSelection(canvas, it) }
        canvas.restore()
    }

    private fun drawSelection(c: Canvas, e: Element) {
        val b = e.bounds()
        val pad = 6f / scale * density
        b.inset(-pad, -pad)
        selPaint.strokeWidth = 1.5f * density / scale
        selPaint.pathEffect = DashPathEffect(floatArrayOf(8f * density / scale, 5f * density / scale), 0f)
        c.drawRect(b, selPaint)
        val hp = handlePoint(e)
        c.drawCircle(hp.x, hp.y, 9f * density / scale, handlePaint)
    }

    private fun handlePoint(e: Element): PointF = when (e) {
        is ShapeEl -> if (e.kind == ShapeKind.LINE) PointF(e.x2, e.y2) else e.box().let { PointF(it.right, it.bottom) }
        else -> e.bounds().let { PointF(it.right, it.bottom) }
    }

    // =====================================================================
    // Touch
    // =====================================================================

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (!multi) { multi = true; abortSingle() }
                setFocus(ev, -1)
                return true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (multi) setFocus(ev, ev.actionIndex)
                return true
            }
        }
        if (multi) {
            when (ev.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    val f = focusOf(ev, -1)
                    ox += f.x - lastFx
                    oy += f.y - lastFy
                    lastFx = f.x; lastFy = f.y
                    invalidate()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> multi = false
            }
            return true
        }

        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> onDown(ev)
            MotionEvent.ACTION_MOVE -> onMove(ev)
            MotionEvent.ACTION_UP -> onUp(ev)
            MotionEvent.ACTION_CANCEL -> abortSingle()
        }
        return true
    }

    private fun focusOf(ev: MotionEvent, skip: Int): PointF {
        var sx = 0f; var sy = 0f; var n = 0
        for (i in 0 until ev.pointerCount) {
            if (i == skip) continue
            sx += ev.getX(i); sy += ev.getY(i); n++
        }
        return if (n == 0) PointF(lastFx, lastFy) else PointF(sx / n, sy / n)
    }

    private fun setFocus(ev: MotionEvent, skip: Int) {
        val f = focusOf(ev, skip)
        lastFx = f.x; lastFy = f.y
    }

    private fun abortSingle() {
        current = null
        dragMode = 0
        invalidate()
    }

    private fun isDrawMode() = mode == Mode.AUTO || mode == Mode.HANDWRITE || mode == Mode.SHAPE || mode == Mode.FREE

    private fun onDown(ev: MotionEvent) {
        val p = toPage(ev.x, ev.y)
        downSx = ev.x; downSy = ev.y
        lastX = p.x; lastY = p.y
        moved = false
        historyPushed = false
        when {
            isDrawMode() -> {
                uiHandler.removeCallbacks(convertRunnable)
                current = mutableListOf(p)
            }
            mode == Mode.ERASE -> eraseAt(p)
            mode == Mode.SELECT -> {
                val sel = selected()
                val tol = 22f * density / scale
                if (sel != null && !(sel is InkStroke) && dist(handlePoint(sel), p) < tol) {
                    dragMode = 2
                    wasSelected = true
                } else {
                    val hit = hitTest(p)
                    wasSelected = hit != null && hit.id == selectedId
                    selectedId = hit?.id
                    dragMode = if (hit != null) 1 else 0
                }
                invalidate()
            }
            else -> {}
        }
    }

    private fun onMove(ev: MotionEvent) {
        if (!moved && hypot(ev.x - downSx, ev.y - downSy) > 6f * density) moved = true
        when {
            isDrawMode() -> {
                val cur = current ?: return
                for (i in 0 until ev.historySize) addPoint(cur, toPage(ev.getHistoricalX(i), ev.getHistoricalY(i)))
                addPoint(cur, toPage(ev.x, ev.y))
                invalidate()
            }
            mode == Mode.ERASE -> {
                val cur = current ?: mutableListOf<PointF>().also { current = it }
                val p = toPage(ev.x, ev.y)
                addPoint(cur, p)
                eraseAt(p)
            }
            mode == Mode.SELECT -> {
                if (dragMode == 0 || !moved) return
                val e = selected() ?: return
                val p = toPage(ev.x, ev.y)
                if (!historyPushed) { pushHistory(); historyPushed = true }
                val n = if (dragMode == 1) e.moved(p.x - lastX, p.y - lastY) else resized(e, p)
                replace(e, n)
                lastX = p.x; lastY = p.y
                invalidate()
            }
            else -> {}
        }
    }

    private fun onUp(ev: MotionEvent) {
        val p = toPage(ev.x, ev.y)
        when {
            isDrawMode() -> finishStroke()
            mode == Mode.ERASE -> { current = null; invalidate() }
            mode == Mode.SELECT -> {
                if (!moved && dragMode == 1 && wasSelected) {
                    val e = selected()
                    if (e is TextEl) listener?.onEditText(e, e.x, e.y)
                }
                if (moved && dragMode != 0) listener?.onDocChanged()
                dragMode = 0
            }
            mode == Mode.TYPE -> {
                if (!moved) {
                    val hit = hitTest(p)
                    if (hit is TextEl) listener?.onEditText(hit, hit.x, hit.y)
                    else listener?.onEditText(null, p.x, p.y)
                }
            }
            else -> {}
        }
    }

    private fun addPoint(list: MutableList<PointF>, p: PointF) {
        val last = list.lastOrNull()
        if (last == null || hypot(last.x - p.x, last.y - p.y) > 0.8f) list.add(p)
    }

    private fun finishStroke() {
        val pts = current ?: return
        current = null
        if (pts.size == 1) pts.add(PointF(pts[0].x + 0.6f, pts[0].y + 0.6f))
        val ink = InkStroke(Element.newId(), pts.toList(), penColor, penWidth)
        pushHistory()
        when (mode) {
            Mode.FREE -> elements.add(ink)
            Mode.SHAPE -> {
                val s = ShapeRecognizer.recognize(pts, penColor, penWidth, 25f, false)
                elements.add(s ?: ink)
            }
            Mode.AUTO -> {
                val s = if (overlapsPending(ink)) null
                        else ShapeRecognizer.recognize(pts, penColor, penWidth, 130f, true)
                if (s != null) {
                    elements.add(s)
                } else {
                    elements.add(ink); pending.add(ink.id); schedule()
                }
            }
            Mode.HANDWRITE -> { elements.add(ink); pending.add(ink.id); schedule() }
            else -> {}
        }
        invalidate()
        listener?.onDocChanged()
    }

    private fun overlapsPending(ink: InkStroke): Boolean {
        if (pending.isEmpty()) return false
        val b = ink.bounds()
        for (e in elements) if (e is InkStroke && e.id in pending) {
            val pb = e.bounds(); pb.inset(-40f, -40f)
            if (RectF.intersects(pb, b)) return true
        }
        return false
    }

    private fun schedule() {
        uiHandler.removeCallbacks(convertRunnable)
        uiHandler.postDelayed(convertRunnable, convertDelayMs)
    }

    // =====================================================================
    // Handwriting → text
    // =====================================================================

    private fun convertPending() {
        if (pending.isEmpty()) return
        val ids = pending.toSet()
        val page = pageIndex
        val list = doc.pages[page]
        val strokes = list.filter { it is InkStroke && it.id in ids }.map { it as InkStroke }
        if (strokes.isEmpty()) { pending.clear(); invalidate(); return }
        val rec = recognizer
        if (rec == null || !rec.ready) {
            listener?.onStatus("Model tulisan tangan belum sedia — dakwat disimpan, akan ditukar bila sedia")
            return
        }
        pending.clear()
        invalidate()

        val order = HashMap<Long, Int>()
        list.forEachIndexed { i, e -> order[e.id] = i }

        for (line in groupLines(strokes)) {
            val sorted = line.sortedBy { order[it.id] ?: 0 }
            val area = RectF(sorted[0].bounds())
            for (s in sorted) area.union(s.bounds())
            listener?.onStatus("Mengenal pasti tulisan…")
            rec.recognize(sorted.map { it.points }, area) { text ->
                if (text.isNullOrBlank()) {
                    listener?.onStatus("Tulisan tidak dapat dibaca — dakwat dikekalkan")
                    return@recognize
                }
                val target = doc.pages.getOrNull(page) ?: return@recognize
                if (doc.pages[page] !== target) return@recognize
                val lineIds = sorted.map { it.id }.toSet()
                if (target.count { it.id in lineIds } != lineIds.size) return@recognize // changed meanwhile
                undoStack.addLast(Snapshot(page, target.toList())); redoStack.clear()
                val insertAt = target.indexOfFirst { it.id in lineIds }.coerceAtLeast(0)
                target.removeAll { it.id in lineIds }
                val size = (area.height() * 0.62f).coerceIn(16f, 220f)
                val y = area.top + (area.height() - size * 1.17f) / 2f
                target.add(insertAt.coerceAtMost(target.size),
                    TextEl(Element.newId(), text, area.left, maxOf(0f, y), size, sorted[0].color))
                listener?.onStatus("✓ \"$text\"")
                invalidate()
                listener?.onDocChanged()
            }
        }
    }

    /** Groups strokes into writing lines by vertical position. */
    private fun groupLines(strokes: List<InkStroke>): List<List<InkStroke>> {
        class Line(val items: MutableList<InkStroke>, val box: RectF)
        val lines = mutableListOf<Line>()
        for (s in strokes.sortedBy { it.bounds().centerY() }) {
            val b = s.bounds()
            val cy = b.centerY()
            val target = lines.firstOrNull { ln ->
                val h = ln.box.height()
                cy >= ln.box.top - 0.25f * h && cy <= ln.box.bottom + 0.25f * h &&
                        b.left < ln.box.right + 4 * h && b.right > ln.box.left - 4 * h
            }
            if (target != null) { target.items.add(s); target.box.union(b) }
            else lines.add(Line(mutableListOf(s), RectF(b)))
        }
        // merge tiny lines (dots of i/j, accents) into the nearest real line
        if (lines.size > 1) {
            val heights = lines.map { it.box.height() }.sorted()
            val median = heights[heights.size / 2]
            val tiny = lines.filter { it.box.height() < 0.45f * median }
            for (t in tiny) {
                val near = lines.filter { it !== t && it.box.height() >= 0.45f * median }
                    .minByOrNull { abs(it.box.centerY() - t.box.centerY()) } ?: continue
                if (abs(near.box.centerY() - t.box.centerY()) < median * 1.1f) {
                    near.items.addAll(t.items); near.box.union(t.box); lines.remove(t)
                }
            }
        }
        return lines.map { it.items }
    }

    // =====================================================================
    // Helpers
    // =====================================================================

    private fun selected(): Element? {
        val id = selectedId ?: return null
        return elements.firstOrNull { it.id == id }
    }

    private fun replace(old: Element, n: Element) {
        val idx = elements.indexOfFirst { it.id == old.id }
        if (idx >= 0) elements[idx] = n
    }

    private fun pushHistory() {
        undoStack.addLast(Snapshot(pageIndex, elements.toList()))
        while (undoStack.size > 80) undoStack.removeFirst()
        redoStack.clear()
    }

    private fun eraseAt(p: PointF) {
        val hit = hitTest(p) ?: return
        if (!historyPushed) { pushHistory(); historyPushed = true }
        elements.removeAll { it.id == hit.id }
        pending.remove(hit.id)
        invalidate()
        listener?.onDocChanged()
    }

    private fun hitTest(p: PointF): Element? {
        val tol = 14f * density / scale
        for (i in elements.indices.reversed()) {
            val e = elements[i]
            val hit = when (e) {
                is InkStroke -> e.points.any { hypot(it.x - p.x, it.y - p.y) < tol + e.width }
                is ShapeEl -> when (e.kind) {
                    ShapeKind.LINE -> segDist(p, e.x1, e.y1, e.x2, e.y2) < tol + e.width
                    else -> e.bounds().apply { inset(-tol, -tol) }.contains(p.x, p.y)
                }
                else -> e.bounds().apply { inset(-tol / 2, -tol / 2) }.contains(p.x, p.y)
            }
            if (hit) return e
        }
        return null
    }

    private fun resized(e: Element, p: PointF): Element = when (e) {
        is ImageEl -> {
            val ratio = (e.bottom - e.top) / maxOf(1f, e.right - e.left)
            val nw = maxOf(30f, p.x - e.left)
            e.copy(right = e.left + nw, bottom = e.top + nw * ratio)
        }
        is ShapeEl -> if (e.kind == ShapeKind.LINE) e.copy(x2 = p.x, y2 = p.y) else {
            val b = e.box()
            e.copy(x1 = b.left, y1 = b.top, x2 = maxOf(b.left + 10f, p.x), y2 = maxOf(b.top + 10f, p.y))
        }
        is TextEl -> {
            val b = e.bounds()
            val f = ((p.y - b.top) / maxOf(1f, b.height())).coerceIn(0.2f, 5f)
            e.copy(size = (e.size * f).coerceIn(8f, 400f))
        }
        is InkStroke -> e
    }

    private fun segDist(p: PointF, x1: Float, y1: Float, x2: Float, y2: Float): Float {
        val dx = x2 - x1; val dy = y2 - y1
        val len2 = dx * dx + dy * dy
        if (len2 == 0f) return hypot(p.x - x1, p.y - y1)
        val t = (((p.x - x1) * dx + (p.y - y1) * dy) / len2).coerceIn(0f, 1f)
        return hypot(p.x - (x1 + t * dx), p.y - (y1 + t * dy))
    }

    private fun dist(a: PointF, b: PointF) = hypot(a.x - b.x, a.y - b.y)

    override fun onDetachedFromWindow() {
        uiHandler.removeCallbacks(convertRunnable)
        super.onDetachedFromWindow()
    }
}
