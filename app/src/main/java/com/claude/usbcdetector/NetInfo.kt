package com.claude.usbcdetector

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import java.io.File
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Android blocks apps from the netlink sockets and /proc/net files that `ip`, `ifconfig` and
 * `lsusb` read. The app can still see the same facts through Android's Java APIs, so it writes
 * them to small text files that shell functions named ip / ifconfig / netinfo / lsusb print.
 */
object NetInfo {

    fun dir(ctx: Context) = File(ctx.filesDir, ".usbc").apply { mkdirs() }

    /** Shell functions for mksh (Android shell) and busybox ash (Alpine). [path] = where the files are. */
    fun shellFunctions(path: String): String = """
        _usbc="$path"
        ip() {
          while [ ${'$'}# -gt 0 ]; do case "${'$'}1" in -*) shift ;; *) break ;; esac; done
          case "${'$'}1" in
            ""|a|ad|add|addr|addre|addres|address) cat "${'$'}_usbc/ip-addr" ;;
            r|ro|rou|rout|route) cat "${'$'}_usbc/ip-route" ;;
            l|li|lin|link) cat "${'$'}_usbc/ip-link" ;;
            *) command ip "${'$'}@" ;;
          esac
        }
        ifconfig() { cat "${'$'}_usbc/ifconfig"; }
        netinfo() { cat "${'$'}_usbc/netinfo"; }
        lsusb() { cat "${'$'}_usbc/lsusb"; }
        myip() { cat "${'$'}_usbc/public-ip" 2>/dev/null || echo "unknown – open the TERMINAL tab to check"; }
    """.trimIndent() + "\n"

    fun write(ctx: Context, cm: ConnectivityManager, scan: ScanResult?) {
        try {
            val d = dir(ctx)
            val ifaces = try {
                NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().sortedBy { it.index }
            } catch (e: Exception) { emptyList() }
            val nets = networks(cm)

            save(d, "ip-addr", ipAddr(ifaces, withAddresses = true))
            save(d, "ip-link", ipAddr(ifaces, withAddresses = false))
            save(d, "ip-route", ipRoute(nets))
            save(d, "ifconfig", ifconfig(ifaces))
            save(d, "netinfo", netinfo(nets))
            save(d, "lsusb", lsusb(scan))
        } catch (e: Exception) {
            // never let a report break the app
        }
    }

    /** Saved by the TERMINAL tab's public IP box; printed by `myip`. */
    fun savePublicIp(ctx: Context, info: PublicIp.Info?) {
        try {
            val text = if (info == null) "offline – could not reach the internet\n" else buildString {
                append(info.ip).append('\n')
                listOfNotNull(info.city, info.country).joinToString(", ").takeIf { it.isNotEmpty() }?.let { append("location  $it\n") }
                info.org?.let { append("provider  $it\n") }
            }
            save(dir(ctx), "public-ip", text)
        } catch (e: Exception) {}
    }

    private class Net(val name: String, val lp: LinkProperties?, val caps: NetworkCapabilities?, val isDefault: Boolean)

    private fun networks(cm: ConnectivityManager): List<Net> {
        val active = try { cm.activeNetwork } catch (e: Exception) { null }
        @Suppress("DEPRECATION")
        val all = try { cm.allNetworks } catch (e: Exception) { emptyArray<Network>() }
        return all.map { n ->
            val lp = try { cm.getLinkProperties(n) } catch (e: Exception) { null }
            val caps = try { cm.getNetworkCapabilities(n) } catch (e: Exception) { null }
            Net(lp?.interfaceName ?: "?", lp, caps, n == active)
        }.sortedByDescending { it.isDefault }
    }

    private fun host(a: InetAddress): String = (a.hostAddress ?: "?").substringBefore('%')

    private fun scope(a: InetAddress): String = when {
        a.isLoopbackAddress -> "host"
        a.isLinkLocalAddress -> "link"
        else -> "global"
    }

    private fun ipAddr(ifaces: List<NetworkInterface>, withAddresses: Boolean): String = buildString {
        if (ifaces.isEmpty()) { append("(Android did not report any network interfaces)\n"); return@buildString }
        for (ni in ifaces) {
            val up = safe { ni.isUp } ?: false
            val lo = safe { ni.isLoopback } ?: false
            val p2p = safe { ni.isPointToPoint } ?: false
            val flags = listOfNotNull(
                if (lo) "LOOPBACK" else null,
                if (!lo && !p2p) "BROADCAST" else null,
                if (p2p) "POINTOPOINT" else null,
                if (safe { ni.supportsMulticast() } == true) "MULTICAST" else null,
                if (up) "UP" else null,
                if (up) "LOWER_UP" else null
            ).joinToString(",")
            val mtu = safe { ni.mtu } ?: 0
            append("${ni.index}: ${ni.name}: <$flags> mtu $mtu state ${if (up) "UP" else "DOWN"}\n")
            val mac = safe { ni.hardwareAddress }
            when {
                lo -> append("    link/loopback 00:00:00:00:00:00 brd 00:00:00:00:00:00\n")
                mac != null && mac.isNotEmpty() -> append("    link/ether ${mac.joinToString(":") { "%02x".format(it.toInt() and 0xFF) }}\n")
                else -> append("    link/ether (hidden by Android)\n")
            }
            if (!withAddresses) continue
            for (ia in ni.interfaceAddresses.orEmpty()) {
                val a = ia?.address ?: continue
                if (a is Inet4Address) {
                    val brd = ia.broadcast?.let { " brd ${host(it)}" } ?: ""
                    append("    inet ${host(a)}/${ia.networkPrefixLength}$brd scope ${scope(a)} ${ni.name}\n")
                } else if (a is Inet6Address) {
                    append("    inet6 ${host(a)}/${ia.networkPrefixLength} scope ${scope(a)}\n")
                }
            }
        }
    }

    private fun ipRoute(nets: List<Net>): String = buildString {
        val seen = HashSet<String>()
        for (n in nets) {
            for (r in n.lp?.routes.orEmpty()) {
                val dest = r.destination ?: continue
                if (dest.address !is Inet4Address) continue
                val dev = r.`interface` ?: n.name
                val gw = r.gateway?.takeIf { !it.isAnyLocalAddress }?.let { host(it) }
                val line = when {
                    r.isDefaultRoute -> "default" + (gw?.let { " via $it" } ?: "") + " dev $dev"
                    gw != null -> "$dest via $gw dev $dev"
                    else -> "$dest dev $dev scope link"
                }
                if (seen.add(line)) append(line).append('\n')
            }
        }
        if (isEmpty()) append("(no IPv4 routes – not connected?)\n")
    }

    private fun ifconfig(ifaces: List<NetworkInterface>): String = buildString {
        for (ni in ifaces) {
            val up = safe { ni.isUp } ?: false
            val lo = safe { ni.isLoopback } ?: false
            val mac = safe { ni.hardwareAddress }
            val hw = if (mac != null && mac.isNotEmpty()) "HWaddr " + mac.joinToString(":") { "%02x".format(it.toInt() and 0xFF) } else if (lo) "" else "HWaddr (hidden by Android)"
            append(String.format(Locale.US, "%-10sLink encap:%s  %s\n", ni.name, if (lo) "Local Loopback" else "Ethernet", hw))
            for (ia in ni.interfaceAddresses.orEmpty()) {
                val a = ia?.address ?: continue
                if (a is Inet4Address) {
                    val mask = prefixToMask(ia.networkPrefixLength.toInt())
                    val bcast = ia.broadcast?.let { "  Bcast:${host(it)}" } ?: ""
                    append("          inet addr:${host(a)}$bcast  Mask:$mask\n")
                } else {
                    append("          inet6 addr: ${host(a)}/${ia.networkPrefixLength} Scope: ${scope(a).replaceFirstChar { it.uppercase() }}\n")
                }
            }
            val flags = listOfNotNull(
                if (up) "UP" else null, if (lo) "LOOPBACK" else "BROADCAST",
                if (up) "RUNNING" else null, if (safe { ni.supportsMulticast() } == true) "MULTICAST" else null
            ).joinToString(" ")
            append("          $flags  MTU:${safe { ni.mtu } ?: 0}\n\n")
        }
        if (isEmpty()) append("(Android did not report any network interfaces)\n")
    }

    private fun netinfo(nets: List<Net>): String = buildString {
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        append("USB-C Detector network report – $now\n")
        append("(Android blocks the real ip/ifconfig for apps; this comes from Android's network APIs)\n\n")
        if (nets.isEmpty()) append("No networks connected.\n")
        for (n in nets) {
            val caps = n.caps
            val types = if (caps == null) "?" else listOf(
                0 to "Cellular", 1 to "Wi-Fi", 2 to "Bluetooth", 3 to "Ethernet", 4 to "VPN", 8 to "USB"
            ).filter { caps.hasTransport(it.first) }.joinToString(", ") { it.second }.ifEmpty { "Other" }
            append("■ ${n.name}  [$types]${if (n.isDefault) "  ← default" else ""}\n")
            val lp = n.lp
            if (lp != null) {
                lp.linkAddresses.forEach { append("    address  $it\n") }
                lp.routes.filter { it.isDefaultRoute && it.gateway?.isAnyLocalAddress == false }
                    .mapNotNull { it.gateway?.let { g -> host(g) } }.distinct()
                    .forEach { append("    gateway  $it\n") }
                lp.dnsServers.forEach { append("    dns      ${host(it)}\n") }
                lp.domains?.takeIf { it.isNotBlank() }?.let { append("    domain   $it\n") }
                if (Build.VERSION.SDK_INT >= 29 && lp.mtu > 0) append("    mtu      ${lp.mtu}\n")
            }
            if (caps != null) {
                append("    internet ${if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) "working" else if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) "not confirmed" else "no"}\n")
                if (caps.linkDownstreamBandwidthKbps > 0) append("    speed    ${caps.linkDownstreamBandwidthKbps / 1000} Mbps down / ${caps.linkUpstreamBandwidthKbps / 1000} Mbps up (estimate)\n")
            }
            append('\n')
        }
    }

    private fun lsusb(scan: ScanResult?): String = buildString {
        val devices = scan?.devices.orEmpty()
        if (devices.isEmpty()) { append("(no USB devices connected)\n"); return@buildString }
        for (d in devices) {
            val parts = d.device.deviceName.split('/')
            val bus = parts.getOrNull(parts.size - 2)?.toIntOrNull() ?: 0
            val dev = parts.lastOrNull()?.toIntOrNull() ?: 0
            val maker = d.device.manufacturerName ?: ""
            val kind = d.info.serial ?: d.info.network
            append(String.format(Locale.US, "Bus %03d Device %03d: ID %04x:%04x %s %s", bus, dev, d.device.vendorId, d.device.productId, maker, d.name).trimEnd())
            if (kind != null) append("  [$kind]")
            append('\n')
        }
    }

    private fun prefixToMask(prefix: Int): String {
        val m = if (prefix <= 0) 0L else (0xFFFFFFFFL shl (32 - prefix)) and 0xFFFFFFFFL
        return "${(m shr 24) and 255}.${(m shr 16) and 255}.${(m shr 8) and 255}.${m and 255}"
    }

    private fun save(d: File, name: String, text: String) {
        val tmp = File(d, ".$name.tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(File(d, name))) File(d, name).writeText(text)
    }

    private inline fun <T> safe(block: () -> T): T? = try { block() } catch (e: Exception) { null }
}
