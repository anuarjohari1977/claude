package com.anuar.plan

import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Panggilan Automated (Claude API) secara native — lebih stabil daripada fetch WebView
 * untuk permintaan panjang. Peristiwa dihantar ke JS: window.__ai(id, jenis, data)
 *   jenis: "delta" (teks tambahan), "done" (stop_reason), "error" (JSON {status,message,retry})
 */
object AiClient {
    private val http = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)   // jurang maksimum antara data (server hantar ping)
        .callTimeout(0, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()
    private val calls = ConcurrentHashMap<String, Call>()

    private fun js(a: MainActivity, id: String, kind: String, data: String) =
        a.runJs("window.__ai&&window.__ai(${JSONObject.quote(id)},${JSONObject.quote(kind)},${JSONObject.quote(data)})")

    private fun err(a: MainActivity, id: String, status: Int, msg: String, retry: Boolean) =
        js(a, id, "error", JSONObject().put("status", status).put("message", msg).put("retry", retry).toString())

    fun start(a: MainActivity, id: String, apiKey: String, body: String) {
        AiService.begin(a.applicationContext)
        var ok = false
        Thread {
            val req = Request.Builder().url("https://api.anthropic.com/v1/messages")
                .header("x-api-key", apiKey).header("anthropic-version", "2023-06-01")
                .header("content-type", "application/json")
                .post(body.toRequestBody("application/json".toMediaType())).build()
            val call = http.newCall(req); calls[id] = call
            try {
                call.execute().use { res ->
                    if (!res.isSuccessful) {
                        val t = res.body?.string() ?: ""
                        val m = try { JSONObject(t).getJSONObject("error").optString("message", t) } catch (e: Exception) { t.take(300) }
                        val code = res.code
                        err(a, id, code, "$code $m", code == 429 || code == 408 || code >= 500)
                        return@Thread
                    }
                    val src = res.body?.source() ?: throw Exception("Tiada data")
                    val sb = StringBuilder(); var last = 0L; var stop = ""
                    while (true) {
                        val line = src.readUtf8Line() ?: break
                        if (!line.startsWith("data:")) continue
                        val ev = try { JSONObject(line.substring(5).trim()) } catch (e: Exception) { continue }
                        when (ev.optString("type")) {
                            "content_block_delta" -> ev.optJSONObject("delta")?.optString("text", "")?.let { sb.append(it) }
                            "message_delta" -> ev.optJSONObject("delta")?.optString("stop_reason", "")?.let { if (it.isNotEmpty()) stop = it }
                            "error" -> {
                                if (sb.isNotEmpty()) { js(a, id, "delta", sb.toString()); sb.setLength(0) }
                                val e = ev.optJSONObject("error")
                                err(a, id, 0, e?.optString("message") ?: "Ralat strim", true); return@Thread
                            }
                        }
                        val now = System.currentTimeMillis()
                        if (sb.isNotEmpty() && now - last > 300) { js(a, id, "delta", sb.toString()); sb.setLength(0); last = now }
                    }
                    if (sb.isNotEmpty()) js(a, id, "delta", sb.toString())
                    js(a, id, "done", stop); ok = true
                }
            } catch (e: Exception) {
                if (call.isCanceled()) err(a, id, -1, "Dibatalkan", false)
                else err(a, id, -1, "Sambungan terputus (${e.javaClass.simpleName}: ${e.message ?: ""})", true)
            } finally { calls.remove(id); AiService.end(a.applicationContext, ok) }
        }.start()
    }

    fun cancel(id: String) { calls.remove(id)?.cancel() }
}
