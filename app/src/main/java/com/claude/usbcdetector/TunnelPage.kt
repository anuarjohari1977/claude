package com.claude.usbcdetector

import android.app.Activity
import android.app.AlertDialog
import android.text.InputType
import android.view.Gravity
import android.view.View
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/** Tab: SSH tunnel – connect, proxies for browser/apps, port forwards, SSH shell. */
class TunnelPage(private val act: Activity, private val host: Host) {

    private val tunnel get() = host.tunnel
    private val prefs = act.prefs()
    private val console = Console(act, 2000)

    private val root = act.vCol().apply { setPadding(act.dp(16), act.dp(6), act.dp(16), act.dp(10)) }
    val view: View get() = root

    private val hostIn = act.neoInput("server or IP").apply { setText(prefs.getString("ssh_host", "")) }
    private val portIn = act.neoInput("22").apply { setText(prefs.getString("ssh_port", "22")); inputType = InputType.TYPE_CLASS_NUMBER }
    private val userIn = act.neoInput("user").apply { setText(prefs.getString("ssh_user", "")) }
    private val passIn = act.neoInput("password").apply {
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        setText(if (prefs.getBoolean("ssh_remember", false)) prefs.getString("ssh_pass", "") else "")
    }
    private var privateKey: String? = prefs.getString("ssh_key", null)
    private var passphrase: String? = null
    private var remember = prefs.getBoolean("ssh_remember", false)

    private val status = act.neoText("○ NOT CONNECTED", 11f, Neo.MUTED, bold = true)
    private val stats = act.neoText("", 9.5f, Neo.MUTED)
    private val connectBtn = act.neoButton("CONNECT", primary = true) { toggleConnect() }
    private val keyBtn = act.neoButton("KEY") { editKey() }
    private val proxyBtn = act.neoButton("PROXIES OFF") { toggleProxies() }
    private val browserBtn = act.neoButton("BROWSER: DIRECT") { toggleBrowser() }
    private val forwardsRow = act.hRow()
    private var browserViaTunnel = false
    private var busy = false

    init {
        // connection form
        val form = act.hRow(Gravity.BOTTOM)
        form.addField(act.field("SSH SERVER", hostIn, 2.2f))
        form.addField(act.field("PORT", portIn, 0.7f))
        form.addField(act.field("USER", userIn, 1.2f))
        form.addField(act.field("PASSWORD", passIn, 1.4f, right = 0))
        root.addView(form, act.lp(match(), wrap(), t = 8))
        val formButtons = act.hRow()
        formButtons.addView(keyBtn, act.lp(wrap(), wrap(), r = 8))
        formButtons.addView(act.neoToggle("REMEMBER", remember) { remember = it; save() }, act.lp(wrap(), wrap(), r = 8))
        formButtons.addView(connectBtn, act.lp(wrap(), wrap(), r = 8))
        formButtons.addView(act.neoButton("FORGET KEY") { forgetHostKey() }, act.lp(wrap(), wrap(), r = 8))
        formButtons.addView(act.neoButton("SSH SHELL ▶") { if (tunnel.isConnected) host.openSshShell() else host.toast("Connect first") })
        root.addView(android.widget.HorizontalScrollView(act).apply { isHorizontalScrollBarEnabled = false; addView(formButtons) }, act.lp(match(), wrap(), t = 8))

        val stRow = act.hRow()
        stRow.addView(status, act.lp(wrap(), wrap(), r = 14))
        stRow.addView(stats, act.lp(0, wrap(), 1f))
        root.addView(stRow, act.lp(match(), wrap(), t = 10))

        // proxies + forwards
        val use = act.hRow()
        use.addView(act.label("USE THE TUNNEL"), act.lp(wrap(), wrap(), r = 12))
        use.addView(proxyBtn, act.lp(wrap(), wrap(), r = 8))
        use.addView(browserBtn, act.lp(wrap(), wrap(), r = 8))
        use.addView(act.neoButton("+ PORT FORWARD") { addForwardDialog() }, act.lp(wrap(), wrap(), r = 8))
        use.addView(act.neoButton("VNC ▶") { host.toast("Open the VNC tab and tick VIA TUNNEL") }, act.lp(wrap(), wrap()))
        root.addView(android.widget.HorizontalScrollView(act).apply { isHorizontalScrollBarEnabled = false; addView(use) }, act.lp(match(), wrap(), t = 10))
        root.addView(android.widget.HorizontalScrollView(act).apply { isHorizontalScrollBarEnabled = false; addView(forwardsRow) }, act.lp(match(), wrap(), t = 6))

        root.addView(examples(), act.lp(match(), wrap(), t = 6))

        root.addView(console.view, act.lp(match(), 0, 1f, t = 8))

        loadForwards()
        console.print("${NetScanner.G}◢ SSH TUNNEL${NetScanner.N}\r\n")
        console.print("Fill in your SSH server and tap CONNECT. Password or private key (KEY) both work.\r\n\r\n")
        refreshUi()
    }

    /** Example commands to type (tap a line to copy it). */
    private fun examples(): View {
        val list = listOf(
            "# 1. On the computer you connect to (Ubuntu/Debian): turn on SSH" to false,
            "sudo apt install -y openssh-server && sudo systemctl enable --now ssh" to true,
            "# 2. Find that computer's IP address – put it in SSH SERVER" to false,
            "hostname -I" to true,
            "# 3. After PROXIES ON, in TERMINAL › LINUX: check you go out via the server" to false,
            "curl --socks5-hostname 127.0.0.1:1080 https://ifconfig.me" to true,
            "export http_proxy=http://127.0.0.1:8118 https_proxy=http://127.0.0.1:8118" to true,
            "# 4. VNC safely: on the computer start VNC for local use only …" to false,
            "x11vnc -localhost -display :0 -usepw -forever" to true,
            "# … then here: + PORT FORWARD 5901 → 127.0.0.1:5900, VNC tab → 127.0.0.1 port 5901" to false,
            "# 5. The same tunnel typed by hand (TERMINAL › LINUX, after: apk add openssh-client)" to false,
            "ssh -D 1080 -L 5901:127.0.0.1:5900 user@server" to true
        )
        val box = act.vCol().apply {
            background = act.panel(Neo.BG_2, Neo.LINE, 8)
            setPadding(act.dp(10), act.dp(6), act.dp(10), act.dp(6))
        }
        box.addView(act.label("EXAMPLE COMMANDS · TAP TO COPY"), act.lp(wrap(), wrap(), b = 3))
        for ((text, isCmd) in list) {
            box.addView(act.neoText(if (isCmd) "$ $text" else text, 10.5f, if (isCmd) Neo.NEON else Neo.MUTED).apply {
                if (isCmd) setOnClickListener {
                    (act.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                        .setPrimaryClip(android.content.ClipData.newPlainText("command", text))
                    host.toast("Copied: $text")
                }
                setPadding(0, act.dp(1), 0, act.dp(1))
            })
        }
        return box
    }

    // ------------------------------------------------------------ actions

    private fun toggleConnect() {
        if (busy) return
        if (tunnel.isConnected) {
            busy = true
            thread { tunnel.disconnect(); act.runOnUiThread { busy = false; if (browserViaTunnel) toggleBrowser(); refreshUi(); host.onTunnelChanged() } }
            return
        }
        val h = hostIn.text.toString().trim()
        val u = userIn.text.toString().trim()
        if (h.isEmpty() || u.isEmpty()) { host.toast("Enter server and user"); return }
        val port = portIn.text.toString().toIntOrNull() ?: 22
        save()
        busy = true
        connectBtn.text = "CONNECTING…"
        val cfg = SshTunnel.Config(h, port, u, passIn.text.toString().ifEmpty { null }, privateKey, passphrase)
        thread(name = "ssh-connect") {
            val err = try { tunnel.connect(cfg); null } catch (e: Exception) { e.message ?: "Connection failed" }
            act.runOnUiThread {
                busy = false
                if (err != null) log("${NetScanner.R}✗ $err${NetScanner.N}")
                refreshUi()
                host.onTunnelChanged()
            }
        }
    }

    private fun toggleProxies() {
        if (!tunnel.isConnected) { host.toast("Connect first"); return }
        if (tunnel.proxiesRunning) {
            if (browserViaTunnel) toggleBrowser()
            tunnel.stopProxies()
        } else {
            try { tunnel.startProxies(1080, 8118) } catch (e: Exception) { log("${NetScanner.R}Proxy failed: ${e.message}${NetScanner.N}") }
        }
        refreshUi()
    }

    private fun toggleBrowser() {
        if (!browserViaTunnel) {
            if (!tunnel.isConnected) { host.toast("Connect first"); return }
            if (!tunnel.proxiesRunning) try { tunnel.startProxies(1080, 8118) } catch (e: Exception) { log("Proxy failed: ${e.message}"); return }
            host.setBrowserProxy(tunnel.httpPort)
            browserViaTunnel = true
            log("Browser now goes through the SSH tunnel")
        } else {
            host.setBrowserProxy(null)
            browserViaTunnel = false
            log("Browser back to direct connection")
        }
        refreshUi()
    }

    private fun editKey() {
        val col = act.vCol().apply { setPadding(act.dp(20), act.dp(10), act.dp(20), 0) }
        val keyIn = android.widget.EditText(act).apply {
            hint = "-----BEGIN OPENSSH PRIVATE KEY-----"
            setText(privateKey ?: "")
            minLines = 5; maxLines = 10; textSize = 11f; typeface = Neo.MONO
        }
        val phraseIn = android.widget.EditText(act).apply {
            hint = "key passphrase (if any)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        col.addView(keyIn); col.addView(phraseIn)
        AlertDialog.Builder(act, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Private key (optional)")
            .setView(col)
            .setPositiveButton("Use key") { _, _ ->
                privateKey = keyIn.text.toString().trim().ifEmpty { null }
                passphrase = phraseIn.text.toString().ifEmpty { null }
                save(); refreshUi()
            }
            .setNeutralButton("Remove key") { _, _ -> privateKey = null; passphrase = null; save(); refreshUi() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun forgetHostKey() {
        val h = hostIn.text.toString().trim()
        if (h.isEmpty()) return
        val port = portIn.text.toString().toIntOrNull() ?: 22
        tunnel.forgetHostKey(if (port == 22) h else "[$h]:$port")
    }

    private fun addForwardDialog() {
        val col = act.vCol().apply { setPadding(act.dp(20), act.dp(10), act.dp(20), 0) }
        val local = android.widget.EditText(act).apply { hint = "local port on this tablet, e.g. 5901"; inputType = InputType.TYPE_CLASS_NUMBER }
        val rhost = android.widget.EditText(act).apply { hint = "remote host (as seen from SSH server), e.g. 127.0.0.1" }
        val rport = android.widget.EditText(act).apply { hint = "remote port, e.g. 5900"; inputType = InputType.TYPE_CLASS_NUMBER }
        col.addView(local); col.addView(rhost); col.addView(rport)
        AlertDialog.Builder(act, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Port forward (-L)")
            .setView(col)
            .setPositiveButton("Add") { _, _ ->
                val l = local.text.toString().toIntOrNull()
                val rp = rport.text.toString().toIntOrNull()
                val rh = rhost.text.toString().trim().ifEmpty { "127.0.0.1" }
                if (l == null || rp == null || l !in 1024..65535) { host.toast("Local port must be 1024–65535"); return@setPositiveButton }
                thread {
                    tunnel.addForward(SshTunnel.Forward(l, rh, rp))
                    act.runOnUiThread { saveForwards(); refreshUi() }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ------------------------------------------------------------ state

    /** Key chosen from the box (TERMINAL › 🔑 SSH KEY). Kept on the tablet so it works next time. */
    fun setPrivateKey(key: String) {
        privateKey = key
        prefs.edit().putString("ssh_key", key).apply()
        refreshUi()
    }

    fun refreshUi() {
        val on = tunnel.isConnected
        val cfg = tunnel.config
        status.text = if (on && cfg != null) "● CONNECTED ${cfg.user}@${cfg.host}" else "○ NOT CONNECTED"
        status.setTextColor(if (on) Neo.NEON else Neo.MUTED)
        if (!busy) connectBtn.text = if (on) "DISCONNECT" else "CONNECT"
        act.styleNeoButton(connectBtn, !on)
        keyBtn.text = if (privateKey != null) "KEY ✓" else "KEY"
        proxyBtn.text = if (tunnel.proxiesRunning) "PROXIES ON :1080 :8118" else "PROXIES OFF"
        act.styleNeoButton(proxyBtn, tunnel.proxiesRunning)
        browserBtn.text = if (browserViaTunnel) "BROWSER: VIA TUNNEL" else "BROWSER: DIRECT"
        act.styleNeoButton(browserBtn, browserViaTunnel)
        val conns = tunnel.connections
        val active = conns.count { it.ended == 0L }
        val up = conns.sumOf { it.up.get() }; val down = conns.sumOf { it.down.get() }
        stats.text = if (on) "${conns.size} connections ($active open) · ↑ ${bytes(up)} ↓ ${bytes(down)}" +
            (tunnel.hostKeyFingerprint?.let { " · key $it" } ?: "") else ""

        forwardsRow.removeAllViews()
        for (f in tunnel.forwards) {
            forwardsRow.addView(act.neoButton("127.0.0.1:${f.localPort} → ${f.remoteHost}:${f.remotePort}  ✕") {
                AlertDialog.Builder(act, android.R.style.Theme_Material_Dialog_Alert)
                    .setMessage("Remove forward ${f.localPort}?")
                    .setPositiveButton("Remove") { _, _ -> thread { tunnel.removeForward(f.localPort); act.runOnUiThread { saveForwards(); refreshUi() } } }
                    .setNegativeButton("Keep", null).show()
            }, act.lp(wrap(), wrap(), r = 8))
        }
    }

    /** Called every couple of seconds while visible: prints new connections. */
    private var shownConn = 0L
    fun tick() {
        for (c in tunnel.connections) {
            if (c.id > shownConn && (c.ended != 0L || System.currentTimeMillis() - c.started > 1500)) {
                shownConn = c.id
                val t = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(c.started))
                val e = c.error?.let { " ${NetScanner.R}✗ $it${NetScanner.N}" } ?: ""
                console.print("${NetScanner.D}$t${NetScanner.N} ${NetScanner.C}${c.via}${NetScanner.N} ${c.target}$e\r\n")
            }
        }
        refreshUi()
    }

    fun log(msg: String) {
        val t = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        console.print("${NetScanner.D}$t${NetScanner.N} $msg\r\n")
    }

    private fun save() {
        prefs.edit()
            .putString("ssh_host", hostIn.text.toString().trim())
            .putString("ssh_port", portIn.text.toString().trim())
            .putString("ssh_user", userIn.text.toString().trim())
            .putBoolean("ssh_remember", remember)
            .putString("ssh_pass", if (remember) passIn.text.toString() else "")
            .putString("ssh_key", privateKey)
            .apply()
    }

    private fun saveForwards() {
        prefs.edit().putString("ssh_forwards", tunnel.forwards.joinToString(";") { "${it.localPort},${it.remoteHost},${it.remotePort}" }).apply()
    }

    private fun loadForwards() {
        prefs.getString("ssh_forwards", "")!!.split(';').filter { it.isNotBlank() }.forEach {
            val p = it.split(',')
            if (p.size == 3) tunnel.forwards += SshTunnel.Forward(p[0].toIntOrNull() ?: return@forEach, p[1], p[2].toIntOrNull() ?: return@forEach)
        }
    }

    private fun bytes(n: Long) = when {
        n > 1_000_000_000 -> String.format(Locale.US, "%.1f GB", n / 1e9)
        n > 1_000_000 -> String.format(Locale.US, "%.1f MB", n / 1e6)
        n > 1_000 -> String.format(Locale.US, "%.1f kB", n / 1e3)
        else -> "$n B"
    }
}
