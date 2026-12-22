package com.claude.usbcdetector

import android.app.Activity
import android.view.Gravity
import android.view.View
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Tab: nmap-style scanner – ports, live hosts, hostnames, traceroute. */
class ScanPage(private val act: Activity, private val host: Host) {

    private val prefs = act.prefs()
    private val console = Console(act, 8000)
    private val scanner = NetScanner { console.print(it) }
    @Volatile private var running = false

    private val root = act.vCol().apply { setPadding(act.dp(16), act.dp(6), act.dp(16), act.dp(10)) }
    val view: View get() = root

    private val targetIn = act.neoInput("IP, host name or network (192.168.1.0/24)").apply { setText(prefs.getString("scan_target", "")) }
    private val portsIn = act.neoInput("top100 · 22,80,443 · 1-1024 · all").apply { setText(prefs.getString("scan_ports", "top100")) }
    private val state = act.neoText("", 10f, Neo.MUTED, bold = true)

    init {
        val row = act.hRow(Gravity.BOTTOM)
        row.addField(act.field("TARGET", targetIn, 2.2f))
        row.addField(act.field("PORTS", portsIn, 1.4f, right = 0))
        root.addView(row, act.lp(match(), wrap(), t = 8))

        val row1 = act.hRow()
        row1.addView(act.neoButton("PORT SCAN", primary = true) { run("ports") }, act.lp(wrap(), wrap(), r = 8))
        row1.addView(act.neoButton("FIND HOSTS") { run("hosts") }, act.lp(wrap(), wrap(), r = 8))
        row1.addView(act.neoButton("LOOKUP") { run("lookup") }, act.lp(wrap(), wrap(), r = 8))
        row1.addView(act.neoButton("TRACE") { run("trace") }, act.lp(wrap(), wrap(), r = 8))
        row1.addView(act.neoButton("TCP PING") { run("tcpping") }, act.lp(wrap(), wrap(), r = 8))
        row1.addView(act.neoButton("FTP FINDER") { run("ftp") }, act.lp(wrap(), wrap(), r = 8))
        row1.addView(state, act.lp(wrap(), wrap()))
        root.addView(android.widget.HorizontalScrollView(act).apply { isHorizontalScrollBarEnabled = false; addView(row1) }, act.lp(match(), wrap(), t = 8))

        val row2 = act.hRow()
        row2.addView(act.neoButton("MY NETWORK") { targetIn.setText(localSubnet() ?: ""); if (targetIn.text.isEmpty()) host.toast("No Wi-Fi or Ethernet network") }, act.lp(wrap(), wrap(), r = 8))
        row2.addView(act.neoButton("ROUTER") { host.lastScan?.wiredGateway?.let { targetIn.setText(it) } ?: gatewayGuess()?.let { targetIn.setText(it) } }, act.lp(wrap(), wrap(), r = 8))
        row2.addView(act.neoButton("REAL NMAP ▶") { realNmap() }, act.lp(wrap(), wrap(), r = 8))
        row2.addView(act.neoButton("STOP") { scanner.cancel() }, act.lp(wrap(), wrap(), r = 8))
        row2.addView(act.neoButton("CLEAR") { console.clear() })
        root.addView(android.widget.HorizontalScrollView(act).apply { isHorizontalScrollBarEnabled = false; addView(row2) }, act.lp(match(), wrap(), t = 8))

        root.addView(console.view, act.lp(match(), 0, 1f, t = 8))
        console.print("${NetScanner.G}◢ NETWORK SCANNER${NetScanner.N}\r\n")
        console.print("PORT SCAN: open ports + service banners · FIND HOSTS: devices on a network (use MY NETWORK)\r\n")
        console.print("LOOKUP: IP ↔ host name · TRACE: path to a host. REAL NMAP runs nmap in the LINUX terminal.\r\n\r\n")
    }

    private fun run(kind: String) {
        if (running) { host.toast("A scan is running – STOP it first"); return }
        val target = targetIn.text.toString().trim()
        if (target.isEmpty()) { host.toast("Enter a target"); return }
        prefs.edit().putString("scan_target", target).putString("scan_ports", portsIn.text.toString()).apply()
        running = true
        state.text = "● SCANNING…"; state.setTextColor(Neo.NEON)
        thread(name = "scan") {
            try {
                when (kind) {
                    "ports" -> if (target.contains('/')) {
                        console.print("${NetScanner.Y}Port scan needs a single host – use FIND HOSTS for a network.${NetScanner.N}\r\n")
                    } else scanner.portScan(target, NetScanner.parsePorts(portsIn.text.toString()))
                    "hosts" -> scanner.discover(if (target.contains('/')) target else "$target/24")
                    "lookup" -> scanner.lookup(target.substringBefore('/'))
                    "trace" -> scanner.traceroute(target.substringBefore('/')) { cmd -> ping(cmd) }
                    "tcpping" -> {
                        val p = NetScanner.parsePorts(portsIn.text.toString()).let { if (it.size == 1) it[0] else 21 }
                        scanner.tcpPing(target.substringBefore('/'), p)
                    }
                    "ftp" -> {
                        val found = scanner.ftpFind(target)
                        // where are they? (public IPs only)
                        for (f in found.distinctBy { it.ip }.filter { !IpIntel.isPrivate(it.ip) }.take(5)) {
                            val name = IpIntel.reverse(f.ip).firstOrNull()
                            val g = IpIntel.geo(f.ip)
                            console.print("  ${NetScanner.C}${f.ip}${NetScanner.N}  ${name ?: "(no DNS name)"}  ${g?.place ?: ""}  ${g?.org ?: ""}" +
                                (g?.lat?.let { String.format(java.util.Locale.US, "  GPS %.4f,%.4f", it, g.lon ?: 0.0) } ?: "") + "\r\n")
                        }
                        console.print("\r\n")
                    }
                }
            } catch (e: Exception) {
                console.print("${NetScanner.R}Error: ${e.message}${NetScanner.N}\r\n")
            } finally {
                running = false
                act.runOnUiThread { state.text = ""; }
            }
        }
    }

    private fun ping(cmd: List<String>): String = try {
        val full = listOf("/system/bin/ping") + cmd.drop(1)
        val p = ProcessBuilder(full).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        p.waitFor(5, TimeUnit.SECONDS)
        out
    } catch (e: Exception) { "ping: ${e.message}" }

    private fun realNmap() {
        val t = targetIn.text.toString().trim().ifEmpty { "127.0.0.1" }
        host.runInLinux("[ -f /usr/share/nmap/nse_main.lua ] || apk add nmap nmap-nselibs nmap-scripts; nmap -sT -Pn --unprivileged -sV $t")
    }

    /** e.g. 192.168.1.0/24 from the Wi-Fi or Ethernet interface. */
    private fun localSubnet(): String? = try {
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            .filter { it.isUp && !it.isLoopback && !it.name.startsWith("rmnet") && !it.name.startsWith("tun") }
            .sortedBy { if (it.name.startsWith("eth")) 0 else if (it.name.startsWith("wlan")) 1 else 2 }
            .flatMap { ni -> ni.interfaceAddresses.filter { it.address is Inet4Address }.map { it } }
            .firstOrNull()?.let { ia ->
                val b = ia.address.address
                val prefix = ia.networkPrefixLength.toInt().coerceIn(16, 30)
                val ip = ((b[0].toLong() and 255) shl 24) or ((b[1].toLong() and 255) shl 16) or ((b[2].toLong() and 255) shl 8) or (b[3].toLong() and 255)
                val net = ip and ((0xFFFFFFFFL shl (32 - prefix)) and 0xFFFFFFFFL)
                "${(net shr 24) and 255}.${(net shr 16) and 255}.${(net shr 8) and 255}.${net and 255}/${maxOf(prefix, 24)}"
            }
    } catch (e: Exception) { null }

    private fun gatewayGuess(): String? = try {
        @Suppress("DEPRECATION")
        host.connectivity.getLinkProperties(host.connectivity.activeNetwork)?.routes
            ?.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }?.gateway?.hostAddress
    } catch (e: Exception) { null }
}
