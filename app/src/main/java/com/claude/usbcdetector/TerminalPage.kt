package com.claude.usbcdetector

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.hardware.usb.UsbDevice
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.termux.terminal.KeyHandler
import com.termux.terminal.TerminalColors
import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient
import java.util.Locale
import java.util.Properties
import kotlin.concurrent.thread

/**
 * Tab 2: a real terminal (cursor, colours, arrow keys, full-screen programs).
 *  ANDROID – the tablet's own shell and toolbox
 *  LINUX   – Alpine Linux under proot, with the apk package manager
 *  SERIAL  – a console on a USB serial device
 */
class TerminalPage(private val act: Activity, private val host: Host) : TerminalSessionClient, TerminalViewClient {

    private enum class Mode { ANDROID, LINUX, SERIAL }

    companion object {
        private const val TAG = "UsbcTerminal"
        private const val ESC = "\u001b"
        private const val GREEN = "$ESC[1;32m"
        private const val CYAN = "$ESC[36m"
        private const val YELLOW = "$ESC[33m"
        private const val RED = "$ESC[31m"
        private const val RESET = "$ESC[0m"

        init {
            // Dark-green palette for every terminal session
            val p = Properties()
            p["background"] = "#020905"
            p["foreground"] = "#B9F8D6"
            p["cursor"] = "#00FF9C"
            val palette = listOf(
                "#031009", "#FF5D6E", "#00E58A", "#FFC24D", "#3FA9FF", "#C77DFF", "#2EE6D6", "#C9F5DD",
                "#2F5A45", "#FF8A96", "#5CFFB0", "#FFD98A", "#7CC4FF", "#DDA8FF", "#7AF5EA", "#F0FFF7"
            )
            palette.forEachIndexed { i, c -> p["color$i"] = c }
            try { TerminalColors.COLOR_SCHEME.updateWith(p) } catch (e: Exception) { Log.w(TAG, "palette", e) }
        }
    }

    private var mode = Mode.ANDROID
    private val linux = LinuxEnv(act)
    private var androidSession: TerminalSession? = null
    private var linuxSession: TerminalSession? = null
    private var serialTerm: TerminalSession? = null
    private var installing = false

    // serial settings
    private var baud = 115200
    private var ending = "\r\n"
    private var hex = false
    private var echo = false
    @Volatile private var lastWasCR = false
    private var selected: UsbDevice? = null
    private var warnedNotConnected = false

    // modifier keys from the extra-keys row
    private var ctrlOn = false
    private var altOn = false

    private var fontPx = sp(14f)

    private val serial = SerialSession(
        host.usbManager,
        onData = { bytes -> serialTerm?.let { feed(it, serialIncoming(bytes)) } },
        onError = { msg -> act.runOnUiThread { disconnect(msg) } }
    )

    // ------------------------------------------------------------ views

    private val root = act.vCol().apply { setPadding(act.dp(16), act.dp(6), act.dp(16), act.dp(8)) }
    val view: View get() = root

    private val androidTab = act.neoButton("ANDROID SHELL") { setMode(Mode.ANDROID) }
    private val linuxTab = act.neoButton("LINUX") { setMode(Mode.LINUX) }
    private val serialTab = act.neoButton("SERIAL") { setMode(Mode.SERIAL) }
    private val status = act.neoText("", 11f, Neo.MUTED).apply { gravity = Gravity.END }

    private val shortcutRow = act.hRow()
    private val shortcutScroll = HorizontalScrollView(act).apply {
        isHorizontalScrollBarEnabled = false
        addView(shortcutRow)
    }
    private val serialBar = act.hRow()
    private val deviceBtn = act.neoButton("DEVICE ▾") { pickDevice() }
    private val baudBtn = act.neoButton("115200 ▾") { pickBaud() }
    private val endingBtn = act.neoButton("ENTER=CRLF") { cycleEnding() }
    private val echoBtn: TextView = act.neoButton("ECHO") { echo = !echo; act.styleNeoButton(echoView(), echo) }
    private val hexBtn: TextView = act.neoButton("HEX") { hex = !hex; act.styleNeoButton(hexView(), hex) }
    private val connectBtn = act.neoButton("CONNECT", primary = true) { toggleConnect() }

    private val terminalView = TerminalView(act, null).apply {
        isFocusable = true
        isFocusableInTouchMode = true
        keepScreenOn = false
    }

    private val ctrlBtn: TextView = key("CTRL") { ctrlOn = !ctrlOn; refreshModifiers() }
    private val altBtn: TextView = key("ALT") { altOn = !altOn; refreshModifiers() }

    private fun echoView() = echoBtn
    private fun hexView() = hexBtn

    init {
        terminalView.setTerminalViewClient(this)
        terminalView.setTextSize(fontPx)
        terminalView.setTypeface(Neo.MONO)

        val top = act.hRow()
        top.addView(androidTab, act.lp(wrap(), wrap(), r = 8))
        top.addView(linuxTab, act.lp(wrap(), wrap(), r = 8))
        top.addView(serialTab, act.lp(wrap(), wrap(), r = 12))
        top.addView(status, act.lp(0, wrap(), 1f, r = 10))
        top.addView(act.neoButton("A−") { changeFont(false) }, act.lp(wrap(), wrap(), r = 6))
        top.addView(act.neoButton("A+") { changeFont(true) }, act.lp(wrap(), wrap(), r = 6))
        top.addView(act.neoButton("RESET") { restartCurrent() })
        root.addView(top, act.lp(match(), wrap(), t = 6))

        root.addView(shortcutScroll, act.lp(match(), wrap(), t = 8))

        listOf(deviceBtn, baudBtn, endingBtn, echoBtn, hexBtn, connectBtn).forEachIndexed { i, v ->
            serialBar.addView(v, act.lp(wrap(), wrap(), r = if (i < 5) 8 else 0))
        }
        root.addView(HorizontalScrollView(act).apply {
            isHorizontalScrollBarEnabled = false
            addView(serialBar)
        }, act.lp(match(), wrap(), t = 8))

        val frame = FrameLayout(act).apply {
            background = act.panel(0xFF020905.toInt(), Neo.NEON_DIM, 16)
            setPadding(act.dp(6), act.dp(6), act.dp(6), act.dp(6))
            addView(terminalView, FrameLayout.LayoutParams(match(), match()))
        }
        root.addView(frame, act.lp(match(), 0, 1f, t = 8))
        root.addView(extraKeys(), act.lp(match(), wrap(), t = 8))

        setMode(Mode.ANDROID)
    }

    // ------------------------------------------------------------ public (called by MainActivity)

    fun onShown() {
        terminalView.requestFocus()
    }

    fun onScan(scan: ScanResult) {
        val present = scan.serial.map { it.device.deviceId }.toSet()
        val openId = serial.device?.deviceId
        if (serial.isOpen && (openId == null || openId !in present)) disconnect("device unplugged")
        val sel = selected
        if (sel != null && sel.deviceId !in present) selected = null
        if (selected == null && scan.serial.size == 1) selected = scan.serial[0].device
        updateDeviceButton(scan)
        if (mode != Mode.SERIAL) buildShortcuts()
        updateStatus()
    }

    fun openSerial(device: UsbDevice) {
        selected = device
        setMode(Mode.SERIAL)
        host.lastScan?.let { updateDeviceButton(it) }
        if (serial.isOpen && serial.device?.deviceId == device.deviceId) return
        connect()
    }

    fun shutdown() {
        serial.close()
        androidSession?.finishIfRunning()
        linuxSession?.finishIfRunning()
    }

    // ------------------------------------------------------------ modes and sessions

    private fun setMode(m: Mode) {
        mode = m
        act.styleNeoButton(androidTab, m == Mode.ANDROID)
        act.styleNeoButton(linuxTab, m == Mode.LINUX)
        act.styleNeoButton(serialTab, m == Mode.SERIAL)
        serialBar.visibility = if (m == Mode.SERIAL) View.VISIBLE else View.GONE
        (serialBar.parent as View).visibility = serialBar.visibility
        shortcutScroll.visibility = if (m == Mode.SERIAL) View.GONE else View.VISIBLE
        buildShortcuts()
        attach(sessionFor(m))
        updateStatus()
        terminalView.requestFocus()
    }

    private fun sessionFor(m: Mode): TerminalSession = when (m) {
        Mode.ANDROID -> androidSession ?: newAndroidSession().also { androidSession = it }
        Mode.LINUX -> linuxSession ?: startLinux()
        Mode.SERIAL -> serialTerm ?: newSerialTerm().also { serialTerm = it }
    }

    private fun attach(s: TerminalSession) {
        terminalView.attachSession(s)
        terminalView.onScreenUpdated()
    }

    private fun restartCurrent() {
        when (mode) {
            Mode.ANDROID -> {
                androidSession?.finishIfRunning()
                androidSession = newAndroidSession()
                attach(androidSession!!)
            }
            Mode.LINUX -> {
                if (installing) { host.toast("Linux is still installing"); return }
                linuxSession?.finishIfRunning()
                linuxSession = null
                attach(startLinux())
            }
            Mode.SERIAL -> {
                serialTerm?.reset()
                terminalView.onScreenUpdated()
            }
        }
        updateStatus()
    }

    private fun newAndroidSession(): TerminalSession {
        val env = arrayOf(
            "TERM=xterm-256color",
            "HOME=${act.filesDir.absolutePath}",
            "TMPDIR=${act.cacheDir.absolutePath}",
            "PATH=${System.getenv("PATH") ?: "/system/bin:/system/xbin"}",
            "ANDROID_ROOT=${System.getenv("ANDROID_ROOT") ?: "/system"}",
            "ANDROID_DATA=${System.getenv("ANDROID_DATA") ?: "/data"}",
            "LANG=en_US.UTF-8",
            "ENV=${writeAndroidRc().absolutePath}"
        )
        return TerminalSession("/system/bin/sh", act.filesDir.absolutePath, arrayOf("sh"), env, 5000, this)
    }

    /** mksh start-up file: keeps Android's normal prompt and adds working ip/ifconfig/netinfo/lsusb. */
    private fun writeAndroidRc(): java.io.File {
        host.refreshNetInfo()
        val rc = java.io.File(act.filesDir, ".usbcrc")
        rc.writeText(
            "[ -r /system/etc/mkshrc ] && . /system/etc/mkshrc\n" +
                NetInfo.shellFunctions(NetInfo.dir(act).absolutePath)
        )
        return rc
    }

    private fun newLinuxSession(): TerminalSession {
        host.refreshNetInfo()
        linux.prepare(NetInfo.dir(act))
        return TerminalSession(linux.executable(), act.filesDir.absolutePath, linux.command(), linux.environment(), 5000, this)
    }

    /** Returns the Linux session, starting the one-time install when needed. */
    private fun startLinux(): TerminalSession {
        if (!linux.isSupported) {
            val s = TerminalSession.createExternal({ _, _, _ -> }, 500, this)
            feed(s, "${RED}Linux mode is not available.$RESET\r\n${linux.unsupportedReason()}\r\n")
            linuxSession = s
            return s
        }
        if (linux.isInstalled) return newLinuxSession().also { linuxSession = it }

        val s = TerminalSession.createExternal({ _, _, _ -> }, 2000, this)
        linuxSession = s
        installing = true
        feed(s, "$GREEN◢ ALPINE LINUX // FIRST-TIME SETUP$RESET\r\n")
        feed(s, "Installing a small Linux system inside the app (about 10 MB). No root needed.\r\n\r\n")
        thread(name = "linux-install") {
            try {
                linux.install { line -> feed(s, "$CYAN$line$RESET") }
                act.runOnUiThread {
                    installing = false
                    s.finishExternal("")
                    val real = newLinuxSession()
                    linuxSession = real
                    if (mode == Mode.LINUX) attach(real)
                    updateStatus()
                }
            } catch (e: Throwable) {
                feed(s, "\r\n${RED}Install failed: ${e.message ?: e.javaClass.simpleName}$RESET\r\nTap RESET to try again.\r\n")
                act.runOnUiThread {
                    installing = false
                    linux.uninstall()
                    linuxSession = null
                    updateStatus()
                }
            }
        }
        return s
    }

    private fun newSerialTerm(): TerminalSession {
        val s = TerminalSession.createExternal({ data, off, count -> onSerialTyped(data, off, count) }, 5000, this)
        feed(s, "$GREEN◢ SERIAL CONSOLE$RESET\r\n")
        feed(s, "Pick a DEVICE and speed, tap CONNECT, then type here.\r\n\r\n")
        return s
    }

    private fun feed(s: TerminalSession, text: String) {
        val b = text.toByteArray(Charsets.UTF_8)
        s.feed(b, 0, b.size)
    }

    private fun feed(s: TerminalSession, bytes: ByteArray) {
        if (bytes.isNotEmpty()) s.feed(bytes, 0, bytes.size)
    }

    // ------------------------------------------------------------ status and shortcuts

    private fun updateStatus() {
        val (text, on) = when (mode) {
            Mode.ANDROID -> if (androidSession?.isRunning == true) "● /system/bin/sh" to true else "○ SHELL ENDED – ENTER TO RESTART" to false
            Mode.LINUX -> when {
                installing -> "◌ INSTALLING ALPINE…" to false
                !linux.isSupported -> "○ NOT AVAILABLE" to false
                linuxSession?.isRunning == true -> "● ALPINE LINUX" to true
                else -> "○ ENDED – ENTER TO RESTART" to false
            }
            Mode.SERIAL -> if (serial.isOpen) "● ${serial.driverName.uppercase(Locale.US)} @ $baud" to true else "○ NOT CONNECTED" to false
        }
        status.text = text
        status.setTextColor(if (on) Neo.NEON else Neo.MUTED)
        connectBtn.text = if (serial.isOpen) "DISCONNECT" else "CONNECT"
        act.styleNeoButton(connectBtn, !serial.isOpen)
    }

    private fun buildShortcuts() {
        shortcutRow.removeAllViews()
        val gw = host.lastScan?.wiredGateway
        val list = when (mode) {
            Mode.ANDROID -> mutableListOf(
                "IP ADDR" to "ip addr", "ROUTES" to "ip route", "IFCONFIG" to "ifconfig",
                "PING 8.8.8.8" to "ping -c 4 8.8.8.8"
            ).apply {
                if (gw != null) add("PING ROUTER" to "ping -c 4 $gw")
                addAll(listOf(
                    "NETINFO" to "netinfo", "LSUSB" to "lsusb",
                    "MODEL" to "getprop ro.product.model", "KERNEL" to "uname -a", "STORAGE" to "df -h",
                    "TOP" to "top", "TOOLS" to "toybox"
                ))
            }
            Mode.LINUX -> mutableListOf(
                "APK UPDATE" to "apk update",
                "+ BASH NANO VIM" to "apk add bash nano vim",
                "+ PYTHON" to "apk add python3 py3-pip",
                "+ GIT SSH CURL" to "apk add git openssh-client curl wget",
                "+ NET TOOLS" to "apk add iproute2 iputils bind-tools nmap tcpdump",
                "+ HTOP" to "apk add htop",
                "IP ADDR" to "ip addr",
                "NETINFO" to "netinfo",
                "SYSTEM" to "cat /etc/os-release; uname -a",
                "BASH" to "bash"
            )
            Mode.SERIAL -> mutableListOf()
        }
        list.forEach { (label, cmd) ->
            shortcutRow.addView(act.neoButton(label) { typeCommand(cmd) }, act.lp(wrap(), wrap(), r = 8))
        }
    }

    private fun typeCommand(cmd: String) {
        val s = terminalView.currentSession ?: return
        if (!s.isRunning) { host.toast("Session ended – tap RESET"); return }
        host.refreshNetInfo()
        s.write(cmd + "\r")
        terminalView.requestFocus()
    }

    // ------------------------------------------------------------ extra keys

    private fun extraKeys(): View {
        val row = act.hRow()
        val keys: List<View> = listOf(
            key("ESC") { send(ESC) },
            key("TAB") { send("\t") },
            ctrlBtn,
            altBtn,
            key("^C") { send("\u0003") },
            key("←") { sendKey(KeyEvent.KEYCODE_DPAD_LEFT) },
            key("↓") { sendKey(KeyEvent.KEYCODE_DPAD_DOWN) },
            key("↑") { sendKey(KeyEvent.KEYCODE_DPAD_UP) },
            key("→") { sendKey(KeyEvent.KEYCODE_DPAD_RIGHT) },
            key("HOME") { sendKey(KeyEvent.KEYCODE_MOVE_HOME) },
            key("END") { sendKey(KeyEvent.KEYCODE_MOVE_END) },
            key("PGUP") { sendKey(KeyEvent.KEYCODE_PAGE_UP) },
            key("PGDN") { sendKey(KeyEvent.KEYCODE_PAGE_DOWN) },
            key("/") { send("/") },
            key("-") { send("-") },
            key("|") { send("|") },
            key("~") { send("~") },
            key("⌨") { showKeyboard() }
        )
        keys.forEachIndexed { i, v ->
            row.addView(v, LinearLayout.LayoutParams(0, act.dp(42), 1f).apply { if (i < keys.size - 1) rightMargin = act.dp(4) })
        }
        return row
    }

    private fun key(label: String, onClick: () -> Unit): TextView =
        act.neoButton(label, onClick = onClick).apply {
            textSize = 12f
            minHeight = 0
            minWidth = 0
            setPadding(act.dp(2), act.dp(4), act.dp(2), act.dp(4))
        }

    private fun send(text: String) {
        val s = terminalView.currentSession ?: return
        if (text.length == 1 && (ctrlOn || altOn)) {
            // let the view apply CTRL/ALT exactly like a typed key
            terminalView.inputCodePoint(TerminalView.KEY_EVENT_SOURCE_SOFT_KEYBOARD, text[0].code, false, false)
        } else {
            s.write(text)
        }
        clearModifiers()
    }

    private fun sendKey(keyCode: Int) {
        if (terminalView.currentSession == null) return
        var mods = 0
        if (ctrlOn) mods = mods or KeyHandler.KEYMOD_CTRL
        if (altOn) mods = mods or KeyHandler.KEYMOD_ALT
        terminalView.handleKeyCode(keyCode, mods)
        clearModifiers()
    }

    private fun clearModifiers() {
        if (ctrlOn || altOn) { ctrlOn = false; altOn = false; refreshModifiers() }
    }

    private fun refreshModifiers() {
        act.styleNeoButton(ctrlBtn, ctrlOn)
        act.styleNeoButton(altBtn, altOn)
    }

    private fun showKeyboard() {
        terminalView.requestFocus()
        val imm = act.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.showSoftInput(terminalView, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun changeFont(bigger: Boolean) {
        fontPx = (fontPx + (if (bigger) 1 else -1) * act.dp(1)).coerceIn(act.dp(7), act.dp(32))
        terminalView.setTextSize(fontPx)
    }

    private fun sp(v: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, act.resources.displayMetrics).toInt()

    // ------------------------------------------------------------ serial

    private fun onSerialTyped(data: ByteArray, off: Int, count: Int) {
        val typed = data.copyOfRange(off, off + count)
        val endBytes = ending.toByteArray(Charsets.US_ASCII)
        val out = java.io.ByteArrayOutputStream()
        for (b in typed) if (b.toInt() == 13) out.write(endBytes) else out.write(b.toInt())

        if (!serial.isOpen) {
            if (!warnedNotConnected) {
                serialTerm?.let { feed(it, "\r\n${YELLOW}[not connected – pick DEVICE and tap CONNECT]$RESET\r\n") }
                warnedNotConnected = true
            }
            return
        }
        serial.write(out.toByteArray())
        if (echo) {
            val shown = StringBuilder()
            for (b in typed) when (b.toInt()) {
                13 -> shown.append("\r\n")
                127, 8 -> shown.append("\b \b")
                else -> shown.append((b.toInt() and 0xFF).toChar())
            }
            serialTerm?.let { feed(it, shown.toString()) }
        }
    }

    /** Device output → screen bytes. Bare LF becomes CRLF so lines start at the left edge. */
    private fun serialIncoming(bytes: ByteArray): ByteArray {
        if (hex) {
            return (bytes.joinToString(" ") { String.format(Locale.US, "%02X", it.toInt() and 0xFF) } + "\r\n")
                .toByteArray(Charsets.US_ASCII)
        }
        val out = java.io.ByteArrayOutputStream(bytes.size + 16)
        for (b in bytes) {
            if (b.toInt() == 10 && !lastWasCR) out.write(13)
            out.write(b.toInt())
            lastWasCR = b.toInt() == 13
        }
        return out.toByteArray()
    }

    private fun toggleConnect() {
        if (serial.isOpen) disconnect("disconnected") else connect()
    }

    private fun connect() {
        val dev = selected
        if (dev == null) { pickDevice(); return }
        val term = serialTerm ?: newSerialTerm().also { serialTerm = it }
        if (!host.usbManager.hasPermission(dev)) {
            feed(term, "${YELLOW}[asking for USB access…]$RESET\r\n")
            host.requestUsbAccess(dev) { connect() }
            return
        }
        feed(term, "${CYAN}[opening ${dev.productName ?: dev.deviceName} @ $baud baud…]$RESET\r\n")
        val err = serial.open(dev, baud)
        if (err != null) feed(term, "${RED}[$err]$RESET\r\n")
        else {
            warnedNotConnected = false
            feed(term, "${GREEN}[connected via ${serial.driverName} driver – 8N1, DTR/RTS on]$RESET\r\n")
        }
        updateStatus()
    }

    private fun disconnect(msg: String) {
        val wasOpen = serial.isOpen
        serial.close()
        if (wasOpen) serialTerm?.let { feed(it, "\r\n${YELLOW}[$msg]$RESET\r\n") }
        updateStatus()
    }

    private fun pickDevice() {
        val list = host.lastScan?.serial.orEmpty()
        if (list.isEmpty()) { host.toast("No USB serial device detected"); return }
        val names = list.map {
            "${it.name}  (${String.format(Locale.US, "%04X:%04X", it.device.vendorId, it.device.productId)})"
        }.toTypedArray()
        AlertDialog.Builder(act, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Serial device")
            .setItems(names) { _, i ->
                selected = list[i].device
                if (serial.isOpen) disconnect("disconnected")
                host.lastScan?.let { updateDeviceButton(it) }
            }
            .show()
    }

    private fun pickBaud() {
        val rates = intArrayOf(300, 1200, 2400, 4800, 9600, 19200, 38400, 57600, 74880, 115200, 230400, 460800, 921600, 1000000, 2000000)
        AlertDialog.Builder(act, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Baud rate")
            .setItems(rates.map { it.toString() }.toTypedArray()) { _, i ->
                baud = rates[i]
                baudBtn.text = "$baud ▾"
                if (serial.isOpen) {
                    val err = serial.setBaud(baud)
                    serialTerm?.let { feed(it, if (err == null) "${CYAN}[speed set to $baud]$RESET\r\n" else "${RED}[$err]$RESET\r\n") }
                }
                updateStatus()
            }
            .show()
    }

    private fun cycleEnding() {
        val options = listOf("\r\n" to "CRLF", "\n" to "LF", "\r" to "CR")
        val idx = options.indexOfFirst { it.first == ending }
        val next = options[(idx + 1) % options.size]
        ending = next.first
        endingBtn.text = "ENTER=${next.second}"
    }

    private fun updateDeviceButton(scan: ScanResult) {
        val sel = selected
        val match = scan.serial.firstOrNull { it.device.deviceId == sel?.deviceId }
        deviceBtn.text = if (match != null) "${match.name.take(22).uppercase(Locale.US)} ▾" else "DEVICE ▾"
    }

    // ------------------------------------------------------------ TerminalSessionClient

    override fun onTextChanged(changedSession: TerminalSession) {
        if (terminalView.currentSession === changedSession) terminalView.onScreenUpdated()
    }

    override fun onTitleChanged(changedSession: TerminalSession) {}

    override fun onSessionFinished(finishedSession: TerminalSession) {
        updateStatus()
    }

    override fun onCopyTextToClipboard(session: TerminalSession, text: String?) {
        if (text == null) return
        val cb = act.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cb.setPrimaryClip(ClipData.newPlainText("terminal", text))
    }

    override fun onPasteTextFromClipboard(session: TerminalSession?) {
        val cb = act.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = cb.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(act)?.toString() ?: return
        session?.emulator?.paste(text)
    }

    override fun onBell(session: TerminalSession) {}

    override fun onColorsChanged(session: TerminalSession) {
        terminalView.invalidate()
    }

    override fun onTerminalCursorStateChange(state: Boolean) {
        terminalView.setTerminalCursorBlinkerState(state, false)
    }

    override fun setTerminalShellPid(session: TerminalSession, pid: Int) {
        act.runOnUiThread { updateStatus() }
    }

    override fun getTerminalCursorStyle(): Int? = TerminalEmulator.TERMINAL_CURSOR_STYLE_BLOCK

    // ------------------------------------------------------------ TerminalViewClient

    override fun onScale(scale: Float): Float {
        if (scale < 0.9f || scale > 1.1f) {
            changeFont(scale > 1f)
            return 1.0f
        }
        return scale
    }

    override fun onSingleTapUp(e: MotionEvent?) = showKeyboard()

    override fun shouldBackButtonBeMappedToEscape(): Boolean = false
    override fun shouldEnforceCharBasedInput(): Boolean = true
    override fun shouldUseCtrlSpaceWorkaround(): Boolean = false
    override fun isTerminalViewSelected(): Boolean = true
    override fun copyModeChanged(copyMode: Boolean) {}

    override fun onKeyDown(keyCode: Int, e: KeyEvent?, session: TerminalSession?): Boolean {
        if (session != null && !session.isRunning && keyCode == KeyEvent.KEYCODE_ENTER && mode != Mode.SERIAL) {
            restartCurrent()
            return true
        }
        return false
    }

    override fun onKeyUp(keyCode: Int, e: KeyEvent?): Boolean = false
    override fun onLongPress(event: MotionEvent?): Boolean = false
    override fun readControlKey(): Boolean = ctrlOn
    override fun readAltKey(): Boolean = altOn
    override fun readShiftKey(): Boolean = false
    override fun readFnKey(): Boolean = false

    override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, session: TerminalSession?): Boolean {
        if (ctrlOn || altOn) terminalView.post { clearModifiers() }
        return false
    }

    override fun onEmulatorSet() {
        terminalView.setTerminalCursorBlinkerRate(600)
        terminalView.setTerminalCursorBlinkerState(true, true)
    }

    // ------------------------------------------------------------ logging (both interfaces)

    override fun logError(tag: String?, message: String?) { Log.e(tag ?: TAG, message ?: "") }
    override fun logWarn(tag: String?, message: String?) { Log.w(tag ?: TAG, message ?: "") }
    override fun logInfo(tag: String?, message: String?) { Log.i(tag ?: TAG, message ?: "") }
    override fun logDebug(tag: String?, message: String?) { Log.d(tag ?: TAG, message ?: "") }
    override fun logVerbose(tag: String?, message: String?) { Log.v(tag ?: TAG, message ?: "") }
    override fun logStackTraceWithMessage(tag: String?, message: String?, e: Exception?) { Log.e(tag ?: TAG, message ?: "", e) }
    override fun logStackTrace(tag: String?, e: Exception?) { Log.e(tag ?: TAG, "error", e) }
}
