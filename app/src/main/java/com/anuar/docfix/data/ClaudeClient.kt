package com.anuar.docfix.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.util.concurrent.TimeUnit

class ClaudeException(msg: String) : Exception(msg)

/** Klien ringkas untuk Claude Messages API (https://api.anthropic.com/v1/messages). */
class ClaudeClient(private val apiKey: String, private val model: String) {

    /** stop_reason panggilan terakhir ("end_turn", "max_tokens", ...). */
    @Volatile
    var lastStopReason: String = ""
        private set

    suspend fun send(system: String, content: JSONArray, maxTokens: Int = 8000): String =
        withContext(Dispatchers.IO) { sendBlocking(system, content, maxTokens) }

    private suspend fun sendBlocking(system: String, content: JSONArray, maxTokens: Int): String {
        val body = JSONObject()
            .put("model", model)
            .put("max_tokens", maxTokens)
            .put("system", system)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", content)))
            .toString()
        for (attempt in 1..3) {
            val req = Request.Builder()
                .url("https://api.anthropic.com/v1/messages")
                .header("x-api-key", apiKey)
                .header("anthropic-version", "2023-06-01")
                .header("content-type", "application/json")
                .post(body.toRequestBody(JSON))
                .build()
            val (code, txt) = http.newCall(req).execute().use { it.code to (it.body?.string() ?: "") }
            if (code in 200..299) {
                val root = JSONObject(txt)
                lastStopReason = root.optString("stop_reason")
                val arr = root.optJSONArray("content") ?: JSONArray()
                val sb = StringBuilder()
                for (i in 0 until arr.length()) {
                    val b = arr.getJSONObject(i)
                    if (b.optString("type") == "text") sb.append(b.optString("text"))
                }
                return sb.toString()
            }
            if ((code == 500 || code == 503 || code == 529) && attempt < 3) {
                delay(2500L * attempt)
                continue
            }
            throw ClaudeException(errorMessage(code, txt))
        }
        throw ClaudeException("Gagal menghubungi Claude.")
    }

    private fun errorMessage(code: Int, body: String): String {
        val apiMsg = try {
            JSONObject(body).optJSONObject("error")?.optString("message") ?: ""
        } catch (_: Exception) { "" }
        return when (code) {
            401 -> "API key tidak sah. Semak semula di Tetapan."
            403 -> "Akses ditolak oleh API ($apiMsg)"
            404 -> "Model tidak dijumpai: $model. Tukar model di Tetapan."
            413 -> "Fail terlalu besar untuk dihantar ke Claude."
            429 -> "Had penggunaan dicapai. Tunggu sebentar dan cuba lagi."
            529, 503 -> "Server Claude sibuk. Cuba lagi sebentar."
            else -> "HTTP $code: ${apiMsg.ifBlank { body.take(200) }}"
        }
    }

    companion object {
        private val JSON = "application/json".toMediaType()
        private val http = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(180, TimeUnit.SECONDS)
            .readTimeout(600, TimeUnit.SECONDS)
            .build()

        fun text(t: String): JSONObject = JSONObject().put("type", "text").put("text", t)

        fun image(b64: String, mediaType: String = "image/jpeg"): JSONObject = JSONObject()
            .put("type", "image")
            .put("source", JSONObject().put("type", "base64").put("media_type", mediaType).put("data", b64))

        fun pdf(b64: String): JSONObject = JSONObject()
            .put("type", "document")
            .put("source", JSONObject().put("type", "base64").put("media_type", "application/pdf").put("data", b64))

        /** Ambil bahagian JSON daripada jawapan (buang ```json ... ``` dan teks tambahan). */
        fun extractJson(raw: String): String {
            var s = raw.trim()
            Regex("```(?:json)?\\s*([\\s\\S]*?)```").find(s)?.let { s = it.groupValues[1].trim() }
            val iObj = s.indexOf('{')
            val iArr = s.indexOf('[')
            val start = listOf(iObj, iArr).filter { it >= 0 }.minOrNull() ?: return s
            val end = if (s[start] == '{') s.lastIndexOf('}') else s.lastIndexOf(']')
            return if (end > start) s.substring(start, end + 1) else s.substring(start)
        }

        /** Parse JSON dengan toleransi — cuba baiki jawapan yang terpotong. */
        fun parseJsonLenient(raw: String): Any {
            val s = extractJson(raw)
            tryParse(s)?.let { return it }
            repairTruncated(s)?.let { return it }
            var end = s.lastIndexOf('}')
            var tries = 0
            while (end > 0 && tries < 120) {
                val base = s.substring(0, end + 1)
                for (suffix in listOf("]}", "]}]}", "}]}", "]", "}", "\"}]}]}", "\"}]}")) {
                    tryParse(base + suffix)?.let { return it }
                }
                end = s.lastIndexOf('}', end - 1)
                tries++
            }
            throw ClaudeException("Jawapan AI tidak lengkap. Cuba lagi atau pilih model lain.")
        }

        /** Tutup JSON yang terpotong: potong di elemen lengkap terakhir dan tutup semua kurungan. */
        fun repairTruncated(s: String): Any? {
            val stack = StringBuilder()
            var inStr = false
            var esc = false
            val cuts = ArrayList<Pair<Int, String>>()
            for (i in s.indices) {
                val ch = s[i]
                if (inStr) {
                    if (esc) esc = false
                    else if (ch == '\\') esc = true
                    else if (ch == '"') inStr = false
                    continue
                }
                when (ch) {
                    '"' -> inStr = true
                    '{', '[' -> stack.append(ch)
                    '}', ']' -> {
                        if (stack.isNotEmpty()) stack.setLength(stack.length - 1)
                        cuts += i to stack.toString()
                    }
                }
            }
            for (k in cuts.indices.reversed()) {
                val (idx, open) = cuts[k]
                val closers = open.reversed().map { if (it == '{') '}' else ']' }.joinToString("")
                tryParse(s.substring(0, idx + 1) + closers)?.let { return it }
                if (cuts.size - k > 60) break
            }
            return null
        }

        private fun tryParse(s: String): Any? = try {
            val v = JSONTokener(s).nextValue()
            if (v is JSONObject || v is JSONArray) v else null
        } catch (_: Exception) { null }
    }
}

fun JSONObject.str(key: String): String = if (isNull(key)) "" else optString(key, "")
