package com.claude.usbcdetector

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.net.Network
import android.net.Uri
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ProgressBar

/** Tab 3: a simple web browser, handy for router admin pages over the wired link. */
@SuppressLint("SetJavaScriptEnabled")
class BrowserPage(private val act: Activity, private val host: Host) {

    private val root = act.vCol().apply { setPadding(act.dp(16), act.dp(6), act.dp(16), act.dp(12)) }
    val view: View get() = root

    private var wiredOnly = false
    private var viaTunnel = false
    /** Desktop view: desktop user agent, page zoomed out to fit. */
    private var desktop = act.prefs().getBoolean("browser_desktop", true)
    private var mobileUa = ""
    private val tunnelLabel = act.neoText("", 9.5f, Neo.NEON, bold = true)
    private var homeShown = true
    private var lastHomeHtml = ""

    private val urlBox = act.neoInput("search or type an address").apply {
        imeOptions = EditorInfo.IME_ACTION_GO
        inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
        setSelectAllOnFocus(true)
        setOnEditorActionListener { _, actionId, event ->
            val enter = event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN
            if (actionId == EditorInfo.IME_ACTION_GO || enter) { go(text.toString()); true } else false
        }
    }
    private val routeBtn = act.neoButton("ROUTE AUTO") { toggleRoute() }
    private val progressBar = ProgressBar(act, null, android.R.attr.progressBarStyleHorizontal).apply {
        max = 100
        progressTintList = ColorStateList.valueOf(Neo.NEON)
        progressBackgroundTintList = ColorStateList.valueOf(Neo.BG_2)
        visibility = View.INVISIBLE
    }

    val web: WebView = WebView(act).apply {
        setBackgroundColor(Neo.BG)
        settings.apply {
            mobileUa = userAgentString
            if (desktop) userAgentString = desktopUa(mobileUa)
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = true
            displayZoomControls = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            setSupportMultipleWindows(false)
        }
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                val scheme = uri.scheme?.lowercase() ?: return false
                if (scheme == "http" || scheme == "https" || scheme == "about" || scheme == "data") return false
                return try {
                    act.startActivity(
                        if (scheme == "intent") Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME)
                        else Intent(Intent.ACTION_VIEW, uri)
                    ); true
                } catch (e: Exception) {
                    host.toast("No app can open $scheme: links"); true
                }
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                if (url != null && !url.startsWith("data:") && !url.startsWith("about:")) {
                    homeShown = false
                    if (!urlBox.hasFocus()) urlBox.setText(url)
                }
            }
        }
        webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                progressBar.progress = newProgress
                progressBar.visibility = if (newProgress in 1..99) View.VISIBLE else View.INVISIBLE
            }
        }
        setDownloadListener { url, _, _, _, _ ->
            try { act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (e: Exception) { host.toast("Can't download this file") }
        }
    }

    init {
        val bar = act.hRow()
        bar.addView(act.neoButton("◀") { if (web.canGoBack()) web.goBack() }, act.lp(wrap(), wrap(), r = 6))
        bar.addView(act.neoButton("▶") { if (web.canGoForward()) web.goForward() }, act.lp(wrap(), wrap(), r = 6))
        bar.addView(act.neoButton("⟳") { if (homeShown) showHome() else web.reload() }, act.lp(wrap(), wrap(), r = 6))
        bar.addView(act.neoButton("⌂") { showHome() }, act.lp(wrap(), wrap(), r = 8))
        bar.addView(urlBox, act.lp(0, wrap(), 1f, r = 8))
        bar.addView(act.neoButton("GO", primary = true) { go(urlBox.text.toString()) })
        root.addView(bar, act.lp(match(), wrap(), t = 6))

        val bar2 = act.hRow()
        bar2.addView(act.neoButton("ROUTER") { openRouter() }, act.lp(wrap(), wrap(), r = 8))
        bar2.addView(routeBtn, act.lp(wrap(), wrap(), r = 8))
        bar2.addView(act.neoToggle("DESKTOP", desktop) { on -> setDesktop(on) }, act.lp(wrap(), wrap(), r = 8))
        bar2.addView(tunnelLabel, act.lp(wrap(), wrap(), r = 8))
        bar2.addView(act.neoText("AUTO = Android picks the network · WIRED = force the USB/Ethernet link", 9f, Neo.MUTED), act.lp(0, wrap(), 1f))
        root.addView(bar2, act.lp(match(), wrap(), t = 8))

        root.addView(progressBar, act.lp(match(), act.dp(3), t = 8))
        val frame = FrameLayout(act).apply {
            background = act.panel(Neo.BG_2, Neo.NEON_DIM, 16)
            setPadding(act.dp(2), act.dp(2), act.dp(2), act.dp(2))
            addView(web, FrameLayout.LayoutParams(match(), match()))
        }
        root.addView(frame, act.lp(match(), 0, 1f, t = 4))
        showHome()
    }

    // ------------------------------------------------------------ public

    fun open(url: String) = go(url)

    /** Back button: returns true if the browser handled it. */
    fun goBack(): Boolean {
        if (web.canGoBack()) { web.goBack(); return true }
        if (!homeShown) { showHome(); return true }
        return false
    }

    fun onScan(scan: ScanResult) {
        if (homeShown) showHome(force = false)
        if (wiredOnly && wiredNetwork(scan) == null) {
            wiredOnly = false
            bind(null)
            updateRouteButton()
            host.toast("Wired link gone – browser back on AUTO")
        }
    }

    /** Sends all browser traffic through the SSH tunnel's HTTP proxy (port), or direct (null). */
    fun setProxy(port: Int?) {
        if (!androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.PROXY_OVERRIDE)) {
            if (port != null) host.toast("This tablet's WebView can't use a proxy – update Android System WebView")
            return
        }
        val exec = java.util.concurrent.Executor { it.run() }
        try {
            if (port != null) {
                val cfg = androidx.webkit.ProxyConfig.Builder().addProxyRule("127.0.0.1:$port").build()
                androidx.webkit.ProxyController.getInstance().setProxyOverride(cfg, exec) { act.runOnUiThread { web.reload() } }
            } else {
                androidx.webkit.ProxyController.getInstance().clearProxyOverride(exec) {}
            }
            viaTunnel = port != null
            tunnelLabel.text = if (viaTunnel) "● VIA SSH TUNNEL" else ""
        } catch (e: Exception) {
            host.toast("Proxy error: ${e.message}")
        }
    }

    private fun desktopUa(ua: String): String =
        ua.replace(Regex("\\(Linux; Android[^)]*\\)"), "(X11; Linux x86_64)")
            .replace(" Mobile", "").replace("Version/4.0 ", "")

    private fun setDesktop(on: Boolean) {
        desktop = on
        act.prefs().edit().putBoolean("browser_desktop", on).apply()
        web.settings.userAgentString = if (on) desktopUa(mobileUa) else mobileUa
        web.settings.loadWithOverviewMode = true
        web.settings.useWideViewPort = true
        if (homeShown) showHome() else web.reload()
    }

    fun onPause() = web.onPause()
    fun onResume() = web.onResume()
    fun destroy() {
        bind(null)
        web.destroy()
    }

    // ------------------------------------------------------------ navigation

    private fun go(raw: String) {
        val t = raw.trim()
        if (t.isEmpty()) return
        val url = when {
            t.contains("://") || t.startsWith("about:") -> t
            Regex("^\\d{1,3}(\\.\\d{1,3}){3}(:\\d+)?(/.*)?$").matches(t) -> "http://$t"
            t.startsWith("localhost") -> "http://$t"
            !t.contains(' ') && t.contains('.') -> "https://$t"
            else -> "https://www.google.com/search?q=" + Uri.encode(t)
        }
        homeShown = false
        urlBox.setText(url)
        urlBox.clearFocus()
        (act.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
            .hideSoftInputFromWindow(urlBox.windowToken, 0)
        web.loadUrl(url)
    }

    private fun openRouter() {
        val gw = host.lastScan?.wiredGateway
            ?: host.lastScan?.links?.firstNotNullOfOrNull { it.gateways.firstOrNull() }
        if (gw != null) go("http://$gw") else {
            host.toast("No wired gateway found – trying 192.168.1.1")
            go("http://192.168.1.1")
        }
    }

    private fun toggleRoute() {
        if (!wiredOnly) {
            val net = host.lastScan?.let { wiredNetwork(it) }
            if (net == null) { host.toast("No wired network is up"); return }
            if (bind(net)) { wiredOnly = true; host.toast("Browser now uses the wired link") }
        } else {
            bind(null); wiredOnly = false; host.toast("Browser back on AUTO")
        }
        updateRouteButton()
    }

    private fun updateRouteButton() {
        routeBtn.text = if (wiredOnly) "ROUTE WIRED" else "ROUTE AUTO"
        act.styleNeoButton(routeBtn, wiredOnly)
    }

    private fun wiredNetwork(scan: ScanResult): Network? =
        scan.links.firstOrNull { it.addresses.isNotEmpty() }?.network

    private fun bind(net: Network?): Boolean = try {
        host.connectivity.bindProcessToNetwork(net)
    } catch (e: Exception) {
        host.toast("Could not switch network: ${e.message}"); false
    }

    // ------------------------------------------------------------ start page

    private fun showHome(force: Boolean = true) {
        homeShown = true
        urlBox.setText("")
        val scan = host.lastScan
        val gw = scan?.wiredGateway
        val links = scan?.links.orEmpty()
        val linkInfo = if (links.isEmpty()) "NO WIRED LINK" else links.joinToString(" · ") {
            "${it.interfaceName ?: "wired"} ${it.addresses.firstOrNull { a -> !a.contains(':') } ?: "no IP"}"
        }
        val tiles = buildString {
            if (gw != null) append(tile("http://$gw", "ROUTER", gw))
            append(tile("http://192.168.1.1", "192.168.1.1", "common router"))
            append(tile("http://192.168.0.1", "192.168.0.1", "common router"))
            append(tile("http://10.0.0.1", "10.0.0.1", "common router"))
            append(tile("https://www.google.com", "GOOGLE", "search"))
            append(tile("https://fast.com", "FAST.COM", "speed test"))
            append(tile("https://github.com/anuarjohari1977/claude", "GITHUB", "your repo"))
        }
        val html = """
            <!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
            <style>
              *{box-sizing:border-box} body{margin:0;min-height:100vh;background:#030d08;color:#d9ffec;
                font-family:monospace;padding:28px;
                background-image:linear-gradient(rgba(0,229,138,.06) 1px,transparent 1px),
                                 linear-gradient(90deg,rgba(0,229,138,.06) 1px,transparent 1px);
                background-size:28px 28px}
              h1{margin:0;font-size:28px;color:#00e58a;letter-spacing:.12em;text-shadow:0 0 14px #00e58a}
              .sub{color:#6fa88b;margin:6px 0 24px;font-size:12px;letter-spacing:.1em}
              .grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(170px,1fr));gap:12px}
              a{display:block;text-decoration:none;color:#00e58a;background:#082016;border:1px solid #16503a;
                padding:16px;clip-path:polygon(12px 0,100% 0,100% calc(100% - 12px),calc(100% - 12px) 100%,0 100%,0 12px)}
              a:active{background:#0c2c1e;border-color:#00e58a}
              a b{display:block;font-size:15px;letter-spacing:.08em;text-shadow:0 0 8px rgba(0,229,138,.6)}
              a span{color:#6fa88b;font-size:11px}
            </style></head><body>
            <h1>◢ NET BROWSER</h1>
            <div class="sub">${esc(linkInfo)}</div>
            <div class="grid">$tiles</div>
            </body></html>
        """.trimIndent()
        if (!force && html == lastHomeHtml) return
        lastHomeHtml = html
        web.loadDataWithBaseURL("about:blank", html, "text/html", "utf-8", null)
    }

    private fun tile(href: String, title: String, sub: String) =
        "<a href=\"${esc(href)}\"><b>${esc(title)}</b><span>${esc(sub)}</span></a>"

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
