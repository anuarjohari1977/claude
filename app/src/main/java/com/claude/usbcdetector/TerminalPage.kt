package com.claude.usbcdetector

import android.app.Activity
import android.app.AlertDialog
import android.hardware.usb.UsbDevice
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.HorizontalScrollView
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale

/** Tab 2: Linux shell (Android's toolbox) and a serial console for USB serial devices. */
class TerminalPage(private val act: Activity, private val host: Host) {

    private enum class Mode { SHELL, SERIAL }

    private var mode = Mode.SHELL
    private val shellBuf = StringBuilder()
    private val serialBuf = StringBuilder()
    private val history = mutableListOf<String>()
    private var historyPos = -1

    private var baud = 115200
    private var ending = "\r\n"
    private var hex = false
    private var selected: UsbDevice? = null

    private val shell = ShellSession(
        act.filesDir,
        onOutput = { s -> act.runOnUiThread { append(Mode.SHELL, s) } },
        onExit = { code -> act.runOnUiThread { append(Mode.SHELL, "\n[shell exited ($code) – it restarts on the next command]\n"); updateStatus() } }
    )
    private val serial = SerialSession(
        host.usbManager,
        onData = { bytes -> act.runOnUiThread { append(Mode.SERIAL, decode(bytes)) } },
        onError = { msg -> act.runOnUiThread { disconnect("[$msg]") } }
    )

    // ---- views
    private val root = act.vCol().apply { setPadding(act.dp(16), act.dp(6), act.dp(16), act.dp(12)) }
    val view: View get() = root

    private val shellTab = act.neoButton("SHELL") { setMode(Mode.SHELL) }
    private val serialTab = act.neoButton("SERIAL") { setMode(Mode.SERIAL) }
    private val status = act.neoText("", 11f, Neo.MUTED).apply { gravity = Gravity.END }

    private val shellBar = act.hRow()
    private val serialBar = act.hRow()
    private val deviceBtn = act.neoButton("DEVICE ▾") { pickDevice() }
    private val baudBtn = act.neoButton("115200 ▾") { pickBaud() }
    private val endingBtn = act.neoButton("END CRLF") { cycleEnding() }
    private val hexBtn = act.neoButton("HEX") { hex = !hex; act.styleNeoButton(hexBtnView(), hex) }
    private val connectBtn = act.neoButton("CONNECT", primary = true) { toggleConnect() }

    private val output = act.neoText("", 13f, Neo.NEON).apply {
        setTextIsSelectable(true)
        setShadowLayer(act.dpf(3f), 0f, 0f, 0x6600E58A)
        setLineSpacing(0f, 1.1f)
        setPadding(act.dp(14), act.dp(12), act.dp(14), act.dp(12))
    }
    private val outputScroll = ScrollView(act).apply {
        background = act.panel(0xFF020905.toInt(), Neo.NEON_DIM, 16)
        isFillViewport = true
        addView(output)
    }
    private val prompt = act.neoText("$", 16f, Neo.LIME, bold = true, glow = true)
    private val input = act.neoInput("type a command…").apply {
        imeOptions = EditorInfo.IME_ACTION_SEND
        setOnEditorActionListener { _, actionId, event ->
            val enter = event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN
            if (actionId == EditorInfo.IME_ACTION_SEND || actionId == EditorInfo.IME_ACTION_DONE || enter) { send(); true } else false
        }
    }

    private val chips = act.hRow()
    private var chipsGateway: String? = "-"

    init {
        val top = act.hRow()
        top.addView(shellTab, act.lp(wrap(), wrap(), r = 8))
        top.addView(serialTab, act.lp(wrap(), wrap(), r = 12))
        top.addView(status, act.lp(0, wrap(), 1f, r = 12))
        top.addView(act.neoButton("CLEAR") { clear() })
        root.addView(top, act.lp(match(), wrap(), t = 6))

        // shell quick commands
        rebuildChips()
        val chipScroll = HorizontalScrollView(act).apply {
            isHorizontalScrollBarEnabled = false
            addView(chips)
        }
        shellBar.addView(chipScroll, act.lp(0, wrap(), 1f))
        root.addView(shellBar, act.lp(match(), wrap(), t = 10))

        // serial controls
        val serialControls = act.hRow()
        serialControls.addView(deviceBtn, act.lp(wrap(), wrap(), r = 8))
        serialControls.addView(baudBtn, act.lp(wrap(), wrap(), r = 8))
        serialControls.addView(endingBtn, act.lp(wrap(), wrap(), r = 8))
        serialControls.addView(hexBtn, act.lp(wrap(), wrap(), r = 8))
        serialControls.addView(connectBtn, act.lp(wrap(), wrap()))
        serialBar.addView(HorizontalScrollView(act).apply {
            isHorizontalScrollBarEnabled = false
            addView(serialControls)
        }, act.lp(0, wrap(), 1f))
        root.addView(serialBar, act.lp(match(), wrap(), t = 10))

        root.addView(outputScroll, act.lp(match(), 0, 1f, t = 10))

        val inputRow = act.hRow()
        inputRow.addView(prompt, act.lp(wrap(), wrap(), r = 10))
        inputRow.addView(input, act.lp(0, wrap(), 1f, r = 8))
        inputRow.addView(act.neoButton("↑") { recall() }, act.lp(wrap(), wrap(), r = 8))
        inputRow.addView(act.neoButton("^C") { interrupt() }, act.lp(wrap(), wrap(), r = 8))
        inputRow.addView(act.neoButton("SEND", primary = true) { send() })
        root.addView(inputRow, act.lp(match(), wrap(), t = 10))

        shellBuf.append("USB-C DETECTOR // LINUX SHELL\n")
        shellBuf.append("Android's built-in toolbox: ls, cat, ip, ping, ifconfig, ps, top, getprop …\n")
        shellBuf.append("Tap a shortcut or type a command. ^C stops a running command.\n\n")
        serialBuf.append("USB-C DETECTOR // SERIAL CONSOLE\n")
        serialBuf.append("Pick a DEVICE and speed, then CONNECT.\n\n")
        setMode(Mode.SHELL)
    }

    private fun hexBtnView(): TextView = hexBtn


    private fun rebuildChips() {
        val gw = host.lastScan?.wiredGateway
        if (gw == chipsGateway) return
        chipsGateway = gw
        chips.removeAllViews()
        quickCommands().forEach { (label, cmd) ->
            chips.addView(act.neoButton(label) { runQuick(cmd) }, act.lp(wrap(), wrap(), r = 8))
        }
    }

    // ------------------------------------------------------------ public

    /** Called by the host after every USB / network scan. */
    fun onScan(scan: ScanResult) {
        val present = scan.serial.map { it.device.deviceId }.toSet()
        val openId = serial.device?.deviceId
        if (serial.isOpen && (openId == null || openId !in present)) disconnect("[device unplugged]")
        val sel = selected
        if (sel != null && sel.deviceId !in present) selected = null
        if (selected == null && scan.serial.size == 1) selected = scan.serial[0].device
        updateDeviceButton(scan)
        rebuildChips()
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
        shell.stop()
        serial.close()
    }

    // ------------------------------------------------------------ modes

    private fun setMode(m: Mode) {
        mode = m
        act.styleNeoButton(shellTab, m == Mode.SHELL)
        act.styleNeoButton(serialTab, m == Mode.SERIAL)
        shellBar.visibility = if (m == Mode.SHELL) View.VISIBLE else View.GONE
        serialBar.visibility = if (m == Mode.SERIAL) View.VISIBLE else View.GONE
        prompt.text = if (m == Mode.SHELL) "$" else ">"
        input.hint = if (m == Mode.SHELL) "type a command…" else "text to send…"
        output.text = if (m == Mode.SHELL) shellBuf else serialBuf
        scrollToEnd()
        if (m == Mode.SHELL && !shell.isRunning) shell.start()
        updateStatus()
    }

    private fun updateStatus() {
        status.text = when (mode) {
            Mode.SHELL -> if (shell.isRunning) "● SH READY" else "○ SH STOPPED"
            Mode.SERIAL -> if (serial.isOpen) "● ${serial.driverName.uppercase(Locale.US)} @ $baud" else "○ NOT CONNECTED"
        }
        status.setTextColor(
            if ((mode == Mode.SHELL && shell.isRunning) || (mode == Mode.SERIAL && serial.isOpen)) Neo.NEON else Neo.MUTED
        )
        connectBtn.text = if (serial.isOpen) "DISCONNECT" else "CONNECT"
        act.styleNeoButton(connectBtn, !serial.isOpen)
    }

    // ------------------------------------------------------------ input

    private fun send() {
        val text = input.text.toString()
        input.setText("")
        if (text.isNotBlank()) {
            history.remove(text); history.add(text); historyPos = -1
        }
        when (mode) {
            Mode.SHELL -> {
                if (text.isBlank()) return
                if (text.trim() == "clear") { clear(); return }
                append(Mode.SHELL, "\n$ $text\n")
                shell.run(text)
                updateStatus()
            }
            Mode.SERIAL -> {
                if (!serial.isOpen) { host.toast("Connect a serial device first"); return }
                serial.write((text + ending).toByteArray(Charsets.UTF_8))
                append(Mode.SERIAL, "» $text\n")
            }
        }
    }

    private fun runQuick(cmd: String) {
        if (mode != Mode.SHELL) setMode(Mode.SHELL)
        append(Mode.SHELL, "\n$ $cmd\n")
        shell.run(cmd)
        updateStatus()
    }

    private fun recall() {
        if (history.isEmpty()) return
        historyPos = if (historyPos <= 0) history.size - 1 else historyPos - 1
        input.setText(history[historyPos])
        input.setSelection(input.text.length)
    }

    private fun interrupt() {
        when (mode) {
            Mode.SHELL -> {
                shell.restart()
                append(Mode.SHELL, "\n^C [stopped – fresh shell started]\n")
                updateStatus()
            }
            Mode.SERIAL -> if (serial.isOpen) {
                serial.write(byteArrayOf(3))
                append(Mode.SERIAL, "» ^C\n")
            }
        }
    }

    private fun quickCommands(): List<Pair<String, String>> {
        val gw = host.lastScan?.wiredGateway
        val list = mutableListOf(
            "IP ADDR" to "ip addr",
            "ROUTES" to "ip route",
            "IFCONFIG" to "ifconfig",
            "PING 8.8.8.8" to "ping -c 4 8.8.8.8"
        )
        if (gw != null) list += "PING ROUTER" to "ping -c 4 $gw"
        list += listOf(
            "USB BUS" to "ls -l /dev/bus/usb/*",
            "NETSTAT" to "netstat -tn 2>/dev/null || ss -tn",
            "MODEL" to "getprop ro.product.manufacturer; getprop ro.product.model; getprop ro.build.version.release",
            "KERNEL" to "uname -a",
            "CPU" to "cat /proc/cpuinfo | head -30",
            "MEMORY" to "free -h 2>/dev/null || head -5 /proc/meminfo",
            "STORAGE" to "df -h",
            "PROCESSES" to "ps -A | head -40",
            "TOOLS" to "toybox"
        )
        return list
    }

    // ------------------------------------------------------------ serial

    private fun toggleConnect() {
        if (serial.isOpen) disconnect("[disconnected]") else connect()
    }

    private fun connect() {
        val dev = selected
        if (dev == null) { pickDevice(); return }
        if (!host.usbManager.hasPermission(dev)) {
            append(Mode.SERIAL, "[asking for USB access…]\n")
            host.requestUsbAccess(dev) { connect() }
            return
        }
        append(Mode.SERIAL, "[opening ${dev.productName ?: dev.deviceName} @ $baud baud…]\n")
        val err = serial.open(dev, baud)
        if (err != null) append(Mode.SERIAL, "[$err]\n")
        else append(Mode.SERIAL, "[connected via ${serial.driverName} driver – 8N1, DTR/RTS on]\n")
        updateStatus()
    }

    private fun disconnect(msg: String) {
        val wasOpen = serial.isOpen
        serial.close()
        if (wasOpen) append(Mode.SERIAL, "$msg\n")
        updateStatus()
    }

    private fun pickDevice() {
        val list = host.lastScan?.serial.orEmpty()
        if (list.isEmpty()) {
            host.toast("No USB serial device detected")
            return
        }
        val names = list.map {
            "${it.name}  (${String.format(Locale.US, "%04X:%04X", it.device.vendorId, it.device.productId)})"
        }.toTypedArray()
        AlertDialog.Builder(act, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Serial device")
            .setItems(names) { _, i ->
                selected = list[i].device
                if (serial.isOpen) disconnect("[disconnected]")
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
                    append(Mode.SERIAL, if (err == null) "[speed set to $baud]\n" else "[$err]\n")
                }
                updateStatus()
            }
            .show()
    }

    private fun cycleEnding() {
        val options = listOf("\r\n" to "CRLF", "\n" to "LF", "\r" to "CR", "" to "NONE")
        val idx = options.indexOfFirst { it.first == ending }
        val next = options[(idx + 1) % options.size]
        ending = next.first
        endingBtn.text = "END ${next.second}"
    }

    private fun updateDeviceButton(scan: ScanResult) {
        val sel = selected
        val match = scan.serial.firstOrNull { it.device.deviceId == sel?.deviceId }
        deviceBtn.text = if (match != null) "${match.name.take(22).uppercase(Locale.US)} ▾" else "DEVICE ▾"
    }

    private fun decode(bytes: ByteArray): String =
        if (hex) bytes.joinToString(" ", postfix = "\n") { String.format(Locale.US, "%02X", it.toInt() and 0xFF) }
        else String(bytes, Charsets.UTF_8).replace("\r\n", "\n").replace('\r', '\n')

    // ------------------------------------------------------------ output

    private fun append(target: Mode, text: String) {
        val buf = if (target == Mode.SHELL) shellBuf else serialBuf
        buf.append(text)
        val trimmed = buf.length > 150_000
        if (trimmed) buf.delete(0, buf.length - 100_000)
        if (target == mode) {
            if (trimmed) output.text = buf else output.append(text)
            scrollToEnd()
        }
    }

    private fun clear() {
        if (mode == Mode.SHELL) shellBuf.setLength(0) else serialBuf.setLength(0)
        output.text = ""
    }

    private fun scrollToEnd() {
        outputScroll.post { outputScroll.scrollTo(0, output.bottom) }
    }
}
