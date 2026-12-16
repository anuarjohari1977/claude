package com.anuar.isdsync

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Auto-update: semak GitHub release terbaru, muat turun APK dan pasang. */
object Updater {
    private const val API = "https://api.github.com/repos/anuarjohari1977/claude/releases?per_page=100"
    private const val PREFIX = "anuar-isd-v1."

    fun check(act: Activity, manual: Boolean) {
        Thread {
            try {
                val c = URL(API).openConnection() as HttpURLConnection
                c.setRequestProperty("Accept", "application/vnd.github+json")
                c.connectTimeout = 15000; c.readTimeout = 20000
                val arr = JSONArray(c.inputStream.bufferedReader().readText())
                var best = 0; var url: String? = null; var notes = ""
                for (i in 0 until arr.length()) {
                    val r = arr.getJSONObject(i)
                    val tag = r.optString("tag_name")
                    if (!tag.startsWith(PREFIX)) continue
                    val n = tag.removePrefix(PREFIX).toIntOrNull() ?: continue
                    if (n <= best) continue
                    val assets = r.optJSONArray("assets") ?: continue
                    for (j in 0 until assets.length()) {
                        val a = assets.getJSONObject(j)
                        if (a.optString("name").endsWith(".apk")) {
                            best = n; url = a.optString("browser_download_url"); notes = r.optString("body")
                        }
                    }
                }
                val u = url
                act.runOnUiThread {
                    if (best > BuildConfig.VERSION_CODE && u != null) {
                        AlertDialog.Builder(act)
                            .setTitle("Versi baru 1.$best")
                            .setMessage("Versi semasa: ${BuildConfig.VERSION_NAME}\n\n" + notes.take(400))
                            .setPositiveButton("Kemas kini") { _, _ -> download(act, u) }
                            .setNegativeButton("Nanti", null).show()
                    } else if (manual) {
                        Toast.makeText(act, "Sudah versi terkini (${BuildConfig.VERSION_NAME})", Toast.LENGTH_LONG).show()
                    }
                }
            } catch (e: Exception) {
                if (manual) act.runOnUiThread {
                    Toast.makeText(act, "Gagal semak kemas kini: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    private fun download(act: Activity, url: String) {
        if (!act.packageManager.canRequestPackageInstalls()) {
            Toast.makeText(act, "Benarkan 'Install unknown apps' untuk ANUAR ISD, kemudian tekan Kemas kini semula", Toast.LENGTH_LONG).show()
            act.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + act.packageName)))
            return
        }
        val dlg = AlertDialog.Builder(act).setTitle("Muat turun…").setMessage("0%").setCancelable(false).show()
        Thread {
            try {
                val f = File(act.getExternalFilesDir(null), "update.apk")
                var c = URL(url).openConnection() as HttpURLConnection
                c.instanceFollowRedirects = true
                var hops = 0
                while (c.responseCode in 300..399 && hops++ < 5) {
                    val loc = c.getHeaderField("Location"); c.disconnect()
                    c = URL(loc).openConnection() as HttpURLConnection
                }
                val total = c.contentLengthLong
                c.inputStream.use { inp ->
                    f.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024); var n: Int; var got = 0L; var lastPct = -1
                        while (inp.read(buf).also { n = it } > 0) {
                            out.write(buf, 0, n); got += n
                            if (total > 0) {
                                val pct = (got * 100 / total).toInt()
                                if (pct != lastPct) { lastPct = pct; act.runOnUiThread { dlg.setMessage("$pct%") } }
                            }
                        }
                    }
                }
                act.runOnUiThread {
                    dlg.dismiss()
                    val uri = FileProvider.getUriForFile(act, act.packageName + ".files", f)
                    act.startActivity(Intent(Intent.ACTION_VIEW)
                        .setDataAndType(uri, "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            } catch (e: Exception) {
                act.runOnUiThread {
                    dlg.dismiss()
                    Toast.makeText(act, "Gagal muat turun: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }
}
