package com.anuar.isdsync

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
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
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Notifikasi dalaman (Root / Admin-A hantar; pengguna terima). */
object Notices {
    val TARGETS = linkedMapOf(
        "ALL" to "Semua pengguna", "ADMIN_A" to "Admin-A", "ADMIN_B" to "Admin-B",
        "Z3" to "Zon 3 (Perak, Putrajaya)", "Z5" to "Zon 5 (Melaka, N. Sembilan)",
        "PERAK" to "Perak", "PUTRAJAYA" to "Putrajaya", "MELAKA" to "Melaka", "NSEMBILAN" to "Negeri Sembilan"
    )

    fun forMe(s: JSONObject?, n: JSONObject): Boolean {
        if (s == null) return false
        val role = Auth.role(s)
        if (role == "ROOT") return true
        return when (val t = n.optString("target")) {
            "ALL" -> true
            "Z3", "Z5" -> {
                val zs = Auth.ZONES[t.drop(1)] ?: emptyList()
                (role == "ADMIN_B" && s.optString("zone") == t.drop(1)) || (Auth.ROLE_STATE[role] in zs) || role == "ADMIN_A"
            }
            else -> t == role
        }
    }

    fun mine(c: Context): JSONArray {
        val s = Auth.session(c)
        val list = Cloud.getJson(c, Cloud.NOTICES).first?.optJSONArray("list") ?: JSONArray()
        val out = JSONArray()
        for (i in list.length() - 1 downTo 0) { val n = list.getJSONObject(i); if (forMe(s, n)) out.put(n) }
        return out
    }

    fun send(c: Context, title: String, msg: String, target: String): String? {
        val s = Auth.session(c)
        if (!Auth.isRootOrA(s)) return "Tiada kebenaran"
        if (msg.isBlank()) return "Mesej kosong"
        return try {
            Cloud.mutate(c, Cloud.NOTICES) { d ->
                val l = d.optJSONArray("list") ?: JSONArray().also { d.put("list", it) }
                l.put(JSONObject().put("id", System.currentTimeMillis().toString()).put("time", System.currentTimeMillis())
                    .put("from", s?.optString("phone")).put("fromName", s?.optString("name"))
                    .put("title", title.ifBlank { "Makluman" }).put("msg", msg).put("target", target))
                while (l.length() > 300) l.remove(0)
            }
            null
        } catch (e: Exception) { e.message }
    }

    fun markSeen(c: Context) = c.getSharedPreferences("app", Context.MODE_PRIVATE).edit()
        .putLong("noticeSeen", System.currentTimeMillis()).apply()

    fun schedule(c: Context) {
        val req = PeriodicWorkRequestBuilder<NoticeWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        WorkManager.getInstance(c).enqueueUniquePeriodicWork("notices", ExistingPeriodicWorkPolicy.KEEP, req)
    }

    fun show(c: Context, id: Int, title: String, text: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel("notice", "Notifikasi ISD", NotificationManager.IMPORTANCE_HIGH))
        val pi = PendingIntent.getActivity(c, 9, Intent(c, LoginActivity::class.java).putExtra("tab", "notice")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        nm.notify(id, NotificationCompat.Builder(c, "notice")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title).setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pi).setAutoCancel(true).build())
    }
}

class NoticeWorker(c: Context, p: WorkerParameters) : Worker(c, p) {
    override fun doWork(): Result {
        val c = applicationContext
        val s = Auth.session(c) ?: return Result.success()
        val sp = c.getSharedPreferences("app", Context.MODE_PRIVATE)
        val seen = sp.getLong("noticeSeen", System.currentTimeMillis())
        var newest = seen
        val list = try { Notices.mine(c) } catch (_: Exception) { return Result.retry() }
        for (i in 0 until list.length()) {
            val n = list.getJSONObject(i)
            val t = n.optLong("time")
            if (t > seen && n.optString("from") != s.optString("phone")) {
                Notices.show(c, (t % 100000).toInt(), "🔔 " + n.optString("title"), n.optString("msg") + "\n— " + n.optString("fromName"))
                if (t > newest) newest = t
            }
        }
        sp.edit().putLong("noticeSeen", newest).apply()
        return Result.success()
    }
}
