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
import android.widget.TextView
import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Tab 2: a real terminal (cursor, colours, arrow keys, full-screen programs).
 *  ANDROID – the tablet's own shell and toolbox
 *  LINUX   – Alpine Linux under proot, with the apk package manager
 *  SERIAL  – a console on a USB serial device
 */
class TerminalPage(private val act: Activity, private val host: Host) : TerminalSessionClient, TerminalViewClient {

    private enum class Mode { ANDROID, LINUX, SSH, SERIAL }

    companion object {
        private const val TAG = "UsbcTerminal"
        const val DEFAULT_BOX = "https://box.fhsbatwork.com.my/s/FbJsemME8jPqcHP"
        private const val ESC = "\u001b"
        private const val GREEN = "$ESC[1;32m"
        private const val CYAN = "$ESC[36m"
        private const val YELLOW = "$ESC[33m"
        private const val RED = "$ESC[31m"
        private const val RESET = "$ESC[0m"

        init { TermTheme.init() }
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


    private var fontPx = sp(12f)

    private val serial = SerialSession(
        host.usbManager,
        onData = { bytes -> serialTerm?.let { feed(it, serialIncoming(bytes)) } },
        onError = { msg -> act.runOnUiThread { disconnect(msg) } }
    )

    // ------------------------------------------------------------ views

    private val root = act.vCol().apply { setPadding(act.dp(16), act.dp(6), act.dp(16), act.dp(8)) }
    val view: View get() = root

    private val androidTab = act.neoButton("ANDROID") { setMode(Mode.ANDROID) }
    private val linuxTab = act.neoButton("LINUX") { setMode(Mode.LINUX) }
    private val serialTab = act.neoButton("SERIAL") { setMode(Mode.SERIAL) }
    private val sshTab = act.neoButton("SSH") { setMode(Mode.SSH) }
    private var sshSession: TerminalSession? = null
    @Volatile private var sshChannel: com.jcraft.jsch.ChannelShell? = null
    @Volatile private var sshOut: java.io.OutputStream? = null
    /** One thread for typed input so keystrokes stay in order. */
    private val sshIo = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val status = act.neoText("", 9.5f, Neo.MUTED).apply { gravity = Gravity.END }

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

    // public IP box (tap = refresh, long-press = copy)
    private val ipTitle = act.label("PUBLIC IP")
    private val ipValue = act.neoText("…", 11.5f, Neo.NEON, bold = true, glow = true)
    private val ipBox = act.vCol().apply {
        background = act.panel(Neo.BG_2, Neo.NEON_DIM, 8)
        setPadding(act.dp(9), act.dp(2), act.dp(9), act.dp(3))
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = act.dp(28)
        isClickable = true
        addView(ipTitle)
        addView(ipValue)
        setOnClickListener { refreshPublicIp(force = true) }
        setOnLongClickListener { copyPublicIp(); true }
    }
    private var publicIp: PublicIp.Info? = null
    private var ipFetching = false
    private var lastIpFetch = 0L
    private var lastNetworkKey: String? = null

    private val boxButtons = act.hRow()
    private val sshKeyBtn = act.neoButton("🔑 SSH KEY") { pickSshKey("") }
    private val boxPrefs = act.prefs()

    private fun echoView() = echoBtn
    private fun hexView() = hexBtn

    init {
        terminalView.setTerminalViewClient(this)
        terminalView.setTextSize(fontPx)
        terminalView.setTypeface(Neo.MONO)

        val top = act.hRow()
        top.addView(androidTab, act.lp(wrap(), wrap(), r = 8))
        top.addView(linuxTab, act.lp(wrap(), wrap(), r = 8))
        top.addView(sshTab, act.lp(wrap(), wrap(), r = 8))
        top.addView(serialTab, act.lp(wrap(), wrap(), r = 12))
        top.addView(sshKeyBtn, act.lp(wrap(), wrap(), r = 12))
        top.addView(status.apply { isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.END }, act.lp(0, wrap(), 1f))
        root.addView(top, act.lp(match(), wrap(), t = 4))

        val top2 = act.hRow()
        top2.addView(ipBox, act.lp(wrap(), wrap(), r = 12))
        boxButtons.addView(act.neoButton("▶ SCRIPTS", primary = true) { showScripts("") }, act.lp(wrap(), wrap(), r = 6))
        lateinit var boxMenuBtn: TextView
        boxMenuBtn = act.neoButton("BOX ▾") { boxMenu(boxMenuBtn) }
        boxButtons.addView(boxMenuBtn, act.lp(wrap(), wrap()))
        top2.addView(boxButtons, act.lp(wrap(), wrap()))
        top2.addView(View(act), act.lp(0, 1, 1f))
        top2.addView(act.neoButton("A−") { changeFont(false) }, act.lp(wrap(), wrap(), r = 6))
        top2.addView(act.neoButton("A+") { changeFont(true) }, act.lp(wrap(), wrap(), r = 6))
        top2.addView(act.neoButton("RESET") { restartCurrent() })
        root.addView(top2, act.lp(match(), wrap(), t = 5))

        root.addView(shortcutScroll, act.lp(match(), wrap(), t = 5))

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
        root.addView(frame, act.lp(match(), 0, 1f, t = 6))

        setMode(Mode.ANDROID)
    }

    // ------------------------------------------------------------ public (called by MainActivity)

    fun onShown() {
        terminalView.requestFocus()
        refreshPublicIp(force = false)
    }

    /** Public IP changes when the active network changes; re-check then. */
    private fun checkNetworkChange() {
        val key = try { host.connectivity.activeNetwork?.toString() } catch (e: Exception) { null }
        if (key != lastNetworkKey) {
            lastNetworkKey = key
            refreshPublicIp(force = true)
        }
    }

    private fun refreshPublicIp(force: Boolean) {
        if (ipFetching) return
        if (!force && publicIp != null && System.currentTimeMillis() - lastIpFetch < 120_000) return
        ipFetching = true
        ipTitle.text = "PUBLIC IP · CHECKING"
        thread(name = "public-ip") {
            val info = PublicIp.fetch()
            act.runOnUiThread {
                ipFetching = false
                lastIpFetch = System.currentTimeMillis()
                publicIp = info
                if (info == null) {
                    ipTitle.text = "PUBLIC IP"
                    ipValue.text = "OFFLINE"
                    ipValue.setTextColor(Neo.AMBER)
                } else {
                    ipTitle.text = listOfNotNull("PUBLIC IP", info.country, info.org?.take(22))
                        .joinToString(" · ").uppercase(Locale.US)
                    ipValue.text = info.ip
                    ipValue.setTextColor(Neo.NEON)
                }
                NetInfo.savePublicIp(act, info)
            }
        }
    }

    private fun copyPublicIp() {
        val ip = publicIp?.ip ?: return
        val cb = act.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cb.setPrimaryClip(ClipData.newPlainText("public ip", ip))
        host.toast("Copied $ip")
    }

    fun onScan(scan: ScanResult) {
        val present = scan.serial.map { it.device.deviceId }.toSet()
        val openId = serial.device?.deviceId
        if (serial.isOpen && (openId == null || openId !in present)) disconnect("device unplugged")
        val sel = selected
        if (sel != null && sel.deviceId !in present) selected = null
        if (selected == null && scan.serial.size == 1) selected = scan.serial[0].device
        updateDeviceButton(scan)
        checkNetworkChange()
        if (mode != Mode.SERIAL) buildShortcuts()
        updateStatus()
    }

    /** Opens (or re-opens) the SSH shell on the tunnel's server. */
    fun openSsh() {
        if (mode == Mode.SSH && sshChannel?.isConnected == true) return
        if (sshChannel?.isConnected != true) { closeSsh(); sshSession = null }
        setMode(Mode.SSH)
    }

    // ------------------------------------------------------------ box: bash scripts + upload

    private fun boxClient(): BoxClient? = try {
        BoxClient(boxPrefs.getString("box_link", DEFAULT_BOX)!!, boxPrefs.getString("box_pass", "")!!)
    } catch (e: Exception) { host.toast("Box link: ${e.message}"); null }

    private fun boxDir() = java.io.File(linux.rootfs, "root/box")

    private fun dialog() = android.app.AlertDialog.Builder(act, android.R.style.Theme_Material_Dialog_Alert)

    /** Lists the box folder; scripts can be downloaded and run in LINUX. */
    private fun showScripts(path: String) {
        if (!linux.isInstalled) { host.toast("Linux is still being set up – try again in a moment"); return }
        val box = boxClient() ?: return
        host.toast("Reading box…")
        thread(name = "box-list") {
            val result = try { Result.success(box.list(path)) } catch (e: Exception) { Result.failure(e) }
            act.runOnUiThread {
                val entries = result.getOrNull()
                val saved = boxDir().listFiles()?.filter { it.isFile }?.sortedBy { it.name.lowercase() }.orEmpty()
                val labels = ArrayList<String>(); val actions = ArrayList<() -> Unit>()
                if (path.isNotEmpty()) { labels += "⬆  .. (back)"; actions += { showScripts(path.substringBeforeLast('/', "")) } }
                entries?.forEach { e ->
                    when {
                        e.isFolder -> { labels += "📁  ${e.name}/"; actions += { showScripts(e.path) } }
                        isScript(e.name) -> { labels += "▶  ${e.name}   ${size(e.size)}"; actions += { fetch(box, e, run = true) } }
                        else -> { labels += "·  ${e.name}   ${size(e.size)}  (save to /root/box)"; actions += { fetch(box, e, run = false) } }
                    }
                }
                if (saved.isNotEmpty()) saved.filter { isScript(it.name) }.forEach { f ->
                    labels += "↻  saved: ${f.name}"; actions += { confirmRun(f.name, f.readText()) }
                }
                val title = if (entries == null) "Box: ${result.exceptionOrNull()?.message}" else "Box › /${path}"
                if (labels.isEmpty()) { dialog().setTitle(title).setMessage("No files here yet. Use ⇪ UPLOAD to add a .sh script.").setPositiveButton("OK", null).show(); return@runOnUiThread }
                dialog().setTitle(title).setItems(labels.toTypedArray()) { _, i -> actions[i]() }.setNegativeButton("Close", null).show()
            }
        }
    }

    private fun boxMenu(anchor: View) {
        val m = android.widget.PopupMenu(act, anchor)
        m.menu.add(0, 1, 0, "▶  Scripts")
        m.menu.add(0, 2, 1, "⇪  Upload a file to the box")
        m.menu.add(0, 3, 2, "🔑  Use an SSH key from the box")
        m.menu.add(0, 4, 3, "⚙  Box link / password")
        m.setOnMenuItemClickListener {
            when (it.itemId) { 1 -> showScripts(""); 2 -> uploadToBox(); 3 -> pickSshKey(""); 4 -> boxSettings() }
            true
        }
        m.show()
    }

    // ------------------------------------------------------------ SSH key from the box

    private fun looksLikeKey(name: String): Boolean {
        val n = name.lowercase(Locale.US)
        if (n.endsWith(".pub") || n.endsWith(".sh") || n.endsWith(".txt") && !n.contains("key")) return false
        return n.startsWith("id_") || n.endsWith(".pem") || n.endsWith(".key") || n.endsWith(".ppk") || n.contains("key") || n.contains("rsa") || n.contains("ed25519")
    }

    /** Lists the box and lets the user pick a private key to install for Linux ssh and the TUNNEL tab. */
    private fun pickSshKey(path: String) {
        val box = boxClient() ?: return
        host.toast("Looking for SSH keys in the box…")
        thread(name = "box-keys") {
            val result = try { Result.success(box.list(path)) } catch (e: Exception) { Result.failure(e) }
            act.runOnUiThread {
                val entries = result.getOrNull()
                if (entries == null) { host.toast("Box: ${result.exceptionOrNull()?.message}"); return@runOnUiThread }
                val labels = ArrayList<String>(); val actions = ArrayList<() -> Unit>()
                if (path.isNotEmpty()) { labels += "⬆  .. (back)"; actions += { pickSshKey(path.substringBeforeLast('/', "")) } }
                entries.filter { it.isFolder }.forEach { e -> labels += "📁  ${e.name}/"; actions += { pickSshKey(e.path) } }
                val files = entries.filter { !it.isFolder }
                files.filter { looksLikeKey(it.name) }.forEach { e -> labels += "🔑  ${e.name}"; actions += { fetchKey(box, e, files) } }
                files.filter { !looksLikeKey(it.name) && !it.name.endsWith(".pub", true) }.forEach { e ->
                    labels += "·  ${e.name}"; actions += { fetchKey(box, e, files) }
                }
                if (labels.isEmpty()) {
                    dialog().setTitle("No files here").setMessage("Upload your private key (e.g. id_ed25519 or id_rsa) with BOX ▾ › Upload, then try again.")
                        .setPositiveButton("OK", null).show()
                    return@runOnUiThread
                }
                dialog().setTitle("Pick your SSH private key  (/${path})").setItems(labels.toTypedArray()) { _, i -> actions[i]() }
                    .setNegativeButton("Close", null).show()
            }
        }
    }

    private fun fetchKey(box: BoxClient, e: BoxClient.Entry, siblings: List<BoxClient.Entry>) {
        thread(name = "box-key") {
            try {
                val key = String(box.download(e.path), Charsets.UTF_8)
                val pub = siblings.firstOrNull { it.name.equals(e.name + ".pub", true) }?.let { String(box.download(it.path), Charsets.UTF_8) }
                act.runOnUiThread { installKey(e.name, key, pub) }
            } catch (ex: Exception) {
                act.runOnUiThread { host.toast("Download failed: ${ex.message}") }
            }
        }
    }

    private fun installKey(fileName: String, key: String, pub: String?) {
        val isOpenSsh = key.contains("PRIVATE KEY-----")
        val isPutty = key.startsWith("PuTTY-User-Key-File")
        if (!isOpenSsh && !isPutty) {
            dialog().setTitle("Not a private key").setMessage("$fileName doesn't look like an SSH private key (it should start with -----BEGIN … PRIVATE KEY-----).")
                .setPositiveButton("OK", null).show()
            return
        }
        // TUNNEL tab (app's own SSH) uses the key too – it understands OpenSSH, PEM and PuTTY keys
        host.setTunnelKey(key)

        val notes = StringBuilder("• TUNNEL tab and SSH tab now log in with this key.\n")
        if (isPutty) {
            notes.append("• This is a PuTTY (.ppk) key: Linux ssh can't use it directly. In PuTTYgen choose Conversions › Export OpenSSH key, upload that file and pick it here.\n")
        } else if (!linux.isInstalled) {
            notes.append("• Open TERMINAL › LINUX once, then pick the key again to use it with Linux ssh.\n")
        } else {
            try {
                val name = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
                val dir = java.io.File(linux.rootfs, "root/.ssh").apply { mkdirs() }
                android.system.Os.chmod(dir.absolutePath, "700".toInt(8))
                val f = java.io.File(dir, name)
                f.writeText(key.replace("\r\n", "\n").trimEnd() + "\n")
                android.system.Os.chmod(f.absolutePath, "600".toInt(8))
                if (pub != null) java.io.File(dir, "$name.pub").writeText(pub.trim() + "\n")
                val cfg = java.io.File(dir, "config")
                val line = "IdentityFile ~/.ssh/$name"
                val old = if (cfg.exists()) cfg.readText() else ""
                if (!old.contains(line)) {
                    cfg.writeText("Host *\n    $line\n    IdentitiesOnly no\n    StrictHostKeyChecking accept-new\n\n$old")
                }
                android.system.Os.chmod(cfg.absolutePath, "600".toInt(8))
                notes.append("• Linux: saved as ~/.ssh/$name (mode 600) and added to ~/.ssh/config – ssh and your scripts use it automatically.\n")
                if (key.contains("ENCRYPTED") || key.contains("Proc-Type: 4,ENCRYPTED")) notes.append("• The key has a passphrase: ssh will ask for it in the terminal; for TUNNEL enter it under KEY.\n")
            } catch (e: Exception) {
                notes.append("• Linux: could not save the key (${e.message}).\n")
            }
        }
        sshKeyBtn.text = "🔑 KEY ✓"
        act.styleNeoButton(sshKeyBtn, true)
        dialog().setTitle("SSH key installed: $fileName").setMessage(notes.toString().trim() + (pub?.let { "\n\nPublic key (put it in the server's ~/.ssh/authorized_keys):\n${it.trim()}" } ?: ""))
            .setPositiveButton("OK", null).show()
    }

    private fun isScript(name: String) = name.endsWith(".sh", true) || name.endsWith(".bash", true)

    private fun fetch(box: BoxClient, e: BoxClient.Entry, run: Boolean) {
        thread(name = "box-get") {
            try {
                val data = box.download(e.path)
                val dir = boxDir().apply { mkdirs() }
                val f = java.io.File(dir, e.name)
                f.writeBytes(data)
                f.setExecutable(true, false)
                act.runOnUiThread {
                    if (run) confirmRun(e.name, String(data, Charsets.UTF_8))
                    else host.toast("Saved to /root/box/${e.name}")
                }
            } catch (ex: Exception) {
                act.runOnUiThread { host.toast("Download failed: ${ex.message}") }
            }
        }
    }

    /** Shows the script before running it – scripts can change things on the tablet. */
    private fun confirmRun(name: String, text: String) {
        val preview = text.lines().take(40).joinToString("\n") + if (text.lines().size > 40) "\n…" else ""
        val tv = act.neoText(preview, 10.5f, Neo.TEXT).apply { setPadding(act.dp(18), act.dp(8), act.dp(18), act.dp(8)); setTextIsSelectable(true) }
        dialog().setTitle("Run $name?")
            .setView(android.widget.ScrollView(act).apply { addView(tv) })
            .setPositiveButton("RUN") { _, _ ->
                runInLinux("cd /root/box && { command -v bash >/dev/null || apk add -q bash; } && bash ${shellQuote(name)}")
            }
            .setNeutralButton("Copy path") { _, _ ->
                (act.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("path", "/root/box/$name"))
                host.toast("Copied /root/box/$name")
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun shellQuote(s: String) = "'" + s.replace("'", "'\\''") + "'"

    private fun uploadToBox() {
        val box = boxClient() ?: return
        val pick = android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(android.content.Intent.CATEGORY_OPENABLE).setType("*/*")
        host.startForResult(pick) { code, data ->
            val uri = data?.data ?: return@startForResult
            if (code != Activity.RESULT_OK) return@startForResult
            val name = act.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            } ?: "upload-${System.currentTimeMillis()}"
            host.toast("Uploading $name…")
            thread(name = "box-put") {
                val err = try {
                    val bytes = act.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
                    box.upload(name, bytes); null
                } catch (e: Exception) { e.message ?: "Upload failed" }
                act.runOnUiThread { host.toast(err ?: "Uploaded $name to the box") }
            }
        }
    }

    private fun boxSettings() {
        val col = act.vCol().apply { setPadding(act.dp(20), act.dp(8), act.dp(20), 0) }
        val link = android.widget.EditText(act).apply { hint = "https://server/s/TOKEN"; setText(boxPrefs.getString("box_link", DEFAULT_BOX)) }
        val pass = android.widget.EditText(act).apply {
            hint = "share password (if any)"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(boxPrefs.getString("box_pass", ""))
        }
        col.addView(link); col.addView(pass)
        dialog().setTitle("Box (Nextcloud/ownCloud share link)")
            .setMessage("Scripts (.sh) in this share appear under ▶ SCRIPTS. ⇪ UPLOAD needs a share that allows upload.")
            .setView(col)
            .setPositiveButton("Save") { _, _ ->
                boxPrefs.edit().putString("box_link", link.text.toString().trim()).putString("box_pass", pass.text.toString()).apply()
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun size(n: Long) = when {
        n >= 1 shl 20 -> String.format(Locale.US, "%.1f MB", n / 1048576.0)
        n >= 1024 -> String.format(Locale.US, "%.0f kB", n / 1024.0)
        else -> "$n B"
    }

    // ------------------------------------------------------------ commands run by Maya

    fun runForMaya(target: String, command: String, timeoutSec: Int, done: (String) -> Unit) {
        when (target) {
            "ssh" -> thread(name = "maya-ssh") {
                val r = try { host.tunnel.exec(command, timeoutSec) } catch (e: Exception) { "SSH error: ${e.message}" }
                act.runOnUiThread { done(r) }
            }
            "android" -> runCaptured(Mode.ANDROID, java.io.File(act.filesDir, ".maya"), java.io.File(act.filesDir, ".maya").absolutePath, command, timeoutSec, done)
            else -> {
                if (!linux.isInstalled) { done("Linux is not set up yet – Abang must open TERMINAL › LINUX once."); return }
                runCaptured(Mode.LINUX, java.io.File(linux.rootfs, "tmp/maya"), "/tmp/maya", command, timeoutSec, done)
            }
        }
    }

    /** Types the command in the visible terminal, tees its output to a file and reports it back. */
    private fun runCaptured(m: Mode, dir: java.io.File, shellDir: String, command: String, timeoutSec: Int, done: (String) -> Unit) {
        setMode(m)
        val s = sessionFor(m)
        if (!s.isRunning || s.isExternal) { done("The ${m.name.lowercase()} terminal is not ready yet – try again in a moment."); return }
        dir.mkdirs()
        val id = System.currentTimeMillis()
        java.io.File(dir, "$id.sh").writeText(command + "\n")
        val rc = java.io.File(dir, "$id.rc"); val out = java.io.File(dir, "$id.out")
        val first = command.lines().first().take(80).replace("'", "")
        s.write("printf '\\033[36m▶ Maya: %s\\033[0m\\n' '$first'; { if command -v bash >/dev/null 2>&1; then bash $shellDir/$id.sh; else sh $shellDir/$id.sh; fi; echo $? > $shellDir/$id.rc; } 2>&1 | tee $shellDir/$id.out\r")
        thread(name = "maya-run") {
            val deadline = System.currentTimeMillis() + timeoutSec * 1000L
            while (!rc.exists() && System.currentTimeMillis() < deadline) Thread.sleep(300)
            Thread.sleep(300)
            val code = if (rc.exists()) rc.readText().trim() else "still running after ${timeoutSec}s (Abang can press ^C / RESET)"
            var text = if (out.exists()) out.readText() else ""
            text = text.replace(Regex("\u001b\\[[0-9;?]*[A-Za-z]"), "").replace("\r", "")
            if (text.length > 6000) text = "…(first part cut)…\n" + text.takeLast(6000)
            if (rc.exists()) { java.io.File(dir, "$id.sh").delete(); rc.delete(); out.delete() }
            act.runOnUiThread { done("exit code $code\n$text") }
        }
    }

    /** Switches to LINUX and types a command (starts Linux if needed). */
    fun runInLinux(command: String) {
        setMode(Mode.LINUX)
        val s = linuxSession
        if (s == null || installing || s.isExternal) { host.toast("Linux is starting – run it again in a moment"); return }
        s.write(command + "\r")
    }

    fun openSerial(device: UsbDevice) {
        selected = device
        setMode(Mode.SERIAL)
        host.lastScan?.let { updateDeviceButton(it) }
        if (serial.isOpen && serial.device?.deviceId == device.deviceId) return
        connect()
    }

    fun shutdown() {
        closeSsh()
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
        act.styleNeoButton(sshTab, m == Mode.SSH)
        serialBar.visibility = if (m == Mode.SERIAL) View.VISIBLE else View.GONE
        (serialBar.parent as View).visibility = serialBar.visibility
        shortcutScroll.visibility = if (m == Mode.SERIAL || m == Mode.SSH) View.GONE else View.VISIBLE
        boxButtons.visibility = if (m == Mode.LINUX) View.VISIBLE else View.GONE
        sshKeyBtn.visibility = if (m == Mode.LINUX || m == Mode.SSH) View.VISIBLE else View.GONE
        buildShortcuts()
        attach(sessionFor(m))
        updateStatus()
        terminalView.requestFocus()
    }

    private fun sessionFor(m: Mode): TerminalSession = when (m) {
        Mode.ANDROID -> androidSession ?: newAndroidSession().also { androidSession = it }
        Mode.LINUX -> linuxSession ?: startLinux()
        Mode.SERIAL -> serialTerm ?: newSerialTerm().also { serialTerm = it }
        Mode.SSH -> sshSession ?: newSshSession().also { sshSession = it }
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
            Mode.SSH -> {
                closeSsh()
                sshSession = newSshSession()
                attach(sshSession!!)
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

    private fun closeSsh() {
        val ch = sshChannel
        sshChannel = null
        sshOut = null
        if (ch != null) thread { try { ch.disconnect() } catch (e: Exception) {} }
    }

    /** Terminal session wired to an SSH shell channel on the tunnel's server. */
    private fun newSshSession(): TerminalSession {
        var cols = 80; var rows = 24
        lateinit var s: TerminalSession
        s = TerminalSession.createExternal(object : TerminalSession.ExternalWriter {
            override fun onWrite(data: ByteArray, offset: Int, count: Int) {
                val out = sshOut ?: return
                val copy = data.copyOfRange(offset, offset + count)
                sshIo.execute { try { out.write(copy); out.flush() } catch (e: Exception) {} }
            }
            override fun onResize(columns: Int, rows2: Int) {
                cols = columns; rows = rows2
                val ch = sshChannel ?: return
                sshIo.execute { try { ch.setPtySize(columns, rows2, 0, 0) } catch (e: Exception) {} }
            }
        }, 5000, this)
        if (!host.tunnel.isConnected) {
            feed(s, "${YELLOW}SSH is not connected.$RESET\r\nConnect in the TUNNEL tab, then tap SSH SHELL there (or RESET here).\r\n")
            return s
        }
        feed(s, "${CYAN}Opening SSH shell…$RESET\r\n")
        thread(name = "ssh-shell") {
            try {
                val ch = host.tunnel.openShell(cols, rows)
                val input = ch.inputStream
                val output = ch.outputStream
                ch.connect(10_000)
                sshOut = output
                sshChannel = ch
                act.runOnUiThread { updateStatus() }
                val buf = ByteArray(8192)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    s.feed(buf, 0, n)
                }
                feed(s, "\r\n${YELLOW}[SSH shell closed – tap RESET to reconnect]$RESET\r\n")
            } catch (e: Exception) {
                feed(s, "\r\n${RED}SSH shell failed: ${e.message}$RESET\r\n")
            } finally {
                act.runOnUiThread { updateStatus() }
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
            Mode.SSH -> if (sshChannel?.isConnected == true) "● SSH ${host.tunnel.config?.let { "${it.user}@${it.host}" } ?: ""}" to true
                else "○ SSH CLOSED – RESET TO RECONNECT" to false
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
                    "NETINFO" to "netinfo", "MY IP" to "myip", "LSUSB" to "lsusb",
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
                "MY IP" to "myip",
                "SYSTEM" to "cat /etc/os-release; uname -a",
                "BASH" to "bash"
            )
            Mode.SERIAL, Mode.SSH -> mutableListOf()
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
    override fun readControlKey(): Boolean = false
    override fun readAltKey(): Boolean = false
    override fun readShiftKey(): Boolean = false
    override fun readFnKey(): Boolean = false

    override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, session: TerminalSession?): Boolean {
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
