package com.anuar.isdsync

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Hantar tiket ke Claude API untuk diasingkan ikut negeri. */
object ClaudeClient {

    private const val PROMPT = """Anda membantu juruteknik helpdesk ICT Kementerian Pendidikan Malaysia (Zon 3: Perak, Putrajaya, Melaka, Negeri Sembilan).
Bagi setiap tiket dalam DATA, tentukan negeri lokasi sekolah/pejabat berdasarkan subjek, nama sekolah, kod sekolah, site, jabatan, pemohon, nama bandar/daerah dan penerangan.
Petunjuk: kod sekolah KPM bermula huruf A = Perak, M = Melaka, N = Negeri Sembilan. Gunakan pengetahuan geografi Malaysia (cth: Ipoh, Taiping, Teluk Intan, Manjung, Kinta = Perak; Seremban, Nilai, Port Dickson, Kuala Pilah, Rembau = Negeri Sembilan; Alor Gajah, Jasin, Melaka Tengah = Melaka; Presint = Putrajaya).
Jika tidak dapat dipastikan atau negeri lain, guna "Lain-lain". Jangan reka maklumat.
Pulangkan HANYA array JSON, satu objek bagi setiap tiket, tanpa teks lain:
[{"id":"...","negeri":"Perak|Putrajaya|Melaka|Negeri Sembilan|Lain-lain","sekolah":"nama sekolah/pejabat atau kosong","daerah":"daerah/bandar atau kosong","isu":"ringkasan masalah, maksimum 12 patah perkataan"}]"""

    fun classify(
        key: String, model: String, items: List<JSONObject>,
        progress: (Int, Int) -> Unit
    ): Map<String, JSONObject> {
        val out = HashMap<String, JSONObject>()
        var done = 0
        for (chunk in items.chunked(15)) {
            val body = JSONObject()
                .put("model", model)
                .put("max_tokens", 4000)
                .put("messages", JSONArray().put(JSONObject()
                    .put("role", "user")
                    .put("content", PROMPT + "\n\nDATA:\n" + JSONArray(chunk).toString())))
            val c = URL("https://api.anthropic.com/v1/messages").openConnection() as HttpURLConnection
            c.requestMethod = "POST"; c.doOutput = true
            c.connectTimeout = 20000; c.readTimeout = 180000
            c.setRequestProperty("content-type", "application/json")
            c.setRequestProperty("x-api-key", key)
            c.setRequestProperty("anthropic-version", "2023-06-01")
            c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = c.responseCode
            val txt = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.readText() ?: ""
            c.disconnect()
            if (code !in 200..299) {
                val msg = try { JSONObject(txt).getJSONObject("error").optString("message") } catch (e: Exception) { txt.take(150) }
                throw Exception("HTTP $code $msg")
            }
            val content = JSONObject(txt).getJSONArray("content")
            val sb = StringBuilder()
            for (i in 0 until content.length()) {
                val b = content.getJSONObject(i)
                if (b.optString("type") == "text") sb.append(b.optString("text"))
            }
            val s = sb.toString()
            val a = s.indexOf('['); val z = s.lastIndexOf(']')
            if (a < 0 || z < a) throw Exception("jawapan Claude tak sah")
            val arr = JSONArray(s.substring(a, z + 1))
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out[o.optString("id").trim()] = o
            }
            done += chunk.size
            progress(done, items.size)
        }
        return out
    }

    /** Panggilan umum: pulangkan teks jawapan Claude. */
    fun ask(key: String, model: String, system: String, user: String, maxTokens: Int = 6000): String {
        val body = JSONObject().put("model", model).put("max_tokens", maxTokens).put("system", system)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", user)))
        val c = URL("https://api.anthropic.com/v1/messages").openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true
        c.connectTimeout = 20000; c.readTimeout = 300000
        c.setRequestProperty("content-type", "application/json")
        c.setRequestProperty("x-api-key", key)
        c.setRequestProperty("anthropic-version", "2023-06-01")
        c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val code = c.responseCode
        val txt = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.readText() ?: ""
        c.disconnect()
        if (code !in 200..299) {
            val msg = try { JSONObject(txt).getJSONObject("error").optString("message") } catch (e: Exception) { txt.take(150) }
            throw Exception("HTTP $code $msg")
        }
        val content = JSONObject(txt).getJSONArray("content")
        val sb = StringBuilder()
        for (i in 0 until content.length()) { val b = content.getJSONObject(i); if (b.optString("type") == "text") sb.append(b.optString("text")) }
        return sb.toString()
    }
}
