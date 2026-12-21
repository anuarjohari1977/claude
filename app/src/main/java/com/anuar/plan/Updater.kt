package com.anuar.plan

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Kemas kini automatik dalam app: muat turun APK dari GitHub Releases
 * (tag anuarplan-build-N) dan buka pemasang Android.
 * Status dihantar ke JS: window.__upd(stage, value).
 */
object Updater {
    private val http = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()
    @Volatile private var busy = false
    private var apk: File? = null

    private fun js(a: MainActivity, stage: String, v: String) =
        a.runJs("window.__upd&&window.__upd(${org.json.JSONObject.quote(stage)},${org.json.JSONObject.quote(v)})")

    fun download(a: MainActivity, url: String, build: Int) {
        if (busy) return
        busy = true
        Thread {
            try {
                val dir = File(a.cacheDir, "apk").apply { mkdirs() }
                dir.listFiles()?.forEach { it.delete() }
                val out = File(dir, "ANUAR_PLAN-$build.apk")
                http.newCall(Request.Builder().url(url).build()).execute().use { res ->
                    if (!res.isSuccessful) throw Exception("Muat turun gagal: HTTP ${res.code}")
                    val body = res.body ?: throw Exception("Tiada data")
                    val total = body.contentLength()
                    body.byteStream().use { input ->
                        out.outputStream().use { o ->
                            val buf = ByteArray(64 * 1024)
                            var done = 0L; var shown = -1
                            while (true) {
                                val n = input.read(buf); if (n < 0) break
                                o.write(buf, 0, n); done += n
                                if (total > 0) {
                                    val p = (done * 100 / total).toInt()
                                    if (p != shown) { shown = p; js(a, "progress", p.toString()) }
                                }
                            }
                        }
                    }
                }
                apk = out
                js(a, "ready", out.name)
                install(a)
            } catch (e: Exception) {
                js(a, "error", e.message ?: e.toString())
            } finally { busy = false }
        }.start()
    }

    fun install(a: MainActivity) = a.runOnUiThread {
        val f = apk
        if (f == null || !f.exists()) { js(a, "error", "Fail APK tiada — muat turun semula"); return@runOnUiThread }
        if (!a.packageManager.canRequestPackageInstalls()) {
            js(a, "perm", "")
            a.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + a.packageName)))
            return@runOnUiThread
        }
        val uri = FileProvider.getUriForFile(a, a.packageName + ".files", f)
        a.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        js(a, "installing", "")
    }
}
