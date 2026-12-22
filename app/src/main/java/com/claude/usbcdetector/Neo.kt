package com.claude.usbcdetector

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/** Dark-green "future HUD" design system: colours, shapes and small view builders. */
object Neo {
    const val BG = 0xFF030D08.toInt()
    const val BG_2 = 0xFF051710.toInt()
    const val PANEL = 0xFF082016.toInt()
    const val PANEL_HI = 0xFF0C2C1E.toInt()
    const val LINE = 0xFF16503A.toInt()
    const val GRID = 0x1400E58A
    const val NEON = 0xFF00E58A.toInt()
    const val NEON_DIM = 0xFF0E9E63.toInt()
    const val LIME = 0xFFB4FF5A.toInt()
    const val TEXT = 0xFFD9FFEC.toInt()
    const val MUTED = 0xFF6FA88B.toInt()
    const val AMBER = 0xFFFFC24D.toInt()
    const val RED = 0xFFFF5D6E.toInt()
    const val OFF = 0xFF3A5C4B.toInt()
    /** Colour a button turns while it is pressed. */
    const val PRESS = 0xFF2EE6D6.toInt()

    val MONO: Typeface = Typeface.MONOSPACE
    val MONO_BOLD: Typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
}

/** All app text is drawn at this fraction of the size given in code: "smallest font". */
const val TEXT_SCALE = 0.95f

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()
fun Context.dpf(v: Float): Float = v * resources.displayMetrics.density

/** Panel with two cut corners (top-left, bottom-right) – the HUD look. */
class ChamferDrawable(
    private val fill: Int,
    private val stroke: Int,
    private val strokeWidth: Float,
    private val cut: Float
) : Drawable() {
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = fill }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = stroke; this.strokeWidth = strokeWidth
    }
    private val path = Path()

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        val h = strokeWidth / 2f
        val l = bounds.left + h
        val t = bounds.top + h
        val r = bounds.right - h
        val b = bounds.bottom - h
        val c = minOf(cut, (r - l) / 3f, (b - t) / 3f)
        path.reset()
        path.moveTo(l + c, t)
        path.lineTo(r, t)
        path.lineTo(r, b - c)
        path.lineTo(r - c, b)
        path.lineTo(l, b)
        path.lineTo(l, t + c)
        path.close()
    }

    override fun draw(canvas: Canvas) {
        if ((fill ushr 24) != 0) canvas.drawPath(path, fillPaint)
        if (strokeWidth > 0f && (stroke ushr 24) != 0) canvas.drawPath(path, strokePaint)
    }

    override fun setAlpha(alpha: Int) {
        fillPaint.alpha = alpha; strokePaint.alpha = alpha; invalidateSelf()
    }

    /** Fades only the border line (used for the blinking monitor box). */
    fun setStrokeAlpha(alpha: Int) {
        strokePaint.alpha = alpha.coerceIn(0, 255); invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fillPaint.colorFilter = colorFilter; strokePaint.colorFilter = colorFilter; invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** Background with a faint grid and a soft glow line at the top. */
class GridDrawable(private val spacing: Float) : Drawable() {
    private val gridPaint = Paint().apply { color = Neo.GRID; strokeWidth = 1f }

    override fun draw(canvas: Canvas) {
        val b = bounds
        canvas.drawColor(Neo.BG)
        var x = b.left.toFloat()
        while (x < b.right) { canvas.drawLine(x, b.top.toFloat(), x, b.bottom.toFloat(), gridPaint); x += spacing }
        var y = b.top.toFloat()
        while (y < b.bottom) { canvas.drawLine(b.left.toFloat(), y, b.right.toFloat(), y, gridPaint); y += spacing }
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.OPAQUE
}

fun Context.panel(fill: Int = Neo.PANEL, stroke: Int = Neo.LINE, cut: Int = 10) =
    ChamferDrawable(fill, stroke, dpf(1f), dpf(cut.toFloat()))

fun Context.neoText(
    text: CharSequence = "",
    size: Float = 14f,
    color: Int = Neo.TEXT,
    bold: Boolean = false,
    glow: Boolean = false
) = TextView(this).apply {
    this.text = text
    textSize = size * TEXT_SCALE
    setTextColor(color)
    typeface = if (bold) Neo.MONO_BOLD else Neo.MONO
    if (glow) setShadowLayer(dpf(6f), 0f, 0f, color)
}

fun Context.label(text: String) = neoText(text.uppercase(), 9.5f, Neo.MUTED, bold = true).apply {
    letterSpacing = 0.12f
}

/** Outlined HUD button; `primary` fills it with neon. */
fun Context.neoButton(text: String, primary: Boolean = false, onClick: () -> Unit) =
    TextView(this).apply {
        this.text = text
        textSize = 11f
        typeface = Neo.MONO_BOLD
        letterSpacing = 0.06f
        gravity = Gravity.CENTER
        minHeight = dp(36)
        setPadding(dp(11), dp(5), dp(11), dp(5))
        isClickable = true
        isFocusable = true
        styleNeoButton(this, primary)
        setOnClickListener { onClick() }
    }

fun Context.styleNeoButton(v: TextView, active: Boolean) {
    val normal = if (active) ChamferDrawable(Neo.NEON, Neo.NEON, dpf(1f), dpf(8f))
        else ChamferDrawable(Neo.BG_2, Neo.NEON_DIM, dpf(1f), dpf(8f))
    // Every button flashes cyan while pressed (and fades back), so a tap is always visible
    val pressed = ChamferDrawable(Neo.PRESS, 0xFFFFFFFF.toInt(), dpf(1.5f), dpf(8f))
    v.background = android.graphics.drawable.StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_pressed), pressed)
        addState(intArrayOf(), normal)
        setEnterFadeDuration(40)
        setExitFadeDuration(350)
    }
    val textNormal = if (active) Neo.BG else Neo.NEON
    v.setTextColor(ColorStateList(arrayOf(intArrayOf(android.R.attr.state_pressed), intArrayOf()), intArrayOf(Neo.BG, textNormal)))
    if (active) v.setShadowLayer(0f, 0f, 0f, 0) else v.setShadowLayer(dpf(4f), 0f, 0f, Neo.NEON_DIM)
}

fun Context.neoInput(hint: String) = EditText(this).apply {
    this.hint = hint
    setHintTextColor(Neo.OFF)
    setTextColor(Neo.TEXT)
    typeface = Neo.MONO
    textSize = 12f
    isSingleLine = true
    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    background = panel(Neo.BG_2, Neo.LINE, 6)
    setPadding(dp(10), dp(6), dp(10), dp(6))
    minHeight = dp(36)
    backgroundTintList = null
    highlightColor = 0x5500E58A
}

fun Context.dot(color: Int, sizeDp: Int = 8) = View(this).apply {
    background = android.graphics.drawable.GradientDrawable().apply {
        shape = android.graphics.drawable.GradientDrawable.OVAL
        setColor(color)
    }
    layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
}

fun Context.hRow(gravity: Int = Gravity.CENTER_VERTICAL) = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    this.gravity = gravity
}

fun Context.vCol() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

fun wrap() = ViewGroup.LayoutParams.WRAP_CONTENT
fun match() = ViewGroup.LayoutParams.MATCH_PARENT

fun Context.lp(w: Int, h: Int, weight: Float = 0f, l: Int = 0, t: Int = 0, r: Int = 0, b: Int = 0) =
    LinearLayout.LayoutParams(w, h, weight).apply { setMargins(dp(l), dp(t), dp(r), dp(b)) }

@Suppress("unused")
fun neoTint(color: Int): ColorStateList = ColorStateList.valueOf(color)

/** A small caption above an input. */
fun Context.field(caption: String, input: android.view.View, weight: Float = 1f, right: Int = 6): Pair<android.view.View, LinearLayout.LayoutParams> {
    val col = vCol()
    col.addView(label(caption), lp(wrap(), wrap(), b = 2))
    col.addView(input, lp(match(), wrap()))
    return col to lp(0, wrap(), weight, r = right)
}

fun LinearLayout.addField(f: Pair<android.view.View, LinearLayout.LayoutParams>) = addView(f.first, f.second)

fun Context.prefs(): android.content.SharedPreferences = getSharedPreferences("anuar_tunnel", Context.MODE_PRIVATE)

/** Toggle-style button: shows [on] state and flips on click. */
fun Context.neoToggle(text: String, initial: Boolean, onChange: (Boolean) -> Unit): TextView {
    var state = initial
    lateinit var v: TextView
    v = neoButton(text) { state = !state; styleNeoButton(v, state); onChange(state) }
    styleNeoButton(v, state)
    return v
}
