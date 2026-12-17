package my.anuarjohari.testlab

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Semak dan pasang APK TestLAB terkini daripada GitHub Releases.
 * Repo yang sama juga menerbitkan app lain, jadi hanya tag "testlab-build-N" diambil kira.
 */
object Updater {
    private const val API = "https://api.github.com/repos/anuarjohari1977/claude/releases?per_page=50"
    private const val TAG_PREFIX = "testlab-build-"

    data class Release(val build: Int, val url: String, val name: String)

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 60000
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "TestLABApp")
        }

    fun latest(): Release? {
        val c = open(API)
        try {
            if (c.responseCode != 200) throw Exception("HTTP ${c.responseCode}")
            val arr = JSONArray(c.inputStream.bufferedReader().use { it.readText() })
            var best: Release? = null
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val tag = o.optString("tag_name")
                if (!tag.startsWith(TAG_PREFIX) || o.optBoolean("draft")) continue
                val build = tag.removePrefix(TAG_PREFIX).toIntOrNull() ?: continue
                val assets = o.optJSONArray("assets") ?: continue
                for (j in 0 until assets.length()) {
                    val a = assets.getJSONObject(j)
                    if (a.optString("name").endsWith(".apk") && (best == null || build > best.build)) {
                        best = Release(build, a.getString("browser_download_url"), o.optString("name"))
                    }
                }
            }
            return best
        } finally {
            c.disconnect()
        }
    }

    fun canInstall(ctx: Context) = ctx.packageManager.canRequestPackageInstalls()

    fun askPermission(ctx: Context) {
        ctx.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + ctx.packageName))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    fun download(ctx: Context, r: Release): File {
        val dir = File(ctx.cacheDir, "apk").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val f = File(dir, "TestLAB-${r.build}.apk")
        val c = open(r.url)
        c.setRequestProperty("Accept", "application/octet-stream")
        try {
            if (c.responseCode != 200) throw Exception("HTTP ${c.responseCode}")
            c.inputStream.use { i -> f.outputStream().use { o -> i.copyTo(o) } }
        } finally {
            c.disconnect()
        }
        return f
    }

    fun install(ctx: Context, f: File) {
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", f)
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
