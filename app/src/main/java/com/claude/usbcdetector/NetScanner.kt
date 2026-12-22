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
            if (refused(e)) "closed" else null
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
                if (refused(e)) return "replied (tcp/$p closed)"
                if (e.message?.contains("unreachable", true) == true) return null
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

    // ------------------------------------------------------------ TCP ping (like nping --tcp-connect)

    /** Times TCP connections to host:port – works when ICMP ping is blocked. */
    fun tcpPing(target: String, port: Int, count: Int = 5, timeoutMs: Int = 2000) {
        cancelled.set(false)
        val addr = try { InetAddress.getByName(target.trim()) } catch (e: Exception) {
            out("${R}Failed to resolve \"$target\" (no DNS name) – type the IP address instead.$N\r\n"); return
        }
        out("${G}TCP ping$N ${C}${addr.hostAddress}:$port$N  ${D}(like nping --tcp-connect -p $port, $count tries)$N\r\n")
        val times = ArrayList<Double>(); var refused = 0; var lost = 0
        for (i in 1..count) {
            if (cancelled.get()) break
            val s = Socket()
            val t0 = System.nanoTime()
            try {
                s.connect(InetSocketAddress(addr, port), timeoutMs)
                val ms = (System.nanoTime() - t0) / 1e6
                times += ms
                out(String.format("  SENT (tcp) %s:%d  RCVD  %sopen%s   rtt=%.1f ms\r\n", addr.hostAddress, port, G, N, ms))
            } catch (e: java.net.ConnectException) {
                val ms = (System.nanoTime() - t0) / 1e6
                if (!refused(e)) { lost++; out("  SENT (tcp) ${addr.hostAddress}:$port  ${R}${e.message ?: "unreachable"}$N\r\n"); if (i < count) Thread.sleep(500); continue }
                refused++; times += ms
                out(String.format("  SENT (tcp) %s:%d  RCVD  %sclosed (RST – host is up)%s   rtt=%.1f ms\r\n", addr.hostAddress, port, Y, N, ms))
            } catch (e: Exception) {
                lost++
                out("  SENT (tcp) ${addr.hostAddress}:$port  ${R}no reply (timeout)$N\r\n")
            } finally { try { s.close() } catch (e: Exception) {} }
            if (i < count) Thread.sleep(500)
        }
        val sent = times.size + lost
        out("${D}Sent $sent, replies ${times.size} ($refused closed), lost $lost (${if (sent > 0) lost * 100 / sent else 0}%)$N\r\n")
        if (times.isNotEmpty()) out(String.format("%sRTT min/avg/max = %.1f / %.1f / %.1f ms%s\r\n", D, times.min(), times.average(), times.max(), N))
        out(if (times.isNotEmpty()) "${G}Host is reachable over TCP.$N\r\n\r\n" else "${Y}No TCP reply on port $port – try another port (22, 80, 443, 21).$N\r\n\r\n")
    }

    // ------------------------------------------------------------ FTP finder

    data class FtpServer(val ip: String, val port: Int, val banner: String, val anonymous: Boolean?, val tls: Boolean?, val implicitTls: Boolean)

    /**
     * Finds FTP servers on a host or network using TCP only (no ping, no DNS needed).
     * For each one: banner, anonymous login allowed?, FTPS (AUTH TLS) supported?
     */
    fun ftpFind(target: String, timeoutMs: Int = 700): List<FtpServer> {
        cancelled.set(false)
        val ports = intArrayOf(21, 990, 2121, 2221, 8021, 21000)
        val hosts: List<InetAddress> = if (target.contains('/')) cidrHosts(target) ?: return emptyList()
            else listOf(try { InetAddress.getByName(target.trim()) } catch (e: Exception) {
                out("${R}Failed to resolve \"$target\" – type the IP address.$N\r\n"); return emptyList()
            })
        out("${G}FTP finder$N on ${C}$target$N – ${hosts.size} host(s) × ports ${ports.joinToString(",")} ${D}(TCP only – works when ping/DNS are blocked)$N\r\n")
        val found = java.util.concurrent.ConcurrentLinkedQueue<FtpServer>()
        val pool = Executors.newFixedThreadPool(96)
        for (h in hosts) for (p in ports) pool.execute {
            if (cancelled.get()) return@execute
            val s = Socket()
            try {
                s.connect(InetSocketAddress(h, p), timeoutMs)
                val server = if (p == 990) FtpServer(h.hostAddress ?: "?", p, "(implicit FTPS – TLS from the start)", null, true, true)
                    else probeFtp(s, h.hostAddress ?: "?", p)
                if (server != null) {
                    found += server
                    out("  ${G}FTP$N  ${C}${server.ip}:${server.port}$N  ${server.banner.take(70)}\r\n")
                }
            } catch (e: Exception) {
            } finally { try { s.close() } catch (e: Exception) {} }
        }
        pool.shutdown(); pool.awaitTermination(1, TimeUnit.HOURS)
        val list = found.sortedWith(compareBy({ it.ip }, { it.port }))
        out("\r\n${G}FTP servers found: ${list.size}$N${if (cancelled.get()) " (stopped)" else ""}\r\n")
        if (list.isNotEmpty()) {
            out("  ${D}ADDRESS               ANONYMOUS   FTPS     BANNER$N\r\n")
            for (f in list) out(String.format("  %-21s %-11s %-8s %s\r\n", "${f.ip}:${f.port}",
                when (f.anonymous) { true -> "${Y}YES$N        "; false -> "no"; null -> "?" },
                when (f.tls) { true -> "yes"; false -> "${Y}no$N      "; null -> "?" }, f.banner.take(50)))
            if (list.any { it.anonymous == true }) out("  ${Y}⚠ Anonymous login is open – anyone can read (maybe write) files there.$N\r\n")
            if (list.any { it.tls == false }) out("  ${Y}⚠ No FTPS: passwords travel in plain text.$N\r\n")
        }
        out("\r\n")
        return list
    }

    /** Talks plain FTP: reads the 220 banner, tries anonymous, checks AUTH TLS. null = not FTP. */
    private fun probeFtp(s: Socket, ip: String, port: Int): FtpServer? {
        s.soTimeout = 3000
        val r = s.getInputStream().bufferedReader(Charsets.ISO_8859_1)
        val w = s.getOutputStream()
        fun reply(): String {
            var line = r.readLine() ?: return ""
            val code = line.take(3)
            if (line.length > 3 && line[3] == '-') { // multi-line reply
                while (true) { val l = r.readLine() ?: break; if (l.startsWith("$code ")) { line = "$line | $l"; break } }
            }
            return line
        }
        fun cmd(c: String): String { w.write("$c\r\n".toByteArray()); w.flush(); return reply() }
        val banner = try { reply() } catch (e: Exception) { return null }
        if (!banner.startsWith("220")) return if (banner.startsWith("421") || banner.startsWith("5")) FtpServer(ip, port, banner, null, null, false) else null
        val tls = try { cmd("AUTH TLS").startsWith("234") } catch (e: Exception) { null }
        // after a 234 the server expects a TLS handshake – reconnect for the anonymous test
        // done with this connection (after a 234 the server is waiting for a TLS handshake)
        try { if (tls != true) cmd("QUIT") } catch (e: Exception) {}
        try { s.close() } catch (e: Exception) {}
        val anon = anonTest(ip, port) ?: anonTest(ip, port)
        return FtpServer(ip, port, banner.removePrefix("220").trim().removePrefix("-").trim().ifEmpty { "FTP" }, anon, tls, false)
    }

    /** Fresh connection: does USER anonymous / PASS get a 230? null = couldn't tell. */
    private fun anonTest(ip: String, port: Int): Boolean? {
        return try {
            run {
                Socket().use { s2 ->
                    s2.connect(InetSocketAddress(ip, port), 3000); s2.soTimeout = 3000
                    val r2 = s2.getInputStream().bufferedReader(Charsets.ISO_8859_1); val w2 = s2.getOutputStream()
                    fun rep2(): String { var l = r2.readLine() ?: return ""; val c = l.take(3); if (l.length > 3 && l[3] == '-') { while (true) { val x = r2.readLine() ?: break; if (x.startsWith("$c ")) { l = x; break } } }; return l }
                    fun cmd2(c: String): String { w2.write("$c\r\n".toByteArray()); w2.flush(); return rep2() }
                    rep2(); val u = cmd2("USER anonymous")
                    val ok = u.startsWith("230") || (u.startsWith("331") && cmd2("PASS anonymous@example.com").startsWith("230"))
                    try { cmd2("QUIT") } catch (e: Exception) {}
                    ok
                }
            }
        } catch (e: Exception) { null }
    }

    /** "Connection refused" = the host answered with RST (it is up). "Network unreachable" etc. = no answer. */
    private fun refused(e: Exception) = e.message?.contains("refused", true) == true

    private fun cidrHosts(cidr: String): List<InetAddress>? {
        val base = cidr.substringBefore('/').trim()
        val prefix = cidr.substringAfter('/', "24").toIntOrNull()?.coerceIn(20, 32) ?: 24
        val b = try { (InetAddress.getByName(base) as Inet4Address).address } catch (e: Exception) {
            out("${R}Not an IPv4 network: $cidr$N\r\n"); return null
        }
        val ip = ((b[0].toLong() and 255) shl 24) or ((b[1].toLong() and 255) shl 16) or ((b[2].toLong() and 255) shl 8) or (b[3].toLong() and 255)
        val mask = (0xFFFFFFFFL shl (32 - prefix)) and 0xFFFFFFFFL
        val net = ip and mask
        val count = 1L shl (32 - prefix)
        val range = if (count > 2) 1 until count - 1 else 0 until count
        return range.map { InetAddress.getByName(toIp(net + it)) }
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
