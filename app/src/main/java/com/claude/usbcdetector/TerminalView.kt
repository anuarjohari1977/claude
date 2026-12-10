package com.claude.usbcdetector

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText

/**
 * A terminal screen you type into directly. Everything before [boundary] is history
 * (read-only, selectable for copying); everything after it is the line being typed,
 * shown with a blinking block cursor. Enter hands the line to [onLine].
 */
class TerminalView(context: Context) : EditText(context) {

    var onLine: ((String) -> Unit)? = null
    var onHistory: ((Int) -> Unit)? = null   // -1 = older (↑), +1 = newer (↓)

    private var boundary = 0
    private var bypass = false

    init {
        setBackgroundColor(0)
        typeface = Neo.MONO
        textSize = 13f
        setTextColor(Neo.NEON)
        setShadowLayer(context.dpf(3f), 0f, 0f, 0x6600E58A)
        setLineSpacing(0f, 1.1f)
        gravity = Gravity.TOP or Gravity.START
        setPadding(context.dp(14), context.dp(12), context.dp(14), context.dp(12))
        isVerticalScrollBarEnabled = true
        setHorizontallyScrolling(false)
        highlightColor = 0x5500E58A
        inputType = InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_ACTION_NONE
        if (Build.VERSION.SDK_INT >= 26) importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        if (Build.VERSION.SDK_INT >= 29) {
            textCursorDrawable = GradientDrawable().apply {
                setColor(Neo.NEON)
                setSize(context.dp(8), context.dp(16))
            }
        }

        // History is read-only: refuse any change that starts before the boundary.
        filters = arrayOf(InputFilter { _, _, _, dest, dstart, dend ->
            if (bypass || dstart >= boundary) null else dest.subSequence(dstart, dend)
        })

        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable) {
                if (bypass) return
                if (s.indexOf('\n', boundary) >= 0) post { submitPending() }
            }
        })

        setOnEditorActionListener { _, _, _ -> submit(); true }
    }

    /** Lines finished with Enter (also works for pasted multi-line text). */
    private fun submitPending() {
        val e = text ?: return
        while (true) {
            val nl = e.indexOf('\n', boundary)
            if (nl < 0) break
            val line = e.substring(boundary, nl)
            bypass = true
            e.delete(boundary, nl + 1)
            bypass = false
            onLine?.invoke(line)
        }
        moveCursorToEnd()
    }

    /** Sends whatever is typed after the prompt. */
    fun submit() {
        val e = text ?: return
        val line = e.substring(boundary).replace("\n", "")
        bypass = true
        e.delete(boundary, e.length)
        bypass = false
        onLine?.invoke(line)
        moveCursorToEnd()
    }

    /** Prints output above the line being typed. */
    fun print(t: CharSequence, color: Int? = null) {
        if (t.isEmpty()) return
        val e = text ?: return
        val piece: CharSequence = if (color == null) t else SpannableString(t).apply {
            setSpan(ForegroundColorSpan(color), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val keepSelection = selectionStart != selectionEnd
        bypass = true
        e.insert(boundary, piece)
        boundary += piece.length
        if (e.length > 60_000) {
            var cut = e.length - 45_000
            val nl = e.indexOf('\n', cut)
            if (nl in cut until boundary) cut = nl + 1
            if (cut > boundary) cut = boundary
            e.delete(0, cut)
            boundary -= cut
        }
        bypass = false
        if (!keepSelection) moveCursorToEnd()
    }

    /** True when the last printed character starts a fresh line. */
    fun atLineStart(): Boolean {
        val e = text ?: return true
        return boundary == 0 || e[boundary - 1] == '\n'
    }

    /** Replaces the line being typed (used by history ↑ ↓). */
    fun setInput(s: String) {
        val e = text ?: return
        bypass = true
        e.replace(boundary, e.length, s)
        bypass = false
        moveCursorToEnd()
    }

    fun clearScreen() {
        val e = text ?: return
        val pending = e.substring(boundary)
        bypass = true
        e.clear()
        e.append(pending)
        boundary = 0
        bypass = false
        moveCursorToEnd()
    }

    private fun moveCursorToEnd() {
        val len = text?.length ?: 0
        setSelection(len)
    }

    override fun onSelectionChanged(selStart: Int, selEnd: Int) {
        super.onSelectionChanged(selStart, selEnd)
        // A tap in the history puts the cursor back on the input line (selections for copying are allowed).
        val len = text?.length ?: 0
        if (selStart == selEnd && selStart < boundary && boundary <= len) setSelection(len)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> { submit(); return true }
            KeyEvent.KEYCODE_DPAD_UP -> { onHistory?.invoke(-1); return true }
            KeyEvent.KEYCODE_DPAD_DOWN -> { onHistory?.invoke(1); return true }
        }
        return super.onKeyDown(keyCode, event)
    }
}
