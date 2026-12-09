package my.com.fhsb.legals

import android.util.Base64
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

val http: OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(30, TimeUnit.SECONDS)
    .readTimeout(300, TimeUnit.SECONDS)
    .writeTimeout(120, TimeUnit.SECONDS)
    .build()

object Claude {
    private const val URL = "https://api.anthropic.com/v1/messages"

    const val BASE_RULES = """Anda ialah peguam korporat kanan di Malaysia yang membantu Jabatan Undang-undang FHSB menyemak kontrak.
Peraturan WAJIB:
1. Jawab berdasarkan fakta dalam dokumen kontrak yang diberi sahaja. Jangan reka klausa, nombor klausa, angka, tarikh atau nama pihak.
2. Setiap petikan mesti disalin TEPAT daripada dokumen (perkataan demi perkataan).
3. Jika sesuatu perkara tidak dinyatakan dalam kontrak, tulis "Tidak dinyatakan dalam kontrak".
4. Rujuk undang-undang Malaysia (cth. Akta Kontrak 1950, Akta Perlindungan Data Peribadi 2010) hanya jika benar-benar relevan dan anda pasti.
5. Gunakan Bahasa Melayu yang jelas dan ringkas. Istilah undang-undang Inggeris boleh dikekalkan dalam kurungan.
6. Balas dengan SATU objek JSON yang sah sahaja, tanpa teks lain dan tanpa ```."""

    /** Blok kandungan dokumen untuk dihantar kepada Claude. */
    fun docBlocks(doc: DocFile): JSONArray {
        val arr = JSONArray()
        val b64 = Base64.encodeToString(doc.bytes, Base64.NO_WRAP)
        val mime = doc.mime.lowercase()
        val name = doc.name.lowercase()
        when {
            mime == "application/pdf" || name.endsWith(".pdf") -> arr.put(
                JSONObject().put("type", "document").put(
                    "source", JSONObject().put("type", "base64")
                        .put("media_type", "application/pdf").put("data", b64)
                )
            )
            mime.startsWith("image/") -> {
                val mt = when {
                    mime.contains("png") -> "image/png"
                    mime.contains("webp") -> "image/webp"
                    mime.contains("gif") -> "image/gif"
                    else -> "image/jpeg"
                }
                arr.put(
                    JSONObject().put("type", "image").put(
                        "source", JSONObject().put("type", "base64").put("media_type", mt).put("data", b64)
                    )
                )
            }
            name.endsWith(".docx") || mime.contains("wordprocessingml") -> arr.put(
                JSONObject().put("type", "text").put("text", "DOKUMEN KONTRAK (${doc.name}):\n\n" + docxText(doc.bytes))
            )
            else -> arr.put(
                JSONObject().put("type", "text").put("text", "DOKUMEN KONTRAK (${doc.name}):\n\n" + String(doc.bytes, Charsets.UTF_8))
            )
        }
        return arr
    }

    fun docxText(bytes: ByteArray): String {
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var e = zip.nextEntry
            while (e != null) {
                if (e.name == "word/document.xml") {
                    val xml = zip.readBytes().toString(Charsets.UTF_8)
                    return xml.replace("</w:p>", "\n").replace("<w:tab/>", "\t")
                        .replace(Regex("<[^>]+>"), "")
                        .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
                        .replace("&quot;", "\"").replace("&apos;", "'")
                        .replace(Regex("\n{3,}"), "\n\n").trim()
                }
                e = zip.nextEntry
            }
        }
        throw Exception("Teks tidak dapat dibaca daripada fail DOCX")
    }

    /** Hantar permintaan dan pulangkan objek JSON jawapan. */
    fun ask(apiKey: String, model: String, system: String, content: JSONArray, maxTokens: Int = 8000): JSONObject {
        if (apiKey.isBlank()) throw Exception("Kunci API Claude belum diisi. Pergi ke SETTING › Konfigurasi.")
        val body = JSONObject()
            .put("model", model.ifBlank { "claude-sonnet-5-5" })
            .put("max_tokens", maxTokens)
            .put("system", system)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", content)))
        val req = Request.Builder().url(URL)
            .header("x-api-key", apiKey)
            .header("anthropic-version", "2023-06-01")
            .header("content-type", "application/json")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        http.newCall(req).execute().use { res ->
            val txt = res.body?.string().orEmpty()
            if (!res.isSuccessful) {
                val msg = runCatching { JSONObject(txt).getJSONObject("error").getString("message") }.getOrDefault(txt.take(300))
                throw Exception("Claude API ralat ${res.code}: $msg")
            }
            val parts = JSONObject(txt).getJSONArray("content")
            val sb = StringBuilder()
            for (i in 0 until parts.length()) {
                val p = parts.getJSONObject(i)
                if (p.optString("type") == "text") sb.append(p.optString("text"))
            }
            val s = sb.toString()
            val a = s.indexOf('{')
            if (a < 0) throw Exception("Jawapan tidak dapat dibaca. Sila cuba lagi.")
            val body2 = s.substring(a)
            runCatching { return JSONObject(body2.substring(0, body2.lastIndexOf('}') + 1)) }
            repair(body2)?.let { return it }
            throw Exception("Jawapan terlalu panjang dan terputus. Sila cuba soalan yang lebih khusus.")
        }
    }

    /** Baiki JSON yang terputus: potong pada elemen lengkap terakhir dan tutup kurungan. */
    fun repair(src: String): JSONObject? {
        var tries = 0
        var end = src.length
        while (end > 0 && tries < 400) {
            val cut = src.lastIndexOf('}', end - 1).coerceAtLeast(src.lastIndexOf(']', end - 1))
            if (cut <= 0) return null
            val prefix = src.substring(0, cut + 1)
            val stack = ArrayDeque<Char>()
            var inStr = false; var esc = false
            for (ch in prefix) {
                if (inStr) {
                    if (esc) esc = false else if (ch == '\\') esc = true else if (ch == '"') inStr = false
                } else when (ch) {
                    '"' -> inStr = true
                    '{' -> stack.addLast('}')
                    '[' -> stack.addLast(']')
                    '}', ']' -> if (stack.isNotEmpty()) stack.removeLast()
                }
            }
            if (!inStr) {
                val fixed = prefix + stack.reversed().joinToString("")
                runCatching { return JSONObject(fixed) }
            }
            end = cut; tries++
        }
        return null
    }

    fun analyze(p: Prefs, doc: DocFile, type: String, side: String): Analysis {
        val content = docBlocks(doc).put(
            JSONObject().put("type", "text").put(
                "text", """Semak kontrak ini. Jenis kontrak: $type. Syarikat kita (FHSB) ialah pihak: $side.
Kenal pasti klausa yang membawa risiko kepada pihak kita, bandingkan dengan amalan standard yang adil di Malaysia, dan cadangkan pindaan.
Sertakan semua klausa berisiko Tinggi dan Sederhana, serta klausa utama berisiko Rendah (had liabiliti, ganti rugi, penamatan, pembayaran, kerahsiaan, undang-undang terpakai). Maksimum 15 klausa. Pastikan setiap medan ringkas (teks_asal maksimum 60 patah perkataan).
Format JSON:
{"tajuk_kontrak":"","pihak":[""],"ringkasan":"3-4 ayat tentang kedudukan risiko keseluruhan","skor_risiko":0,
"klausa":[{"no":"nombor klausa seperti dalam dokumen","tajuk":"","risiko":"Tinggi|Sederhana|Rendah","teks_asal":"petikan tepat klausa","petikan_isu":"bahagian tepat dalam teks_asal yang berisiko, atau kosong","isu":"penjelasan isu berdasarkan fakta","cadangan_pindaan":"teks klausa yang dicadangkan","asas":"sebab / rujukan undang-undang atau amalan"}]}
skor_risiko: 0 (tiada risiko) hingga 100 (risiko sangat tinggi)."""
            )
        )
        return parseAnalysis(ask(p.apiKey, p.model, BASE_RULES, content, 16000))
    }

    fun search(p: Prefs, doc: DocFile, query: String): SearchResult {
        val content = docBlocks(doc).put(
            JSONObject().put("type", "text").put(
                "text", """Isu yang berbangkit: "$query"
Cari dalam kontrak ini semua istilah dan klausa yang berkaitan dengan isu tersebut (termasuk definisi, kewajipan, remedi, pengecualian, notis dan penamatan).
Format JSON:
{"jawapan":"jawapan langsung kepada soalan dalam bahasa mudah (2-4 ayat), seperti peguam menerangkan kepada pengurus",
"istilah":["maksimum 6 istilah berkaitan"],"ringkasan":"2-3 ayat kedudukan pihak kita berdasarkan klausa yang ditemui",
"langkah":["langkah praktikal seterusnya"],
"klausa":[{"no":"","tajuk":"","peranan":"Kewajipan|Remedi|Pengecualian|Tindakan|Had|Definisi|Tempoh|Lain-lain","petikan":"petikan tepat yang relevan","penjelasan":"kaitan klausa dengan isu"}]}
Maksimum 6 klausa paling relevan dan maksimum 4 langkah. petikan maksimum 40 patah perkataan, penjelasan maksimum 2 ayat.
Jika teks klausa tidak terdapat dalam dokumen (cth. hanya tajuk dalam kandungan), nyatakan dengan jelas dalam jawapan.
Jika tiada klausa berkaitan, pulangkan senarai klausa kosong dan nyatakan dalam jawapan."""
            )
        )
        return parseSearch(query, ask(p.apiKey, p.model, BASE_RULES, content, 12000))
    }
}

/** Akses Box syarikat (Nextcloud, pautan kongsi awam) melalui WebDAV. */
object Box {
    data class Share(val base: String, val token: String)

    fun share(link: String): Share {
        val m = Regex("^(https?://[^/]+)(?:/[^?#]*)?/s/([A-Za-z0-9]+)").find(link.trim())
            ?: throw Exception("Pautan Box tidak sah: $link")
        return Share(m.groupValues[1], m.groupValues[2])
    }

    private fun enc(path: String) = path.split("/").filter { it.isNotEmpty() }
        .joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }

    /** Dua laluan WebDAV awam Nextcloud: baharu (NC 29+) dan lama. */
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
    } catch (e: Exception) { -1 }

    private fun bytesOrNull(r: Request): ByteArray? = try {
        http.newCall(r).execute().use { if (it.isSuccessful) it.body?.bytes() else null }
    } catch (e: Exception) { null }

    /** Muat turun fail daripada pautan kongsi satu fail. */
    fun downloadShareFile(link: String, pass: String): ByteArray {
        val s = share(link)
        bytesOrNull(rb("${s.base}/s/${s.token}/download", if (pass.isNotEmpty()) Credentials.basic(s.token, pass) else null).build())?.let { return it }
        for ((root, auth) in roots(s, pass)) bytesOrNull(rb(root, auth).build())?.let { return it }
        throw Exception("Gagal muat turun daripada Box")
    }

    /** Muat turun fail dalam folder kongsi. */
    fun download(link: String, pass: String, path: String): ByteArray {
        val s = share(link)
        for ((root, auth) in roots(s, pass)) bytesOrNull(rb("$root/${enc(path)}", auth).build())?.let { return it }
        bytesOrNull(rb("${s.base}/s/${s.token}/download?path=/${enc(path.substringBeforeLast('/', ""))}&files=${enc(path.substringAfterLast('/'))}", null).build())?.let { return it }
        throw Exception("Fail tidak dijumpai di Box: $path")
    }

    /**
     * Muat naik ke folder kongsi. Cuba cipta folder Tahun/Projek dahulu;
     * jika pelayan menolak penciptaan folder, simpan dengan nama rata.
     * Pulangkan laluan sebenar fail di Box.
     */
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
        throw Exception("Box menolak muat naik (" + errs.distinct().joinToString(", ") + "). Pastikan pautan kongsi membenarkan muat naik/edit.")
    }

    data class Entry(val path: String, val name: String, val isDir: Boolean, val size: Long, val modified: String)

    /** PROPFIND Depth 1 pada satu laluan. Pulangkan null jika tidak berjaya. */
    private fun propfind(root: String, auth: String?, path: String): List<Entry>? {
        val url = if (path.isBlank()) root else "$root/${enc(path)}"
        val xml = try {
            http.newCall(
                rb(url, auth).header("Depth", "1")
                    .method("PROPFIND", "<?xml version=\"1.0\"?><d:propfind xmlns:d=\"DAV:\"><d:prop><d:resourcetype/><d:getcontentlength/><d:getlastmodified/></d:prop></d:propfind>"
                        .toRequestBody("application/xml".toMediaType())).build()
            ).execute().use { if (it.code == 207) it.body?.string() else null }
        } catch (e: Exception) { null } ?: return null
        val rootPath = java.net.URI(root).path.trimEnd('/')
        val out = mutableListOf<Entry>()
        val p = android.util.Xml.newPullParser()
        p.setFeature(org.xmlpull.v1.XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        p.setInput(java.io.StringReader(xml))
        var href = ""; var dir = false; var size = 0L; var mod = ""; var tag = ""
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
        return out.filter { it.path != self }
    }

    fun list(link: String, pass: String, path: String): List<Entry> {
        val s = share(link)
        for ((root, auth) in roots(s, pass)) propfind(root, auth, path)?.let { return it }
        throw Exception("Tidak dapat senaraikan folder Box")
    }

    /** Imbas struktur Tahun/Projek/fail dalam storan kontrak. */
    fun scan(link: String, pass: String): List<Entry> {
        val s = share(link)
        for ((root, auth) in roots(s, pass)) {
            val top = propfind(root, auth, "") ?: continue
            val files = mutableListOf<Entry>()
            fun walk(list: List<Entry>, depth: Int) {
                for (e in list) {
                    if (!e.isDir) files.add(e)
                    else if (depth < 3) propfind(root, auth, e.path)?.let { walk(it, depth + 1) }
                }
            }
            walk(top, 1)
            return files
        }
        throw Exception("Tidak dapat baca folder storan kontrak di Box")
    }

    /** Tulis semula fail CSV pada pautan kongsi (fail atau folder). */
    fun overwriteShareFile(link: String, pass: String, bytes: ByteArray, mime: String) {
        val s = share(link)
        val body = bytes.toRequestBody(mime.toMediaType())
        val errs = mutableListOf<String>()
        for ((root, auth) in roots(s, pass)) {
            val targets = mutableListOf(root)
            propfind(root, auth, "")?.filter { !it.isDir && it.name.endsWith(".csv", true) }
                ?.forEach { targets.add(0, "$root/${enc(it.path)}") }
            for (t in targets.distinct()) {
                val c = code(rb(t, auth).put(body).build())
                if (c in 200..299) return
                errs.add("HTTP $c")
            }
        }
        throw Exception(errs.distinct().joinToString(", "))
    }
}
