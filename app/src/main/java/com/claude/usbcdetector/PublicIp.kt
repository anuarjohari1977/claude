package com.claude.usbcdetector

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Looks up the address the internet sees this tablet as. Call off the main thread. */
object PublicIp {

    data class Info(val ip: String, val country: String?, val city: String?, val org: String?)

    fun fetch(): Info? = fromIpInfo() ?: fromPlain("https://api.ipify.org") ?: fromPlain("https://icanhazip.com")

    private fun fromIpInfo(): Info? = try {
        val json = JSONObject(get("https://ipinfo.io/json"))
        val ip = json.optString("ip").trim()
        if (ip.isEmpty()) null else Info(
            ip = ip,
            country = json.optString("country").ifBlank { null },
            city = json.optString("city").ifBlank { null },
            // "AS4788 TM Net, Internet Service Provider" -> "TM Net"
            org = json.optString("org").ifBlank { null }
                ?.replace(Regex("^AS\\d+\\s+"), "")?.substringBefore(',')?.trim()
        )
    } catch (e: Exception) { null }

    private fun fromPlain(url: String): Info? = try {
        val ip = get(url).trim()
        if (ip.isNotEmpty() && ip.length <= 45 && ip.all { it.isLetterOrDigit() || it == '.' || it == ':' }) Info(ip, null, null, null) else null
    } catch (e: Exception) { null }

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 6000
        c.readTimeout = 6000
        c.setRequestProperty("Accept", "application/json, text/plain")
        c.setRequestProperty("User-Agent", "USB-C-Detector")
        try {
            if (c.responseCode !in 200..299) throw IllegalStateException("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }
}
