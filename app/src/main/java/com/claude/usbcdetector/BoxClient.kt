package com.claude.usbcdetector

import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Public share on a Nextcloud / ownCloud "box" (links like https://host/s/TOKEN).
 * Lists, downloads and uploads files over the share's WebDAV interface.
 */
class BoxClient(shareLink: String, private val password: String = "") {

    data class Entry(val path: String, val name: String, val size: Long, val isFolder: Boolean)

    val host: String
    val token: String
    private val scheme: String
    private val prefix: String   // e.g. "/nextcloud" when the box lives in a sub-folder
    private val subPath: String
    @Volatile private var base: String? = null
    @Volatile private var useLegacyAuth = false

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()

    init {
        val uri = URI(shareLink.trim())
        scheme = uri.scheme ?: "https"
        host = uri.rawAuthority ?: throw IllegalArgumentException("Box link has no server name")
        val m = Regex("/s/([A-Za-z0-9]+)").find(uri.rawPath ?: "")
            ?: throw IllegalArgumentException("Box link should look like https://server/s/TOKEN")
        token = m.groupValues[1]
        prefix = (uri.rawPath ?: "").substring(0, m.range.first).removeSuffix("/index.php").trimEnd('/')
        subPath = uri.rawQuery?.split('&')?.firstOrNull { it.startsWith("path=") }
            ?.let { URLDecoder.decode(it.substringAfter('='), "UTF-8").trim('/') } ?: ""
    }

    // ------------------------------------------------------------ WebDAV

    internal fun candidates(): List<Pair<String, Boolean>> {
        val newer = "$scheme://$host$prefix/public.php/dav/files/$token" to false
        val legacy = "$scheme://$host$prefix/public.php/webdav" to true
        return if (password.isNotEmpty()) listOf(legacy, newer) else listOf(newer, legacy)
    }

    private fun request(url: String, legacy: Boolean): Request.Builder {
        val b = Request.Builder().url(url)
            .header("X-Requested-With", "XMLHttpRequest")
            .header("OCS-APIRequest", "true")
            .header("User-Agent", "Anuar-TUNNEL")
        if (legacy) b.header("Authorization", Credentials.basic(token, password))
        else if (password.isNotEmpty()) b.header("Authorization", Credentials.basic("anonymous", password))
        return b
    }

    private fun url(root: String, path: String): String {
        val full = listOf(subPath, path.trim('/')).filter { it.isNotEmpty() }.joinToString("/")
        val enc = full.split('/').filter { it.isNotEmpty() }.joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
        return if (enc.isEmpty()) "$root/" else "$root/$enc"
    }

    /** Lists a folder of the share ("" = top). */
    fun list(path: String = ""): List<Entry> {
        val body = """<?xml version="1.0"?><d:propfind xmlns:d="DAV:"><d:prop><d:resourcetype/><d:getcontentlength/></d:prop></d:propfind>"""
        var lastError = "Box did not answer"
        val tries = base?.let { listOf(it to useLegacyAuth) } ?: candidates()
        for ((root, legacy) in tries) {
            val req = request(url(root, path), legacy)
                .header("Depth", "1")
                .method("PROPFIND", body.toRequestBody("application/xml; charset=utf-8".toMediaType()))
                .build()
            try {
                http.newCall(req).execute().use { r ->
                    when (r.code) {
                        207 -> {
                            base = root; useLegacyAuth = legacy
                            return parse(r.body?.string() ?: "", root, path)
                        }
                        401, 403 -> lastError = if (password.isEmpty()) "Box needs a password (BOX ⚙)" else "Box password not accepted"
                        404 -> lastError = "Share not found – check the box link"
                        else -> lastError = "Box answered HTTP ${r.code}"
                    }
                }
            } catch (e: Exception) {
                lastError = "Can't reach the box: ${e.message}"
            }
        }
        throw IllegalStateException(lastError)
    }

    fun download(path: String): ByteArray {
        if (base == null) list()
        val req = request(url(base!!, path), useLegacyAuth).get().build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IllegalStateException("Download failed: HTTP ${r.code}")
            return r.body?.bytes() ?: ByteArray(0)
        }
    }

    /** Uploads into the share's top folder. Needs a share that allows upload (or file drop). */
    fun upload(name: String, data: ByteArray) {
        var lastError = "Upload failed"
        val tries = base?.let { listOf(it to useLegacyAuth) } ?: candidates()
        for ((root, legacy) in tries) {
            val req = request(url(root, name), legacy)
                .put(data.toRequestBody("application/octet-stream".toMediaType()))
                .build()
            try {
                http.newCall(req).execute().use { r ->
                    if (r.code in 200..299) { base = root; useLegacyAuth = legacy; return }
                    lastError = when (r.code) {
                        401, 403 -> "This share doesn't allow uploads (ask for 'Allow upload and editing' or 'File drop')"
                        404 -> "Share not found – check the box link"
                        507 -> "The box is full"
                        else -> "Upload failed: HTTP ${r.code}"
                    }
                }
            } catch (e: Exception) {
                lastError = "Can't reach the box: ${e.message}"
            }
        }
        throw IllegalStateException(lastError)
    }

    companion object {
        /** Parses a WebDAV multistatus answer into entries (skips the folder itself). */
        fun parseMultistatus(xml: String, basePath: String): List<Entry> {
            val f = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            val doc = f.newDocumentBuilder().parse(ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)))
            val out = ArrayList<Entry>()
            val responses = doc.getElementsByTagNameNS("DAV:", "response")
            val baseNorm = basePath.trimEnd('/')
            for (i in 0 until responses.length) {
                val r = responses.item(i) as Element
                val href = r.getElementsByTagNameNS("DAV:", "href").item(0)?.textContent?.trim() ?: continue
                val hrefPath = URLDecoder.decode(URI(href.replace(" ", "%20")).rawPath ?: href, "UTF-8")
                if (hrefPath.trimEnd('/') == baseNorm) continue
                val isFolder = r.getElementsByTagNameNS("DAV:", "collection").length > 0
                val size = r.getElementsByTagNameNS("DAV:", "getcontentlength").item(0)?.textContent?.trim()?.toLongOrNull() ?: 0L
                val name = hrefPath.trimEnd('/').substringAfterLast('/')
                out += Entry(hrefPath, name, size, isFolder)
            }
            return out.sortedWith(compareBy({ !it.isFolder }, { it.name.lowercase() }))
        }
    }

    internal fun parse(xml: String, root: String, path: String): List<Entry> {
        val listedPath = URLDecoder.decode(URI(url(root, path)).rawPath, "UTF-8")
        val rootPath = URLDecoder.decode(URI("$root/").rawPath, "UTF-8").trimEnd('/') +
            (if (subPath.isNotEmpty()) "/$subPath" else "")
        return parseMultistatus(xml, listedPath).map {
            // path relative to the share (what download() expects)
            it.copy(path = it.path.removePrefix(rootPath).trim('/'))
        }
    }
}
