package com.anuar.isdsync

import android.os.Handler
import android.webkit.WebView
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/**
 * Lengkapkan maklumat pemohon supaya SAMA seperti panel pemohon ISD
 * (State, School Name, Section / Unit, Job title, School Code, Level, Department, Grade…).
 * Jika API ISD tidak beri medan tersebut, buka halaman butiran tiket dan baca panelnya.
 * Hasil disimpan dalam cache ikut e-mel pemohon (sah 7 hari).
 */
class ReqDom(private val web: WebView, private val h: Handler) {

    companion object {
        private val KEYS = listOf("state", "school name", "school code", "grade", "department")
        fun complete(d: JSONObject?): Boolean {
            if (d == null) return true
            if (d.optBoolean("reqDom")) return true
            val r = d.optJSONArray("req") ?: return false
            var n = 0
            for (i in 0 until r.length()) { val x = r.optJSONArray(i) ?: continue
                if (x.optString(0).lowercase() in KEYS && x.optString(1).let { it.isNotBlank() && it != "-" }) n++ }
            return n >= 2
        }
        fun email(d: JSONObject): String {
            val r = d.optJSONArray("req") ?: return ""
            for (i in 0 until r.length()) { val x = r.optJSONArray(i) ?: continue; if (x.optString(0) == "E-mel") return x.optString(1).lowercase().trim() }
            return ""
        }
        fun apply(d: JSONObject, pairs: JSONArray, email: String) {
            val old = d.optJSONArray("req") ?: JSONArray()
            var name = ""; var em = email
            for (i in 0 until old.length()) { val x = old.optJSONArray(i) ?: continue
                if (x.optString(0) == "Nama") name = x.optString(1); if (x.optString(0) == "E-mel" && em.isBlank()) em = x.optString(1) }
            if (name.isBlank()) name = d.optString("requester")
            val out = JSONArray().put(JSONArray().put("Nama").put(name)).put(JSONArray().put("E-mel").put(em))
            for (i in 0 until pairs.length()) out.put(pairs.getJSONArray(i))
            d.put("req", out).put("reqDom", true)
        }
    }

    /** items: id → objek detail (diubah terus). */
    fun run(items: List<Pair<String, JSONObject>>, cache: JSONObject, status: (String) -> Unit, done: () -> Unit) {
        val now = System.currentTimeMillis()
        val queue = ArrayList<Pair<String, JSONObject>>()
        for ((id, d) in items) {
            if (complete(d)) continue
            val em = email(d)
            val c = if (em.isNotBlank()) cache.optJSONObject(em) else null
            if (c != null && now - c.optLong("t") < 7 * 86_400_000L) apply(d, c.getJSONArray("p"), em) else queue += id to d
        }
        var i = 0
        fun next() {
            if (i >= queue.size) { done(); return }
            val (id, d) = queue[i]; i++
            status("Maklumat pemohon ISD: $i / ${queue.size} (#$id)")
            web.loadUrl("https://isd.moe.gov.my/ui/requests/$id/details")
            var tries = 0
            fun poll() {
                web.evaluateJavascript(IsdJs.reqPanel) { raw ->
                    val o = try { JSONObject(JSONTokener(raw).nextValue() as String) } catch (_: Exception) { null }
                    if (o != null && o.optBoolean("ok")) {
                        val p = o.getJSONArray("p"); val em = o.optString("email").lowercase().ifBlank { email(d) }
                        apply(d, p, em)
                        if (em.isNotBlank()) cache.put(em, JSONObject().put("t", System.currentTimeMillis()).put("p", p))
                        h.postDelayed({ next() }, 300)
                    } else if (++tries < 14) h.postDelayed({ poll() }, 1200)
                    else h.postDelayed({ next() }, 100)
                }
            }
            h.postDelayed({ poll() }, 2500)
        }
        next()
    }
}
