package my.anuarjohari.testlab

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.text.InputType
import android.view.Gravity
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.webkit.CookieManager
import android.webkit.HttpAuthHandler
import android.webkit.JavascriptInterface
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import android.widget.Toolbar
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

/**
 * AnuarJohari_TestLAB untuk Android.
 * Membuka portal TestLAB dalam WebView, dengan sokongan muat naik fail, muat turun laporan,
 * log masuk pelayan pratonton (HTTP Basic), tetingkap pratonton dalam app, dan kemas kini dari GitHub.
 */
class MainActivity : Activity() {

    private lateinit var prefs: SharedPreferences
    private lateinit var web: WebView
    private lateinit var toolbar: Toolbar
    private lateinit var progress: ProgressBar
    private lateinit var content: FrameLayout
    private lateinit var errorView: LinearLayout
    private lateinit var errorText: TextView
    private var popup: WebView? = null
    private var mayaView: WebView? = null
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var pendingDownload: (() -> Unit)? = null
    private val authTried = HashMap<String, Int>()
    private val main = Handler(Looper.getMainLooper())
    /** Token rawak sesi: hanya halaman portal (asal yang sama) menerimanya, bukan halaman pratonton ujian. */
    private val bridgeToken = UUID.randomUUID().toString()
    private val mayaJobs = ConcurrentHashMap<String, Maya.Job>()

    private val portalUrl: String
        get() = prefs.getString(KEY_URL, null)?.takeIf { it.isNotBlank() } ?: BuildConfig.DEFAULT_URL

    // ------------------------------------------------------------------ kitaran hidup
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("testlab", Context.MODE_PRIVATE)
        buildLayout()
        if (savedInstanceState != null) web.restoreState(savedInstanceState)
        else web.loadUrl(portalUrl)
        if (prefs.getBoolean(KEY_AUTO_UPDATE, true)) checkUpdate(silent = true)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    override fun onPause() {
        super.onPause()
        CookieManager.getInstance().flush()
        web.onPause()
    }

    override fun onResume() {
        super.onResume()
        web.onResume()
    }

    override fun onDestroy() {
        popup?.destroy()
        web.destroy()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ susun atur
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    @SuppressLint("SetJavaScriptEnabled")
    private fun buildLayout() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getColor(R.color.bg))
        }
        toolbar = Toolbar(this).apply {
            setBackgroundColor(getColor(R.color.panel))
            setTitleTextColor(getColor(R.color.text))
            setSubtitleTextColor(getColor(R.color.muted))
            minimumHeight = dp(48)
        }
        setActionBar(toolbar)
        title = "AnuarJohari_TestLAB"
        toolbar.subtitle = Uri.parse(portalUrl).host
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressTintList = android.content.res.ColorStateList.valueOf(getColor(R.color.accent))
            visibility = View.GONE
        }
        content = FrameLayout(this)
        web = newWebView(isPopup = false)
        // Jambatan Maya hanya pada WebView utama (bukan tetingkap pratonton yang memuatkan kod ujian).
        web.addJavascriptInterface(Bridge(), "TestLabApp")
        content.addView(web, FrameLayout.LayoutParams(-1, -1))
        errorView = buildErrorView()
        content.addView(errorView, FrameLayout.LayoutParams(-1, -1))

        root.addView(toolbar, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(progress, LinearLayout.LayoutParams(-1, dp(3)))
        root.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)

        // Android 15 memaparkan app hingga ke tepi skrin: elak bar status, bar navigasi dan papan kekunci.
        root.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val b = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime() or WindowInsets.Type.displayCutout())
                v.setPadding(b.left, b.top, b.right, b.bottom)
                WindowInsets.CONSUMED
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
                @Suppress("DEPRECATION")
                insets.consumeSystemWindowInsets()
            }
        }
    }

    private fun buildErrorView(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setPadding(dp(28), dp(28), dp(28), dp(28))
        setBackgroundColor(getColor(R.color.bg))
        visibility = View.GONE
        addView(TextView(context).apply {
            text = "▲"
            textSize = 44f
            setTextColor(getColor(R.color.accent))
            gravity = Gravity.CENTER
        })
        errorText = TextView(context).apply {
            textSize = 15f
            setTextColor(getColor(R.color.text))
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(20))
        }
        addView(errorText)
        addView(Button(context).apply {
            text = "Cuba lagi"
            setOnClickListener { errorView.visibility = View.GONE; web.reload() }
        })
        addView(Button(context).apply {
            text = "Tetapan portal"
            setOnClickListener { showSettings() }
        })
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun newWebView(isPopup: Boolean): WebView = WebView(this).apply {
        setBackgroundColor(getColor(R.color.bg))
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = true
            displayZoomControls = false
            setSupportZoom(true)
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = true
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            mediaPlaybackRequiresUserGesture = false
            userAgentString = "$userAgentString TestLABApp/${BuildConfig.VERSION_NAME}"
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
        webViewClient = Client(isPopup)
        webChromeClient = Chrome()
        setDownloadListener { url, ua, disposition, mime, _ -> download(url, ua, disposition, mime) }
    }

    // ------------------------------------------------------------------ butang kembali
    @Deprecated("Masih dipanggil kerana app tidak mendaftar OnBackInvokedCallback")
    override fun onBackPressed() {
        handleBack()
    }

    private fun handleBack() {
        val p = popup
        when {
            mayaView != null && mayaFull -> toggleMayaFull()
            mayaView != null -> closeMaya()
            p != null && p.canGoBack() -> p.goBack()
            p != null -> closePopup()
            web.canGoBack() -> web.goBack()
            else -> finish()
        }
    }

    // ------------------------------------------------------------------ menu
    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        // Nilai 'order' mesti positif; nilai negatif menyebabkan IllegalArgumentException dalam Menu Android.
        menu.add(0, M_MAYA, 1, "✦ Maya").setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        menu.add(0, M_SYNC, 2, "Segerak storan (Box)")
        menu.add(0, M_BOX, 3, "Tetapan Box")
        menu.add(0, M_MAYA_SETTINGS, 3, "Tetapan AI Maya (Claude)")
        menu.add(0, M_RELOAD, 4, "Muat semula")
        menu.add(0, M_HOME, 5, "Laman utama portal")
        menu.add(0, M_BROWSER, 6, "Buka dalam pelayar")
        menu.add(0, M_SETTINGS, 7, "Tetapan portal")
        menu.add(0, M_CLEAR, 8, "Log keluar & kosongkan sesi")
        menu.add(0, M_UPDATE, 9, "Semak kemas kini")
        menu.add(0, M_ABOUT, 10, "Tentang app")
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        menu.removeItem(M_CLOSE_POPUP)
        menu.findItem(M_MAYA)?.isVisible = popup == null
        if (popup != null) menu.add(0, M_CLOSE_POPUP, 0, "Tutup tetingkap").setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            M_MAYA -> when {
                mayaView != null -> closeMaya()
                mayaKey().isBlank() -> showMayaSettings(openAfter = true)
                else -> openMaya()
            }
            M_SYNC -> portalAction("syncBtn", "Segerak")
            M_BOX -> showBoxSettings()
            M_MAYA_SETTINGS -> showMayaSettings(openAfter = false)
            M_RELOAD -> (popup ?: web).reload()
            M_HOME -> { closePopup(); web.loadUrl(portalUrl) }
            M_BROWSER -> openExternal((popup ?: web).url ?: portalUrl)
            M_SETTINGS -> showSettings()
            M_CLEAR -> confirmClear()
            M_UPDATE -> checkUpdate(silent = false)
            M_ABOUT -> showAbout()
            M_CLOSE_POPUP -> closePopup()
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    // ------------------------------------------------------------------ pintasan portal (Maya, Box)
    /** Tekan butang dalam portal (dengan id/pemilih CSS). Jika tiada, server belum dinaik taraf. */
    private fun portalAction(selector: String, label: String) {
        closePopup()
        val sel = "#$selector"
        val js = "(function(){var b=document.querySelector(${org.json.JSONObject.quote(sel)});" +
            "if(!b)return 'none';if(b.disabled)return 'busy';b.click();return 'ok';})()"
        web.evaluateJavascript(js) { r ->
            when (r?.trim('"')) {
                "ok" -> Unit
                "busy" -> toast("$label sedang berjalan…")
                else -> AlertDialog.Builder(this)
                    .setTitle("$label belum tersedia")
                    .setMessage("Portal di ${Uri.parse(portalUrl).host} belum mempunyai ciri ini, atau anda belum log masuk.\n\n" +
                        "Naik taraf server TestLAB dengan arahan ini dalam folder pemasangan:\n\n" +
                        "curl -fsSL https://raw.githubusercontent.com/anuarjohari1977/claude/testlab-portal/naiktaraf.sh | bash")
                    .setPositiveButton("OK", null)
                    .show()
            }
        }
    }

    // ------------------------------------------------------------------ tetapan
    private fun showSettings() {
        val pad = dp(20)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, dp(8), pad, 0) }
        box.addView(TextView(this).apply {
            text = "Alamat portal TestLAB (contoh: https://testlab.kami4u.link atau http://192.168.1.10:8080)"
            setTextColor(getColor(R.color.muted))
        })
        val input = EditText(this).apply {
            setText(portalUrl)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine()
        }
        box.addView(input)
        val auto = CheckBox(this).apply {
            text = "Semak kemas kini app secara automatik"
            isChecked = prefs.getBoolean(KEY_AUTO_UPDATE, true)
        }
        box.addView(auto)
        AlertDialog.Builder(this)
            .setTitle("Tetapan portal")
            .setView(box)
            .setPositiveButton("Simpan") { _, _ ->
                var url = input.text.toString().trim().trimEnd('/')
                if (url.isNotEmpty() && !url.startsWith("http://") && !url.startsWith("https://")) url = "https://$url"
                if (url.isEmpty() || Uri.parse(url).host.isNullOrBlank()) {
                    toast("Alamat tidak sah"); return@setPositiveButton
                }
                prefs.edit().putString(KEY_URL, url).putBoolean(KEY_AUTO_UPDATE, auto.isChecked).apply()
                toolbar.subtitle = Uri.parse(url).host
                errorView.visibility = View.GONE
                closePopup()
                web.loadUrl(url)
            }
            .setNeutralButton("Lalai") { _, _ ->
                prefs.edit().remove(KEY_URL).apply()
                toolbar.subtitle = Uri.parse(portalUrl).host
                web.loadUrl(portalUrl)
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun confirmClear() {
        AlertDialog.Builder(this)
            .setTitle("Log keluar & kosongkan sesi?")
            .setMessage("Kuki, data tapak dan kata laluan pratonton yang disimpan dalam app ini akan dipadam. Anda perlu log masuk semula.")
            .setPositiveButton("Kosongkan") { _, _ ->
                CookieManager.getInstance().removeAllCookies(null)
                CookieManager.getInstance().flush()
                WebStorage.getInstance().deleteAllData()
                web.clearCache(true)
                prefs.edit().apply { prefs.all.keys.filter { it.startsWith("auth:") }.forEach { remove(it) } }.apply()
                authTried.clear()
                closePopup()
                web.loadUrl(portalUrl)
                toast("Sesi dikosongkan")
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun showAbout() {
        AlertDialog.Builder(this)
            .setTitle("AnuarJohari_TestLAB")
            .setMessage(
                "Versi ${BuildConfig.VERSION_NAME} (binaan ${BuildConfig.VERSION_CODE})\n\n" +
                    "Platform pengujian HTML, PHP, Python, MySQL dan PostgreSQL sebelum kod dinaikkan ke server production. " +
                    "Storan Box FHSB dan pembantu AI Maya (Claude).\n\n" +
                    "Portal: $portalUrl"
            )
            .setPositiveButton("OK", null)
            .show()
    }

    // ------------------------------------------------------------------ tetingkap pratonton (window.open)
    private fun openPopup(): WebView {
        closePopup()
        val p = newWebView(isPopup = true)
        content.addView(p, FrameLayout.LayoutParams(-1, -1))
        popup = p
        toolbar.title = "Pratonton"
        invalidateOptionsMenu()
        return p
    }

    private fun closePopup() {
        val p = popup ?: return
        popup = null
        content.removeView(p)
        p.destroy()
        toolbar.title = "AnuarJohari_TestLAB"
        toolbar.subtitle = Uri.parse(web.url ?: portalUrl).host
        invalidateOptionsMenu()
    }

    // ------------------------------------------------------------------ pautan
    /** Hos portal (sebarang port, termasuk pratonton :8081) kekal dalam app; selebihnya dibuka di pelayar. */
    private fun isInternal(uri: Uri): Boolean {
        val scheme = uri.scheme ?: return false
        if (scheme != "http" && scheme != "https") return false
        val host = uri.host ?: return false
        val portal = Uri.parse(portalUrl).host ?: return false
        return host.equals(portal, ignoreCase = true)
    }

    private fun openExternal(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            toast("Tiada app untuk membuka pautan ini")
        }
    }

    private inner class Client(private val isPopup: Boolean) : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val uri = request.url
            if (isInternal(uri)) return false
            openExternal(uri.toString())
            if (isPopup && view.url.isNullOrEmpty()) main.post { closePopup() }
            return true
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            if (!isPopup) errorView.visibility = View.GONE
        }

        override fun onPageFinished(view: WebView, url: String?) {
            CookieManager.getInstance().flush()
            if (isPopup) {
                toolbar.title = view.title?.takeIf { it.isNotBlank() } ?: "Pratonton"
                toolbar.subtitle = url?.let { Uri.parse(it).host + (Uri.parse(it).port.takeIf { p -> p > 0 }?.let { p -> ":$p" } ?: "") }
            } else {
                toolbar.subtitle = url?.let { Uri.parse(it).host }
                authTried.clear()
                if (url != null && isPortalOrigin(Uri.parse(url))) {
                    view.evaluateJavascript(
                        "window.__TL_TOKEN=${JSONObject.quote(bridgeToken)};" +
                            "window.dispatchEvent(new Event('testlab-bridge'));", null
                    )
                }
            }
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (!request.isForMainFrame || isPopup) return
            errorText.text = "Portal tidak dapat dibuka.\n\n${error.description}\n\n$portalUrl\n\n" +
                "Semak sambungan internet, atau pastikan alamat portal betul."
            errorView.visibility = View.VISIBLE
        }

        override fun onReceivedHttpAuthRequest(view: WebView, handler: HttpAuthHandler, host: String, realm: String) {
            val key = "auth:$host"
            val tries = authTried[host] ?: 0
            val saved = prefs.getString(key, null)?.split("\n", limit = 2)
            if (saved != null && saved.size == 2 && tries == 0) {
                authTried[host] = 1
                handler.proceed(saved[0], saved[1])
                return
            }
            authTried[host] = tries + 1
            askAuth(host, realm, handler, failed = tries > 0)
        }
    }

    private fun askAuth(host: String, realm: String, handler: HttpAuthHandler, failed: Boolean) {
        val pad = dp(20)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, dp(8), pad, 0) }
        box.addView(TextView(this).apply {
            text = (if (failed) "Nama pengguna atau kata laluan salah.\n\n" else "") +
                "$host meminta log masuk ($realm). Gunakan nama pengguna dan kata laluan portal."
            setTextColor(getColor(R.color.muted))
        })
        val user = EditText(this).apply { hint = "Nama pengguna"; setText("admin"); setSingleLine() }
        val pass = EditText(this).apply {
            hint = "Kata laluan"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine()
        }
        val remember = CheckBox(this).apply { text = "Ingat dalam app ini"; isChecked = true }
        box.addView(user); box.addView(pass); box.addView(remember)
        AlertDialog.Builder(this)
            .setTitle("Log masuk pratonton")
            .setView(box)
            .setCancelable(false)
            .setPositiveButton("Log masuk") { _, _ ->
                val u = user.text.toString(); val p = pass.text.toString()
                if (remember.isChecked) prefs.edit().putString("auth:$host", "$u\n$p").apply()
                handler.proceed(u, p)
            }
            .setNegativeButton("Batal") { _, _ -> handler.cancel() }
            .show()
    }

    private inner class Chrome : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            progress.progress = newProgress
            progress.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
        }

        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
            val p = openPopup()
            (resultMsg.obj as WebView.WebViewTransport).webView = p
            resultMsg.sendToTarget()
            return true
        }

        override fun onCloseWindow(window: WebView) {
            if (window == popup) closePopup()
        }

        override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams): Boolean {
            fileCallback?.onReceiveValue(null)
            fileCallback = callback
            val pick = Intent(Intent.ACTION_GET_CONTENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, params.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE)
            }
            return try {
                startActivityForResult(Intent.createChooser(pick, "Pilih fail untuk dimuat naik"), REQ_FILE)
                true
            } catch (e: ActivityNotFoundException) {
                fileCallback = null
                toast("Tiada app pengurus fail")
                false
            }
        }
    }

    @Deprecated("Activity asas tidak mempunyai Activity Result API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode != REQ_FILE) return super.onActivityResult(requestCode, resultCode, data)
        val cb = fileCallback ?: return
        fileCallback = null
        if (resultCode != RESULT_OK || data == null) { cb.onReceiveValue(null); return }
        val uris = ArrayList<Uri>()
        data.clipData?.let { c -> for (i in 0 until c.itemCount) uris.add(c.getItemAt(i).uri) }
        if (uris.isEmpty()) data.data?.let { uris.add(it) }
        cb.onReceiveValue(if (uris.isEmpty()) null else uris.toTypedArray())
    }

    // ------------------------------------------------------------------ muat turun
    private fun download(url: String, ua: String?, disposition: String?, mime: String?) {
        if (!url.startsWith("http")) { toast("Muat turun jenis ini tidak disokong"); return }
        val run = {
            try {
                val name = URLUtil.guessFileName(url, disposition, mime)
                val req = DownloadManager.Request(Uri.parse(url)).apply {
                    CookieManager.getInstance().getCookie(url)?.let { addRequestHeader("Cookie", it) }
                    ua?.let { addRequestHeader("User-Agent", it) }
                    authHeader(Uri.parse(url).host)?.let { addRequestHeader("Authorization", it) }
                    setTitle(name)
                    setDescription("TestLAB")
                    setMimeType(mime)
                    setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
                }
                (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
                toast("Memuat turun $name ke folder Downloads")
            } catch (e: Exception) {
                toast("Muat turun gagal: ${e.message}")
            }
        }
        if (Build.VERSION.SDK_INT < 29 &&
            checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingDownload = run
            requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), REQ_STORAGE)
        } else run()
    }

    private fun authHeader(host: String?): String? {
        val saved = prefs.getString("auth:$host", null)?.split("\n", limit = 2) ?: return null
        if (saved.size != 2) return null
        val raw = "${saved[0]}:${saved[1]}".toByteArray()
        return "Basic " + android.util.Base64.encodeToString(raw, android.util.Base64.NO_WRAP)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (requestCode == REQ_STORAGE) {
            val job = pendingDownload
            pendingDownload = null
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) job?.invoke()
            else toast("Kebenaran storan diperlukan untuk menyimpan muat turun")
        } else super.onRequestPermissionsResult(requestCode, permissions, grantResults)
    }

    // ------------------------------------------------------------------ kemas kini app
    private fun checkUpdate(silent: Boolean) {
        if (!silent) toast("Menyemak kemas kini…")
        thread {
            val r = try { Updater.latest() } catch (e: Exception) {
                if (!silent) main.post { toast("Semakan gagal: ${e.message}") }
                return@thread
            }
            main.post {
                if (isFinishing) return@post
                if (r == null || r.build <= BuildConfig.VERSION_CODE) {
                    if (!silent) toast("App sudah versi terkini (binaan ${BuildConfig.VERSION_CODE})")
                    return@post
                }
                AlertDialog.Builder(this)
                    .setTitle("Kemas kini tersedia")
                    .setMessage("Binaan ${r.build} tersedia (anda guna binaan ${BuildConfig.VERSION_CODE}). Muat turun dan pasang sekarang?")
                    .setPositiveButton("Kemas kini") { _, _ -> installUpdate(r) }
                    .setNegativeButton("Kemudian", null)
                    .show()
            }
        }
    }

    private fun installUpdate(r: Updater.Release) {
        if (!Updater.canInstall(this)) {
            toast("Benarkan TestLAB memasang app, kemudian tekan Semak kemas kini semula")
            Updater.askPermission(this)
            return
        }
        toast("Memuat turun binaan ${r.build}…")
        thread {
            try {
                val f = Updater.download(this, r)
                main.post { Updater.install(this, f) }
            } catch (e: Exception) {
                main.post { toast("Muat turun kemas kini gagal: ${e.message}") }
            }
        }
    }

    // ------------------------------------------------------------------ AI Maya (kunci dalam app sahaja)
    private fun mayaKey() = prefs.getString(KEY_MAYA, "") ?: ""
    private fun mayaModel() = prefs.getString(KEY_MAYA_MODEL, null)?.takeIf { it.isNotBlank() } ?: Maya.DEFAULT_MODEL

    private fun isPortalOrigin(u: Uri): Boolean {
        val p = Uri.parse(portalUrl)
        fun port(x: Uri) = if (x.port > 0) x.port else if (x.scheme == "https") 443 else 80
        return u.scheme == p.scheme && u.host.equals(p.host, ignoreCase = true) && port(u) == port(p)
    }

    private fun notifyPortal(js: String) = main.post { web.evaluateJavascript(js, null) }

    /** Dipanggil oleh JavaScript portal. Setiap kaedah memerlukan token sesi. */
    inner class Bridge {
        @JavascriptInterface
        fun mayaReady(token: String): String = (token == bridgeToken && mayaKey().isNotBlank()).toString()

        @JavascriptInterface
        fun mayaModel(token: String): String = if (token == bridgeToken) mayaModel() else ""

        @JavascriptInterface
        fun mayaStart(token: String, id: String, payload: String): String {
            if (token != bridgeToken) return "Token jambatan tidak sah"
            val key = mayaKey()
            if (key.isBlank()) return "Kunci API Claude belum dimasukkan (menu ⋮ › Tetapan AI Maya)"
            val json = try { JSONObject(payload) } catch (e: Exception) { return "Data Maya tidak sah" }
            val job = Maya.Job()
            mayaJobs[id] = job
            thread(name = "maya-$id") {
                Maya.stream(key, mayaModel(), 8000, json, job) { ev ->
                    notifyPortal("window.TestLabMaya&&TestLabMaya.onEvent(${JSONObject.quote(id)},$ev)")
                }
                mayaJobs.remove(id)
            }
            return "ok"
        }

        @JavascriptInterface
        fun mayaStop(token: String, id: String) {
            if (token == bridgeToken) mayaJobs[id]?.let { j -> thread { j.cancel() } }
        }

        /** Portal baharu: butang Maya / "Tanya Maya" membuka panel Maya app ini. */
        @JavascriptInterface
        fun mayaOpenNative(token: String, question: String) {
            if (token == bridgeToken) main.post {
                if (mayaKey().isBlank()) showMayaSettings(openAfter = true) else openMaya(question.ifBlank { null })
            }
        }

        @JavascriptInterface
        fun openMayaSettings(token: String) {
            if (token == bridgeToken) main.post { showMayaSettings(openAfter = false) }
        }
    }

    private fun showMayaSettings(openAfter: Boolean) {
        val pad = dp(20)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, dp(8), pad, 0) }
        val has = mayaKey().isNotBlank()
        box.addView(TextView(this).apply {
            text = "Maya ialah pembantu AI TestLAB yang dikuasakan Claude. Kunci API disimpan dalam app ini sahaja " +
                "(tidak dihantar ke server TestLAB). Dapatkan kunci di console.anthropic.com › API Keys. Penggunaan dicaj ke akaun Anthropic anda."
            setTextColor(getColor(R.color.muted))
        })
        val key = EditText(this).apply {
            hint = if (has) "•••••• tersimpan (kosongkan untuk kekal)" else "sk-ant-…"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine()
        }
        val model = EditText(this).apply { setText(mayaModel()); setSingleLine(); hint = Maya.DEFAULT_MODEL }
        box.addView(TextView(this).apply { text = "Kunci API Claude"; setPadding(0, dp(12), 0, 0) })
        box.addView(key)
        box.addView(TextView(this).apply { text = "Model"; setPadding(0, dp(8), 0, 0) })
        box.addView(model)
        val status = TextView(this).apply { setTextColor(getColor(R.color.muted)); setPadding(0, dp(8), 0, 0) }
        box.addView(status)
        val dlg = AlertDialog.Builder(this)
            .setTitle("Tetapan AI Maya (Claude)")
            .setView(box)
            .setPositiveButton("Simpan & uji", null)
            .setNeutralButton(if (has) "Buang kunci" else "Batal", null)
            .setNegativeButton("Tutup", null)
            .create()
        dlg.setOnShowListener {
            dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val k = key.text.toString().trim().ifEmpty { mayaKey() }
                val m = model.text.toString().trim().ifEmpty { Maya.DEFAULT_MODEL }
                if (k.isBlank()) { status.text = "Masukkan kunci API dahulu."; return@setOnClickListener }
                status.text = "Menguji sambungan ke Claude…"
                it.isEnabled = false
                thread {
                    val err = Maya.test(k, m)
                    main.post {
                        it.isEnabled = true
                        if (err == null) {
                            prefs.edit().putString(KEY_MAYA, k).putString(KEY_MAYA_MODEL, m).apply()
                            notifyPortal("window.TestLabMaya&&TestLabMaya.onSettingsChanged()")
                            toast("Maya sedia (model $m)")
                            dlg.dismiss()
                            if (openAfter) openMaya()
                            mayaView?.evaluateJavascript("window.refreshReady&&refreshReady()", null)
                        } else status.text = "$err\n\nKunci tidak disimpan."
                    }
                }
            }
            dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                if (has) {
                    prefs.edit().remove(KEY_MAYA).apply()
                    mayaView?.evaluateJavascript("window.refreshReady&&refreshReady()", null)
                    notifyPortal("window.TestLabMaya&&TestLabMaya.onSettingsChanged()")
                    toast("Kunci API Maya dibuang dari app")
                }
                dlg.dismiss()
            }
        }
        dlg.show()
    }

    // ------------------------------------------------------------------ Maya dalam app (berfungsi dengan portal lama dan baharu)
    // Panel Maya: berlabuh di ruang bawah senarai fail (bingkai kuning); ketik dua kali pada tab → skrin penuh.
    private var mayaPanel: LinearLayout? = null
    private var mayaFull = false
    private var mayaPendingAsk: String? = null
    private val repositionMaya = Runnable { positionMaya() }

    private fun openMaya(question: String? = null) {
        closePopup()
        if (mayaView != null) {
            question?.let { q -> mayaJs("window.ask&&ask(${JSONObject.quote(q)})") }
            return
        }
        mayaPendingAsk = question
        openNativeMaya()
    }

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    private fun openNativeMaya() {
        if (mayaView != null) return
        val accent = getColor(R.color.accent)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(getColor(R.color.bg))
                setStroke(dp(2), accent)
                cornerRadius = dp(12).toFloat()
            }
            setPadding(dp(2), dp(2), dp(2), dp(2))
            clipToOutline = true
            elevation = dp(10).toFloat()
        }
        // Tab Maya: ketik dua kali untuk skrin penuh / kembali ke panel
        val tab = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(getColor(R.color.panel))
            setPadding(dp(12), dp(6), dp(4), dp(6))
        }
        tab.addView(TextView(this).apply {
            text = "✦ Maya"
            textSize = 15f
            setTextColor(accent)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        val hint = TextView(this).apply {
            text = "  ketik 2× untuk skrin penuh"
            textSize = 11.5f
            setTextColor(getColor(R.color.muted))
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        tab.addView(hint, LinearLayout.LayoutParams(0, -2, 1f))
        fun tabBtn(label: String, desc: String, onClick: () -> Unit) = TextView(this).apply {
            text = label
            textSize = 17f
            setTextColor(getColor(R.color.text))
            contentDescription = desc
            setPadding(dp(12), dp(4), dp(12), dp(4))
            setOnClickListener { onClick() }
        }
        val fullBtn = tabBtn("⤢", "Skrin penuh") { toggleMayaFull() }
        tab.addView(fullBtn)
        tab.addView(tabBtn("✕", "Tutup Maya") { closeMaya() })
        val detector = android.view.GestureDetector(this, object : android.view.GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: android.view.MotionEvent) = true
            override fun onDoubleTap(e: android.view.MotionEvent): Boolean { toggleMayaFull(); return true }
        })
        tab.setOnTouchListener { _, ev -> detector.onTouchEvent(ev) }
        panel.addView(tab, LinearLayout.LayoutParams(-1, -2))

        val v = WebView(this).apply {
            setBackgroundColor(getColor(R.color.bg))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    openExternal(request.url.toString()); return true
                }
                override fun onPageFinished(view: WebView, url: String?) {
                    mayaPendingAsk?.let { q -> view.evaluateJavascript("window.ask&&ask(${JSONObject.quote(q)})", null) }
                    mayaPendingAsk = null
                }
            }
            addJavascriptInterface(MayaHost(), "MayaHost")
            loadUrl("file:///android_asset/maya.html")
        }
        panel.addView(v, LinearLayout.LayoutParams(-1, 0, 1f))
        mayaView = v
        mayaPanel = panel
        mayaFull = false
        panel.visibility = View.INVISIBLE
        content.addView(panel, FrameLayout.LayoutParams(dp(300), dp(400)))
        content.addOnLayoutChangeListener(mayaLayoutListener)
        positionMaya()
        invalidateOptionsMenu()
    }

    private val mayaLayoutListener = View.OnLayoutChangeListener { _, l, t, r, b, ol, ot, oR, ob ->
        if (r - l != oR - ol || b - t != ob - ot) { main.removeCallbacks(repositionMaya); main.postDelayed(repositionMaya, 150) }
    }

    private fun toggleMayaFull() {
        mayaFull = !mayaFull
        positionMaya()
    }

    /** Letak panel Maya di ruang kosong bawah senarai fail portal (atau di bahagian bawah skrin jika panel fail tersembunyi). */
    private fun positionMaya() {
        val panel = mayaPanel ?: return
        val hint = (((panel.getChildAt(0) as? LinearLayout)?.getChildAt(1)) as? TextView)
        if (mayaFull) {
            panel.layoutParams = FrameLayout.LayoutParams(-1, -1)
            panel.visibility = View.VISIBLE
            hint?.text = "  ketik 2× untuk kembali ke panel"
            title = "✦ Maya"
            toolbar.subtitle = "Pembantu AI · Claude (${mayaModel()})"
            return
        }
        hint?.text = "  ketik 2× untuk skrin penuh"
        title = "AnuarJohari_TestLAB"
        toolbar.subtitle = Uri.parse(web.url ?: portalUrl).host
        val geo = "(function(){var s=document.querySelector('.sidebar'),t=document.querySelector('#tree');" +
            "var r=s?s.getBoundingClientRect():null;var n=t?t.querySelectorAll('.node'):[];" +
            "var last=n.length?n[n.length-1].getBoundingClientRect().bottom:(t?t.getBoundingClientRect().top:0);" +
            "var vis=!!(r&&r.width>40&&r.left>=-1&&getComputedStyle(s).transform==='none');" +
            "return JSON.stringify({w:innerWidth,vis:vis,l:r?r.left:0,sw:r?r.width:0,b:r?r.bottom:0,last:last});})()"
        web.evaluateJavascript(geo) { raw ->
            val p = mayaPanel ?: return@evaluateJavascript
            if (mayaFull) return@evaluateJavascript
            val cw = content.width; val ch = content.height
            if (cw == 0 || ch == 0) { main.postDelayed(repositionMaya, 100); return@evaluateJavascript }
            val g = try { JSONObject(JSONTokener(raw).nextValue() as String) } catch (_: Exception) { JSONObject() }
            val f = if (g.optDouble("w", 0.0) > 0) web.width / g.optDouble("w") else 1.0
            val lp: FrameLayout.LayoutParams
            if (g.optBoolean("vis")) {
                val left = (g.optDouble("l") * f).toInt().coerceAtLeast(0)
                val width = (g.optDouble("sw") * f).toInt().coerceIn(dp(220), cw)
                val bottom = (g.optDouble("b") * f).toInt().coerceIn(dp(260), ch)
                val minTop = (ch * 0.35).toInt()
                val top = maxOf((g.optDouble("last") * f).toInt() + dp(10), minTop).coerceAtMost(bottom - dp(260))
                lp = FrameLayout.LayoutParams(width, bottom - top).apply { leftMargin = left; topMargin = top; gravity = Gravity.TOP or Gravity.START }
            } else {
                // Telefon: panel fail portal tersembunyi → panel Maya di separuh bawah skrin
                val h = (ch * 0.58).toInt()
                lp = FrameLayout.LayoutParams(-1, h).apply { topMargin = ch - h; gravity = Gravity.TOP or Gravity.START }
            }
            p.layoutParams = lp
            p.visibility = View.VISIBLE
        }
    }

    private fun closeMaya() {
        val panel = mayaPanel ?: return
        val v = mayaView
        mayaJobs.values.forEach { j -> thread { j.cancel() } }
        content.removeOnLayoutChangeListener(mayaLayoutListener)
        main.removeCallbacks(repositionMaya)
        mayaView = null
        mayaPanel = null
        mayaFull = false
        content.removeView(panel)
        v?.destroy()
        title = "AnuarJohari_TestLAB"
        toolbar.subtitle = Uri.parse(web.url ?: portalUrl).host
        invalidateOptionsMenu()
    }

    private fun mayaJs(js: String) = main.post { mayaView?.evaluateJavascript(js, null) }

    /** Konteks dari portal: fail yang dibuka dalam editor dan output ujian terakhir (portal lama atau baharu). */
    private val contextJs = "(function(){var o={};try{" +
        "var cm=document.querySelector('#editorWrap .CodeMirror'),p=document.querySelector('#filePath');" +
        "if(cm&&cm.CodeMirror&&p&&!/Tiada fail/.test(p.textContent)){o.path=p.textContent.trim();o.content=cm.CodeMirror.getValue();}" +
        "var c=document.querySelector('#console');if(c&&!c.querySelector('.hint')&&c.innerText.trim()){o.output=c.innerText.slice(-20000);}" +
        "var s=document.querySelector('#statusbar');if(s&&o.output){o.output_status=(s.querySelector('span')||s).innerText.trim();}" +
        "}catch(e){}return JSON.stringify(o);})()"

    private fun envSummary(): String = try {
        val (code, text) = portalApi("GET", "/api/status")
        if (code != 200) "(tidak diketahui)" else JSONObject(text).let { s ->
            "- PHP " + s.optJSONObject("php")?.optString("version") + "\n- " + s.optJSONObject("python")?.optString("version") +
                "\n- MySQL " + (s.optJSONObject("mysql")?.optString("version") ?: "?") +
                "\n- PostgreSQL " + (s.optJSONObject("postgres")?.optString("version") ?: "?")
        }
    } catch (_: Exception) { "(tidak diketahui)" }

    inner class MayaHost {
        @JavascriptInterface fun ready(): String = mayaKey().isNotBlank().toString()
        @JavascriptInterface fun settings() { main.post { showMayaSettings(openAfter = false) } }
        @JavascriptInterface fun loadHistory(): String = prefs.getString("maya_history", "[]") ?: "[]"
        @JavascriptInterface fun saveHistory(json: String) { prefs.edit().putString("maya_history", json).apply() }
        @JavascriptInterface fun toast(msg: String) { main.post { this@MainActivity.toast(msg) } }

        @JavascriptInterface
        fun copy(text: String) {
            main.post {
                val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("Maya", text))
                this@MainActivity.toast("Disalin")
            }
        }

        @JavascriptInterface
        fun context(rid: String, withFile: Boolean, withOutput: Boolean) {
            main.post {
                web.evaluateJavascript(contextJs) { raw ->
                    val o = try { JSONObject(JSONTokener(raw).nextValue() as String) } catch (_: Exception) { JSONObject() }
                    if (!withFile) { o.remove("path"); o.remove("content") }
                    if (!withOutput) { o.remove("output"); o.remove("output_status") }
                    mayaJs("window.onCtx(${JSONObject.quote(rid)},${JSONObject.quote(o.toString())})")
                }
            }
        }

        @JavascriptInterface
        fun start(json: String): String {
            val key = mayaKey()
            if (key.isBlank()) return "ERR:Kunci API Claude belum dimasukkan (menu ⋮ › Tetapan AI Maya)"
            val req = try { JSONObject(json) } catch (_: Exception) { return "ERR:Data tidak sah" }
            val msgs = try { Maya.buildMessages(req.optJSONArray("messages") ?: JSONArray(), req.optJSONObject("context") ?: JSONObject()) }
                catch (e: Exception) { return "ERR:" + e.message }
            val id = "n" + UUID.randomUUID().toString().take(8)
            val job = Maya.Job()
            mayaJobs[id] = job
            thread(name = "maya-$id") {
                val payload = JSONObject().put("system", Maya.system(envSummary())).put("messages", msgs)
                Maya.stream(key, mayaModel(), 8000, payload, job) { ev -> mayaJs("window.onEvent(${JSONObject.quote(id)},$ev)") }
                mayaJobs.remove(id)
            }
            return id
        }

        @JavascriptInterface fun stop(id: String) { mayaJobs[id]?.let { j -> thread { j.cancel() } } }

        /** Simpan blok fail Maya ke workspace portal (PUT /api/file — ada dalam portal lama dan baharu). */
        @JavascriptInterface
        fun save(key: String, path: String, content: String) {
            thread {
                val (code, text) = try {
                    portalApi("PUT", "/api/file", JSONObject().put("path", path).put("content", content).put("push", false))
                } catch (e: Exception) { -1 to (e.message ?: "") }
                val ok = code == 200
                val msg = if (ok) "$path disimpan di portal. Tekan Semak sintaks atau Jalankan untuk menguji."
                    else if (code == -1) "Gagal: portal tidak dapat dicapai ($text)" else "Gagal simpan: " + apiError(code, text)
                mayaJs("window.onSaved(${JSONObject.quote(key)},$ok,${JSONObject.quote(msg)})")
                if (ok) main.post {
                    // Muat semula senarai fail portal dan buka fail yang disimpan
                    web.evaluateJavascript("(function(){var r=document.querySelector('#refreshBtn');if(r)r.click();" +
                        "setTimeout(function(){var p=${JSONObject.quote(path)};var n=[].slice.call(document.querySelectorAll('#tree .node.file'))" +
                        ".filter(function(x){return (x.title||'').split('\\n')[0]===p})[0];if(n)n.click();},900);})()", null)
                }
            }
        }
    }

    // ------------------------------------------------------------------ Tetapan Box (disimpan di portal, sama seperti dalam Tetapan portal)
    private fun portalApi(method: String, path: String, body: JSONObject? = null): Pair<Int, String> {
        val url = portalUrl.trimEnd('/') + path
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15000
            readTimeout = 60000
            CookieManager.getInstance().getCookie(url)?.let { setRequestProperty("Cookie", it) }
            setRequestProperty("Accept", "application/json")
            if (body != null) { doOutput = true; setRequestProperty("Content-Type", "application/json") }
        }
        return try {
            if (body != null) c.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = c.responseCode
            val text = (if (code < 400) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            code to text
        } finally { c.disconnect() }
    }

    private fun apiError(code: Int, text: String): String = when (code) {
        401 -> "Sila log masuk ke portal dahulu."
        404 -> "Portal di ${Uri.parse(portalUrl).host} masih versi lama dan belum menyokong Box. Naik taraf server dengan arahan:\n\n" +
            "curl -fsSL https://raw.githubusercontent.com/anuarjohari1977/claude/testlab-portal/naiktaraf.sh | bash"
        else -> (try { JSONObject(text).optString("detail") } catch (_: Exception) { "" }).ifBlank { "HTTP $code" }
    }

    private fun showBoxSettings() {
        toast("Membaca tetapan Box…")
        thread {
            val (code, text) = try { portalApi("GET", "/api/settings/storage") } catch (e: Exception) { -1 to (e.message ?: "") }
            main.post {
                if (code != 200) {
                    AlertDialog.Builder(this).setTitle("Tetapan Box")
                        .setMessage(if (code == -1) "Portal tidak dapat dicapai: $text" else apiError(code, text))
                        .setPositiveButton("OK", null).show()
                    return@post
                }
                boxDialog(JSONObject(text))
            }
        }
    }

    private fun boxDialog(cur: JSONObject) {
        val pad = dp(20)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, dp(8), pad, 0) }
        box.addView(TextView(this).apply {
            text = "Tetapan ini disimpan di portal TestLAB dan sama seperti dalam Tetapan & Panduan › Box di portal."
            setTextColor(getColor(R.color.muted))
        })
        val group = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL; setPadding(0, dp(8), 0, 0) }
        val rBox = RadioButton(this).apply { id = View.generateViewId(); text = "Box FHSB" }
        val rDrive = RadioButton(this).apply { id = View.generateViewId(); text = "Google Drive" }
        group.addView(rBox); group.addView(rDrive)
        group.check(if (cur.optString("mode") == "gdrive") rDrive.id else rBox.id)
        box.addView(TextView(this).apply { text = "Storan utama"; setPadding(0, dp(10), 0, 0) })
        box.addView(group)
        val url = EditText(this).apply {
            setText(cur.optString("box_url"))
            hint = "https://box.fhsbatwork.com.my/s/xxxxxxxx"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine()
        }
        box.addView(TextView(this).apply { text = "Pautan kongsi Box"; setPadding(0, dp(8), 0, 0) })
        box.addView(url)
        val hasPw = cur.optBoolean("box_has_password")
        val pw = EditText(this).apply {
            hint = if (hasPw) "•••••• tersimpan (kosongkan untuk kekal)" else "(tiada)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine()
        }
        box.addView(TextView(this).apply { text = "Kata laluan pautan (jika ada)"; setPadding(0, dp(8), 0, 0) })
        box.addView(pw)
        val clear = CheckBox(this).apply { text = "Buang kata laluan tersimpan"; visibility = if (hasPw) View.VISIBLE else View.GONE }
        box.addView(clear)
        val status = TextView(this).apply { setTextColor(getColor(R.color.muted)); setPadding(0, dp(8), 0, 0) }
        box.addView(status)
        val dlg = AlertDialog.Builder(this)
            .setTitle("Tetapan Box")
            .setView(box)
            .setPositiveButton("Simpan & uji", null)
            .setNegativeButton("Tutup", null)
            .create()
        dlg.setOnShowListener {
            dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { btn ->
                val mode = if (group.checkedRadioButtonId == rDrive.id) "gdrive" else "box"
                val body = JSONObject().put("mode", mode).put("box_url", url.text.toString().trim())
                when {
                    pw.text.isNotEmpty() -> body.put("box_password", pw.text.toString())
                    clear.isChecked -> body.put("box_password", "")
                }
                if (mode == "box" && url.text.isBlank()) { status.text = "Isi pautan Box dahulu."; return@setOnClickListener }
                btn.isEnabled = false
                status.text = "Menyimpan & menguji sambungan Box…"
                thread {
                    val (code, text) = try { portalApi("POST", "/api/settings/storage", body) } catch (e: Exception) { -1 to (e.message ?: "") }
                    main.post {
                        btn.isEnabled = true
                        if (code != 200) { status.text = if (code == -1) "Portal tidak dapat dicapai: $text" else apiError(code, text); return@post }
                        val st = JSONObject(text).getJSONObject("storage")
                        notifyPortal("window.dispatchEvent(new Event('testlab-storage-changed'))")
                        if (st.optString("backend") != "box") {
                            toast("Disimpan. Storan utama: Google Drive"); dlg.dismiss()
                        } else if (st.optBoolean("reachable")) {
                            toast("Box disambung (" + (if (st.optBoolean("writable")) "baca & tulis" else "baca sahaja") + ")"); dlg.dismiss()
                        } else {
                            status.text = "Disimpan, tetapi Box tidak dapat dicapai:\n" + st.optString("error")
                        }
                    }
                }
            }
        }
        dlg.show()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    companion object {
        private const val KEY_URL = "portal_url"
        private const val KEY_AUTO_UPDATE = "auto_update"
        private const val REQ_FILE = 41
        private const val REQ_STORAGE = 42
        private const val M_RELOAD = 1
        private const val M_HOME = 2
        private const val M_BROWSER = 3
        private const val M_SETTINGS = 4
        private const val M_CLEAR = 5
        private const val M_UPDATE = 6
        private const val M_ABOUT = 7
        private const val M_CLOSE_POPUP = 8
        private const val M_MAYA = 9
        private const val M_SYNC = 10
        private const val M_BOX = 11
        private const val M_MAYA_SETTINGS = 12
        private const val KEY_MAYA = "maya_key"
        private const val KEY_MAYA_MODEL = "maya_model"
    }
}
