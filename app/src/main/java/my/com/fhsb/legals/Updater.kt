package my.com.fhsb.legals

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import okhttp3.Request
import org.json.JSONObject
import java.io.File

/** Semak dan pasang APK terkini daripada GitHub Releases. */
object Updater {
    private const val API = "https://api.github.com/repos/anuarjohari1977/claude/releases/latest"

    data class Release(val build: Int, val url: String, val name: String)

    fun latest(): Release? {
        val req = Request.Builder().url(API).header("Accept", "application/vnd.github+json").build()
        http.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw Exception("HTTP ${res.code}")
            val o = JSONObject(res.body!!.string())
            val build = Regex("(\\d+)$").find(o.optString("tag_name"))?.value?.toIntOrNull() ?: return null
            val assets = o.optJSONArray("assets") ?: return null
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (a.optString("name").endsWith(".apk")) return Release(build, a.getString("browser_download_url"), o.optString("name"))
            }
            return null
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
        val f = File(dir, "LEGALS-${r.build}.apk")
        http.newCall(Request.Builder().url(r.url).build()).execute().use { res ->
            if (!res.isSuccessful) throw Exception("HTTP ${res.code}")
            f.outputStream().use { o -> res.body!!.byteStream().copyTo(o) }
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
