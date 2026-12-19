package com.anuar.docfix.data

import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Storan Box syarikat (Nextcloud, pautan kongsi awam) melalui WebDAV.
 * Diadaptasi daripada apps LEGALS: cuba laluan WebDAV baharu (NC 29+) dan lama.
 */
object Box {
    data class Share(val base: String, val token: String)
    data class Entry(val path: String, val name: String, val isDir: Boolean, val size: Long, val modified: String)

    private val http = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(180, TimeUnit.SECONDS)
        .build()

    fun share(link: String): Share {
        val m = Regex("^(https?://[^/]+)(?:/[^?#]*)?/s/([A-Za-z0-9]+)").find(link.trim())
            ?: throw Exception("Pautan Box tidak sah: $link")
        return Share(m.groupValues[1], m.groupValues[2])
    }

    private fun enc(path: String) = path.split("/").filter { it.isNotEmpty() }
        .joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }

    private fun roots(s: Share, pass: String): List<Pair<String, String?>> = listOf(
        "${s.base}/public.php/dav/files/${s.token}" to (if (pass.isNotEmpty()) Credentials.basic("anonymous", pass) else null),
        "${s.base}/public.php/webdav" to Credentials.basic(s.token, pass)
    )

    private fun rb(url: String, auth: String?) = Request.Builder().url(url)
        .header("X-Requested-With", "XMLHttpRequest")
        .header("OCS-APIRequest", "true")
        .apply { if (auth != null) header("Authorization", auth) }

    private fun code(r: Request): Int = try {
        http.newCall(r).execute().use { it.code }
    } catch (_: Exception) { -1 }

    private fun bytesOrNull(r: Request): ByteArray? = try {
        http.newCall(r).execute().use { if (it.isSuccessful) it.body?.bytes() else null }
    } catch (_: Exception) { null }

    fun download(link: String, pass: String, path: String): ByteArray {
        val s = share(link)
        for ((root, auth) in roots(s, pass)) bytesOrNull(rb("$root/${enc(path)}", auth).build())?.let { return it }
        bytesOrNull(
            rb("${s.base}/s/${s.token}/download?path=/${enc(path.substringBeforeLast('/', ""))}&files=${enc(path.substringAfterLast('/'))}", null).build()
        )?.let { return it }
        throw Exception("Fail tidak dijumpai di Box: $path")
    }

    /** Muat naik; cipta folder jika perlu. Pulangkan laluan sebenar di Box. */
    fun upload(link: String, pass: String, path: String, bytes: ByteArray, mime: String): String {
        val s = share(link)
        val body = bytes.toRequestBody(mime.ifBlank { "application/octet-stream" }.toMediaType())
        val parts = path.split("/").filter { it.isNotEmpty() }
        val errs = mutableListOf<String>()
        for ((root, auth) in roots(s, pass)) {
            var ok = true
            var acc = ""
            for (i in 0 until parts.size - 1) {
                acc = if (acc.isEmpty()) parts[i] else "$acc/${parts[i]}"
                val c = code(rb("$root/${enc(acc)}", auth).method("MKCOL", null).build())
                if (c !in 200..299 && c != 405) { ok = false; errs.add("folder HTTP $c"); break }
            }
            if (!ok) continue
            val c = code(rb("$root/${enc(path)}", auth).put(body).build())
            if (c in 200..299) return path
            errs.add("muat naik HTTP $c")
        }
        val flat = parts.joinToString("_")
        for ((root, auth) in roots(s, pass)) {
            val c = code(rb("$root/${enc(flat)}", auth).put(body).build())
            if (c in 200..299) return flat
            errs.add("nama rata HTTP $c")
        }
        throw Exception("Box menolak muat naik (" + errs.distinct().joinToString(", ") + "). Pastikan pautan kongsi membenarkan muat naik.")
    }

    private fun propfind(root: String, auth: String?, path: String): List<Entry>? {
        val url = if (path.isBlank()) root else "$root/${enc(path)}"
        val xml = try {
            http.newCall(
                rb(url, auth).header("Depth", "1")
                    .method(
                        "PROPFIND",
                        "<?xml version=\"1.0\"?><d:propfind xmlns:d=\"DAV:\"><d:prop><d:resourcetype/><d:getcontentlength/><d:getlastmodified/></d:prop></d:propfind>"
                            .toRequestBody("application/xml".toMediaType())
                    ).build()
            ).execute().use { if (it.code == 207) it.body?.string() else null }
        } catch (_: Exception) { null } ?: return null
        val rootPath = java.net.URI(root).path.trimEnd('/')
        val out = mutableListOf<Entry>()
        val p = android.util.Xml.newPullParser()
        p.setFeature(org.xmlpull.v1.XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        p.setInput(java.io.StringReader(xml))
        var href = ""
        var dir = false
        var size = 0L
        var mod = ""
        var tag = ""
        var ev = p.eventType
        while (ev != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
            when (ev) {
                org.xmlpull.v1.XmlPullParser.START_TAG -> {
                    tag = p.name
                    if (tag == "response") { href = ""; dir = false; size = 0L; mod = "" }
                    if (tag == "collection") dir = true
                }
                org.xmlpull.v1.XmlPullParser.TEXT -> when (tag) {
                    "href" -> href += p.text.trim()
                    "getcontentlength" -> size = p.text.trim().toLongOrNull() ?: 0L
                    "getlastmodified" -> mod += p.text.trim()
                }
                org.xmlpull.v1.XmlPullParser.END_TAG -> {
                    if (p.name == "response") {
                        val dec = java.net.URLDecoder.decode(href.replace("+", "%2B"), "UTF-8")
                        val rel = dec.substringAfter(rootPath, dec).trim('/')
                        out.add(Entry(rel, rel.substringAfterLast('/'), dir, size, mod))
                    }
                    tag = ""
                }
            }
            ev = p.next()
        }
        val self = path.trim('/')
        return out.filter { it.path != self && it.path.isNotEmpty() }
    }

    fun list(link: String, pass: String, path: String): List<Entry> {
        val s = share(link)
        for ((root, auth) in roots(s, pass)) propfind(root, auth, path)?.let { list ->
            return list.sortedWith(compareBy<Entry>({ !it.isDir }, { it.name.lowercase() }))
        }
        throw Exception("Tidak dapat membuka folder Box. Semak pautan & kata laluan di Tetapan.")
    }
}
