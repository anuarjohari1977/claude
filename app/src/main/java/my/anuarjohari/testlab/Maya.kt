package my.anuarjohari.testlab

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Panggilan ke Claude (Anthropic Messages API) untuk pembantu AI Maya.
 * Kunci API disimpan dalam app ini sahaja; portal hanya menyediakan arahan sistem dan konteks.
 */
object Maya {
    const val API = "https://api.anthropic.com/v1/messages"
    const val DEFAULT_MODEL = "claude-sonnet-5-5"

    /** Arahan sistem untuk Maya dalam app (sama seperti versi portal). */
    fun system(env: String): String = """Anda ialah Maya, pembantu AI dalam AnuarJohari_TestLAB — platform untuk menguji kod HTML, PHP, Python, MySQL dan PostgreSQL sebelum dinaikkan ke server production. Anda dikuasakan oleh Claude.

Cara menjawab:
- Sentiasa jawab dalam Bahasa Malaysia yang jelas dan ringkas. Istilah teknikal boleh kekal dalam bahasa Inggeris.
- Apabila menerangkan ralat: nyatakan punca sebenar, baris yang terlibat, dan cara membaikinya. Ralat sintaks sering dilaporkan pada baris SELEPAS kesilapan sebenar.
- Jangan reka output atau keputusan ujian. Anda tidak menjalankan kod; pengguna menjalankannya dengan butang di portal (Semak sintaks, Jalankan, Pytest, Jalankan SQL).
- Galakkan amalan selamat: jangan tulis kata laluan dalam kod, guna pembolehubah persekitaran, guna prepared statement untuk SQL.

Menulis atau membaiki fail:
- Apabila memberi kandungan fail untuk disimpan, tulis KANDUNGAN PENUH fail dalam satu blok kod yang baris pembukanya ialah ```file:laluan/relatif/nama.ext  — contoh ```file:projek/index.php
- Untuk membaiki fail yang sedang dibuka, guna laluan fail itu tepat seperti diberi. Untuk fail baharu, pilih laluan yang sesuai.
- Jangan beri kandungan separa dalam blok file: kerana butang Simpan menggantikan seluruh fail.
- Untuk contoh kecil yang bukan untuk disimpan, guna blok kod biasa (```php, ```python, ```sql).

Persekitaran ujian TestLAB:
$env

Skrip PHP dan Python mendapat sambungan pangkalan data melalui pembolehubah persekitaran MYSQL_HOST, MYSQL_PORT, MYSQL_DATABASE, MYSQL_USER, MYSQL_PASSWORD dan PGHOST, PGPORT, PGDATABASE, PGUSER, PGPASSWORD. PHP: getenv('MYSQL_HOST'). Python: os.environ["MYSQL_HOST"]."""

    private fun cut(t: String, limit: Int): String =
        if (t.length <= limit) t else t.take(limit / 2) + "\n\n[... ${t.length - limit} aksara dipotong ...]\n\n" + t.takeLast(limit / 2)

    /** Susun mesej untuk Claude; konteks dari portal dilampirkan pada mesej terakhir pengguna. */
    fun buildMessages(history: JSONArray, ctx: JSONObject): JSONArray {
        val list = ArrayList<JSONObject>()
        for (i in 0 until history.length()) {
            val m = history.optJSONObject(i) ?: continue
            val role = m.optString("role"); val c = m.optString("content")
            if ((role == "user" || role == "assistant") && c.isNotBlank()) list.add(JSONObject().put("role", role).put("content", c))
        }
        while (list.size > 30) list.removeAt(0)
        while (list.isNotEmpty() && list[0].optString("role") != "user") list.removeAt(0)
        if (list.isEmpty() || list.last().optString("role") != "user") throw IllegalArgumentException("Mesej terakhir mesti daripada pengguna")
        val parts = ArrayList<String>()
        if (ctx.optString("path").isNotBlank() && ctx.has("content"))
            parts.add("Fail yang sedang dibuka: ${ctx.optString("path")}\n```\n${cut(ctx.optString("content"), 60000)}\n```")
        if (ctx.optString("output").isNotBlank())
            parts.add("Output ujian terakhir (${ctx.optString("output_status", "-")}):\n```\n${cut(ctx.optString("output"), 20000)}\n```")
        if (parts.isNotEmpty()) {
            val last = list.last()
            last.put("content", "Konteks dari portal TestLAB:\n\n" + parts.joinToString("\n\n") + "\n\n---\n\n" + last.optString("content"))
        }
        return JSONArray(list)
    }

    class Job {
        @Volatile var cancelled = false
        @Volatile var conn: HttpURLConnection? = null
        fun cancel() {
            cancelled = true
            try { conn?.disconnect() } catch (_: Exception) {}
        }
    }

    private fun open(key: String): HttpURLConnection =
        (URL(API).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 20000
            readTimeout = 180000
            setRequestProperty("x-api-key", key)
            setRequestProperty("anthropic-version", "2023-06-01")
            setRequestProperty("content-type", "application/json")
        }

    private fun errorMessage(c: HttpURLConnection, code: Int): String {
        val raw = try { c.errorStream?.bufferedReader()?.use { it.readText() } ?: "" } catch (_: Exception) { "" }
        val msg = try { JSONObject(raw).getJSONObject("error").getString("message") } catch (_: Exception) { raw.take(300) }
        val hint = when (code) {
            401 -> " (kunci API tidak sah)"
            403 -> " (kunci tiada kebenaran)"
            404 -> " (nama model salah?)"
            429 -> " (had penggunaan dicapai, cuba sebentar lagi)"
            529 -> " (pelayan Claude sibuk)"
            else -> ""
        }
        return "Claude HTTP $code$hint: $msg"
    }

    /**
     * Strim jawapan. [emit] menerima {"t":"delta","d":...}, {"t":"err","d":...} dan akhirnya {"t":"end"}.
     * payload = {"system": "...", "messages": [...]} daripada portal (/api/maya/prepare).
     */
    fun stream(key: String, model: String, maxTokens: Int, payload: JSONObject, job: Job, emit: (JSONObject) -> Unit) {
        fun ev(t: String, d: String? = null) = JSONObject().put("t", t).apply { if (d != null) put("d", d) }
        try {
            val body = JSONObject()
                .put("model", model.ifBlank { DEFAULT_MODEL })
                .put("max_tokens", maxTokens)
                .put("stream", true)
                .put("system", payload.optString("system"))
                .put("messages", payload.getJSONArray("messages"))
            val c = open(key)
            job.conn = c
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = c.responseCode
            if (code != 200) {
                emit(ev("err", errorMessage(c, code)))
                return
            }
            var stop: String? = null
            c.inputStream.bufferedReader().use { r ->
                while (!job.cancelled) {
                    val line = r.readLine() ?: break
                    if (!line.startsWith("data:")) continue
                    val o = try { JSONObject(line.substring(5).trim()) } catch (_: Exception) { continue }
                    when (o.optString("type")) {
                        "content_block_delta" -> {
                            val d = o.optJSONObject("delta")
                            if (d?.optString("type") == "text_delta") emit(ev("delta", d.optString("text")))
                        }
                        "message_delta" -> stop = o.optJSONObject("delta")?.optString("stop_reason")?.takeIf { it.isNotEmpty() } ?: stop
                        "error" -> emit(ev("err", "Claude: " + (o.optJSONObject("error")?.optString("message") ?: "ralat")))
                    }
                }
            }
            if (stop == "max_tokens") emit(ev("delta", "\n\n_(Jawapan terpotong kerana terlalu panjang. Minta Maya teruskan.)_"))
        } catch (e: Exception) {
            if (!job.cancelled) emit(ev("err", "Tidak dapat menghubungi Claude: ${e.message}"))
        } finally {
            emit(ev("end"))
        }
    }

    /** Ujian ringkas kunci & model. Pulangkan null jika berjaya, atau mesej ralat. */
    fun test(key: String, model: String): String? = try {
        val c = open(key)
        val body = JSONObject().put("model", model.ifBlank { DEFAULT_MODEL }).put("max_tokens", 16)
            .put("messages", org.json.JSONArray().put(JSONObject().put("role", "user").put("content", "Balas dengan perkataan OK sahaja.")))
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        val code = c.responseCode
        if (code == 200) null else errorMessage(c, code)
    } catch (e: Exception) {
        "Tidak dapat menghubungi Claude: ${e.message}"
    }
}
