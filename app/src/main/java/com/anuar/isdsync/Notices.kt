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
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Notifikasi dalaman (Root / Admin-A hantar; pengguna terima).
 * Status penghantaran: recv = telah diterima di telefon, read = telah dibaca dalam app.
 */
object Notices {
    val TARGETS = linkedMapOf(
        "ALL" to "Semua pengguna", "ROOT" to "Root", "ADMIN_A" to "Admin-A", "ADMIN_B" to "Admin-B",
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

    /** Senarai notifikasi untuk saya (terbaru dahulu) + status penghantaran untuk Root / Admin-A. */
    fun list(c: Context): JSONArray {
        val s = Auth.session(c)
        val me = s?.optString("phone") ?: ""
        val all = Cloud.getJson(c, Cloud.NOTICES).first?.optJSONArray("list") ?: JSONArray()
        val admin = Auth.isRootOrA(s)
        val users = if (admin) Cloud.getJson(c, Cloud.USERS).first?.optJSONObject("users") else null
        val out = JSONArray()
        for (i in all.length() - 1 downTo 0) {
            val n = all.getJSONObject(i)
            val mine = n.optString("from") == me
            if (!forMe(s, n) && !mine) continue
            val recv = n.optJSONObject("recv") ?: JSONObject(); val read = n.optJSONObject("read") ?: JSONObject()
            val o = JSONObject().put("id", n.optString("id")).put("time", n.optLong("time")).put("from", n.optString("from"))
                .put("fromName", n.optString("fromName")).put("title", n.optString("title")).put("msg", n.optString("msg"))
                .put("target", n.optString("target")).put("mine", mine)
                .put("meRead", read.has(me) || mine)
                .put("canDel", Auth.isRoot(s) || (mine && admin))
            if (admin && users != null) {
                // penerima = pengguna aktif dalam sasaran, selain pengirim
                val tot = JSONArray(); val rc = JSONArray(); val rd = JSONArray()
                users.keys().forEach { k ->
                    val u = users.optJSONObject(k) ?: return@forEach
                    if (!u.optBoolean("active") || k == n.optString("from") || !forMe(u, n)) return@forEach
                    tot.put(u.optString("name"))
                    if (read.has(k)) rd.put(u.optString("name")) else if (recv.has(k)) rc.put(u.optString("name"))
                }
                o.put("tot", tot.length()).put("readBy", rd).put("recvBy", rc)
                val pend = JSONArray()
                for (j in 0 until tot.length()) { val nm = tot.getString(j)
                    if ((0 until rd.length()).none { rd.getString(it) == nm } && (0 until rc.length()).none { rc.getString(it) == nm }) pend.put(nm) }
                o.put("pendBy", pend)
            }
            out.put(o)
        }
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
                    .put("title", title.ifBlank { "Makluman" }).put("msg", msg).put("target", target)
                    .put("recv", JSONObject()).put("read", JSONObject()))
                while (l.length() > 300) l.remove(0)
            }
            null
        } catch (e: Exception) { e.message }
    }

    /** Padam: Root boleh padam semua; Admin-A hanya notifikasi sendiri. */
    fun delete(c: Context, id: String): String? {
        val s = Auth.session(c) ?: return "Tiada sesi"
        var err: String? = null
        return try {
            Cloud.mutate(c, Cloud.NOTICES) { d ->
                val l = d.optJSONArray("list") ?: return@mutate
                for (i in 0 until l.length()) {
                    val n = l.getJSONObject(i)
                    if (n.optString("id") != id) continue
                    if (!Auth.isRoot(s) && !(Auth.isRootOrA(s) && n.optString("from") == s.optString("phone"))) { err = "Tiada kebenaran"; return@mutate }
                    l.remove(i); return@mutate
                }
            }
            err
        } catch (e: Exception) { e.message }
    }

    /** Tandakan diterima / dibaca oleh saya. */
    fun mark(c: Context, ids: Collection<String>, read: Boolean) {
        val me = Auth.session(c)?.optString("phone") ?: return
        if (ids.isEmpty()) return
        try {
            Cloud.mutate(c, Cloud.NOTICES) { d ->
                val l = d.optJSONArray("list") ?: return@mutate
                val now = System.currentTimeMillis()
                for (i in 0 until l.length()) {
                    val n = l.getJSONObject(i)
                    if (n.optString("id") !in ids) continue
                    val rv = n.optJSONObject("recv") ?: JSONObject().also { n.put("recv", it) }
                    if (!rv.has(me)) rv.put(me, now)
                    if (read) { val rd = n.optJSONObject("read") ?: JSONObject().also { n.put("read", it) }; if (!rd.has(me)) rd.put(me, now) }
                }
            }
        } catch (_: Exception) { }
    }

    // ---------------- latar belakang ----------------
    fun schedule(c: Context) {
        val net = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        WorkManager.getInstance(c).enqueueUniquePeriodicWork("notices",
            ExistingPeriodicWorkPolicy.UPDATE, PeriodicWorkRequestBuilder<NoticeWorker>(15, TimeUnit.MINUTES).setConstraints(net).build())
        fast(c, 1)
    }

    /** Semakan pantas berantai (setiap ~5 minit) supaya notifikasi sampai lebih cepat. */
    fun fast(c: Context, delayMin: Long, policy: ExistingWorkPolicy = ExistingWorkPolicy.REPLACE) {
        val net = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        WorkManager.getInstance(c).enqueueUniqueWork("notices-fast", policy,
            OneTimeWorkRequestBuilder<NoticeWorker>().addTag("fast").setInitialDelay(delayMin, TimeUnit.MINUTES).setConstraints(net).build())
    }

    fun show(c: Context, id: Int, title: String, text: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel("notice2", "Notifikasi ISD", NotificationManager.IMPORTANCE_HIGH).apply {
            enableVibration(true); enableLights(true)
        })
        val pi = PendingIntent.getActivity(c, 9, Intent(c, LoginActivity::class.java).putExtra("tab", "notice")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        nm.notify(id, NotificationCompat.Builder(c, "notice2")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title).setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setContentIntent(pi).setAutoCancel(true).build())
    }
}

class NoticeWorker(c: Context, p: WorkerParameters) : Worker(c, p) {
    override fun doWork(): Result {
        val c = applicationContext
        val s = Auth.session(c)
        if (s == null) return Result.success()
        try {
            val sp = c.getSharedPreferences("app", Context.MODE_PRIVATE)
            val shown = (sp.getStringSet("noticeShown", emptySet()) ?: emptySet()).toMutableSet()
            val list = Notices.list(c)
            val fresh = ArrayList<String>()
            for (i in 0 until list.length()) {
                val n = list.getJSONObject(i)
                val id = n.optString("id")
                if (n.optBoolean("mine") || n.optBoolean("meRead") || id in shown) continue
                Notices.show(c, (n.optLong("time") % 100000).toInt(), "🔔 " + n.optString("title"),
                    n.optString("msg") + "\n— " + n.optString("fromName"))
                shown += id; fresh += id
            }
            sp.edit().putStringSet("noticeShown", shown.toList().takeLast(400).toSet()).apply()
            Notices.mark(c, fresh, read = false)
        } catch (_: Exception) { }
        // rantai semakan pantas: worker "fast" jadualkan dirinya semula; worker berkala hanya pastikan rantai wujud
        if (tags.contains("fast")) Notices.fast(c, 5) else Notices.fast(c, 5, ExistingWorkPolicy.KEEP)
        return Result.success()
    }
}
