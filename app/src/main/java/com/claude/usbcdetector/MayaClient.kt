package com.claude.usbcdetector

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Talks to the Claude API (Messages, streaming). Call [ask] off the main thread. */
class MayaClient(private val apiKey: String, private val model: String, private val maxTokens: Int = 4096) {

    data class Turn(val role: String, val text: String) // role = "user" | "assistant"

    @Volatile private var conn: HttpURLConnection? = null
    @Volatile private var stopped = false

    fun stop() {
        stopped = true
        try { conn?.disconnect() } catch (e: Exception) {}
    }

    /** Streams Maya's reply. Returns the full text; throws with a readable message on failure. */
    fun ask(system: String, history: List<Turn>, onText: (String) -> Unit): String {
        stopped = false
        val messages = JSONArray()
        for (t in history) messages.put(JSONObject().put("role", t.role).put("content", t.text))
        val body = JSONObject()
            .put("model", model)
            .put("max_tokens", maxTokens)
            .put("system", system)
            .put("stream", true)
            .put("messages", messages)

        val c = URL(ENDPOINT).openConnection() as HttpURLConnection
        conn = c
        c.requestMethod = "POST"
        c.connectTimeout = 15_000
        c.readTimeout = 180_000
        c.doOutput = true
        c.setRequestProperty("content-type", "application/json")
        c.setRequestProperty("x-api-key", apiKey)
        c.setRequestProperty("anthropic-version", API_VERSION)
        c.setRequestProperty("accept", "text/event-stream")
        try {
            c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = c.responseCode
            if (code !in 200..299) {
                val err = try { c.errorStream?.bufferedReader()?.readText() } catch (e: Exception) { null }
                throw IllegalStateException(explain(code, err))
            }
            val full = StringBuilder()
            c.inputStream.bufferedReader(Charsets.UTF_8).use { r ->
                var event = ""
                while (!stopped) {
                    val line = r.readLine() ?: break
                    when {
                        line.startsWith("event:") -> event = line.substring(6).trim()
                        line.startsWith("data:") -> {
                            val json = try { JSONObject(line.substring(5).trim()) } catch (e: Exception) { continue }
                            when (json.optString("type", event)) {
                                "content_block_delta" -> {
                                    val delta = json.optJSONObject("delta")
                                    if (delta?.optString("type") == "text_delta") {
                                        val t = delta.optString("text")
                                        full.append(t); onText(t)
                                    }
                                }
                                "error" -> throw IllegalStateException(json.optJSONObject("error")?.optString("message") ?: "Claude API error")
                                "message_stop" -> return full.toString()
                            }
                        }
                    }
                }
            }
            return full.toString()
        } finally {
            try { c.disconnect() } catch (e: Exception) {}
            conn = null
        }
    }

    private fun explain(code: Int, body: String?): String {
        val msg = try { JSONObject(body ?: "").optJSONObject("error")?.optString("message") } catch (e: Exception) { null }
        return when (code) {
            401 -> "API key not accepted – check it in KEY"
            403 -> "This API key is not allowed to use this model"
            404 -> "Model not found${msg?.let { ": $it" } ?: ""}"
            429 -> "Too many requests or no credit left – try again shortly"
            529, 503 -> "Claude is busy right now – try again in a moment"
            else -> "Claude API error $code${msg?.let { ": $it" } ?: ""}"
        }
    }

    companion object {
        const val ENDPOINT = "https://api.anthropic.com/v1/messages"
        const val API_VERSION = "2026-10-21"
        val MODELS = listOf(
            "claude-sonnet-5-5" to "SONNET 5.5",
            "claude-opus-5-5" to "OPUS 5.5",
            "claude-haiku-5-5" to "HAIKU 5.5"
        )
    }
}
