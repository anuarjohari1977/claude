package com.anuar.docfix.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import com.anuar.docfix.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Kemas kini automatik: semak GitHub Releases (tag docfix-build-N) dan pasang APK terbaharu.
 * Nombor build = versionCode apps (GITHUB_RUN_NUMBER).
 */
object Updater {
    private const val API = "https://api.github.com/repos/anuarjohari1977/claude/releases?per_page=40"
    private const val TAG_PREFIX = "docfix-build-"
    private const val ASSET = "ANUAR_DOCFIX.apk"

    data class Release(val build: Int, val url: String, val size: Long, val notes: String)

    enum class Stage { IDLE, CHECKING, AVAILABLE, LATEST, DOWNLOADING, READY, ERROR }

    // Keadaan UI (dibaca oleh UpdateDialogs)
    var stage by mutableStateOf(Stage.IDLE)
    var release by mutableStateOf<Release?>(null)
    var progress by mutableFloatStateOf(0f)
    var error by mutableStateOf<String?>(null)
    var showDialog by mutableStateOf(false)
    private var apkFile: File? = null
    private var autoChecked = false

    val currentBuild: Int get() = BuildConfig.VERSION_CODE

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val http = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    /** Semak sekali bila apps dibuka (senyap jika tiada kemas kini atau tiada internet). */
    fun autoCheck(ctx: Context) {
        if (autoChecked) return
        autoChecked = true
        check(ctx, manual = false)
    }

    fun check(ctx: Context, manual: Boolean) {
        if (stage == Stage.CHECKING || stage == Stage.DOWNLOADING) return
        stage = Stage.CHECKING; error = null
        if (manual) showDialog = true
        scope.launch {
            try {
                val r = withContext(Dispatchers.IO) { latest() }
                release = r
                if (r != null && r.build > currentBuild) {
                    stage = Stage.AVAILABLE; showDialog = true
                } else {
                    stage = Stage.LATEST
                }
            } catch (e: Exception) {
                error = e.message; stage = Stage.ERROR
            }
        }
    }

    private fun latest(): Release? {
        val req = Request.Builder().url(API).header("Accept", "application/vnd.github+json").build()
        http.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw Exception("GitHub HTTP ${res.code}")
            val arr = JSONArray(res.body?.string() ?: "[]")
            var best: Release? = null
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val tag = o.optString("tag_name")
                if (!tag.startsWith(TAG_PREFIX) || o.optBoolean("draft")) continue
                val build = tag.removePrefix(TAG_PREFIX).toIntOrNull() ?: continue
                val assets = o.optJSONArray("assets") ?: continue
                for (j in 0 until assets.length()) {
                    val a = assets.getJSONObject(j)
                    if (a.optString("name") == ASSET && (best == null || build > best.build)) {
                        best = Release(build, a.getString("browser_download_url"), a.optLong("size"), o.optString("body"))
                    }
                }
            }
            return best
        }
    }

    fun download(ctx: Context) {
        val r = release ?: return
        if (stage == Stage.DOWNLOADING) return
        stage = Stage.DOWNLOADING; progress = 0f; error = null
        scope.launch {
            try {
                val f = withContext(Dispatchers.IO) {
                    val dir = File(ctx.cacheDir, "apk").apply { mkdirs() }
                    dir.listFiles()?.forEach { it.delete() }
                    val out = File(dir, "ANUAR_DOCFIX-${r.build}.apk")
                    http.newCall(Request.Builder().url(r.url).build()).execute().use { res ->
                        if (!res.isSuccessful) throw Exception("Muat turun gagal: HTTP ${res.code}")
                        val body = res.body ?: throw Exception("Tiada data")
                        val total = body.contentLength().takeIf { it > 0 } ?: r.size
                        body.byteStream().use { input ->
                            out.outputStream().use { o ->
                                val buf = ByteArray(64 * 1024)
                                var done = 0L
                                var shown = 0f
                                while (true) {
                                    val n = input.read(buf)
                                    if (n < 0) break
                                    o.write(buf, 0, n)
                                    done += n
                                    if (total > 0) {
                                        val p = (done.toFloat() / total).coerceIn(0f, 1f)
                                        if (p - shown >= 0.01f || p >= 1f) {
                                            shown = p
                                            withContext(Dispatchers.Main) { progress = p }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    out
                }
                apkFile = f
                stage = Stage.READY
                install(ctx)
            } catch (e: Exception) {
                error = e.message; stage = Stage.ERROR
            }
        }
    }

    fun canInstall(ctx: Context) = ctx.packageManager.canRequestPackageInstalls()

    fun askPermission(ctx: Context) {
        ctx.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + ctx.packageName))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    fun install(ctx: Context) {
        val f = apkFile ?: return
        if (!canInstall(ctx)) {
            error = "Benarkan \"Pasang apps tidak diketahui\" untuk ANUAR DOCFIX, kemudian tekan PASANG."
            askPermission(ctx)
            return
        }
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", f)
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
