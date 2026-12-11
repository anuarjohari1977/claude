package com.claude.usbcdetector

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.text.InputType
import android.view.GestureDetector
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.concurrent.thread

/** Tab: VNC remote desktop, direct or through the SSH tunnel. */
class VncPage(private val act: Activity, private val host: Host) {

    private val prefs = act.prefs()
    private val root = act.vCol().apply { setPadding(act.dp(16), act.dp(6), act.dp(16), act.dp(10)) }
    val view: View get() = root

    private val hostIn = act.neoInput("computer IP or name").apply { setText(prefs.getString("vnc_host", "")) }
    private val portIn = act.neoInput("5900").apply { setText(prefs.getString("vnc_port", "5900")); inputType = InputType.TYPE_CLASS_NUMBER }
    private val passIn = act.neoInput("VNC password").apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }
    private var viaTunnel = prefs.getBoolean("vnc_tunnel", false)
    private val status = act.neoText("○ NOT CONNECTED", 10f, Neo.MUTED, bold = true)
    private val connectBtn = act.neoButton("CONNECT", primary = true) { toggle() }
    private val form = act.vCol()
    private val toolbar = act.hRow()
    private val screen = VncView(act)
    private val placeholder = act.neoText(
        "Remote desktop (VNC)\n\n" +
            "• Windows: install TightVNC or UltraVNC server  • Mac: System Settings › Sharing › Screen Sharing (set a VNC password)\n" +
            "• Linux: x11vnc, TigerVNC or the desktop's Remote Desktop (VNC)\n" +
            "• Through the SSH tunnel: connect in TUNNEL, tick VIA TUNNEL here, and use the address as the SSH server sees it (often 127.0.0.1)\n\n" +
            "Touch: tap = click · hold = right-click · drag = drag · two fingers = zoom/pan · ⌨ = keyboard",
        11f, Neo.MUTED
    ).apply { setPadding(act.dp(20), act.dp(20), act.dp(20), act.dp(20)); setLineSpacing(0f, 1.2f) }

    @Volatile private var client: RfbClient? = null
    /** All input goes through one thread so clicks and keys stay in order. */
    private val io = java.util.concurrent.Executors.newSingleThreadExecutor()
    private var connecting = false

    init {
        val row = act.hRow(Gravity.BOTTOM)
        row.addField(act.field("HOST", hostIn, 2.4f))
        row.addField(act.field("PORT", portIn, 0.8f))
        row.addField(act.field("PASSWORD", passIn, 1.5f, right = 0))
        form.addView(row, act.lp(match(), wrap()))
        val row2 = act.hRow()
        row2.addView(act.neoToggle("VIA TUNNEL", viaTunnel) { viaTunnel = it; prefs.edit().putBoolean("vnc_tunnel", it).apply() }, act.lp(wrap(), wrap(), r = 8))
        row2.addView(connectBtn, act.lp(wrap(), wrap()))
        form.addView(row2, act.lp(match(), wrap(), t = 8))
        root.addView(form, act.lp(match(), wrap(), t = 8))

        val tools = act.hRow()
        listOf(
            "⌨" to { screen.showKeyboard() },
            "ESC" to { client?.tapKey(RfbClient.XK_ESCAPE) },
            "TAB" to { client?.tapKey(RfbClient.XK_TAB) },
            "CTRL+ALT+DEL" to { combo(RfbClient.XK_CONTROL_L, RfbClient.XK_ALT_L, RfbClient.XK_DELETE) },
            "WIN" to { client?.tapKey(RfbClient.XK_SUPER_L) },
            "▲" to { screen.scroll(-1) },
            "▼" to { screen.scroll(1) },
            "FIT" to { screen.fit() },
            "PASTE" to { pasteClipboard() }
        ).forEach { (label, action) -> tools.addView(act.neoButton(label) { action() }, act.lp(wrap(), wrap(), r = 6)) }
        tools.addView(act.neoButton("DISCONNECT") { disconnect() }, act.lp(wrap(), wrap()))
        toolbar.orientation = android.widget.LinearLayout.VERTICAL
        toolbar.addView(status, act.lp(match(), wrap(), b = 6))
        toolbar.addView(android.widget.HorizontalScrollView(act).apply { isHorizontalScrollBarEnabled = false; addView(tools) }, act.lp(match(), wrap()))
        root.addView(toolbar, act.lp(match(), wrap(), t = 8))

        val frame = FrameLayout(act).apply {
            background = act.panel(0xFF000000.toInt(), Neo.NEON_DIM, 16)
            setPadding(act.dp(2), act.dp(2), act.dp(2), act.dp(2))
            addView(placeholder, FrameLayout.LayoutParams(match(), match()))
            addView(screen, FrameLayout.LayoutParams(match(), match()))
        }
        root.addView(frame, act.lp(match(), 0, 1f, t = 8))
        showConnected(false)
    }

    private fun showConnected(on: Boolean) {
        form.visibility = if (on) View.GONE else View.VISIBLE
        toolbar.visibility = if (on) View.VISIBLE else View.GONE
        screen.visibility = if (on) View.VISIBLE else View.GONE
        placeholder.visibility = if (on) View.GONE else View.VISIBLE
        connectBtn.text = if (connecting) "CONNECTING…" else "CONNECT"
    }

    fun connectTo(hostName: String, port: Int, tunnel: Boolean) {
        hostIn.setText(hostName); portIn.setText(port.toString()); viaTunnel = tunnel
        toggle()
    }

    private fun toggle() {
        if (client != null) { disconnect(); return }
        if (connecting) return
        val h = hostIn.text.toString().trim()
        if (h.isEmpty()) { host.toast("Enter the computer's address"); return }
        var port = portIn.text.toString().toIntOrNull() ?: 5900
        if (port in 0..99) port += 5900 // "display :1" style
        val pw = passIn.text.toString()
        prefs.edit().putString("vnc_host", h).putString("vnc_port", portIn.text.toString()).apply()
        if (viaTunnel && !host.tunnel.isConnected) { host.toast("Connect the SSH tunnel first (TUNNEL tab)"); return }
        connecting = true
        showConnected(false)
        thread(name = "vnc-connect") {
            try {
                val c: RfbClient
                if (viaTunnel) {
                    val st = host.tunnel.openStream(h, port)
                    c = RfbClient(st.input, st.output, st, screen)
                } else {
                    val s = Socket()
                    s.connect(InetSocketAddress(h, port), 10_000)
                    s.tcpNoDelay = true
                    c = RfbClient(s.getInputStream(), s.getOutputStream(), s, screen)
                }
                screen.client = c
                c.handshake(pw)
                client = c
                act.runOnUiThread {
                    connecting = false
                    status.text = "● ${c.desktopName.take(40)}  ${c.width}×${c.height}${if (viaTunnel) "  via SSH" else ""}"
                    status.setTextColor(Neo.NEON)
                    showConnected(true)
                    screen.fit()
                }
                c.run()
            } catch (e: Exception) {
                act.runOnUiThread {
                    connecting = false
                    showConnected(false)
                    host.toast("VNC: ${friendly(e)}")
                }
            }
        }
    }

    private fun friendly(e: Exception): String {
        val m = e.message ?: e.javaClass.simpleName
        return when {
            m.contains("refused", true) -> "connection refused – is the VNC server running on that port?"
            m.contains("timed out", true) || m.contains("timeout", true) -> "no answer – check the address, Wi-Fi or tunnel"
            m.contains("Unable to resolve", true) || e is java.net.UnknownHostException -> "unknown host name"
            else -> m
        }
    }

    fun disconnect() {
        val c = client
        client = null
        thread { c?.close() }
        status.text = "○ NOT CONNECTED"; status.setTextColor(Neo.MUTED)
        showConnected(false)
    }

    private fun combo(vararg keys: Int) {
        val c = client ?: return
        keys.forEach { c.key(it, true) }
        keys.reversed().forEach { c.key(it, false) }
    }

    private fun pasteClipboard() {
        val c = client ?: return
        val cb = act.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = cb.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(act)?.toString() ?: return
        io.execute { c.clipboard(text); text.forEach { ch -> c.tapKey(RfbClient.keysymFor(ch.code)) } }
    }

    // ================================================================ remote screen view

    @SuppressLint("ViewConstructor")
    inner class VncView(ctx: Context) : View(ctx), RfbClient.Listener {
        @Volatile var client: RfbClient? = null
        @Volatile private var bitmap: Bitmap? = null
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        private val matrix = Matrix()
        private val inverse = Matrix()
        private var scale = 1f
        private var offX = 0f
        private var offY = 0f
        private var buttons = 0
        private var lastX = 0; private var lastY = 0
        private var dragging = false

        init {
            isFocusable = true
            isFocusableInTouchMode = true
            setBackgroundColor(0xFF000000.toInt())
        }

        // ---------- RfbClient.Listener (reader thread)
        override fun onConnected(name: String, width: Int, height: Int) { newBitmap(width, height) }
        override fun onResize(width: Int, height: Int) { newBitmap(width, height); post { fit() } }
        override fun onUpdate(x: Int, y: Int, w: Int, h: Int) {
            val c = client ?: return
            val b = bitmap ?: return
            if (x + w <= b.width && y + h <= b.height) b.setPixels(c.pixels, y * c.width + x, c.width, x, y, w, h)
        }
        override fun onFrameDone() { postInvalidate() }
        override fun onClipboard(text: String) {
            post { (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("VNC", text)) }
        }
        override fun onDisconnected(error: String?) {
            post {
                if (this@VncPage.client === client || this@VncPage.client == null) {
                    this@VncPage.client = null
                    status.text = "○ NOT CONNECTED"; status.setTextColor(Neo.MUTED)
                    showConnected(false)
                    if (error != null) host.toast("VNC disconnected: $error")
                }
            }
        }

        private fun newBitmap(w: Int, h: Int) {
            bitmap = Bitmap.createBitmap(maxOf(1, w), maxOf(1, h), Bitmap.Config.ARGB_8888)
        }

        // ---------- drawing
        fun fit() {
            val b = bitmap ?: return
            if (width == 0 || height == 0) { post { fit() }; return }
            scale = minOf(width.toFloat() / b.width, height.toFloat() / b.height)
            offX = (width - b.width * scale) / 2f
            offY = (height - b.height * scale) / 2f
            invalidate()
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { super.onSizeChanged(w, h, oldw, oldh); fit() }

        override fun onDraw(canvas: Canvas) {
            val b = bitmap ?: return
            matrix.reset(); matrix.postScale(scale, scale); matrix.postTranslate(offX, offY)
            canvas.drawBitmap(b, matrix, paint)
        }

        private fun toRemote(x: Float, y: Float): Pair<Int, Int> {
            matrix.reset(); matrix.postScale(scale, scale); matrix.postTranslate(offX, offY)
            matrix.invert(inverse)
            val pts = floatArrayOf(x, y)
            inverse.mapPoints(pts)
            return pts[0].toInt() to pts[1].toInt()
        }

        // ---------- touch
        private val scaler = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean {
                val f = d.scaleFactor
                val newScale = (scale * f).coerceIn(0.2f, 6f)
                val k = newScale / scale
                offX = d.focusX - (d.focusX - offX) * k
                offY = d.focusY - (d.focusY - offY) * k
                scale = newScale
                invalidate(); return true
            }
        })

        private val gestures = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onSingleTapUp(e: MotionEvent): Boolean { click(e.x, e.y, 1); return true }
            override fun onDoubleTap(e: MotionEvent): Boolean { click(e.x, e.y, 1); return true }
            override fun onLongPress(e: MotionEvent) { click(e.x, e.y, 4) }
        })

        private var panX = 0f; private var panY = 0f

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            scaler.onTouchEvent(e)
            if (e.pointerCount >= 2) {
                // two fingers: pan the view
                val cx = (e.getX(0) + e.getX(1)) / 2; val cy = (e.getY(0) + e.getY(1)) / 2
                if (e.actionMasked == MotionEvent.ACTION_POINTER_DOWN) { panX = cx; panY = cy; if (dragging) release() }
                else if (e.actionMasked == MotionEvent.ACTION_MOVE) { offX += cx - panX; offY += cy - panY; panX = cx; panY = cy; invalidate() }
                return true
            }
            gestures.onTouchEvent(e)
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { requestFocus(); dragStartX = e.x; dragStartY = e.y; move(e.x, e.y, 0) }
                MotionEvent.ACTION_MOVE -> {
                    if (!dragging && (Math.abs(e.x - dragStartX) > 12 || Math.abs(e.y - dragStartY) > 12)) {
                        dragging = true; move(dragStartX, dragStartY, 1)
                    }
                    if (dragging) move(e.x, e.y, 1)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragging) release()
            }
            return true
        }

        private var dragStartX = 0f; private var dragStartY = 0f

        private fun release() { dragging = false; client?.let { c -> val x = lastX; val y = lastY; io.execute { c.pointer(x, y, 0) } } }

        private fun move(x: Float, y: Float, b: Int) {
            val c = client ?: return
            val (rx, ry) = toRemote(x, y)
            lastX = rx; lastY = ry; buttons = b
            io.execute { c.pointer(rx, ry, b) }
        }

        private fun click(x: Float, y: Float, button: Int) {
            if (dragging) return
            val c = client ?: return
            val (rx, ry) = toRemote(x, y)
            io.execute { c.pointer(rx, ry, 0); c.pointer(rx, ry, button); c.pointer(rx, ry, 0) }
        }

        fun scroll(dir: Int) {
            val c = client ?: return
            val b = if (dir < 0) 8 else 16
            val x = lastX; val y = lastY
            io.execute { repeat(3) { c.pointer(x, y, b); c.pointer(x, y, 0) } }
        }

        // ---------- keyboard
        fun showKeyboard() {
            requestFocus()
            (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
        }

        override fun onCheckIsTextEditor() = true

        override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
            outAttrs.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            return object : BaseInputConnection(this, false) {
                override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                    val c = client ?: return true
                    val s = text?.toString() ?: return true
                    io.execute { s.forEach { ch -> c.tapKey(RfbClient.keysymFor(ch.code)) } }
                    return true
                }
                override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                    val c = client ?: return true
                    io.execute { repeat(maxOf(1, beforeLength)) { c.tapKey(RfbClient.XK_BACKSPACE) } }
                    return true
                }
                override fun sendKeyEvent(event: KeyEvent): Boolean {
                    if (event.action == KeyEvent.ACTION_DOWN) onKeyDown(event.keyCode, event)
                    else if (event.action == KeyEvent.ACTION_UP) onKeyUp(event.keyCode, event)
                    return true
                }
            }
        }

        override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean = keyEvent(keyCode, event, true) || super.onKeyDown(keyCode, event)
        override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean = keyEvent(keyCode, event, false) || super.onKeyUp(keyCode, event)

        private fun keyEvent(keyCode: Int, event: KeyEvent, down: Boolean): Boolean {
            val c = client ?: return false
            if (keyCode == KeyEvent.KEYCODE_BACK) return false
            val sym = when (keyCode) {
                KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> RfbClient.XK_RETURN
                KeyEvent.KEYCODE_DEL -> RfbClient.XK_BACKSPACE
                KeyEvent.KEYCODE_FORWARD_DEL -> RfbClient.XK_DELETE
                KeyEvent.KEYCODE_TAB -> RfbClient.XK_TAB
                KeyEvent.KEYCODE_ESCAPE -> RfbClient.XK_ESCAPE
                KeyEvent.KEYCODE_DPAD_LEFT -> RfbClient.XK_LEFT
                KeyEvent.KEYCODE_DPAD_RIGHT -> RfbClient.XK_RIGHT
                KeyEvent.KEYCODE_DPAD_UP -> RfbClient.XK_UP
                KeyEvent.KEYCODE_DPAD_DOWN -> RfbClient.XK_DOWN
                KeyEvent.KEYCODE_MOVE_HOME -> RfbClient.XK_HOME
                KeyEvent.KEYCODE_MOVE_END -> RfbClient.XK_END
                KeyEvent.KEYCODE_PAGE_UP -> RfbClient.XK_PAGE_UP
                KeyEvent.KEYCODE_PAGE_DOWN -> RfbClient.XK_PAGE_DOWN
                KeyEvent.KEYCODE_INSERT -> RfbClient.XK_INSERT
                KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT -> RfbClient.XK_SHIFT_L
                KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_CTRL_RIGHT -> RfbClient.XK_CONTROL_L
                KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_ALT_RIGHT -> RfbClient.XK_ALT_L
                KeyEvent.KEYCODE_META_LEFT, KeyEvent.KEYCODE_META_RIGHT -> RfbClient.XK_SUPER_L
                in KeyEvent.KEYCODE_F1..KeyEvent.KEYCODE_F12 -> RfbClient.XK_F1 + (keyCode - KeyEvent.KEYCODE_F1)
                else -> {
                    // characters: use the unmodified character so CTRL+C etc. work
                    val ch = event.getUnicodeChar(event.metaState and (KeyEvent.META_SHIFT_MASK or KeyEvent.META_CAPS_LOCK_ON))
                    if (ch <= 0) return false
                    RfbClient.keysymFor(ch)
                }
            }
            io.execute { c.key(sym, down) }
            return true
        }
    }
}
