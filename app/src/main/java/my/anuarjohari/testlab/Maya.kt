package my.anuarjohari.testlab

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
