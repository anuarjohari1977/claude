package my.com.fhsb.legals

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Tetapan disimpan dalam telefon sahaja. */
const val DEFAULT_STORAGE = "https://box.fhsbatwork.com.my/s/rY3nYyLrCoZrjrq"
const val DEFAULT_CSV = "https://box.fhsbatwork.com.my/s/Ta4AK8fRAonJW5b"

class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("legals", Context.MODE_PRIVATE)
    private fun get(k: String, d: String = "") = sp.getString(k, d) ?: d
    private fun put(k: String, v: String) = sp.edit().putString(k, v).apply()

    var apiKey: String get() = get("apiKey"); set(v) = put("apiKey", v.trim())
    var model: String get() = get("model", "claude-sonnet-5-5"); set(v) = put("model", v.trim())
    var storageLink: String get() = get("storageLink").ifBlank { DEFAULT_STORAGE }; set(v) = put("storageLink", v.trim())
    var storagePass: String get() = get("storagePass"); set(v) = put("storagePass", v)
    var csvLink: String get() = get("csvLink").ifBlank { DEFAULT_CSV }; set(v) = put("csvLink", v.trim())
    var csvPass: String get() = get("csvPass"); set(v) = put("csvPass", v)
    var preparedBy: String get() = get("preparedBy"); set(v) = put("preparedBy", v)
    var knownPaths: Set<String>
        get() = sp.getStringSet("knownPaths", emptySet()) ?: emptySet()
        set(v) = sp.edit().putStringSet("knownPaths", HashSet(v)).apply()
}

class DocFile(val name: String, val mime: String, val bytes: ByteArray)

data class Clause(
    val no: String,
    val title: String,
    val risk: String,
    val original: String,
    val riskyPart: String,
    val issue: String,
    val suggestion: String,
    val basis: String
)

data class Analysis(
    val contractTitle: String,
    val parties: List<String>,
    val summary: String,
    val score: Int,
    val clauses: List<Clause>
) {
    fun count(r: String) = clauses.count { it.risk.equals(r, true) }
}

data class SearchClause(
    val no: String,
    val title: String,
    val role: String,
    val quote: String,
    val explanation: String
)

data class SearchResult(
    val query: String,
    val answer: String,
    val terms: List<String>,
    val summary: String,
    val steps: List<String>,
    val clauses: List<SearchClause>
)

sealed class UploadState {
    object Idle : UploadState()
    data class Working(val msg: String) : UploadState()
    data class Done(val path: String, val csvNote: String) : UploadState()
    data class Failed(val msg: String) : UploadState()
}

private fun JSONArray?.strings(): List<String> {
    if (this == null) return emptyList()
    return (0 until length()).map { optString(it) }.filter { it.isNotBlank() }
}

private fun normRisk(s: String): String = when {
    s.contains("tinggi", true) || s.contains("high", true) -> "Tinggi"
    s.contains("sederhana", true) || s.contains("medium", true) -> "Sederhana"
    else -> "Rendah"
}

fun parseAnalysis(o: JSONObject): Analysis {
    val arr = o.optJSONArray("klausa") ?: JSONArray()
    val clauses = (0 until arr.length()).map {
        val c = arr.getJSONObject(it)
        Clause(
            no = c.optString("no"),
            title = c.optString("tajuk"),
            risk = normRisk(c.optString("risiko")),
            original = c.optString("teks_asal"),
            riskyPart = c.optString("petikan_isu"),
            issue = c.optString("isu"),
            suggestion = c.optString("cadangan_pindaan"),
            basis = c.optString("asas")
        )
    }.sortedBy { when (it.risk) { "Tinggi" -> 0; "Sederhana" -> 1; else -> 2 } }
    return Analysis(
        contractTitle = o.optString("tajuk_kontrak"),
        parties = o.optJSONArray("pihak").strings(),
        summary = o.optString("ringkasan"),
        score = o.optInt("skor_risiko", 0).coerceIn(0, 100),
        clauses = clauses
    )
}

fun parseSearch(query: String, o: JSONObject): SearchResult {
    val arr = o.optJSONArray("klausa") ?: JSONArray()
    val clauses = (0 until arr.length()).map {
        val c = arr.getJSONObject(it)
        SearchClause(
            no = c.optString("no"),
            title = c.optString("tajuk"),
            role = c.optString("peranan"),
            quote = c.optString("petikan"),
            explanation = c.optString("penjelasan")
        )
    }
    return SearchResult(
        query = query,
        answer = o.optString("jawapan"),
        terms = o.optJSONArray("istilah").strings(),
        summary = o.optString("ringkasan"),
        steps = o.optJSONArray("langkah").strings(),
        clauses = clauses
    )
}

/** CSV ringkas (RFC 4180). */
object Csv {
    fun parse(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cell = StringBuilder()
        var inQ = false
        var i = 0
        val t = text.removePrefix("﻿")
        while (i < t.length) {
            val ch = t[i]
            if (inQ) {
                if (ch == '"') {
                    if (i + 1 < t.length && t[i + 1] == '"') { cell.append('"'); i++ } else inQ = false
                } else cell.append(ch)
            } else {
                when (ch) {
                    '"' -> inQ = true
                    ',' -> { row.add(cell.toString()); cell.clear() }
                    '\r' -> {}
                    '\n' -> { row.add(cell.toString()); cell.clear(); rows.add(row); row = mutableListOf() }
                    else -> cell.append(ch)
                }
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) { row.add(cell.toString()); rows.add(row) }
        return rows.filter { r -> r.any { it.isNotBlank() } }
    }

    fun esc(s: String): String =
        if (s.contains(',') || s.contains('"') || s.contains('\n')) "\"" + s.replace("\"", "\"\"") + "\"" else s

    fun line(cells: List<String>) = cells.joinToString(",") { esc(it) }
}

/** Cari nilai lajur ikut nama (tidak peka huruf besar). */
fun Map<String, String>.col(vararg keys: String): String {
    for ((k, v) in this) {
        val kl = k.lowercase()
        if (keys.any { kl.contains(it) }) return v
    }
    return ""
}
