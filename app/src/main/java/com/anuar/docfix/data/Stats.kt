package com.anuar.docfix.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Statistik penggunaan harian untuk papan pemuka (disimpan dalam telefon sahaja). */
object Stats {
    private lateinit var sp: SharedPreferences
    private val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    /** Berubah setiap kali statistik dikemas kini (untuk paparan semula). */
    var version by mutableIntStateOf(0)
        private set

    data class Day(val date: String, val opened: Int, val accepted: Int, val rejected: Int, val builds: Int)
    data class Recent(val name: String, val time: Long, val type: String)

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("docfix_stats", Context.MODE_PRIVATE)
    }

    private fun today() = dayFmt.format(Date())

    private fun bump(key: String, n: Int = 1) {
        if (!::sp.isInitialized || n == 0) return
        val all = JSONObject(sp.getString("days", "{}") ?: "{}")
        val d = all.optJSONObject(today()) ?: JSONObject()
        d.put(key, d.optInt(key) + n)
        all.put(today(), d)
        // simpan 60 hari terakhir sahaja
        val keys = all.keys().asSequence().toList().sorted()
        if (keys.size > 60) keys.take(keys.size - 60).forEach { all.remove(it) }
        sp.edit().putString("days", all.toString()).apply()
        version++
    }

    fun docOpened(name: String, type: String) {
        bump("opened")
        if (!::sp.isInitialized) return
        val arr = JSONArray(sp.getString("recent", "[]") ?: "[]")
        val out = JSONArray().put(JSONObject().put("n", name).put("t", System.currentTimeMillis()).put("y", type))
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            if (o.optString("n") != name && out.length() < 8) out.put(o)
        }
        sp.edit().putString("recent", out.toString()).apply()
        version++
    }

    fun accepted(n: Int = 1) = bump("accepted", n)
    fun rejected(n: Int = 1) = bump("rejected", n)
    fun built() = bump("builds")

    /** [n] hari terakhir, tertua dahulu. */
    fun days(n: Int): List<Day> {
        val all = if (::sp.isInitialized) JSONObject(sp.getString("days", "{}") ?: "{}") else JSONObject()
        val cal = Calendar.getInstance()
        cal.add(Calendar.DAY_OF_YEAR, -(n - 1))
        return (0 until n).map {
            val key = dayFmt.format(cal.time)
            cal.add(Calendar.DAY_OF_YEAR, 1)
            val o = all.optJSONObject(key) ?: JSONObject()
            Day(key, o.optInt("opened"), o.optInt("accepted"), o.optInt("rejected"), o.optInt("builds"))
        }
    }

    fun recent(): List<Recent> {
        if (!::sp.isInitialized) return emptyList()
        val arr = JSONArray(sp.getString("recent", "[]") ?: "[]")
        return (0 until arr.length()).map { arr.getJSONObject(it) }.map { Recent(it.optString("n"), it.optLong("t"), it.optString("y")) }
    }
}
