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
        val items = JSONArray()
        for (id in ids) {
            val r = recs.optJSONObject(id) ?: continue
            val d = r.optJSONObject("detail") ?: continue
            val have = r.optJSONArray("isdImg")?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } ?: emptySet()
            val all = ArrayList<JSONObject>()
            d.optJSONArray("att")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let { all += it } }
            d.optJSONArray("conv")?.let { cv -> for (i in 0 until cv.length()) cv.optJSONObject(i)?.optJSONArray("a")?.let { a -> for (j in 0 until a.length()) a.optJSONObject(j)?.let { all += it } } }
            for (a in all) {
                val n = a.optString("n"); val u = a.optString("u")
                if (u.isBlank() || !IMG.containsMatchIn(n)) continue
                val key = "ISD_${id}_" + Integer.toHexString(u.hashCode()) + "__" + safe(n)
                if (key in have || owner.containsKey(key)) continue
                owner[key] = id; items.put(JSONObject().put("k", key).put("u", u))
                if (items.length() >= max) break
            }
            if (items.length() >= max) break
        }
        if (items.length() == 0) { done(); return }
        status("Gambar lampiran ISD: ${items.length()} fail…")
        current = this
        web.evaluateJavascript(IsdJs.attFetch(items)) {}
        h.postDelayed({ end() }, 240_000)
    }

    /** Dipanggil dari JavascriptInterface. */
    fun onAtt(key: String, dataUrl: String, mime: String) {
        if (dataUrl.isBlank()) return
        ex.execute {
            try {
                val b64 = dataUrl.substringAfter(",", "")
                val bytes = Base64.decode(b64, Base64.DEFAULT)
                File(cacheDir(c), key).writeBytes(bytes)
                val code = Cloud.putAtt(c, key, bytes, mime.ifBlank { "image/jpeg" })
                if (code in 200..299) h.post {
                    val id = owner[key] ?: return@post
                    val r = recsRef.optJSONObject(id) ?: return@post
                    val a = r.optJSONArray("isdImg") ?: JSONArray().also { r.put("isdImg", it) }
                    a.put(key)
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
