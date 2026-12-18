package com.anuar.isdsync

import org.json.JSONArray
import org.json.JSONObject

/** Negeri / daerah / sekolah terus dari medan ISD (MAKLUMAT MASALAH ICT & maklumat pemohon). */
object Derive {
    private fun pv(a: JSONArray?, vararg ks: String): String {
        if (a == null) return ""
        for (i in 0 until a.length()) {
            val x = a.optJSONArray(i) ?: continue
            if (ks.any { it.equals(x.optString(0).trim(), true) }) { val v = x.optString(1).trim(); if (v.isNotEmpty() && v != "-") return v }
        }
        return ""
    }

    /** true jika negeri berjaya ditentukan (tak perlu Claude). */
    fun fromDetail(r: JSONObject): Boolean {
        val d = r.optJSONObject("detail") ?: return false
        val props = d.optJSONArray("props"); val req = d.optJSONArray("req")
        val negRaw = pv(props, "Negeri").ifEmpty { pv(req, "State") }.ifEmpty { d.optString("site") }
        if (negRaw.isBlank()) return false
        r.put("negeri", Store.normNegeri(negRaw))
        val sek = pv(props, "Nama Sekolah").ifEmpty { pv(req, "School Name") }
        val dae = pv(props, "Daerah").ifEmpty { pv(req, "Department", "Department (PPD)").removePrefix("PPD ").trim() }
        if (sek.isNotEmpty()) r.put("sekolah", sek)
        if (dae.isNotEmpty()) r.put("daerah", dae)
        if (r.optString("isu").isBlank())
            r.put("isu", listOf(pv(props, "Item"), d.optString("description")).filter { it.isNotBlank() && it != "-" }.joinToString(" — ").take(160))
        if (r.optLong("rMs") <= 0 && d.optLong("respMs") > 0) r.put("rMs", d.optLong("respMs"))
        if (r.optLong("cMs") <= 0 && d.optLong("createdMs") > 0) r.put("cMs", d.optLong("createdMs"))
        return true
    }
}
