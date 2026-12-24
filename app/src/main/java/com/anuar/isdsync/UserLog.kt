package com.anuar.isdsync

import android.content.Context
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Log aktiviti pengguna → ISD_Log.csv di Box (satu fail dikongsi semua peranti).
 * Rekod disimpan dahulu dalam telefon (log_pending.csv) dan dihantar berkumpulan;
 * setiap kali dihantar, rekod lebih 30 hari dibuang. Hanya Master Root boleh melihat log.
 */
object UserLog {
    const val FILE = "ISD_Log.csv"
    const val KEEP_DAYS = 30
    val HEAD = listOf("Masa", "Epoch", "No. telefon", "Nama", "Peranan", "Tindakan", "Tiket", "Butiran", "Peranti", "Versi")
    private val lock = Any()
    @Volatile private var flushing = false

    private fun pending(c: Context) = File(c.filesDir, "log_pending.csv")
    private fun esc(v: String): String { val s = v.replace("\r", " ").replace("\n", " ").take(500)
        return if (s.contains(',') || s.contains('"')) "\"" + s.replace("\"", "\"\"") + "\"" else s }

    /** Rekod satu tindakan. [who] diberi bila tiada sesi (cth. log masuk gagal). */
    fun add(c: Context, action: String, detail: String = "", ticket: String = "", who: JSONObject? = null) {
        try {
            val s = who ?: Auth.session(c)
            val now = System.currentTimeMillis()
            val row = listOf(
                SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(now)), now.toString(),
                s?.optString("phone") ?: "", s?.optString("name") ?: "", Auth.ROLES[Auth.role(s)] ?: Auth.role(s),
                action, ticket, detail, "${Build.MANUFACTURER} ${Build.MODEL}".trim(), BuildConfig.VERSION_NAME
            ).joinToString(",") { esc(it) }
            synchronized(lock) { pending(c.applicationContext).appendText(row + "\n") }
        } catch (_: Exception) {}
        flushSoon(c)
    }

    private var last = 0L
    private fun flushSoon(c: Context) {
        val now = System.currentTimeMillis()
        if (now - last < 20_000) return
        last = now
        Thread { flush(c.applicationContext) }.start()
    }

    /** Hantar rekod tertangguh ke Box: baca → tambah → buang > 30 hari → simpan (If-Match). */
    fun flush(c: Context): Boolean {
        if (flushing) return false
        flushing = true
        try {
            val pf = pending(c)
            val add = synchronized(lock) { if (pf.exists()) pf.readText() else "" }.lines().filter { it.isNotBlank() }
            for (attempt in 0 until 4) {
                val r = try { Cloud.req(c, "GET", FILE) } catch (e: Exception) { return false }
                if (r.code != 200 && r.code != 404) return false
                val old = if (r.code == 200) (r.body?.toString(Charsets.UTF_8) ?: "").removePrefix("\uFEFF").lines().drop(1).filter { it.isNotBlank() } else emptyList()
                val cutoff = System.currentTimeMillis() - KEEP_DAYS * 86_400_000L
                val keep = (old + add).filter { line -> epochOf(line)?.let { it >= cutoff } ?: false }
                if (add.isEmpty() && keep.size == old.size) return true      // tiada perubahan
                val body = ("\uFEFF" + HEAD.joinToString(",") + "\n" + keep.joinToString("\n") + "\n").toByteArray(Charsets.UTF_8)
                val h = HashMap<String, String>()
                if (r.code == 200 && r.etag != null) h["If-Match"] = r.etag else if (r.code == 404) h["If-None-Match"] = "*"
                val w = try { Cloud.req(c, "PUT", FILE, body, "text/csv", if (attempt < 3) h else emptyMap()) } catch (e: Exception) { return false }
                if (w.code in 200..299) {
                    synchronized(lock) {   // buang rekod yang telah dihantar sahaja
                        val now = if (pf.exists()) pf.readText().lines().filter { it.isNotBlank() } else emptyList()
                        val rest = now.drop(add.size)
                        if (rest.isEmpty()) pf.delete() else pf.writeText(rest.joinToString("\n") + "\n")
                    }
                    return true
                }
                if (w.code != 412) return false
                Thread.sleep(500L + (Math.random() * 700).toLong())
            }
            return false
        } finally { flushing = false }
    }

    private fun parse(line: String): List<String> {
        val out = ArrayList<String>(); val sb = StringBuilder(); var q = false; var i = 0
        while (i < line.length) { val ch = line[i]
            if (q) { if (ch == '"') { if (i + 1 < line.length && line[i + 1] == '"') { sb.append('"'); i++ } else q = false } else sb.append(ch) }
            else when (ch) { '"' -> q = true; ',' -> { out += sb.toString(); sb.clear() } else -> sb.append(ch) }
            i++ }
        out += sb.toString(); return out
    }
    private fun epochOf(line: String): Long? = parse(line).getOrNull(1)?.toLongOrNull()

    /** Log 30 hari terakhir (Box + yang belum dihantar), terbaru dahulu. */
    fun read(c: Context): JSONArray {
        flush(c)
        val r = try { Cloud.req(c, "GET", FILE) } catch (e: Exception) { null }
        val lines = ArrayList<String>()
        if (r?.code == 200) lines += (r.body?.toString(Charsets.UTF_8) ?: "").removePrefix("\uFEFF").lines().drop(1).filter { it.isNotBlank() }
        synchronized(lock) { pending(c).takeIf { it.exists() }?.readText()?.lines()?.filter { it.isNotBlank() }?.let { lines += it } }
        val cutoff = System.currentTimeMillis() - KEEP_DAYS * 86_400_000L
        val out = lines.map { parse(it) }.filter { (it.getOrNull(1)?.toLongOrNull() ?: 0L) >= cutoff }
            .sortedByDescending { it.getOrNull(1)?.toLongOrNull() ?: 0L }
        return JSONArray(out.map { JSONArray(it) })
    }
}
