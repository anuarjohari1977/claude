package com.anuar.plan

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import java.util.concurrent.atomic.AtomicInteger

/**
 * Foreground service: memastikan analisa Automated terus berjalan walaupun skrin
 * tertutup / app di latar belakang (CPU & Wi-Fi kekal aktif, proses tidak digantung).
 * Aktif selagi ada panggilan AiClient berjalan.
 */
class AiService : Service() {
    companion object {
        private const val CH_RUN = "ai_run"
        private const val CH_DONE = "ai_done"
        private const val ID_RUN = 4101
        private const val ID_DONE = 4102
        private val active = AtomicInteger(0)
        @Volatile private var lastOk = true

        fun begin(ctx: Context) {
            active.incrementAndGet()
            val i = Intent(ctx, AiService::class.java)
            try {
                if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
            } catch (e: Exception) { /* jika tidak dibenarkan, panggilan tetap berjalan tanpa service */ }
        }

        fun end(ctx: Context, ok: Boolean) {
            lastOk = ok
            if (active.decrementAndGet() <= 0) {
                active.set(0)
                try { ctx.startService(Intent(ctx, AiService::class.java).setAction("stop")) } catch (e: Exception) { }
            }
        }

        private fun channels(ctx: Context) {
            if (Build.VERSION.SDK_INT < 26) return
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CH_RUN, "Analisa Automated berjalan", NotificationManager.IMPORTANCE_LOW))
            nm.createNotificationChannel(NotificationChannel(CH_DONE, "Analisa Automated siap", NotificationManager.IMPORTANCE_DEFAULT))
        }

        private fun openApp(ctx: Context): PendingIntent = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private var wake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        channels(this)
        if (intent?.action == "stop") { finish(); return START_NOT_STICKY }
        val n: Notification = NotificationCompat.Builder(this, CH_RUN)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("ANUAR PLAN")
            .setContentText("Automated sedang menganalisa… (berjalan walaupun skrin tertutup)")
            .setProgress(0, 0, true).setOngoing(true).setContentIntent(openApp(this))
            .setPriority(NotificationCompat.PRIORITY_LOW).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(ID_RUN, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else startForeground(ID_RUN, n)
        if (wake == null) {
            wake = (getSystemService(Context.POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "anuarplan:ai").apply { setReferenceCounted(false); acquire(60 * 60 * 1000L) }
        }
        if (wifi == null) {
            try {
                @Suppress("DEPRECATION")
                wifi = (applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
                    .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "anuarplan:ai").apply { setReferenceCounted(false); acquire() }
            } catch (e: Exception) { }
        }
        if (active.get() <= 0) finish()
        return START_NOT_STICKY
    }

    private fun finish() {
        try { wake?.let { if (it.isHeld) it.release() } } catch (e: Exception) { }
        try { wifi?.let { if (it.isHeld) it.release() } } catch (e: Exception) { }
        wake = null; wifi = null
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else @Suppress("DEPRECATION") stopForeground(true)
        // makluman siap (berguna jika skrin tertutup / app di latar belakang)
        if (!MainActivity.visible) {
            try {
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(ID_DONE, NotificationCompat.Builder(this, CH_DONE)
                    .setSmallIcon(android.R.drawable.stat_sys_download_done)
                    .setContentTitle("ANUAR PLAN")
                    .setContentText(if (lastOk) "✔ Analisa Automated siap — tekan untuk lihat" else "Analisa Automated terhenti — buka app untuk cuba semula")
                    .setAutoCancel(true).setContentIntent(openApp(this)).build())
            } catch (e: Exception) { }
        }
        stopSelf()
    }

    override fun onDestroy() {
        try { wake?.let { if (it.isHeld) it.release() } } catch (e: Exception) { }
        try { wifi?.let { if (it.isHeld) it.release() } } catch (e: Exception) { }
        super.onDestroy()
    }
}
