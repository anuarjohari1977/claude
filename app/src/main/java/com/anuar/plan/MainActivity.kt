package com.anuar.plan

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.print.PrintAttributes
import android.print.PrintManager
import android.provider.MediaStore
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import androidx.webkit.WebViewAssetLoader
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.io.File

class MainActivity : AppCompatActivity() {
    companion object { @Volatile var visible = false }
    private lateinit var web: WebView
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private val PICK = 7001
    private val CAM = 7002
    private var camUri: Uri? = null
    private var printView: WebView? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        web = WebView(this)
        web.setBackgroundColor(0xFF0B1220.toInt())
        // Bekas WebView — jarak status bar & nav bar dikenakan pada bekas (WebView abaikan padding sendiri)
        val root = android.widget.FrameLayout(this)
        root.setBackgroundColor(0xFF0B1220.toInt())
        root.addView(web, android.widget.FrameLayout.LayoutParams(
            android.widget.FrameLayout.LayoutParams.MATCH_PARENT, android.widget.FrameLayout.LayoutParams.MATCH_PARENT))
        setContentView(root)
        if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 77)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            WindowInsetsCompat.CONSUMED
        }
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = true
            textZoom = 100
        }
        web.addJavascriptInterface(Bridge(this), "Android")
        val loader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this)).build()
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? =
                loader.shouldInterceptRequest(r.url)
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                val u = r.url.toString()
                if (u.startsWith("http") && r.url.host != "appassets.androidplatform.net") {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))); return true
                }
                return false
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                v: WebView, cb: ValueCallback<Array<Uri>>, p: FileChooserParams
            ): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = cb
                if (p.isCaptureEnabled) {
                    // Kamera terus (gambar untuk lampiran kemas kini)
                    try {
                        val dir = java.io.File(cacheDir, "share"); dir.mkdirs()
                        val f = java.io.File(dir, "Kamera_" + java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date()) + ".jpg")
                        camUri = androidx.core.content.FileProvider.getUriForFile(this@MainActivity, "$packageName.files", f)
                        val ci = Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE).apply {
                            putExtra(android.provider.MediaStore.EXTRA_OUTPUT, camUri)
                            addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        @Suppress("DEPRECATION")
                        startActivityForResult(ci, CAM)
                        return true
                    } catch (e: Exception) { /* tiada app kamera: guna pemilih fail */ }
                }
                val i = Intent(Intent.ACTION_GET_CONTENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE); type = "*/*"
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, p.mode == FileChooserParams.MODE_OPEN_MULTIPLE)
                }
                @Suppress("DEPRECATION")
                startActivityForResult(Intent.createChooser(i, "Pilih fail"), PICK)
                return true
            }
        }
        web.loadUrl("https://appassets.androidplatform.net/assets/index.html")
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                web.evaluateJavascript("window.goBack ? goBack() : false") { r ->
                    if (r != "true") finish()
                }
            }
        })
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == CAM) {
            fileCallback?.onReceiveValue(if (resultCode == RESULT_OK && camUri != null) arrayOf(camUri!!) else null)
            fileCallback = null; camUri = null
            return
        }
        if (requestCode == PICK) {
            val uris = mutableListOf<Uri>()
            if (resultCode == RESULT_OK && data != null) {
                val clip = data.clipData
                if (clip != null) {
                    for (i in 0 until clip.itemCount) uris.add(clip.getItemAt(i).uri)
                } else {
                    data.data?.let { uris.add(it) }
                }
            }
            fileCallback?.onReceiveValue(if (uris.isEmpty()) null else uris.toTypedArray())
            fileCallback = null
        }
    }

    fun printHtml(html: String, title: String) = runOnUiThread {
        val pv = WebView(this)
        printView = pv
        pv.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String?) {
                val pm = getSystemService(Context.PRINT_SERVICE) as PrintManager
                pm.print(title, view.createPrintDocumentAdapter(title),
                    PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build())
            }
        }
        pv.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
    }

    fun saveBytes(name: String, mime: String, bytes: ByteArray): String {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val cv = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/ANUAR PLAN")
            }
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)
                ?: throw Exception("Gagal simpan")
            contentResolver.openOutputStream(uri)!!.use { it.write(bytes) }
            "Download/ANUAR PLAN/$name"
        } else {
            val dir = File(getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "ANUAR PLAN")
            dir.mkdirs()
            File(dir, name).writeBytes(bytes)
            File(dir, name).absolutePath
        }
    }

    fun shareBytes(name: String, mime: String, bytes: ByteArray) = runOnUiThread {
        val dir = File(cacheDir, "share"); dir.mkdirs()
        val f = File(dir, name); f.writeBytes(bytes)
        val uri = FileProvider.getUriForFile(this, "$packageName.files", f)
        val i = Intent(Intent.ACTION_SEND).apply {
            type = mime; putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(i, "Kongsi $name"))
    }

    /** Buka fail (cth PDF) dalam aplikasi pemapar telefon. */
    fun openBytes(name: String, mime: String, bytes: ByteArray) = runOnUiThread {
        try {
            val dir = File(cacheDir, "share"); dir.mkdirs()
            val f = File(dir, name); f.writeBytes(bytes)
            val uri = FileProvider.getUriForFile(this, "$packageName.files", f)
            val i = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(Intent.createChooser(i, "Buka $name"))
        } catch (e: Exception) {
            Toast.makeText(this, "Tiada aplikasi untuk buka PDF: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    override fun onResume() {
        super.onResume()
        visible = true
        if (::web.isInitialized) web.evaluateJavascript("window.onAppResume&&window.onAppResume()", null)
    }

    override fun onPause() { super.onPause(); visible = false }

    fun runJs(js: String) = runOnUiThread { web.evaluateJavascript(js, null) }

    class Bridge(private val a: MainActivity) {
        /** Operasi Box (Nextcloud WebDAV) secara async. Hasil dihantar ke window.__box(id, ok, data). */
        @JavascriptInterface
        fun box(id: String, op: String, argsJson: String) {
            Thread {
                var ok = true
                val res: String = try {
                    val j = org.json.JSONObject(argsJson)
                    val link = j.getString("link"); val pass = j.optString("pass", ""); val path = j.optString("path", "")
                    when (op) {
                        "putText" -> Box.upload(link, pass, path, j.getString("text").toByteArray(Charsets.UTF_8), j.optString("mime", "text/csv"))
                        "putB64" -> Box.upload(link, pass, path, Base64.decode(j.getString("b64"), Base64.DEFAULT), j.optString("mime", "application/octet-stream"))
                        "getText" -> String(Box.download(link, pass, path), Charsets.UTF_8)
                        "getB64" -> Base64.encodeToString(Box.download(link, pass, path), Base64.NO_WRAP)
                        "list" -> org.json.JSONArray(Box.list(link, pass, path).map {
                            org.json.JSONObject().put("path", it.path).put("name", it.name).put("dir", it.isDir).put("size", it.size)
                        }).toString()
                        else -> throw Exception("op tidak dikenali: $op")
                    }
                } catch (e: Exception) { ok = false; e.message ?: e.toString() }
                a.runJs("window.__box(${org.json.JSONObject.quote(id)},$ok,${org.json.JSONObject.quote(res)})")
            }.start()
        }

        @JavascriptInterface
        fun saveText(name: String, mime: String, text: String): String = try {
            val p = a.saveBytes(name, mime, text.toByteArray(Charsets.UTF_8))
            a.runOnUiThread { Toast.makeText(a, "Disimpan: $p", Toast.LENGTH_LONG).show() }; p
        } catch (e: Exception) { "ERR:" + e.message }

        @JavascriptInterface
        fun saveBase64(name: String, mime: String, b64: String): String = try {
            a.saveBytes(name, mime, Base64.decode(b64, Base64.DEFAULT))
        } catch (e: Exception) { "ERR:" + e.message }

        @JavascriptInterface
        fun shareText(name: String, mime: String, text: String) =
            a.shareBytes(name, mime, text.toByteArray(Charsets.UTF_8))

        @JavascriptInterface
        fun printHtml(html: String, title: String) = a.printHtml(html, title)

        @JavascriptInterface
        fun shareBase64(name: String, mime: String, b64: String) =
            a.shareBytes(name, mime, Base64.decode(b64, Base64.DEFAULT))

        @JavascriptInterface
        fun openBase64(name: String, mime: String, b64: String) =
            a.openBytes(name, mime, Base64.decode(b64, Base64.DEFAULT))

        @JavascriptInterface
        fun updDownload(url: String, build: Int) = Updater.download(a, url, build)

        @JavascriptInterface
        fun updInstall() = Updater.install(a)

        @JavascriptInterface
        fun aiStart(id: String, apiKey: String, body: String) = AiClient.start(a, id, apiKey, body)

        @JavascriptInterface
        fun aiCancel(id: String) = AiClient.cancel(id)

        @JavascriptInterface
        fun keepAwake(on: Boolean) = a.runOnUiThread {
            if (on) a.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else a.window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }

        @JavascriptInterface
        fun versionCode(): Int = BuildConfig.VERSION_CODE

        @JavascriptInterface
        fun versionName(): String = BuildConfig.VERSION_NAME

        @JavascriptInterface
        fun openUrl(url: String) = a.runOnUiThread {
            a.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }

        @JavascriptInterface
        fun toast(msg: String) = a.runOnUiThread { Toast.makeText(a, msg, Toast.LENGTH_SHORT).show() }
    }
}
