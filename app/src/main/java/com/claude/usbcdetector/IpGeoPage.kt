package com.claude.usbcdetector

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import java.net.InetAddress
import java.util.Locale
import kotlin.concurrent.thread

/** Tab: domain → IP (all DNS records), IP → domain (PTR), IP location on a map, and the tablet's GPS. */
class IpGeoPage(private val act: Activity, private val host: Host) {

    private val prefs = act.prefs()
    private val console = Console(act, 4000)
    private val G = NetScanner.G; private val C = NetScanner.C; private val Y = NetScanner.Y
    private val R = NetScanner.R; private val D = NetScanner.D; private val N = NetScanner.N

    private val root = act.vCol().apply { setPadding(act.dp(16), act.dp(6), act.dp(16), act.dp(10)) }
    val view: View get() = root

    private val targetIn = act.neoInput("domain or IP – e.g. google.com, 8.8.8.8").apply {
        setText(prefs.getString("geo_target", ""))
        imeOptions = EditorInfo.IME_ACTION_SEARCH
        setOnEditorActionListener { _, _, _ -> dnsLookup(); true }
    }
    private var ipPoint: Pair<Double, Double>? = null
    private var gpsPoint: Pair<Double, Double>? = null
    private var mapReady = false
    private val pendingJs = ArrayList<String>()

    @SuppressLint("SetJavaScriptEnabled")
    private val map = WebView(act).apply {
        setBackgroundColor(0xFF020905.toInt())
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                mapReady = true
                pendingJs.forEach { evaluateJavascript(it, null) }
                pendingJs.clear()
            }
        }
    }

    init {
        val row = act.hRow(Gravity.BOTTOM)
        row.addField(act.field("DOMAIN / IP", targetIn, 1f, right = 0))
        root.addView(row, act.lp(match(), wrap(), t = 8))

        val b = act.hRow()
        listOf(
            act.neoButton("DOMAIN → IP", primary = true) { dnsLookup() },
            act.neoButton("IP → DOMAIN") { reverseLookup() },
            act.neoButton("📍 LOCATE") { locate(target()) },
            act.neoButton("MY PUBLIC IP") { myPublicIp() },
            act.neoButton("🛰 MY GPS") { myGps() },
            act.neoButton("OPEN MAP") { openInMaps() },
            act.neoButton("CLEAR") { console.clear() }
        ).forEachIndexed { i, v -> b.addView(v, act.lp(wrap(), wrap(), r = if (i < 6) 6 else 0)) }
        root.addView(android.widget.HorizontalScrollView(act).apply { isHorizontalScrollBarEnabled = false; addView(b) }, act.lp(match(), wrap(), t = 8))

        root.addView(console.view, act.lp(match(), 0, 1f, t = 8))
        val mapFrame = FrameLayout(act).apply {
            background = act.panel(0xFF020905.toInt(), Neo.NEON_DIM, 14)
            setPadding(act.dp(3), act.dp(3), act.dp(3), act.dp(3))
            addView(map, FrameLayout.LayoutParams(match(), match()))
        }
        root.addView(mapFrame, act.lp(match(), 0, 1.15f, t = 8))
        map.loadDataWithBaseURL("https://anuar-tunnel.local/", MAP_HTML, "text/html", "utf-8", null)

        console.print("$G◢ IP-GEO$N\r\n")
        console.print("DOMAIN → IP: all DNS records · IP → DOMAIN: reverse name (PTR) · 📍 LOCATE: where an IP is, on the map\r\n")
        console.print("MY PUBLIC IP: your internet address, its name and location · 🛰 MY GPS: the tablet's real position\r\n\r\n")
    }

    private fun target(): String {
        val t = targetIn.text.toString().trim().removePrefix("http://").removePrefix("https://").substringBefore('/').substringBefore('?')
        prefs.edit().putString("geo_target", t).apply()
        return t
    }

    // ------------------------------------------------------------ 1. domain → IP

    private fun dnsLookup() {
        val name = target()
        if (name.isEmpty()) { host.toast("Type a domain, e.g. google.com"); return }
        if (IpIntel.isIp(name)) { reverseLookup(); return }
        console.print("$G▶ DNS records for $C$name$N\r\n")
        thread(name = "dns") {
            try {
                var any = false
                for (t in IpIntel.TYPES) {
                    val recs = IpIntel.doh(name, t)
                    for (r in recs) {
                        any = true
                        val colour = when (r.type) { "A", "AAAA" -> G; "CNAME" -> Y; else -> C }
                        console.print(String.format(Locale.US, "  %s%-6s%s %s  %sttl %d%s\r\n", colour, r.type, N, r.data.take(300), D, r.ttl, N))
                    }
                }
                if (!any) {
                    if (IpIntel.nxdomain(name)) console.print("  ${R}Domain does not exist (NXDOMAIN)$N\r\n")
                    else {
                        val zone = IpIntel.zoneOf(name)
                        console.print("  ${Y}No records found$N" + (zone?.let { " – the zone $C$it$N exists, but this name has no address in public DNS" } ?: "") + "\r\n")
                        console.print("  ${D}The site may be offline, renamed, or only on an internal/government network DNS.$N\r\n")
                    }
                }
                // what this tablet's own DNS says
                val sys = try { InetAddress.getAllByName(name).mapNotNull { it.hostAddress } } catch (e: Exception) { emptyList() }
                console.print("  ${D}Tablet DNS: ${if (sys.isEmpty()) "no answer" else sys.joinToString(", ")}$N\r\n")
                val firstIp = sys.firstOrNull { !it.contains(':') } ?: sys.firstOrNull()
                if (firstIp != null) {
                    console.print("  ${D}Locating $firstIp …$N\r\n")
                    locateIp(firstIp, label = "$name\n$firstIp")
                } else console.print("\r\n")
            } catch (e: Exception) {
                console.print("  ${R}DNS lookup failed: ${e.message}$N\r\n\r\n")
            }
        }
    }

    // ------------------------------------------------------------ 2. IP → domain (public name)

    private fun reverseLookup() {
        val t = target()
        if (t.isEmpty()) { host.toast("Type an IP, e.g. 8.8.8.8"); return }
        thread(name = "ptr") {
            val ip = if (IpIntel.isIp(t)) t else try { InetAddress.getByName(t).hostAddress } catch (e: Exception) { null }
            if (ip == null) { console.print("${R}Cannot resolve $t$N\r\n\r\n"); return@thread }
            console.print("$G▶ Reverse DNS for $C$ip$N\r\n")
            val names = IpIntel.reverse(ip)
            if (names.isEmpty()) console.print("  ${Y}No public domain name (PTR) for this IP$N\r\n")
            names.forEach { console.print("  ${G}PTR$N    $it\r\n") }
            if (IpIntel.isPrivate(ip)) { console.print("  ${D}$ip is a private/local address – it has no public location.$N\r\n\r\n"); return@thread }
            locateIp(ip, label = (names.firstOrNull()?.let { "$it\n" } ?: "") + ip)
        }
    }

    private fun myPublicIp() {
        console.print("$G▶ My public IP$N\r\n")
        thread(name = "myip") {
            val g = IpIntel.geo(null)
            if (g == null) { console.print("  ${R}Could not reach the internet$N\r\n\r\n"); return@thread }
            val names = IpIntel.reverse(g.ip)
            console.print("  ${G}IP$N        ${C}${g.ip}$N\r\n")
            console.print("  ${G}Domain$N    ${names.firstOrNull() ?: g.hostname ?: "${D}(no PTR name)$N"}\r\n")
            printGeo(g)
            act.runOnUiThread { targetIn.setText(g.ip) }
        }
    }

    // ------------------------------------------------------------ 3. location on the map

    private fun locate(t: String) {
        if (t.isEmpty()) { myPublicIp(); return }
        thread(name = "locate") {
            val ip = if (IpIntel.isIp(t)) t else try { InetAddress.getByName(t).hostAddress } catch (e: Exception) { null }
            if (ip == null) { console.print("${R}Cannot resolve $t$N\r\n\r\n"); return@thread }
            console.print("$G▶ Location of $C$ip$N${if (ip != t) " ($t)" else ""}\r\n")
            if (IpIntel.isPrivate(ip)) { console.print("  ${Y}$ip is a private/local address – no public location.$N\r\n\r\n"); return@thread }
            locateIp(ip, label = if (ip != t) "$t\n$ip" else ip)
        }
    }

    /** Runs on a background thread. */
    private fun locateIp(ip: String, label: String) {
        val g = IpIntel.geo(ip)
        if (g == null) { console.print("  ${R}No location found for $ip$N\r\n\r\n"); return }
        printGeo(g)
        val lat = g.lat; val lon = g.lon
        if (lat != null && lon != null) {
            ipPoint = lat to lon
            js("setPoint('ip', $lat, $lon, ${jsString("$label\n${g.place}\n${g.org ?: ""}")})")
        }
    }

    private fun printGeo(g: IpIntel.Geo) {
        console.print("  ${G}Location$N  ${g.place.ifEmpty { "unknown" }}${g.postal?.let { " $it" } ?: ""}\r\n")
        if (g.lat != null && g.lon != null) console.print(String.format(Locale.US, "  ${G}GPS$N       %.4f, %.4f  ${D}(approximate – city level)$N\r\n", g.lat, g.lon))
        g.org?.let { console.print("  ${G}Network$N   $it\r\n") }
        g.timezone?.let { console.print("  ${G}Timezone$N  $it\r\n") }
        val gp = gpsPoint
        if (gp != null && g.lat != null && g.lon != null) {
            console.print(String.format(Locale.US, "  ${G}Distance$N  %.0f km from the tablet's GPS position\r\n", IpIntel.distanceKm(gp.first, gp.second, g.lat, g.lon)))
        }
        console.print("  ${D}source: ${g.source}$N\r\n\r\n")
    }

    // ------------------------------------------------------------ tablet GPS

    private fun myGps() {
        host.requestPermission(Manifest.permission.ACCESS_FINE_LOCATION) { ok ->
            if (!ok) { console.print("${Y}Location permission not given – the tablet's GPS can't be read.$N\r\n\r\n"); return@requestPermission }
            readGps()
        }
    }

    @SuppressLint("MissingPermission")
    private fun readGps() {
        val lm = act.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        if (!lm.isProviderEnabled(LocationManager.GPS_PROVIDER) && !lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
            console.print("${Y}Location is switched off – turn it on in quick settings, then tap 🛰 MY GPS again.$N\r\n\r\n")
            return
        }
        console.print("$G▶ Tablet GPS$N ${D}(searching…)$N\r\n")
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, "fused").filter { p ->
            try { lm.isProviderEnabled(p) } catch (e: Exception) { false }
        }
        var done = false
        val deliver: (Location?) -> Unit = { loc ->
            if (!done && loc != null) { done = true; showGps(loc) }
        }
        // quick answer from the last known fix, then a fresh one
        providers.mapNotNull { try { lm.getLastKnownLocation(it) } catch (e: Exception) { null } }
            .maxByOrNull { it.time }?.let { if (System.currentTimeMillis() - it.time < 5 * 60_000) deliver(it) }
        for (p in providers) {
            try {
                if (Build.VERSION.SDK_INT >= 30) lm.getCurrentLocation(p, null, act.mainExecutor) { deliver(it) }
                else @Suppress("DEPRECATION") lm.requestSingleUpdate(p, { l: Location -> deliver(l) }, act.mainLooper)
            } catch (e: Exception) {}
        }
        root.postDelayed({ if (!done) console.print("  ${Y}No GPS fix yet – go near a window or outdoors and try again.$N\r\n\r\n") }, 30_000)
    }

    private fun showGps(l: Location) {
        gpsPoint = l.latitude to l.longitude
        console.print(String.format(Locale.US, "  ${G}GPS$N       %.6f, %.6f  ${D}± %.0f m · %s$N\r\n", l.latitude, l.longitude, l.accuracy, l.provider))
        val ip = ipPoint
        if (ip != null) console.print(String.format(Locale.US, "  ${G}Distance$N  %.0f km to the located IP\r\n", IpIntel.distanceKm(l.latitude, l.longitude, ip.first, ip.second)))
        console.print("\r\n")
        js(String.format(Locale.US, "setPoint('gps', %.6f, %.6f, %s)", l.latitude, l.longitude, jsString("Tablet GPS\n± ${l.accuracy.toInt()} m")))
    }

    private fun openInMaps() {
        val p = ipPoint ?: gpsPoint ?: run { host.toast("Locate an IP or tap MY GPS first"); return }
        try { act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:${p.first},${p.second}?q=${p.first},${p.second}"))) }
        catch (e: Exception) { host.toast("No maps app installed") }
    }

    // ------------------------------------------------------------ map

    private fun js(code: String) {
        act.runOnUiThread { if (mapReady) map.evaluateJavascript(code, null) else pendingJs += code }
    }

    private fun jsString(s: String) = "'" + s.replace("\\", "\\\\").replace("'", "\\'").replace("\n", "<br>") + "'"

    companion object {
        private val MAP_HTML = """
            <!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
            <link rel="stylesheet" href="https://cdnjs.cloudflare.com/ajax/libs/leaflet/1.9.4/leaflet.min.css">
            <script src="https://cdnjs.cloudflare.com/ajax/libs/leaflet/1.9.4/leaflet.min.js"></script>
            <style>
              html,body,#m{margin:0;height:100%;background:#020905}
              .leaflet-tile-pane{filter:invert(100%) hue-rotate(180deg) brightness(85%) contrast(90%) sepia(35%) hue-rotate(75deg) saturate(160%)}
              .leaflet-popup-content-wrapper,.leaflet-popup-tip{background:#082016;color:#d9ffec;font:12px monospace;border:1px solid #00e58a}
              .leaflet-control-attribution{background:rgba(2,9,5,.7)!important;color:#6fa88b}
              .leaflet-control-attribution a{color:#00e58a}
              #msg{position:absolute;inset:0;display:flex;align-items:center;justify-content:center;color:#6fa88b;font:12px monospace}
            </style></head><body>
            <div id="m"></div><div id="msg">map needs internet</div>
            <script>
              var pts = {}, line = null, map = null;
              if (window.L) {
                document.getElementById('msg').remove();
                map = L.map('m', {worldCopyJump: true}).setView([4.2, 101.9], 5);
                L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {maxZoom: 19, attribution: '&copy; OpenStreetMap contributors'}).addTo(map);
              }
              function setPoint(kind, lat, lon, label) {
                if (!map) return;
                if (pts[kind]) map.removeLayer(pts[kind]);
                var col = kind == 'ip' ? '#00e58a' : '#ffc24d';
                pts[kind] = L.circleMarker([lat, lon], {radius: 9, color: col, weight: 3, fillColor: col, fillOpacity: .45}).addTo(map).bindPopup(label);
                if (line) { map.removeLayer(line); line = null; }
                if (pts.ip && pts.gps) {
                  line = L.polyline([pts.ip.getLatLng(), pts.gps.getLatLng()], {color: '#2ee6d6', weight: 2, dashArray: '6 6'}).addTo(map);
                  map.fitBounds(L.latLngBounds([pts.ip.getLatLng(), pts.gps.getLatLng()]).pad(0.3));
                } else map.setView([lat, lon], kind == 'gps' ? 14 : 10);
                pts[kind].openPopup();
              }
            </script></body></html>
        """.trimIndent()
    }
}
