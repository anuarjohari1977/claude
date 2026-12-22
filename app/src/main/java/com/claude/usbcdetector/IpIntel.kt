package com.claude.usbcdetector

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URL
import java.net.URLEncoder
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Domain ↔ IP lookups and IP geolocation.
 * DNS uses DNS-over-HTTPS (Google, then Cloudflare) so every record type works on Android.
 * Location uses ipinfo.io, then ipwho.is.
 */
object IpIntel {

    data class Rec(val type: String, val ttl: Int, val data: String)

    data class Geo(
        val ip: String, val hostname: String?, val city: String?, val region: String?, val country: String?,
        val lat: Double?, val lon: Double?, val org: String?, val postal: String?, val timezone: String?, val source: String
    ) {
        val place: String get() = listOfNotNull(city, region, country).filter { it.isNotBlank() }.joinToString(", ")
    }

    val TYPES = listOf("A", "AAAA", "CNAME", "MX", "NS", "TXT", "SOA", "CAA")
    private val TYPE_NAMES = mapOf(1 to "A", 2 to "NS", 5 to "CNAME", 6 to "SOA", 12 to "PTR", 15 to "MX", 16 to "TXT", 28 to "AAAA", 33 to "SRV", 257 to "CAA", 65 to "HTTPS")

    // ------------------------------------------------------------ DNS

    /** One DNS query over HTTPS. Returns the answer records (may be empty). Throws if both resolvers fail. */
    fun doh(name: String, type: String): List<Rec> {
        val q = "name=" + URLEncoder.encode(name.trim().trimEnd('.'), "UTF-8") + "&type=" + type
        var last: Exception? = null
        for (url in listOf("https://dns.google/resolve?$q", "https://cloudflare-dns.com/dns-query?$q")) {
            try { return parseDoh(get(url, "application/dns-json")) } catch (e: Exception) { last = e }
        }
        throw last ?: IllegalStateException("DNS lookup failed")
    }

    fun parseDoh(json: String): List<Rec> {
        val o = JSONObject(json)
        val status = o.optInt("Status", 0)
        if (status == 3) return emptyList() // NXDOMAIN
        val arr = o.optJSONArray("Answer") ?: return emptyList()
        return (0 until arr.length()).map { i ->
            val a = arr.getJSONObject(i)
            Rec(TYPE_NAMES[a.optInt("type")] ?: "TYPE${a.optInt("type")}", a.optInt("TTL"), a.optString("data").trim())
        }
    }

    /** Zone that answered for a name with no records (from the SOA in Authority), or null. */
    fun zoneOf(name: String): String? = try {
        val a = JSONObject(get("https://dns.google/resolve?name=" + URLEncoder.encode(name, "UTF-8") + "&type=A", "application/dns-json")).optJSONArray("Authority")
        a?.optJSONObject(0)?.optString("name")?.trimEnd('.')?.ifBlank { null }
    } catch (e: Exception) { null }

    fun nxdomain(name: String): Boolean = try {
        JSONObject(get("https://dns.google/resolve?name=" + URLEncoder.encode(name, "UTF-8") + "&type=A", "application/dns-json")).optInt("Status") == 3
    } catch (e: Exception) { false }

    /** Reverse-DNS name used for PTR lookups (in-addr.arpa / ip6.arpa). */
    fun ptrName(ip: String): String {
        val a = InetAddress.getByName(ip)
        return if (a is Inet4Address) a.address.reversed().joinToString(".") { (it.toInt() and 0xFF).toString() } + ".in-addr.arpa"
        else a.address.joinToString("") { "%02x".format(it.toInt() and 0xFF) }.reversed().toCharArray().joinToString(".") + ".ip6.arpa"
    }

    /** Host names an IP points back to (PTR). */
    fun reverse(ip: String): List<String> {
        val viaDoh = try { doh(ptrName(ip), "PTR").filter { it.type == "PTR" }.map { it.data.trimEnd('.') } } catch (e: Exception) { emptyList() }
        if (viaDoh.isNotEmpty()) return viaDoh
        val sys = try { InetAddress.getByName(ip).canonicalHostName } catch (e: Exception) { null }
        return if (sys != null && sys != ip) listOf(sys) else emptyList()
    }

    fun isIp(s: String) = s.trim().matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")) || (s.contains(':') && s.trim().matches(Regex("^[0-9a-fA-F:.]+$")))

    fun isPrivate(ip: String): Boolean = try {
        val a = InetAddress.getByName(ip)
        a.isSiteLocalAddress || a.isLoopbackAddress || a.isLinkLocalAddress || a.isAnyLocalAddress ||
            (a is Inet4Address && (a.address[0].toInt() and 0xFF) == 100 && ((a.address[1].toInt() and 0xFF) in 64..127)) || // CGNAT
            (a is Inet6Address && ((a.address[0].toInt() and 0xFE) == 0xFC))
    } catch (e: Exception) { false }

    // ------------------------------------------------------------ geolocation

    /** Location of an IP (null = this tablet's public IP). */
    fun geo(ip: String?): Geo? = fromIpInfo(ip) ?: fromIpWho(ip)

    private fun fromIpInfo(ip: String?): Geo? = try {
        val o = JSONObject(get("https://ipinfo.io/${ip?.let { "$it/" } ?: ""}json", "application/json"))
        if (o.has("bogon")) null else {
            val loc = o.optString("loc").split(',')
            Geo(
                o.optString("ip"), o.optString("hostname").ifBlank { null }, o.optString("city").ifBlank { null },
                o.optString("region").ifBlank { null }, o.optString("country").ifBlank { null },
                loc.getOrNull(0)?.toDoubleOrNull(), loc.getOrNull(1)?.toDoubleOrNull(),
                o.optString("org").ifBlank { null }, o.optString("postal").ifBlank { null }, o.optString("timezone").ifBlank { null }, "ipinfo.io"
            )
        }
    } catch (e: Exception) { null }

    private fun fromIpWho(ip: String?): Geo? = try {
        val o = JSONObject(get("https://ipwho.is/${ip ?: ""}", "application/json"))
        if (!o.optBoolean("success", false)) null else {
            val c = o.optJSONObject("connection")
            val org = c?.let { listOfNotNull(c.optString("asn").takeIf { a -> a.isNotBlank() && a != "0" }?.let { "AS$it" }, c.optString("org").ifBlank { c.optString("isp") }.ifBlank { null }).joinToString(" ") }
            Geo(
                o.optString("ip"), null, o.optString("city").ifBlank { null }, o.optString("region").ifBlank { null },
                o.optString("country_code").ifBlank { o.optString("country") }.ifBlank { null },
                o.optDouble("latitude").takeIf { !it.isNaN() }, o.optDouble("longitude").takeIf { !it.isNaN() },
                org?.ifBlank { null }, o.optString("postal").ifBlank { null }, o.optJSONObject("timezone")?.optString("id"), "ipwho.is"
            )
        }
    } catch (e: Exception) { null }

    /** Great-circle distance in km. */
    fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0
        val dLat = Math.toRadians(lat2 - lat1); val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * r * asin(sqrt(a))
    }

    // ------------------------------------------------------------ http

    private fun get(url: String, accept: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 8000
        c.setRequestProperty("Accept", accept)
        c.setRequestProperty("User-Agent", "Anuar-TUNNEL")
        try {
            if (c.responseCode !in 200..299) throw IllegalStateException("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }
}
