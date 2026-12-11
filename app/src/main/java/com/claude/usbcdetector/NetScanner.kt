package com.claude.usbcdetector

import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * nmap-style scanner using normal TCP connections (works without root):
 *  - port scan with service names and banners
 *  - host discovery on a subnet
 *  - hostname / IP lookups
 *  - traceroute via the system ping (TTL steps)
 * Output goes to [out] as lines with ANSI colours. No Android dependencies.
 */
class NetScanner(private val out: (String) -> Unit) {

    private val cancelled = AtomicBoolean(false)
    fun cancel() = cancelled.set(true)

    companion object {
        const val G = "\u001b[1;32m"; const val C = "\u001b[36m"; const val Y = "\u001b[33m"
        const val R = "\u001b[31m"; const val D = "\u001b[2m"; const val N = "\u001b[0m"

        val TOP_100 = intArrayOf(7, 9, 13, 21, 22, 23, 25, 26, 37, 53, 79, 80, 81, 88, 106, 110, 111, 113, 119, 135, 139, 143, 144, 179, 199,
            389, 427, 443, 444, 445, 465, 513, 514, 515, 543, 544, 548, 554, 587, 631, 646, 873, 990, 993, 995, 1025, 1026, 1027, 1028,
            1029, 1110, 1433, 1720, 1723, 1755, 1900, 2000, 2001, 2049, 2121, 2717, 3000, 3128, 3306, 3389, 3986, 4899, 5000, 5009, 5051,
            5060, 5101, 5190, 5357, 5432, 5631, 5666, 5800, 5900, 6000, 6001, 6646, 7070, 8000, 8008, 8009, 8080, 8081, 8443, 8888, 9100,
            9999, 10000, 32768, 49152, 49153, 49154, 49155, 49156, 49157)
        val DISCOVERY = intArrayOf(80, 443, 22, 445, 139, 53, 8080, 3389, 5900, 62078, 7000, 5353, 8008, 9100, 554, 1900)

        /** "22,80,443", "1-1024", "top100", "all" */
        fun parsePorts(spec: String): IntArray {
            val s = spec.trim().lowercase()
            if (s.isEmpty() || s == "top" || s == "top100") return TOP_100
            if (s == "all" || s == "-") return (1..65535).toList().toIntArray()
            val set = sortedSetOf<Int>()
            for (part in s.split(',', ' ').filter { it.isNotBlank() }) {
                if (part == "top100") { set += TOP_100.toList(); continue }
                val a = part.substringBefore('-').toIntOrNull() ?: continue
                val b = if (part.contains('-')) part.substringAfter('-').toIntOrNull() ?: 65535 else a
                for (p in minOf(a, b).coerceAtLeast(1)..maxOf(a, b).coerceAtMost(65535)) set += p
            }
            return set.toIntArray()
        }
    }

    // ------------------------------------------------------------ lookups

    fun lookup(target: String) {
        cancelled.set(false)
        out("${G}Lookup$N $target\r\n")
        try {
            val addrs = InetAddress.getAllByName(target.trim())
            for (a in addrs) {
                val name = a.canonicalHostName
                out("  ${C}${a.hostAddress}$N  ${if (name != a.hostAddress) name else "${D}(no reverse DNS name)$N"}\r\n")
            }
        } catch (e: Exception) {
            out("  ${R}Could not resolve: ${e.message}$N\r\n")
        }
    }

    // ------------------------------------------------------------ port scan

    fun portScan(target: String, ports: IntArray, timeoutMs: Int = 800, threads: Int = 64, grabBanners: Boolean = true) {
        cancelled.set(false)
        val addr = try { InetAddress.getByName(target.trim()) } catch (e: Exception) {
            out("${R}Failed to resolve \"$target\": ${e.message}$N\r\n"); return
        }
        val rdns = try { addr.canonicalHostName } catch (e: Exception) { addr.hostAddress }
        val start = System.currentTimeMillis()
        out("${G}Starting scan$N of ${C}${addr.hostAddress}$N" + (if (rdns != addr.hostAddress) " ($rdns)" else "") +
            " – ${ports.size} TCP port${if (ports.size == 1) "" else "s"}, connect scan\r\n")
        val open = java.util.concurrent.ConcurrentSkipListMap<Int, String>()
        val closed = AtomicInteger(); val filtered = AtomicInteger(); val done = AtomicInteger()
        val pool = Executors.newFixedThreadPool(threads.coerceIn(1, 256))
        for (port in ports) {
            pool.execute {
                if (cancelled.get()) return@execute
                when (val r = probe(addr, port, timeoutMs, grabBanners)) {
                    null -> filtered.incrementAndGet()
                    "closed" -> closed.incrementAndGet()
                    else -> {
                        open[port] = r
                        out("  ${G}open$N  ${C}$port/tcp$N  ${Services.name(port) ?: "unknown"}${if (r.isNotEmpty()) "  ${D}$r$N" else ""}\r\n")
                    }
                }
                val n = done.incrementAndGet()
                if (ports.size >= 500 && n % 500 == 0) out("  ${D}… $n/${ports.size} ports checked$N\r\n")
            }
        }
        pool.shutdown()
        pool.awaitTermination(1, TimeUnit.HOURS)
        val secs = (System.currentTimeMillis() - start) / 1000.0
        out("\r\n${G}Report for ${addr.hostAddress}$N\r\n")
        if (open.isEmpty()) out("  No open ports found.\r\n") else {
            out("  ${D}PORT       STATE  SERVICE         INFO$N\r\n")
            for ((p, info) in open) out(String.format("  %-10s %-6s %-15s %s\r\n", "$p/tcp", "open", Services.name(p) ?: "unknown", info))
        }
        out("  ${D}Not shown: ${closed.get()} closed, ${filtered.get()} filtered (no reply)$N\r\n")
        out("${D}Done in %.1f s${if (cancelled.get()) " (stopped)" else ""}$N\r\n\r\n".format(secs))
    }

    /** null = no reply (filtered), "closed" = refused, otherwise banner text ("" if none). */
    private fun probe(addr: InetAddress, port: Int, timeoutMs: Int, banner: Boolean): String? {
        val s = Socket()
        return try {
            s.connect(InetSocketAddress(addr, port), timeoutMs)
            if (!banner) "" else grab(s, port)
        } catch (e: java.net.ConnectException) {
            "closed"
        } catch (e: java.net.SocketTimeoutException) {
            null
        } catch (e: Exception) {
            if (e.message?.contains("refused", true) == true) "closed" else null
        } finally {
            try { s.close() } catch (e: Exception) {}
        }
    }

    private fun grab(s: Socket, port: Int): String {
        return try {
            s.soTimeout = 1200
            if (port in setOf(80, 81, 8000, 8008, 8080, 8081, 8888, 3000, 5000, 9000, 10000)) {
                s.getOutputStream().write("HEAD / HTTP/1.0\r\nHost: ${s.inetAddress.hostAddress}\r\n\r\n".toByteArray())
            }
            val buf = ByteArray(512)
            val n = s.getInputStream().read(buf)
            if (n <= 0) "" else {
                val text = String(buf, 0, n, Charsets.ISO_8859_1)
                val server = Regex("(?im)^Server:\\s*(.+)$").find(text)?.groupValues?.get(1)
                val first = text.lineSequence().firstOrNull { it.isNotBlank() }?.trim() ?: ""
                (if (server != null) "$first | Server: $server" else first).filter { it.code in 32..126 }.take(90)
            }
        } catch (e: Exception) { "" }
    }

    // ------------------------------------------------------------ host discovery

    /** Finds live hosts in a /24 (or smaller) network, e.g. "192.168.1.0/24". */
    fun discover(cidr: String, timeoutMs: Int = 400) {
        cancelled.set(false)
        val base = cidr.substringBefore('/').trim()
        val prefix = cidr.substringAfter('/', "24").toIntOrNull()?.coerceIn(16, 32) ?: 24
        val b = try { (InetAddress.getByName(base) as Inet4Address).address } catch (e: Exception) {
            out("${R}Not an IPv4 network: $cidr$N\r\n"); return
        }
        val ip = ((b[0].toLong() and 255) shl 24) or ((b[1].toLong() and 255) shl 16) or ((b[2].toLong() and 255) shl 8) or (b[3].toLong() and 255)
        val mask = if (prefix == 0) 0L else (0xFFFFFFFFL shl (32 - prefix)) and 0xFFFFFFFFL
        val net = ip and mask
        val count = (1L shl (32 - prefix)).coerceAtMost(4096)
        val start = System.currentTimeMillis()
        out("${G}Host discovery$N on ${C}${toIp(net)}/$prefix$N (${maxOf(1, count - 2)} addresses)\r\n")
        val found = java.util.concurrent.ConcurrentSkipListMap<Long, String>()
        val pool = Executors.newFixedThreadPool(128)
        val first = if (count > 2) 1L else 0L
        val last = if (count > 2) count - 2 else count - 1
        for (i in first..last) {
            pool.execute {
                if (cancelled.get()) return@execute
                val a = InetAddress.getByName(toIp(net + i))
                val how = alive(a, timeoutMs)
                if (how != null) {
                    val name = try { a.canonicalHostName.takeIf { it != a.hostAddress } } catch (e: Exception) { null }
                    found[net + i] = name ?: ""
                    out("  ${G}up$N  ${C}${a.hostAddress}$N  ${name ?: "${D}(no name)$N"}  ${D}$how$N\r\n")
                }
            }
        }
        pool.shutdown(); pool.awaitTermination(1, TimeUnit.HOURS)
        out("${D}${found.size} host(s) up – done in %.1f s${if (cancelled.get()) " (stopped)" else ""}$N\r\n\r\n".format((System.currentTimeMillis() - start) / 1000.0))
    }

    private fun alive(a: InetAddress, timeoutMs: Int): String? {
        for (p in DISCOVERY) {
            if (cancelled.get()) return null
            val s = Socket()
            try {
                s.connect(InetSocketAddress(a, p), timeoutMs)
                return "tcp/$p open"
            } catch (e: java.net.ConnectException) {
                return "replied (tcp/$p closed)"
            } catch (e: Exception) {
                if (e.message?.contains("refused", true) == true) return "replied (tcp/$p closed)"
                if (e.message?.contains("unreachable", true) == true) return null
            } finally { try { s.close() } catch (e: Exception) {} }
            if (p == 443) { // after the two most common ports, try ICMP too
                try { if (a.isReachable(timeoutMs)) return "ping reply" } catch (e: Exception) {}
            }
        }
        return null
    }

    // ------------------------------------------------------------ traceroute

    /**
     * Traceroute using the system ping with increasing TTL. [ping] runs a command and returns its output.
     */
    fun traceroute(target: String, maxHops: Int = 30, ping: (List<String>) -> String) {
        cancelled.set(false)
        val addr = try { InetAddress.getByName(target.trim()) } catch (e: Exception) {
            out("${R}Failed to resolve \"$target\": ${e.message}$N\r\n"); return
        }
        out("${G}Traceroute$N to ${C}${addr.hostAddress}$N" + (if (target.trim() != addr.hostAddress) " ($target)" else "") + ", $maxHops hops max\r\n")
        for (ttl in 1..maxHops) {
            if (cancelled.get()) { out("${D}(stopped)$N\r\n"); return }
            val t0 = System.currentTimeMillis()
            val res = ping(listOf("ping", "-c", "1", "-W", "1", "-t", ttl.toString(), addr.hostAddress ?: target))
            val ms = System.currentTimeMillis() - t0
            val hop = Regex("[Ff]rom ([0-9a-fA-F.:]+)").find(res)?.groupValues?.get(1)
            val reached = Regex("bytes from ([0-9a-fA-F.:]+)").find(res)?.groupValues?.get(1)
            val rtt = Regex("time=([0-9.]+) ?ms").find(res)?.groupValues?.get(1)
            when {
                reached != null -> {
                    out(String.format("  %2d  %s%-16s%s %s  %s ms\r\n", ttl, C, reached, N, name(reached), rtt ?: ms.toString()))
                    out("${G}Reached target.$N\r\n\r\n"); return
                }
                hop != null -> out(String.format("  %2d  %s%-16s%s %s  ~%d ms\r\n", ttl, C, hop, N, name(hop), ms))
                res.contains("not permitted", true) || res.contains("denied", true) -> {
                    out("${R}The system ping is not allowed here: ${res.lineSequence().firstOrNull()}$N\r\n"); return
                }
                else -> out(String.format("  %2d  *\r\n", ttl))
            }
        }
        out("${Y}Stopped after $maxHops hops.$N\r\n\r\n")
    }

    private fun name(ip: String): String = try {
        val n = InetAddress.getByName(ip).canonicalHostName
        if (n == ip) "" else "${D}$n$N"
    } catch (e: Exception) { "" }

    private fun toIp(v: Long) = "${(v shr 24) and 255}.${(v shr 16) and 255}.${(v shr 8) and 255}.${v and 255}"
}
