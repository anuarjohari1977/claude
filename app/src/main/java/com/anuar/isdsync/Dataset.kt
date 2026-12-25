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
 *  - ISD_Tickets.csv : semua tiket + status kerja (OPEN/CLOSE) + update terakhir
 *  - ISD_Updates.csv : setiap update yang dimasukkan (satu baris = satu update)
 * Disimpan di Download/ANUAR ISD/ dan dimuat naik ke Box.
 */
object Dataset {
    const val DIR = "Download/ANUAR ISD/"
    const val TICKETS = "ISD_Tickets.csv"
    const val UPDATES = "ISD_Updates.csv"
    const val BOX_CSV = "ISD_Data.csv"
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

    /** Dokumen tiket (Box) daripada simpanan tempatan — tanpa update. */
    fun ticketsDoc(store: JSONObject): JSONObject {
        val out = JSONObject(store.toString())
        out.remove("reqCache")
        val recs = out.optJSONObject("records") ?: JSONObject()
        recs.keys().forEach { k -> recs.optJSONObject(k)?.remove("updates") }
        return out
    }

    fun ticketsCsv(tickets: JSONObject, updates: JSONObject): ByteArray {
        val recs = tickets.optJSONObject("records") ?: JSONObject()
        val pend = arr(tickets, "cur_pending"); val over = arr(tickets, "cur_overdue")
        val df = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.US)
        val out = mutableListOf(listOf("ID", "Senarai", "Status Kerja", "Negeri", "Sekolah", "Daerah", "Isu", "Subjek", "Pemohon",
            "Due By", "Status ISD", "Bil Update", "Tarikh Update Terakhir", "Nota Terakhir", "Dikemas kini oleh", "Kali Pertama Dilihat", "Kali Terakhir Dilihat", "No. Siri Notebook"))
        val keys = recs.keys().asSequence().filter { idRx.matches(it) }.sorted().toList()
        for (id in keys) {
            val r = recs.getJSONObject(id); val c = r.optJSONObject("cols")
            val lists = listOfNotNull(if (id in pend) "Pending" else null, if (id in over) "Overdue" else null)
            val ups = updates.optJSONArray(id) ?: JSONArray()
            val lastUp = if (ups.length() > 0) ups.getJSONObject(ups.length() - 1) else null
            out += listOf(id, if (lists.isEmpty()) "Tiada dalam senarai" else lists.joinToString(" + "),
                lastUp?.optString("status")?.ifBlank { "OPEN" } ?: "OPEN",
                r.optString("negeri"), r.optString("sekolah"), r.optString("daerah"), r.optString("isu"),
                col(c, "SUBJECT"), col(c, "REQUESTER"), col(c, "DUE"), col(c, "STATUS"),
                ups.length().toString(), lastUp?.optString("date") ?: "", lastUp?.optString("note") ?: "", lastUp?.optString("n") ?: "",
                if (r.has("first")) df.format(Date(r.optLong("first"))) else "",
                if (r.has("last")) df.format(Date(r.optLong("last"))) else "",
                (ups.length() - 1 downTo 0).map { ups.getJSONObject(it).optString("sn") }.firstOrNull { it.isNotBlank() } ?: "")
        }
        return csv(out)
    }

    fun updatesCsv(tickets: JSONObject, updates: JSONObject): ByteArray {
        val recs = tickets.optJSONObject("records") ?: JSONObject()
        val df = SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.US)
        val rows = mutableListOf<Pair<Long, List<String>>>()
        updates.keys().forEach { id ->
            val ups = updates.optJSONArray(id) ?: return@forEach
            val r = recs.optJSONObject(id) ?: JSONObject(); val c = r.optJSONObject("cols")
            for (i in 0 until ups.length()) {
                val u = ups.getJSONObject(i)
                val imgs = u.optJSONArray("images") ?: JSONArray()
                rows += u.optLong("saved") to listOf(u.optString("date"), df.format(Date(u.optLong("saved"))), id,
                    u.optString("status").ifBlank { "OPEN" }, u.optString("n"), u.optString("u"),
                    r.optString("negeri"), r.optString("sekolah"), r.optString("daerah"),
                    col(c, "SUBJECT"), col(c, "STATUS"), u.optString("note"), u.optString("sn"),
                    (0 until imgs.length()).joinToString("; ") { imgs.getString(it) })
            }
        }
        val head = listOf("Tarikh", "Disimpan", "ID", "Status Kerja", "Oleh", "No. Telefon", "Negeri", "Sekolah", "Daerah", "Subjek", "Status ISD", "Nota", "No. Siri Notebook", "Gambar")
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

    /** Simpan kedua-dua CSV (telefon + Box). Panggil dari background thread. */
    fun saveAll(c: Context, tickets: JSONObject, updates: JSONObject): String {
        val t = ticketsCsv(tickets, updates); val u = updatesCsv(tickets, updates)
        writePublic(c, TICKETS, t); writePublic(c, UPDATES, u)
        // Box: SATU fail CSV sahaja; semua CSV lama dibuang selepas fail baru berjaya dimuat naik
        val box = Box.upload(c, BOX_CSV, t, "text/csv")
        if (box == "OK") try { Cloud.deleteOtherCsv(c, BOX_CSV) } catch (_: Exception) {}
        return box
    }

    /** Muat semula data dari Box dan simpan CSV. */
    fun saveAllFromCloud(c: Context): String {
        val t = Cloud.getJson(c, Cloud.TICKETS).first ?: ticketsDoc(Store.load(c))
        val u = Cloud.getJson(c, Cloud.UPDATES).first ?: JSONObject()
        return saveAll(c, t, u)
    }

    @Suppress("unused")
    fun localImage(c: Context, name: String) = File(File(c.filesDir, "updates"), name)
}
