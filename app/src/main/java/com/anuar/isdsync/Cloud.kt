package com.anuar.isdsync

import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody
import android.content.Context
import android.net.Uri
import android.util.Base64
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Pangkalan data bersama di folder kongsi Box (Nextcloud/ownCloud WebDAV).
 * Folder kongsi mesti benarkan "upload and editing" (baca + tulis).
 */
object Cloud {
    const val USERS = "ISD_DB_users.json"
    const val TICKETS = "ISD_DB_tickets.json"
    const val UPDATES = "ISD_DB_updates.json"
    const val NOTICES = "ISD_DB_notices.json"
    const val GEO = "ISD_DB_geo.json"
    const val CLOSEREQ = "ISD_DB_closereq.json"

    class Res(val code: Int, val body: ByteArray?, val etag: String?)
    class Conflict : Exception("data sedang dikemas kini pengguna lain, cuba lagi")

    @Volatile var lastError = ""
    @Volatile private var mode = 0 // 0 = public.php/webdav, 1 = public.php/dav/files

    private fun endpoints(c: Context, name: String, linkOverride: String? = null): List<Pair<String, String?>> {
        val prefs = Prefs.get(c)
        val link = linkOverride ?: (prefs.getString("box", Prefs.DEFAULT_BOX)?.ifBlank { Prefs.DEFAULT_BOX } ?: Prefs.DEFAULT_BOX)
        val uri = Uri.parse(link)
        val seg = uri.pathSegments
        val token = seg.getOrNull(seg.indexOf("s") + 1) ?: throw Exception("link Box tak sah")
        val base = "${uri.scheme}://${uri.host}" + (if (uri.port > 0) ":${uri.port}" else "")
        val pw = if (linkOverride != null) "" else (prefs.getString("boxpw", "") ?: "")
        val file = URLEncoder.encode(name, "UTF-8").replace("+", "%20")
        val a = "$base/public.php/webdav/$file" to "$token:$pw"
        val b = "$base/public.php/dav/files/$token/$file" to (if (pw.isNotEmpty()) "anonymous:$pw" else null)
        return if (mode == 0) listOf(a, b) else listOf(b, a)
    }

    fun req(c: Context, method: String, name: String, body: ByteArray? = null,
            mime: String = "application/octet-stream", headers: Map<String, String> = emptyMap(), link: String? = null): Res {
        var last: Exception? = null
        var lastRes: Res? = null
        endpoints(c, name, link).forEachIndexed { idx, (url, cred) ->
            try {
                val conn = URL(url).openConnection() as HttpURLConnection
                try { conn.requestMethod = method } catch (_: java.net.ProtocolException) {
                    // PROPFIND tidak disokong terus oleh HttpURLConnection
                    val f = HttpURLConnection::class.java.getDeclaredField("method"); f.isAccessible = true; f.set(conn, method)
                }
                conn.connectTimeout = 15000; conn.readTimeout = 60000
                conn.setRequestProperty("X-Requested-With", "XMLHttpRequest")
                conn.setRequestProperty("Cache-Control", "no-cache")
                if (cred != null) conn.setRequestProperty("Authorization",
                    "Basic " + Base64.encodeToString(cred.toByteArray(), Base64.NO_WRAP))
                conn.setRequestProperty("Accept-Encoding", "identity") // elak ETag "-gzip" dari pelayan
                headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
                if (body != null) {
                    conn.doOutput = true
                    conn.setRequestProperty("Content-Type", mime)
                    conn.outputStream.use { it.write(body) }
                }
                val code = conn.responseCode
                val data = try { (if (code < 400) conn.inputStream else conn.errorStream)?.use { it.readBytes() } } catch (_: Exception) { null }
                val res = Res(code, data, normEtag(conn.getHeaderField("ETag")))
                conn.disconnect()
                // 401/405 pada endpoint pertama → cuba endpoint kedua
                if (code == 401 || code == 405 || (code == 404 && method != "GET" && idx == 0)) { lastRes = res; return@forEachIndexed }
                if (code < 400 || code == 404 || code == 412) {
                    val okMode = if (url.contains("/public.php/webdav/")) 0 else 1
                    mode = okMode
                    return res
                }
                lastRes = res
            } catch (e: Exception) { last = e }
        }
        lastRes?.let { return it }
        throw last ?: Exception("Box tak dapat dihubungi")
    }

    /** Buang awalan W/ dan akhiran mampatan (-gzip, -br) yang ditambah oleh pelayan web. */
    private fun normEtag(e: String?): String? {
        if (e.isNullOrBlank()) return null
        var t = e.trim().removePrefix("W/")
        t = t.replace(Regex("-(gzip|br|deflate)\"?$"), "\"").replace(Regex(";gzip\"?$"), "\"")
        if (!t.startsWith("\"")) t = "\"" + t.trim('"') + "\""
        return t
    }

    private fun cacheFile(c: Context, name: String) = File(File(c.filesDir, "cloud").apply { mkdirs() }, name)

    /** Baca JSON. Pulangkan (objek atau null jika fail tiada, etag, online?). */
    fun getJson(c: Context, name: String): Triple<JSONObject?, String?, Boolean> {
        return try {
            val r = req(c, "GET", name)
            when {
                r.code == 404 -> Triple(null, null, true)
                r.code in 200..299 -> {
                    val txt = String(r.body ?: ByteArray(0), Charsets.UTF_8)
                    cacheFile(c, name).writeText(txt)
                    Triple(if (txt.isBlank()) null else JSONObject(txt), r.etag, true)
                }
                else -> throw Exception(if (r.code == 401 || r.code == 403) "Box tolak akses HTTP ${r.code} - semak kebenaran folder kongsi" else "HTTP ${r.code}")
            }
        } catch (e: Exception) {
            lastError = e.message ?: "ralat"
            val f = cacheFile(c, name)
            Triple(if (f.exists()) try { JSONObject(f.readText()) } catch (_: Exception) { null } else null, null, false)
        }
    }

    fun putBytes(c: Context, name: String, bytes: ByteArray, mime: String, ifMatch: String? = null, create: Boolean = false): Int {
        val h = HashMap<String, String>()
        if (ifMatch != null) h["If-Match"] = ifMatch
        else if (create) h["If-None-Match"] = "*"
        return req(c, "PUT", name, bytes, mime, h).code
    }

    /** Senarai nama fail dalam folder Box (WebDAV PROPFIND melalui OkHttp — HttpURLConnection tidak sokong PROPFIND). */
    fun listNames(c: Context, link: String? = null): List<String> {
        val cli = okhttp3.OkHttpClient.Builder().connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(60, java.util.concurrent.TimeUnit.SECONDS).build()
        val body = """<?xml version="1.0"?><d:propfind xmlns:d="DAV:"><d:prop><d:displayname/></d:prop></d:propfind>"""
            .toRequestBody("application/xml".toMediaTypeOrNull())
        for ((url, cred) in endpoints(c, "", link)) {
            try {
                val b = okhttp3.Request.Builder().url(url).method("PROPFIND", body).header("Depth", "1")
                    .header("X-Requested-With", "XMLHttpRequest").header("Accept-Encoding", "identity")
                if (cred != null) b.header("Authorization", "Basic " + Base64.encodeToString(cred.toByteArray(), Base64.NO_WRAP))
                cli.newCall(b.build()).execute().use { r ->
                    if (r.code != 207 && r.code !in 200..299) { lastError = "PROPFIND ${r.code}"; return@use }
                    val xml = r.body?.string() ?: return@use
                    val names = Regex("<(?:\\w+:)?href>([^<]+)</(?:\\w+:)?href>", RegexOption.IGNORE_CASE).findAll(xml)
                        .map { java.net.URLDecoder.decode(it.groupValues[1].trimEnd('/').substringAfterLast('/'), "UTF-8") }
                        .filter { it.isNotBlank() }.distinct().toList()
                    if (names.isNotEmpty()) return names
                }
            } catch (e: Exception) { lastError = "PROPFIND: ${e.message}" }
        }
        return emptyList()
    }

    /** Padam semua fail .csv di Box kecuali [keep]. */
    fun deleteOtherCsv(c: Context, keep: String): Int {
        var n = 0
        listNames(c).filter { it.endsWith(".csv", true) && !it.equals(keep, true) && !it.equals(UserLog.FILE, true) }.forEach { f ->
            try { if (req(c, "DELETE", f).code in 200..299) n++ } catch (_: Exception) {}
        }
        return n
    }

    /** Folder Box khas untuk gambar lampiran ISD. */
    const val ATT_LINK = "https://box.fhsbatwork.com.my/s/LqrLE55DA833NSA"
    fun putAtt(c: Context, name: String, bytes: ByteArray, mime: String): Int = try { req(c, "PUT", name, bytes, mime, link = ATT_LINK).code } catch (_: Exception) { -1 }
    fun delAtt(c: Context, name: String): Boolean = try { req(c, "DELETE", name, link = ATT_LINK).code in 200..299 } catch (_: Exception) { false }
    fun getAtt(c: Context, name: String): ByteArray? = try { val r = req(c, "GET", name, link = ATT_LINK); if (r.code in 200..299) r.body else null } catch (_: Exception) { null }

    fun getBytes(c: Context, name: String): ByteArray? = try {
        val r = req(c, "GET", name); if (r.code in 200..299) r.body else null
    } catch (_: Exception) { null }

    /** Ubah fail JSON dengan selamat (If-Match), cuba semula jika bertembung. */
    fun mutate(c: Context, name: String, f: (JSONObject) -> Unit): JSONObject {
        repeat(5) { attempt ->
            val (o, etag, online) = getJson(c, name)
            if (!online) throw Exception("tiada sambungan ke Box")
            val obj = o ?: JSONObject()
            f(obj)
            val bytes = obj.toString().toByteArray(Charsets.UTF_8)
            // Jika pelayan tidak menyokong If-Match dengan betul, cubaan akhir tulis terus (data dibaca semula sejurus sebelum ini)
            val useLock = attempt < 3
            val code = putBytes(c, name, bytes, "application/json", if (useLock) etag else null, create = useLock && (o == null))
            if (code in 200..299) { cacheFile(c, name).writeText(obj.toString()); return obj }
            if (code != 412) throw Exception("Box HTTP $code")
            Thread.sleep(400L + (Math.random() * 600).toLong())
        }
        throw Conflict()
    }

    fun putJson(c: Context, name: String, o: JSONObject): Int {
        val code = putBytes(c, name, o.toString().toByteArray(Charsets.UTF_8), "application/json")
        if (code in 200..299) cacheFile(c, name).writeText(o.toString())
        return code
    }
}

/** Kekal untuk keserasian: muat naik fail biasa ke Box. */
object Box {
    fun upload(c: Context, name: String, bytes: ByteArray, mime: String = "application/octet-stream"): String = try {
        val code = Cloud.putBytes(c, name, bytes, mime)
        if (code in 200..299) "OK" else "HTTP $code"
    } catch (e: Exception) { e.message ?: "ralat" }
}
