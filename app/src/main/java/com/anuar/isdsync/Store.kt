package com.anuar.isdsync

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Simpanan rekod tiket (ikut ID, jadi tiada duplicate). */
object Store {
    val NEGERI = listOf("Perak", "Putrajaya", "Melaka", "Negeri Sembilan")

    private fun file(c: Context) = File(c.filesDir, "records.json")

    fun empty(): JSONObject = JSONObject()
        .put("records", JSONObject()).put("current", JSONArray())
        .put("headers", JSONArray()).put("lastSync", 0L)

    @Synchronized
    fun load(c: Context): JSONObject = try {
        JSONObject(file(c).readText()).also {
            if (!it.has("records")) it.put("records", JSONObject())
            if (!it.has("current")) it.put("current", JSONArray())
            if (!it.has("headers")) it.put("headers", JSONArray())
        }
    } catch (e: Exception) { empty() }

    @Synchronized
    fun save(c: Context, o: JSONObject) {
        val tmp = File(c.filesDir, "records.tmp")
        tmp.writeText(o.toString())
        tmp.renameTo(file(c))
    }

    fun clear(c: Context) { file(c).delete() }

    fun normNegeri(s: String): String {
        val t = s.lowercase()
        return when {
            "perak" in t -> "Perak"
            "putrajaya" in t -> "Putrajaya"
            "melaka" in t || "malacca" in t -> "Melaka"
            "sembilan" in t -> "Negeri Sembilan"
            else -> "Lain-lain"
        }
    }
}
