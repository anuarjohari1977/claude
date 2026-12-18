package com.anuar.isdsync

import android.content.Context
import android.os.Handler
import android.util.Base64
import android.webkit.WebView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/**
 * Gambar lampiran ISD (Description & Notes/Conversations) → disalin ke Box
 * (folder khas Cloud.ATT_LINK) supaya semua pengguna boleh melihatnya dalam app tanpa sesi ISD.
 * Nama fail di Box disimpan dalam rekod tiket: rec.isdImg = ["ISD_<id>_<kunci>__<nama>", …].
 */
class AttPass(private val c: Context, private val web: WebView, private val h: Handler) {

    companion object {
        @Volatile var current: AttPass? = null
        private val IMG = Regex("\\.(jpe?g|png|gif|webp|bmp)$", RegexOption.IGNORE_CASE)
        fun cacheDir(c: Context) = File(c.cacheDir, "isdimg").apply { mkdirs() }
        fun safe(s: String) = s.replace(Regex("[^A-Za-z0-9._-]"), "_").take(60)
    }

    private val ex = Executors.newSingleThreadExecutor()
    private var finished = false
    private lateinit var recsRef: JSONObject
    private lateinit var doneCb: () -> Unit
    private val owner = HashMap<String, String>()   // kunci fail → id tiket

    fun run(recs: JSONObject, ids: Collection<String>, status: (String) -> Unit, max: Int, done: () -> Unit) {
        recsRef = recs; doneCb = done
        status("Semak gambar lampiran di Box…")
        Thread {
            // 1) Senarai fail sedia ada di Box + buang gambar berganda (satu gambar sahaja bagi setiap nama fail setiap tiket)
            val box = try { Cloud.listNames(c, Cloud.ATT_LINK) } catch (_: Exception) { emptyList() }
            val keep = HashMap<String, String>()          // "<id>|<nama>" → nama fail di Box yang dikekalkan
            val rx = Regex("^ISD_(\\d+)(?:_[0-9a-f-]+)?__(.+)$", RegexOption.IGNORE_CASE)
            for (f in box.sortedBy { if (Regex("^ISD_\\d+__").containsMatchIn(it)) 0 else 1 }) {
                val m = rx.find(f) ?: continue
                val k = m.groupValues[1] + "|" + m.groupValues[2].lowercase()
                if (keep.containsKey(k)) Cloud.delAtt(c, f) else keep[k] = f
            }
            h.post { build(ids, keep, status, max, box.isNotEmpty()) }
        }.start()
    }

    private fun build(ids: Collection<String>, keep: Map<String, String>, status: (String) -> Unit, max: Int, listed: Boolean) {
        val recs = recsRef
        val items = JSONArray()
        for (id in ids) {
            val r = recs.optJSONObject(id) ?: continue
            // isdImg = gambar yang memang ada di Box (tanpa pendua)
            val prev = r.optJSONArray("isdImg")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList()
            val onBox = keep.filterKeys { it.startsWith("$id|") }.values.toMutableList()
            val names = LinkedHashSet<String>()
            if (listed) names += onBox else names += prev
            val have = names.map { it.substringAfter("__").lowercase() }.toMutableSet()
            val d = r.optJSONObject("detail")
            if (d != null) {
                val all = ArrayList<JSONObject>()
                d.optJSONArray("att")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let { all += it } }
                d.optJSONArray("conv")?.let { cv -> for (i in 0 until cv.length()) cv.optJSONObject(i)?.optJSONArray("a")?.let { a -> for (j in 0 until a.length()) a.optJSONObject(j)?.let { all += it } } }
                for (a in all) {
                    val n = a.optString("n"); val u = a.optString("u")
                    if (u.isBlank() || !IMG.containsMatchIn(n)) continue
                    val sn = safe(n)
                    if (sn.lowercase() in have) continue           // sudah ada → jangan salin semula
                    have += sn.lowercase()
                    if (items.length() >= max) continue
                    val key = "ISD_${id}__$sn"
                    owner[key] = id; items.put(JSONObject().put("k", key).put("u", u))
                }
            }
            r.put("isdImg", JSONArray(names.toList()))
        }
        if (items.length() == 0) { done(); return }
        status("Gambar lampiran ISD baharu: ${items.length()} fail…")
        current = this
        web.evaluateJavascript(IsdJs.attFetch(items)) {}
        h.postDelayed({ end() }, 240_000)
    }

    private fun done() { finished = true; ex.shutdown(); doneCb() }

    /** Dipanggil dari JavascriptInterface. */
    fun onAtt(key: String, dataUrl: String, mime: String) {
        if (dataUrl.isBlank()) return
        ex.execute {
            try {
                val b64 = dataUrl.substringAfter(",", "")
                val bytes = Img.shrink(Base64.decode(b64, Base64.DEFAULT))   // kecilkan sebelum simpan ke Box
                File(cacheDir(c), key).writeBytes(bytes)
                val code = Cloud.putAtt(c, key, bytes, "image/jpeg")
                if (code in 200..299) h.post {
                    val id = owner[key] ?: return@post
                    val r = recsRef.optJSONObject(id) ?: return@post
                    val a = r.optJSONArray("isdImg") ?: JSONArray().also { r.put("isdImg", it) }
                    if ((0 until a.length()).none { a.optString(it) == key }) a.put(key)
                }
            } catch (_: Exception) {}
        }
    }

    fun onDone() { ex.execute { h.post { end() } } }

    private fun end() {
        if (finished) return
        finished = true; current = null
        ex.shutdown(); doneCb()
    }
}
