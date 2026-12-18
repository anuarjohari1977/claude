package com.anuar.isdsync

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

/** Application: jejak app di depan/belakang + jadual semakan kemas kini latar belakang. */
class App : Application() {
    companion object { @Volatile var resumed = 0 }

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityResumed(a: Activity) { resumed++ }
            override fun onActivityPaused(a: Activity) { resumed = maxOf(0, resumed - 1) }
            override fun onActivityCreated(a: Activity, b: Bundle?) {}
            override fun onActivityStarted(a: Activity) {}
            override fun onActivityStopped(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {}
        })
        Updater.schedule(this)
        Notices.schedule(this)
        BgSync.schedule(this)
    }
}

/** Semakan berkala (setiap 6 jam) walaupun app tidak dibuka. */
class UpdateWorker(c: Context, p: WorkerParameters) : Worker(c, p) {
    override fun doWork(): Result {
        val c = applicationContext
        if (!Updater.autoOn(c)) return Result.success()
        val rel = try { Updater.latest() } catch (e: Exception) { return Result.retry() } ?: return Result.success()
        if (rel.n <= BuildConfig.VERSION_CODE) return Result.success()
        val sp = Updater.sp(c)
        if (sp.getInt("triedVer", 0) == rel.n && System.currentTimeMillis() - sp.getLong("triedAt", 0) < 3 * 3600_000L) return Result.success()
        sp.edit().putInt("triedVer", rel.n).putLong("triedAt", System.currentTimeMillis()).apply()
        return try { Updater.downloadAndInstall(c, rel, null); Result.success() } catch (e: Exception) { Result.retry() }
    }
}

/** Terima keputusan pemasangan. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val ver = i.getIntExtra("ver", 0)
        when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, -999)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = (if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                               else i.getParcelableExtra(Intent.EXTRA_INTENT)) ?: return
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (App.resumed > 0) {
                    try { c.startActivity(confirm); return } catch (_: Exception) {}
                }
                Updater.notify(c, "ANUAR ISD 1.$ver sedia", "Tekan untuk pasang kemas kini", confirm)
            }
            PackageInstaller.STATUS_SUCCESS -> {}
            else -> {
                val msg = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "ralat"
                Handler(Looper.getMainLooper()).post {
                    Toast.makeText(c, "Kemas kini gagal: $msg", Toast.LENGTH_LONG).show()
                }
            }
        }
    }
}

object Updater {
    private const val API = "https://api.github.com/repos/anuarjohari1977/claude/releases?per_page=100"
    private const val PREFIX = "anuar-isd-v1."
    private const val CH = "update"

    data class Rel(val n: Int, val url: String, val notes: String)

    fun sp(c: Context) = c.getSharedPreferences("app", Context.MODE_PRIVATE)
    fun autoOn(c: Context) = sp(c).getBoolean("auto", true)
    fun setAuto(c: Context, on: Boolean) = sp(c).edit().putBoolean("auto", on).apply()

    fun schedule(c: Context) {
        val req = PeriodicWorkRequestBuilder<UpdateWorker>(6, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(c).enqueueUniquePeriodicWork("auto-update", ExistingPeriodicWorkPolicy.KEEP, req)
    }

    /** Release ANUAR ISD terbaru di GitHub. */
    fun latest(): Rel? {
        val c = URL(API).openConnection() as HttpURLConnection
        c.setRequestProperty("Accept", "application/vnd.github+json")
        c.connectTimeout = 15000; c.readTimeout = 20000
        val arr = JSONArray(c.inputStream.bufferedReader().readText())
        var best: Rel? = null
        for (i in 0 until arr.length()) {
            val r = arr.getJSONObject(i)
            val tag = r.optString("tag_name")
            if (!tag.startsWith(PREFIX)) continue
            val n = tag.removePrefix(PREFIX).toIntOrNull() ?: continue
            if (best != null && n <= best.n) continue
            val assets = r.optJSONArray("assets") ?: continue
            for (j in 0 until assets.length()) {
                val a = assets.getJSONObject(j)
                if (a.optString("name").endsWith(".apk")) best = Rel(n, a.optString("browser_download_url"), r.optString("body"))
            }
        }
        return best
    }

    /** Dipanggil bila app dibuka / kembali ke depan. */
    fun check(act: Activity, manual: Boolean) {
        val sp = sp(act)
        if (!manual && System.currentTimeMillis() - sp.getLong("lastCheck", 0) < 20 * 60_000L) return
        sp.edit().putLong("lastCheck", System.currentTimeMillis()).apply()
        Thread {
            try {
                val rel = latest()
                act.runOnUiThread {
                    when {
                        rel == null || rel.n <= BuildConfig.VERSION_CODE ->
                            if (manual) toast(act, "Sudah versi terkini (${BuildConfig.VERSION_NAME})")
                        autoOn(act) && !manual -> startForeground(act, rel)
                        else -> AlertDialog.Builder(act)
                            .setTitle("Versi baru 1.${rel.n}")
                            .setMessage("Versi semasa: ${BuildConfig.VERSION_NAME}\n\n" + rel.notes.take(400))
                            .setPositiveButton("Kemas kini") { _, _ -> startForeground(act, rel) }
                            .setNegativeButton("Nanti", null).show()
                    }
                }
            } catch (e: Exception) {
                if (manual) act.runOnUiThread { toast(act, "Gagal semak kemas kini: ${e.message}") }
            }
        }.start()
    }

    private fun startForeground(act: Activity, rel: Rel) {
        if (!act.packageManager.canRequestPackageInstalls()) {
            AlertDialog.Builder(act)
                .setTitle("Benarkan auto-update")
                .setMessage("Versi 1.${rel.n} tersedia. Benarkan ANUAR ISD memasang kemas kini (sekali sahaja), kemudian kembali ke app.")
                .setPositiveButton("Buka tetapan") { _, _ ->
                    act.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + act.packageName)))
                }
                .setNegativeButton("Nanti", null).show()
            sp(act).edit().putLong("lastCheck", 0).apply() // semak semula bila kembali
            return
        }
        val dlg = AlertDialog.Builder(act).setTitle("Kemas kini ke 1.${rel.n}").setMessage("Memuat turun… 0%").setCancelable(false).show()
        Thread {
            try {
                downloadAndInstall(act.applicationContext, rel) { p -> act.runOnUiThread { dlg.setMessage("Memuat turun… $p%") } }
                act.runOnUiThread { dlg.setMessage("Memasang…") ; Handler(Looper.getMainLooper()).postDelayed({ try { dlg.dismiss() } catch (_: Exception) {} }, 4000) }
            } catch (e: Exception) {
                act.runOnUiThread { dlg.dismiss(); toast(act, "Gagal kemas kini: ${e.message}") }
            }
        }.start()
    }

    /** Muat turun APK dan pasang melalui PackageInstaller (senyap jika Android benarkan). */
    fun downloadAndInstall(c: Context, rel: Rel, progress: ((Int) -> Unit)?) {
        val f = File(c.cacheDir, "update.apk")
        var conn = URL(rel.url).openConnection() as HttpURLConnection
        var hops = 0
        while (conn.responseCode in 300..399 && hops++ < 5) {
            val loc = conn.getHeaderField("Location"); conn.disconnect()
            conn = URL(loc).openConnection() as HttpURLConnection
        }
        val total = conn.contentLengthLong
        conn.inputStream.use { inp ->
            f.outputStream().use { out ->
                val buf = ByteArray(64 * 1024); var n: Int; var got = 0L; var last = -1
                while (inp.read(buf).also { n = it } > 0) {
                    out.write(buf, 0, n); got += n
                    if (total > 0 && progress != null) {
                        val p = (got * 100 / total).toInt()
                        if (p != last) { last = p; progress(p) }
                    }
                }
            }
        }
        install(c, f, rel.n)
    }

    private fun install(c: Context, f: File, ver: Int) {
        val pi = c.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(c.packageName)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = pi.createSession(params)
        pi.openSession(id).use { s ->
            s.openWrite("base.apk", 0, f.length()).use { out ->
                f.inputStream().use { it.copyTo(out) }
                s.fsync(out)
            }
            val intent = Intent(c, InstallReceiver::class.java).putExtra("ver", ver)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            s.commit(PendingIntent.getBroadcast(c, id, intent, flags).intentSender)
        }
    }

    fun notify(c: Context, title: String, text: String, intent: Intent) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CH, "Kemas kini app", NotificationManager.IMPORTANCE_HIGH))
        val pi = PendingIntent.getActivity(c, 7, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        nm.notify(77, NotificationCompat.Builder(c, CH)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(title).setContentText(text)
            .setContentIntent(pi).setAutoCancel(true).build())
    }

    /** Tunjuk mesej sekali selepas app dikemas kini. */
    fun announceIfUpdated(act: Activity) {
        val sp = sp(act)
        val prev = sp.getInt("ranVer", 0)
        if (prev != 0 && prev < BuildConfig.VERSION_CODE) toast(act, "✔ Dikemas kini ke versi ${BuildConfig.VERSION_NAME}")
        sp.edit().putInt("ranVer", BuildConfig.VERSION_CODE).apply()
    }

    private fun toast(c: Context, s: String) = Toast.makeText(c, s, Toast.LENGTH_LONG).show()
}
