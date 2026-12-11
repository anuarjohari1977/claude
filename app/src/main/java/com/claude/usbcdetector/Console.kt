package com.claude.usbcdetector

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.util.Log
import android.util.TypedValue
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import com.termux.terminal.TerminalColors
import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient
import java.util.Properties

/** Dark-green colour scheme shared by every terminal view. */
object TermTheme {
    @Volatile private var done = false
    fun init() {
        if (done) return
        done = true
        val p = Properties()
        p["background"] = "#020905"
        p["foreground"] = "#B9F8D6"
        p["cursor"] = "#00FF9C"
        listOf(
            "#031009", "#FF5D6E", "#00E58A", "#FFC24D", "#3FA9FF", "#C77DFF", "#2EE6D6", "#C9F5DD",
            "#2F5A45", "#FF8A96", "#5CFFB0", "#FFD98A", "#7CC4FF", "#DDA8FF", "#7AF5EA", "#F0FFF7"
        ).forEachIndexed { i, c -> p["color$i"] = c }
        try { TerminalColors.COLOR_SCHEME.updateWith(p) } catch (e: Exception) { Log.w("TermTheme", "palette", e) }
    }
}

/** A read-only terminal screen with colours, used for scan output and logs. Thread-safe [print]. */
class Console(private val act: Activity, transcriptRows: Int = 5000, textSp: Float = 11.5f) : TerminalSessionClient, TerminalViewClient {

    init { TermTheme.init() }

    private val session = TerminalSession.createExternal({ _, _, _ -> }, transcriptRows, this)
    private var fontPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, textSp, act.resources.displayMetrics).toInt()

    private val terminalView = TerminalView(act, null).apply {
        setTerminalViewClient(this@Console)
        setTextSize(fontPx)
        setTypeface(Neo.MONO)
        attachSession(session)
    }

    val view: View = FrameLayout(act).apply {
        background = act.panel(0xFF020905.toInt(), Neo.NEON_DIM, 14)
        setPadding(act.dp(6), act.dp(6), act.dp(6), act.dp(6))
        addView(terminalView, FrameLayout.LayoutParams(match(), match()))
    }

    /** Changes the colour (and thickness) of the box border. Call on the main thread. */
    fun setBorder(color: Int, widthDp: Float = 1f) {
        view.background = ChamferDrawable(0xFF020905.toInt(), color, act.dpf(widthDp), act.dpf(14f))
    }

    /** Screen size in characters (0 until the view has been laid out). */
    val columns: Int get() = session.emulator?.mColumns ?: 0
    val rows: Int get() = session.emulator?.mRows ?: 0

    fun print(text: String) {
        val b = text.toByteArray(Charsets.UTF_8)
        session.feed(b, 0, b.size)
    }

    fun clear() {
        print("\u001b[2J\u001b[3J\u001b[H")
    }

    // --- TerminalSessionClient
    override fun onTextChanged(changedSession: TerminalSession) { terminalView.onScreenUpdated() }
    override fun onTitleChanged(changedSession: TerminalSession) {}
    override fun onSessionFinished(finishedSession: TerminalSession) {}
    override fun onCopyTextToClipboard(session: TerminalSession, text: String?) {
        if (text == null) return
        (act.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("output", text))
    }
    override fun onPasteTextFromClipboard(session: TerminalSession?) {}
    override fun onBell(session: TerminalSession) {}
    override fun onColorsChanged(session: TerminalSession) { terminalView.invalidate() }
    override fun onTerminalCursorStateChange(state: Boolean) {}
    override fun setTerminalShellPid(session: TerminalSession, pid: Int) {}
    override fun getTerminalCursorStyle(): Int? = TerminalEmulator.TERMINAL_CURSOR_STYLE_UNDERLINE

    // --- TerminalViewClient
    override fun onScale(scale: Float): Float {
        if (scale < 0.9f || scale > 1.1f) {
            fontPx = (fontPx + if (scale > 1f) act.dp(1) else -act.dp(1)).coerceIn(act.dp(7), act.dp(28))
            terminalView.setTextSize(fontPx)
            return 1f
        }
        return scale
    }
    override fun onSingleTapUp(e: MotionEvent?) {}
    override fun shouldBackButtonBeMappedToEscape(): Boolean = false
    override fun shouldEnforceCharBasedInput(): Boolean = true
    override fun shouldUseCtrlSpaceWorkaround(): Boolean = false
    override fun isTerminalViewSelected(): Boolean = true
    override fun copyModeChanged(copyMode: Boolean) {}
    override fun onKeyDown(keyCode: Int, e: KeyEvent?, session: TerminalSession?): Boolean = false
    override fun onKeyUp(keyCode: Int, e: KeyEvent?): Boolean = false
    override fun onLongPress(event: MotionEvent?): Boolean = false
    override fun readControlKey(): Boolean = false
    override fun readAltKey(): Boolean = false
    override fun readShiftKey(): Boolean = false
    override fun readFnKey(): Boolean = false
    override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, session: TerminalSession?): Boolean = true
    override fun onEmulatorSet() {}

    override fun logError(tag: String?, message: String?) { Log.e(tag ?: "Console", message ?: "") }
    override fun logWarn(tag: String?, message: String?) { Log.w(tag ?: "Console", message ?: "") }
    override fun logInfo(tag: String?, message: String?) {}
    override fun logDebug(tag: String?, message: String?) {}
    override fun logVerbose(tag: String?, message: String?) {}
    override fun logStackTraceWithMessage(tag: String?, message: String?, e: Exception?) { Log.e(tag ?: "Console", message ?: "", e) }
    override fun logStackTrace(tag: String?, e: Exception?) { Log.e(tag ?: "Console", "error", e) }
}
