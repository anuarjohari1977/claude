package com.peribadi.novadoc

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.print.PrintAttributes
import android.print.PrintManager
import android.provider.OpenableColumns
import android.provider.Settings
import android.util.Base64
import android.util.Log
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.core.content.FileProvider
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * JavaScript <-> Android bridge, exposed to the page as `window.NovaNative`.
 *
 * Async calls take a callback id. When work completes, the JSON result is parked in [results]
 * and the page is poked with `__novaCb(id)`; the page then pulls the (possibly large) payload
 * with [take]. This avoids pushing megabytes of base64 through evaluateJavascript.
 */
class NativeBridge(private val act: MainActivity, private val web: WebView) {

    companion object {
        private const val TAG = "NovaBridge"
        const val REQ_OPEN = 7101
        const val REQ_SAVE = 7102
        const val REQ_SCAN = 7103
    }

    private val exec: ExecutorService = Executors.newFixedThreadPool(4)
    private val results = ConcurrentHashMap<String, String>()
    private val seq = AtomicInteger(1)
    private val prefs = act.getSharedPreferences("novadoc", Context.MODE_PRIVATE)
    private val libraryDir: File by lazy { File(act.filesDir, "library").apply { mkdirs() } }

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(300, TimeUnit.SECONDS)
        .writeTimeout(180, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    @Volatile private var openCb: String? = null
    @Volatile private var saveCb: String? = null
    @Volatile private var saveBytes: ByteArray? = null
    @Volatile private var scanCb: String? = null
    private var printView: WebView? = null

    fun shutdown() {
        exec.shutdownNow()
    }

    // ------------------------------------------------------------------ plumbing
    private fun safeId(id: String): String = id.filter { it.isLetterOrDigit() || it == '_' }

    private fun deliver(cb: String, json: String) {
        val id = safeId(cb)
        results[id] = json
        act.runOnUiThread {
            web.evaluateJavascript("window.__novaCb && window.__novaCb('$id')", null)
        }
    }

    private fun err(msg: String?): String = JSONObject().put("error", msg ?: "Unknown error").toString()

    @JavascriptInterface
    fun take(cb: String): String = results.remove(safeId(cb)) ?: "null"

    @JavascriptInterface
    fun isNative(): Boolean = true

    @JavascriptInterface
    fun appVersion(): String = try {
        act.packageManager.getPackageInfo(act.packageName, 0).versionName ?: "1.0"
    } catch (e: Exception) { "1.0" }

    // ------------------------------------------------------------------ preferences
    @JavascriptInterface
    fun getPref(key: String): String = prefs.getString(key, "") ?: ""

    @JavascriptInterface
    fun setPref(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }

    @JavascriptInterface
    fun toast(msg: String) {
        act.runOnUiThread { Toast.makeText(act, msg, Toast.LENGTH_SHORT).show() }
    }

    @JavascriptInterface
    fun haptic() {
        try {
            @Suppress("DEPRECATION")
            val v = act.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
            if (Build.VERSION.SDK_INT >= 26) {
                v.vibrate(VibrationEffect.createOneShot(12, 80))
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(12)
            }
        } catch (_: Exception) { }
    }

    // ------------------------------------------------------------------ HTTP (no CORS limits)
    /**
     * req: {method, url, headers:{}, bodyB64?, bodyText?, responseType:'text'|'base64'}
     * result: {status, statusText, headers:{}, bodyText? | bodyB64?} or {error}
     */
    @JavascriptInterface
    fun http(reqJson: String, cb: String) {
        exec.execute {
            val out = try { doHttp(reqJson) } catch (e: Throwable) {
                Log.w(TAG, "http failed", e); err(e.message ?: e.javaClass.simpleName)
            }
            deliver(cb, out)
        }
    }

    private fun doHttp(reqJson: String): String {
        val o = JSONObject(reqJson)
        val method = o.optString("method", "GET").uppercase()
        val url = o.getString("url")
        val rb = Request.Builder().url(url)
        var contentType: String? = null
        val hdrs = o.optJSONObject("headers")
        if (hdrs != null) {
            val keys = hdrs.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = hdrs.optString(k)
                if (k.equals("content-type", ignoreCase = true)) contentType = v
                rb.header(k, v)
            }
        }
        val bytes: ByteArray? = when {
            o.has("bodyB64") -> Base64.decode(o.getString("bodyB64"), Base64.NO_WRAP)
            o.has("bodyText") -> o.getString("bodyText").toByteArray(Charsets.UTF_8)
            else -> null
        }
        val mt = contentType?.toMediaTypeOrNull()
        val body: RequestBody? = when {
            bytes != null -> bytes.toRequestBody(mt)
            method == "POST" || method == "PUT" || method == "PATCH" -> ByteArray(0).toRequestBody(mt)
            else -> null
        }
        rb.method(method, body)

        client.newCall(rb.build()).execute().use { resp ->
            val res = JSONObject()
            res.put("status", resp.code)
            res.put("statusText", resp.message)
            val h = JSONObject()
            for (name in resp.headers.names()) h.put(name.lowercase(), resp.header(name) ?: "")
            res.put("headers", h)
            val data = resp.body?.bytes() ?: ByteArray(0)
            if (o.optString("responseType", "text") == "base64") {
                res.put("bodyB64", Base64.encodeToString(data, Base64.NO_WRAP))
            } else {
                res.put("bodyText", String(data, Charsets.UTF_8))
            }
            return res.toString()
        }
    }

    // ------------------------------------------------------------------ device files (SAF)
    @JavascriptInterface
    fun openFile(mimeCsv: String, multiple: Boolean, cb: String) {
        act.runOnUiThread {
            openCb = cb
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
                val mimes = mimeCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                if (mimes.isNotEmpty()) putExtra(Intent.EXTRA_MIME_TYPES, mimes.toTypedArray())
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multiple)
            }
            try {
                @Suppress("DEPRECATION")
                act.startActivityForResult(intent, REQ_OPEN)
            } catch (e: Exception) {
                openCb = null
                deliver(cb, err("No file picker available"))
            }
        }
    }

    @JavascriptInterface
    fun saveFile(name: String, mime: String, b64: String, cb: String) {
        val data = try { Base64.decode(b64, Base64.NO_WRAP) } catch (e: Exception) {
            deliver(cb, err("Bad data")); return
        }
        act.runOnUiThread {
            saveCb = cb
            saveBytes = data
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = mime.ifEmpty { "application/octet-stream" }
                putExtra(Intent.EXTRA_TITLE, name)
            }
            try {
                @Suppress("DEPRECATION")
                act.startActivityForResult(intent, REQ_SAVE)
            } catch (e: Exception) {
                saveCb = null; saveBytes = null
                deliver(cb, err("No file saver available"))
            }
        }
    }

    @JavascriptInterface
    fun shareFile(name: String, mime: String, b64: String) {
        exec.execute {
            try {
                val dir = File(act.cacheDir, "share").apply { mkdirs() }
                val f = File(dir, name.replace(Regex("[\\\\/:*?\"<>|]"), "_"))
                f.writeBytes(Base64.decode(b64, Base64.NO_WRAP))
                val uri = FileProvider.getUriForFile(act, act.packageName + ".files", f)
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = mime.ifEmpty { "application/octet-stream" }
                    putExtra(Intent.EXTRA_STREAM, uri)
                    clipData = ClipData.newRawUri(name, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                act.runOnUiThread { act.startActivity(Intent.createChooser(send, "Share $name")) }
            } catch (e: Exception) {
                toast("Share failed: ${e.message}")
            }
        }
    }

    private fun displayName(uri: Uri): String {
        var name: String? = null
        try {
            act.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) name = c.getString(0)
            }
        } catch (_: Exception) { }
        return name ?: (uri.lastPathSegment ?: "file")
    }

    private fun readUri(uri: Uri): JSONObject {
        val bytes = act.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
        return JSONObject()
            .put("name", displayName(uri))
            .put("mime", act.contentResolver.getType(uri) ?: "")
            .put("size", bytes.size)
            .put("b64", Base64.encodeToString(bytes, Base64.NO_WRAP))
    }

    /** A file shared to / opened with the app from another app. */
    fun pushIncomingUri(uri: Uri) {
        exec.execute {
            try {
                val id = "in" + seq.getAndIncrement()
                results[id] = JSONObject().put("files", JSONArray().put(readUri(uri))).toString()
                act.runOnUiThread {
                    web.evaluateJavascript("window.NovaApp && NovaApp.onIncoming && NovaApp.onIncoming('$id')", null)
                }
            } catch (e: Exception) {
                toast("Cannot open file: ${e.message}")
            }
        }
    }

    // ------------------------------------------------------------------ ML Kit document scanner
    @JavascriptInterface
    fun scan(pageLimit: Int, cb: String) {
        act.runOnUiThread {
            try {
                val options = GmsDocumentScannerOptions.Builder()
                    .setGalleryImportAllowed(true)
                    .setPageLimit(if (pageLimit in 1..50) pageLimit else 30)
                    .setResultFormats(
                        GmsDocumentScannerOptions.RESULT_FORMAT_JPEG,
                        GmsDocumentScannerOptions.RESULT_FORMAT_PDF
                    )
                    .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
                    .build()
                scanCb = cb
                GmsDocumentScanning.getClient(options)
                    .getStartScanIntent(act)
                    .addOnSuccessListener { sender ->
                        try {
                            act.startIntentSenderForResult(sender, REQ_SCAN, null, 0, 0, 0)
                        } catch (e: Exception) {
                            scanCb = null
                            deliver(cb, err("Scanner failed to start: ${e.message}"))
                        }
                    }
                    .addOnFailureListener { e ->
                        scanCb = null
                        deliver(cb, err("Scanner unavailable (needs Google Play services): ${e.message}"))
                    }
            } catch (e: Throwable) {
                scanCb = null
                deliver(cb, err("Scanner unavailable: ${e.message}"))
            }
        }
    }

    // ------------------------------------------------------------------ print a PDF directly
    @JavascriptInterface
    fun printPdf(b64: String, jobName: String) {
        val data = try { Base64.decode(b64, Base64.NO_WRAP) } catch (e: Exception) { toast("Cannot print: bad data"); return }
        act.runOnUiThread {
            try {
                val pm = act.getSystemService(Context.PRINT_SERVICE) as PrintManager
                val name = jobName.ifEmpty { "AnuarDoc" }
                pm.print(name, PdfPrintAdapter(data, name), PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build())
            } catch (e: Exception) {
                toast("Print failed: ${e.message}")
            }
        }
    }

    // ------------------------------------------------------------------ app updates (GitHub Releases)
    @JavascriptInterface
    fun versionCode(): String = try {
        val pi = act.packageManager.getPackageInfo(act.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode.toString() else @Suppress("DEPRECATION") pi.versionCode.toString()
    } catch (e: Exception) { "0" }

    /** GitHub "owner/repo" this APK was built from (filled in by the build), or "". */
    @JavascriptInterface
    fun updateRepo(): String {
        val id = act.resources.getIdentifier("update_repo", "string", act.packageName)
        return if (id != 0) act.getString(id) else ""
    }

    /** Default cloud share link baked in at build time from a private secret, or "". */
    @JavascriptInterface
    fun defaultCloudUrl(): String {
        val id = act.resources.getIdentifier("default_cloud_url", "string", act.packageName)
        return if (id != 0) act.getString(id) else ""
    }

    @JavascriptInterface
    fun canInstallUpdates(): Boolean = Build.VERSION.SDK_INT < 26 || act.packageManager.canRequestPackageInstalls()

    @JavascriptInterface
    fun openInstallPermission() {
        if (Build.VERSION.SDK_INT < 26) return
        act.runOnUiThread {
            try {
                act.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + act.packageName)))
            } catch (e: Exception) { toast("Open Settings → Apps → AnuarDoc → Install unknown apps") }
        }
    }

    /** Download an APK (progress via __novaProgress(cb, percent)) and open the system installer. */
    @JavascriptInterface
    fun installUpdate(url: String, token: String, cb: String) {
        if (!canInstallUpdates()) {
            openInstallPermission()
            deliver(cb, JSONObject().put("needPermission", true).toString())
            return
        }
        val id = safeId(cb)
        exec.execute {
            try {
                val rb = Request.Builder().url(url).header("User-Agent", "AnuarDoc-Updater")
                if (token.isNotEmpty()) {
                    rb.header("Authorization", "Bearer $token")
                    rb.header("Accept", "application/octet-stream")
                }
                client.newCall(rb.build()).execute().use { resp ->
                    if (!resp.isSuccessful) throw Exception("Download failed (HTTP ${resp.code})")
                    val body = resp.body ?: throw Exception("Empty download")
                    val total = body.contentLength()
                    val dir = File(act.cacheDir, "apk").apply { mkdirs() }
                    val f = File(dir, "AnuarDoc-update.apk")
                    var done = 0L
                    var lastPct = -1
                    body.byteStream().use { input ->
                        FileOutputStream(f).use { out ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                done += n
                                if (total > 0) {
                                    val pct = (done * 100 / total).toInt()
                                    if (pct != lastPct) {
                                        lastPct = pct
                                        act.runOnUiThread { web.evaluateJavascript("window.__novaProgress && window.__novaProgress('$id', $pct)", null) }
                                    }
                                }
                            }
                        }
                    }
                    if (f.length() < 100_000) throw Exception("Downloaded file is not a valid APK")
                    val uri = FileProvider.getUriForFile(act, act.packageName + ".files", f)
                    val install = Intent(Intent.ACTION_VIEW)
                        .setDataAndType(uri, "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                    act.runOnUiThread { act.startActivity(install) }
                    deliver(cb, JSONObject().put("ok", true).toString())
                }
            } catch (e: Exception) {
                deliver(cb, err(e.message))
            }
        }
    }

    // ------------------------------------------------------------------ print / export to PDF
    @JavascriptInterface
    fun printHtml(html: String, jobName: String) {
        act.runOnUiThread {
            val pv = WebView(act)
            pv.settings.javaScriptEnabled = false
            pv.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    return if (request.url.host == MainActivity.ASSET_HOST) act.serveAsset(request.url) else null
                }

                override fun onPageFinished(view: WebView, url: String) {
                    val pm = act.getSystemService(Context.PRINT_SERVICE) as PrintManager
                    val name = jobName.ifEmpty { "AnuarDoc" }
                    pm.print(
                        name,
                        view.createPrintDocumentAdapter(name),
                        PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build()
                    )
                }
            }
            printView = pv // keep a strong reference while printing
            pv.loadDataWithBaseURL("https://${MainActivity.ASSET_HOST}/", html, "text/html", "utf-8", null)
        }
    }

    // ------------------------------------------------------------------ private library storage
    private fun libFile(name: String): File = File(libraryDir, name.replace(Regex("[\\\\/:*?\"<>|]"), "_"))

    @JavascriptInterface
    fun libList(): String {
        val arr = JSONArray()
        libraryDir.listFiles()?.sortedByDescending { it.lastModified() }?.forEach { f ->
            if (f.isFile) arr.put(JSONObject().put("name", f.name).put("size", f.length()).put("mtime", f.lastModified()))
        }
        return arr.toString()
    }

    @JavascriptInterface
    fun libRead(name: String, cb: String) {
        exec.execute {
            try {
                val f = libFile(name)
                deliver(cb, JSONObject().put("name", f.name).put("b64", Base64.encodeToString(f.readBytes(), Base64.NO_WRAP)).toString())
            } catch (e: Exception) { deliver(cb, err(e.message)) }
        }
    }

    @JavascriptInterface
    fun libWrite(name: String, b64: String, cb: String) {
        exec.execute {
            try {
                libFile(name).writeBytes(Base64.decode(b64, Base64.NO_WRAP))
                deliver(cb, JSONObject().put("ok", true).toString())
            } catch (e: Exception) { deliver(cb, err(e.message)) }
        }
    }

    @JavascriptInterface
    fun libDelete(name: String): Boolean = libFile(name).delete()

    // ------------------------------------------------------------------ activity results
    fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        when (requestCode) {
            REQ_OPEN -> {
                val cb = openCb ?: return
                openCb = null
                if (resultCode != Activity.RESULT_OK || data == null) {
                    deliver(cb, JSONObject().put("cancelled", true).toString()); return
                }
                val uris = ArrayList<Uri>()
                val clip = data.clipData
                if (clip != null) for (i in 0 until clip.itemCount) uris.add(clip.getItemAt(i).uri)
                else data.data?.let { uris.add(it) }
                exec.execute {
                    try {
                        val arr = JSONArray()
                        uris.forEach { arr.put(readUri(it)) }
                        deliver(cb, JSONObject().put("files", arr).toString())
                    } catch (e: Exception) { deliver(cb, err(e.message)) }
                }
            }
            REQ_SAVE -> {
                val cb = saveCb ?: return
                val bytes = saveBytes
                saveCb = null; saveBytes = null
                val uri = data?.data
                if (resultCode != Activity.RESULT_OK || uri == null || bytes == null) {
                    deliver(cb, JSONObject().put("cancelled", true).toString()); return
                }
                exec.execute {
                    try {
                        act.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) }
                        deliver(cb, JSONObject().put("ok", true).put("name", displayName(uri)).toString())
                    } catch (e: Exception) { deliver(cb, err(e.message)) }
                }
            }
            REQ_SCAN -> {
                val cb = scanCb ?: return
                scanCb = null
                if (resultCode != Activity.RESULT_OK || data == null) {
                    deliver(cb, JSONObject().put("cancelled", true).toString()); return
                }
                exec.execute {
                    try {
                        val result = GmsDocumentScanningResult.fromActivityResultIntent(data)
                        val out = JSONObject()
                        val pages = JSONArray()
                        result?.pages?.forEach { p ->
                            val b = act.contentResolver.openInputStream(p.imageUri)?.use { it.readBytes() }
                            if (b != null) pages.put(Base64.encodeToString(b, Base64.NO_WRAP))
                        }
                        out.put("pages", pages)
                        result?.pdf?.let { pdf ->
                            val b = act.contentResolver.openInputStream(pdf.uri)?.use { it.readBytes() }
                            if (b != null) out.put("pdfB64", Base64.encodeToString(b, Base64.NO_WRAP))
                        }
                        deliver(cb, out.toString())
                    } catch (e: Exception) { deliver(cb, err(e.message)) }
                }
            }
        }
    }
}
