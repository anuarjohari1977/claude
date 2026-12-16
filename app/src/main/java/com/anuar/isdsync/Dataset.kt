package com.anuar.isdsync

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Set data CSV:
 *  - ISD_Tickets.csv : semua tiket (Pending/Overdue) + update terakhir
 *  - ISD_Updates.csv : setiap nota/update yang dimasukkan (satu baris = satu update)
 * Disimpan di Download/ANUAR ISD/ dan dimuat naik ke Box.
 */
object Dataset {
    const val DIR = "Download/ANUAR ISD/"
    const val TICKETS = "ISD_Tickets.csv"
    const val UPDATES = "ISD_Updates.csv"
    private val idRx = Regex("^\\d{4,8}$")

    fun col(cols: JSONObject?, key: String): String {
        if (cols == null) return ""
        val it = cols.keys()
        while (it.hasNext()) { val k = it.next(); if (k.uppercase().contains(key)) return cols.optString(k) }
        return ""
    }

    fun csv(rows: List<List<String>>): ByteArray =
        ("﻿" + rows.joinToString("\r\n") { r ->
            r.joinToString(",") { c -> "\"" + c.replace("\"", "\"\"") + "\"" }
        }).toByteArray(Charsets.UTF_8)

    private fun arr(o: JSONObject, k: String): Set<String> {
        val a = o.optJSONArray(k) ?: return emptySet()
        return (0 until a.length()).map { a.getString(it) }.toSet()
    }

    fun ticketsCsv(store: JSONObject): ByteArray {
        val recs = store.getJSONObject("records")
        val pend = arr(store, "cur_pending"); val over = arr(store, "cur_overdue")
        val df = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.US)
        val out = mutableListOf(listOf("ID", "Senarai", "Negeri", "Sekolah", "Daerah", "Isu", "Subjek", "Pemohon",
            "Due By", "Status ISD", "Bil Update", "Tarikh Update Terakhir", "Nota Terakhir", "Kali Pertama Dilihat", "Kali Terakhir Dilihat"))
        val keys = recs.keys().asSequence().filter { idRx.matches(it) }.sorted().toList()
        for (id in keys) {
            val r = recs.getJSONObject(id); val c = r.optJSONObject("cols")
            val lists = listOfNotNull(if (id in pend) "Pending" else null, if (id in over) "Overdue" else null)
            val ups = r.optJSONArray("updates") ?: JSONArray()
            val lastUp = if (ups.length() > 0) ups.getJSONObject(ups.length() - 1) else null
            out += listOf(id, if (lists.isEmpty()) "Selesai/Tiada" else lists.joinToString(" + "),
                r.optString("negeri"), r.optString("sekolah"), r.optString("daerah"), r.optString("isu"),
                col(c, "SUBJECT"), col(c, "REQUESTER"), col(c, "DUE"), col(c, "STATUS"),
                ups.length().toString(), lastUp?.optString("date") ?: "", lastUp?.optString("note") ?: "",
                if (r.has("first")) df.format(Date(r.optLong("first"))) else "",
                if (r.has("last")) df.format(Date(r.optLong("last"))) else "")
        }
        return csv(out)
    }

    fun updatesCsv(store: JSONObject): ByteArray {
        val recs = store.getJSONObject("records")
        val df = SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.US)
        val rows = mutableListOf<Pair<Long, List<String>>>()
        val it = recs.keys()
        while (it.hasNext()) {
            val id = it.next(); val r = recs.getJSONObject(id); val c = r.optJSONObject("cols")
            val ups = r.optJSONArray("updates") ?: continue
            for (i in 0 until ups.length()) {
                val u = ups.getJSONObject(i)
                val imgs = u.optJSONArray("images") ?: JSONArray()
                val names = (0 until imgs.length()).joinToString("; ") { "UPD_${id}_" + imgs.getString(it) }
                rows += u.optLong("saved") to listOf(u.optString("date"), df.format(Date(u.optLong("saved"))), id,
                    r.optString("negeri"), r.optString("sekolah"), r.optString("daerah"),
                    col(c, "SUBJECT"), col(c, "STATUS"), u.optString("note"), names)
            }
        }
        val head = listOf("Tarikh", "Disimpan", "ID", "Negeri", "Sekolah", "Daerah", "Subjek", "Status ISD", "Nota", "Gambar")
        return csv(listOf(head) + rows.sortedBy { it.first }.map { it.second })
    }

    /** Tulis/ganti fail dalam Download/ANUAR ISD/. */
    fun writePublic(c: Context, name: String, bytes: ByteArray, mime: String = "text/csv"): Boolean = try {
        val res = c.contentResolver
        val coll = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        var found: Uri? = null
        res.query(coll, arrayOf(MediaStore.Downloads._ID),
            "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
            arrayOf(name, DIR), null)?.use { cur -> if (cur.moveToFirst()) found = ContentUris.withAppendedId(coll, cur.getLong(0)) }
        val uri = found ?: res.insert(coll, ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, DIR)
        })!!
        res.openOutputStream(uri, "wt")!!.use { it.write(bytes) }
        true
    } catch (e: Exception) { false }

    /** Simpan kedua-dua CSV (telefon + Box) dan muat naik gambar baru. Panggil dari background thread. */
    fun saveAll(c: Context, store: JSONObject, images: List<Pair<String, File>> = emptyList()): String {
        val t = ticketsCsv(store); val u = updatesCsv(store)
        writePublic(c, TICKETS, t); writePublic(c, UPDATES, u)
        var box = Box.upload(c, TICKETS, t, "text/csv")
        if (box == "OK") box = Box.upload(c, UPDATES, u, "text/csv")
        for ((name, f) in images) {
            if (!f.exists()) continue
            val r = Box.upload(c, name, f.readBytes(), "image/jpeg")
            if (r != "OK") box = r
        }
        return box
    }
}
