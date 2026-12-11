package com.claude.usbcdetector

import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** One captured packet, decoded Wireshark-style. No Android dependencies. */
class Packet(
    val no: Int,
    val tsMicros: Long,
    val data: ByteArray,
    val origLen: Int,
    val linkType: Int
) {
    var src = ""; var dst = ""
    var proto = "?"
    var info = ""
    var srcPort = -1; var dstPort = -1
    val tree = mutableListOf<Pair<String, List<String>>>() // layer title -> fields

    val length get() = origLen
}

/** Reads pcap files / PCAPdroid UDP records and decodes packets. */
object PacketDecoder {
    const val LINKTYPE_NULL = 0
    const val LINKTYPE_ETHERNET = 1
    const val LINKTYPE_RAW = 101
    const val LINKTYPE_LINUX_SLL = 113
    const val LINKTYPE_IPV4 = 228
    const val LINKTYPE_IPV6 = 229
    const val LINKTYPE_LINUX_SLL2 = 276

    data class Header(val order: ByteOrder, val nanos: Boolean, val linkType: Int, val snaplen: Int)

    /** Parses a 24-byte pcap global header, or null if it isn't one. */
    fun parseHeader(b: ByteArray, off: Int = 0, len: Int = b.size): Header? {
        if (len < 24) return null
        val le = ByteBuffer.wrap(b, off, 24).order(ByteOrder.LITTLE_ENDIAN)
        val magic = le.getInt(off)
        val (order, nanos) = when (magic) {
            0xa1b2c3d4.toInt() -> ByteOrder.LITTLE_ENDIAN to false
            0xa1b23c4d.toInt() -> ByteOrder.LITTLE_ENDIAN to true
            0xd4c3b2a1.toInt() -> ByteOrder.BIG_ENDIAN to false
            0x4d3cb2a1 -> ByteOrder.BIG_ENDIAN to true
            else -> return null
        }
        val bb = ByteBuffer.wrap(b, off, 24).order(order)
        return Header(order, nanos, bb.getInt(off + 20) and 0x0FFFFFFF, bb.getInt(off + 16))
    }

    /** Parses one pcap record (16-byte header + data) at b[off]. */
    fun parseRecord(h: Header, no: Int, b: ByteArray, off: Int, len: Int): Packet? {
        if (len < 16) return null
        val bb = ByteBuffer.wrap(b, off, len).order(h.order)
        val sec = bb.getInt(off).toLong() and 0xFFFFFFFFL
        val frac = bb.getInt(off + 4).toLong() and 0xFFFFFFFFL
        val incl = bb.getInt(off + 8)
        val orig = bb.getInt(off + 12)
        if (incl < 0 || incl > len - 16) return null
        val ts = sec * 1_000_000 + if (h.nanos) frac / 1000 else frac
        val p = Packet(no, ts, b.copyOfRange(off + 16, off + 16 + incl), orig, h.linkType)
        decode(p)
        return p
    }

    /** Reads a whole classic pcap file. Throws for pcapng. */
    fun readPcap(input: InputStream, limit: Int = 200_000, onPacket: (Packet) -> Unit): Header {
        val head = ByteArray(24)
        readFully(input, head)
        val h = parseHeader(head) ?: run {
            if ((head[0].toInt() and 0xFF) == 0x0A && head[1].toInt() == 0x0D) throw IllegalArgumentException("This is a pcapng file – save as classic .pcap")
            throw IllegalArgumentException("Not a pcap file")
        }
        val rh = ByteArray(16)
        var no = 0
        while (no < limit) {
            if (!readFullyOrEof(input, rh)) break
            val incl = ByteBuffer.wrap(rh).order(h.order).getInt(8)
            if (incl < 0 || incl > 262_144) throw IllegalArgumentException("Damaged pcap file")
            val rec = ByteArray(16 + incl)
            System.arraycopy(rh, 0, rec, 0, 16)
            readFully(input, rec, 16)
            parseRecord(h, ++no, rec, 0, rec.size)?.let(onPacket)
        }
        return h
    }

    /** Writes packets as a classic pcap file (opens in Wireshark on a PC). */
    fun writePcap(out: OutputStream, packets: List<Packet>) {
        val linkType = packets.firstOrNull()?.linkType ?: LINKTYPE_RAW
        val bb = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
        bb.putInt(0xa1b2c3d4.toInt()).putShort(2).putShort(4).putInt(0).putInt(0).putInt(262144).putInt(linkType)
        out.write(bb.array())
        val rh = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
        for (p in packets) {
            if (p.linkType != linkType) continue
            rh.clear()
            rh.putInt((p.tsMicros / 1_000_000).toInt()).putInt((p.tsMicros % 1_000_000).toInt()).putInt(p.data.size).putInt(p.origLen)
            out.write(rh.array()); out.write(p.data)
        }
        out.flush()
    }

    // ------------------------------------------------------------ decoding

    fun decode(p: Packet) {
        try {
            p.tree += "Frame ${p.no}" to listOf(
                "Length: ${p.origLen} bytes (${p.data.size} captured)",
                "Link type: ${linkName(p.linkType)}"
            )
            val d = p.data
            when (p.linkType) {
                LINKTYPE_ETHERNET -> ethernet(p, d)
                LINKTYPE_RAW, LINKTYPE_IPV4, LINKTYPE_IPV6 -> ip(p, d, 0)
                LINKTYPE_NULL -> ip(p, d, 4)
                LINKTYPE_LINUX_SLL -> etherType(p, d, u16(d, 14), 16)
                LINKTYPE_LINUX_SLL2 -> etherType(p, d, u16(d, 0), 20)
                else -> { p.proto = "LINK${p.linkType}"; p.info = "Unsupported link type" }
            }
        } catch (e: Exception) {
            if (p.info.isEmpty()) p.info = "[Malformed packet]"
            p.tree += "Error" to listOf("Malformed or truncated: ${e.javaClass.simpleName}")
        }
    }

    private fun ethernet(p: Packet, d: ByteArray) {
        val dstMac = mac(d, 0); val srcMac = mac(d, 6)
        var type = u16(d, 12); var off = 14
        val fields = mutableListOf("Source: $srcMac", "Destination: $dstMac")
        if (type == 0x8100) { fields += "VLAN: ${u16(d, 14) and 0xFFF}"; type = u16(d, 16); off = 18 }
        fields += "Type: 0x%04x".format(type)
        p.tree += "Ethernet II" to fields
        p.src = srcMac; p.dst = dstMac
        etherType(p, d, type, off)
    }

    private fun etherType(p: Packet, d: ByteArray, type: Int, off: Int) {
        when (type) {
            0x0800, 0x86DD -> ip(p, d, off)
            0x0806 -> arp(p, d, off)
            else -> { p.proto = "0x%04x".format(type); p.info = "Ethernet type 0x%04x".format(type) }
        }
    }

    private fun arp(p: Packet, d: ByteArray, o: Int) {
        val op = u16(d, o + 6)
        val sha = mac(d, o + 8); val spa = ip4(d, o + 14); val tpa = ip4(d, o + 24)
        p.proto = "ARP"
        p.info = if (op == 1) "Who has $tpa? Tell $spa" else "$spa is at $sha"
        p.tree += "Address Resolution Protocol" to listOf("Opcode: ${if (op == 1) "request" else "reply"}", "Sender: $sha $spa", "Target IP: $tpa")
    }

    private fun ip(p: Packet, d: ByteArray, o: Int) {
        val ver = (d[o].toInt() and 0xFF) shr 4
        if (ver == 4) {
            val ihl = (d[o].toInt() and 0x0F) * 4
            val total = u16(d, o + 2)
            val ttl = d[o + 8].toInt() and 0xFF
            val protoNum = d[o + 9].toInt() and 0xFF
            p.src = ip4(d, o + 12); p.dst = ip4(d, o + 16)
            val flagsFrag = u16(d, o + 6)
            p.tree += "Internet Protocol Version 4" to listOf(
                "Source: ${p.src}", "Destination: ${p.dst}", "TTL: $ttl", "Protocol: ${ipProtoName(protoNum)} ($protoNum)",
                "Total length: $total", "ID: 0x%04x".format(u16(d, o + 4)),
                "Flags: ${if (flagsFrag and 0x4000 != 0) "DF " else ""}${if (flagsFrag and 0x2000 != 0) "MF" else ""}".trim()
            )
            val end = minOf(d.size, o + if (total > 0) total else d.size)
            if (flagsFrag and 0x1FFF != 0) { p.proto = "IPv4"; p.info = "Fragment"; return }
            transport(p, d, protoNum, o + ihl, end)
        } else if (ver == 6) {
            val plen = u16(d, o + 4)
            var next = d[o + 6].toInt() and 0xFF
            val hop = d[o + 7].toInt() and 0xFF
            p.src = ip6(d, o + 8); p.dst = ip6(d, o + 24)
            p.tree += "Internet Protocol Version 6" to listOf("Source: ${p.src}", "Destination: ${p.dst}", "Hop limit: $hop", "Next header: ${ipProtoName(next)} ($next)", "Payload length: $plen")
            var off = o + 40
            val end = minOf(d.size, off + plen)
            // skip common extension headers
            while (next in setOf(0, 43, 60) && off + 8 <= end) { val n2 = d[off].toInt() and 0xFF; off += 8 + (d[off + 1].toInt() and 0xFF) * 8; next = n2 }
            if (next == 44) { p.proto = "IPv6"; p.info = "Fragment"; return }
            transport(p, d, next, off, end)
        } else {
            p.proto = "IP?"; p.info = "Unknown IP version $ver"
        }
    }

    private fun transport(p: Packet, d: ByteArray, proto: Int, o: Int, end: Int) {
        when (proto) {
            6 -> tcp(p, d, o, end)
            17 -> udp(p, d, o, end)
            1 -> icmp(p, d, o, false)
            58 -> icmp(p, d, o, true)
            2 -> { p.proto = "IGMP"; p.info = "Group management" }
            else -> { p.proto = ipProtoName(proto); p.info = "IP protocol $proto" }
        }
    }

    private fun tcp(p: Packet, d: ByteArray, o: Int, end: Int) {
        val sp = u16(d, o); val dp = u16(d, o + 2)
        val seq = u32(d, o + 4); val ack = u32(d, o + 8)
        val hl = ((d[o + 12].toInt() and 0xFF) shr 4) * 4
        val fl = d[o + 13].toInt() and 0xFF
        val win = u16(d, o + 14)
        val flags = listOfNotNull(
            if (fl and 0x02 != 0) "SYN" else null, if (fl and 0x10 != 0) "ACK" else null,
            if (fl and 0x01 != 0) "FIN" else null, if (fl and 0x04 != 0) "RST" else null,
            if (fl and 0x08 != 0) "PSH" else null, if (fl and 0x20 != 0) "URG" else null
        ).joinToString(", ")
        p.srcPort = sp; p.dstPort = dp
        val payload = o + hl
        val plen = maxOf(0, end - payload)
        p.proto = "TCP"
        p.info = "$sp → $dp [$flags] Seq=$seq Ack=$ack Win=$win Len=$plen"
        p.tree += "Transmission Control Protocol" to listOf(
            "Source port: $sp${svc(sp)}", "Destination port: $dp${svc(dp)}", "Flags: $flags",
            "Sequence: $seq", "Acknowledgment: $ack", "Window: $win", "Header length: $hl", "Payload: $plen bytes"
        )
        if (plen > 0) app(p, d, payload, end, sp, dp, tcp = true)
    }

    private fun udp(p: Packet, d: ByteArray, o: Int, end: Int) {
        val sp = u16(d, o); val dp = u16(d, o + 2); val len = u16(d, o + 4)
        p.srcPort = sp; p.dstPort = dp
        p.proto = "UDP"
        p.info = "$sp → $dp Len=${maxOf(0, len - 8)}"
        p.tree += "User Datagram Protocol" to listOf("Source port: $sp${svc(sp)}", "Destination port: $dp${svc(dp)}", "Length: $len")
        app(p, d, o + 8, minOf(end, o + maxOf(8, len)), sp, dp, tcp = false)
    }

    private fun icmp(p: Packet, d: ByteArray, o: Int, v6: Boolean) {
        val type = d[o].toInt() and 0xFF; val code = d[o + 1].toInt() and 0xFF
        p.proto = if (v6) "ICMPv6" else "ICMP"
        p.info = if (!v6) when (type) {
            8 -> "Echo (ping) request id=0x%04x seq=%d".format(u16(d, o + 4), u16(d, o + 6))
            0 -> "Echo (ping) reply id=0x%04x seq=%d".format(u16(d, o + 4), u16(d, o + 6))
            3 -> "Destination unreachable (code $code)"
            11 -> "Time-to-live exceeded"
            else -> "Type $type code $code"
        } else when (type) {
            128 -> "Echo (ping) request"; 129 -> "Echo (ping) reply"
            133 -> "Router Solicitation"; 134 -> "Router Advertisement"
            135 -> "Neighbor Solicitation"; 136 -> "Neighbor Advertisement"
            1 -> "Destination unreachable"; 3 -> "Time exceeded"
            else -> "Type $type code $code"
        }
        p.tree += (if (v6) "Internet Control Message Protocol v6" else "Internet Control Message Protocol") to listOf("Type: $type", "Code: $code")
    }

    private fun app(p: Packet, d: ByteArray, o: Int, end: Int, sp: Int, dp: Int, tcp: Boolean) {
        if (o >= end) return
        val ports = setOf(sp, dp)
        when {
            !tcp && (53 in ports || 5353 in ports || 5355 in ports) -> dns(p, d, o, end, if (5353 in ports) "MDNS" else if (5355 in ports) "LLMNR" else "DNS")
            tcp && 53 in ports && end - o > 2 -> dns(p, d, o + 2, end, "DNS")
            !tcp && (67 in ports || 68 in ports) -> { p.proto = "DHCP"; p.info = "DHCP ${dhcpType(d, o, end)}" }
            !tcp && 123 in ports -> { p.proto = "NTP"; p.info = "NTP version ${(d[o].toInt() shr 3) and 7}" }
            !tcp && 1900 in ports -> { p.proto = "SSDP"; p.info = firstLine(d, o, end) }
            !tcp && (443 in ports || 80 in ports) && (d[o].toInt() and 0x80) != 0 -> { p.proto = "QUIC"; p.info = "QUIC long header" }
            tcp && isTls(d, o, end) -> tls(p, d, o, end)
            tcp && isHttp(d, o, end) -> {
                p.proto = "HTTP"; p.info = firstLine(d, o, end)
                p.tree += "Hypertext Transfer Protocol" to text(d, o, end).split("\r\n").takeWhile { it.isNotEmpty() }.take(20)
            }
            tcp && startsWith(d, o, end, "SSH-") -> { p.proto = "SSH"; p.info = "Protocol (${firstLine(d, o, end)})" }
            tcp && (22 in ports) -> { p.proto = "SSH"; p.info = "Encrypted packet (len=${end - o})" }
            tcp && (5900 in ports || 5901 in ports) && startsWith(d, o, end, "RFB ") -> { p.proto = "VNC"; p.info = firstLine(d, o, end) }
        }
    }

    private fun dns(p: Packet, d: ByteArray, o: Int, end: Int, name: String) {
        val id = u16(d, o); val flags = u16(d, o + 2)
        val qd = u16(d, o + 4); val an = u16(d, o + 6)
        val response = flags and 0x8000 != 0
        var off = o + 12
        val questions = mutableListOf<String>()
        repeat(qd) {
            val (qn, next) = dnsName(d, off, o); off = next
            val qt = u16(d, off); off += 4
            questions += "$qn ${dnsType(qt)}"
        }
        val answers = mutableListOf<String>()
        repeat(an) {
            if (off + 10 > end) return@repeat
            val (rn, next) = dnsName(d, off, o); off = next
            val t = u16(d, off); val rdl = u16(d, off + 8); off += 10
            val value = when (t) {
                1 -> if (rdl == 4) ip4(d, off) else "?"
                28 -> if (rdl == 16) ip6(d, off) else "?"
                5, 12, 2 -> dnsName(d, off, o).first
                else -> "($rdl bytes)"
            }
            answers += "$rn ${dnsType(t)} $value"
            off += rdl
        }
        p.proto = name
        val rcode = flags and 0xF
        p.info = (if (response) "Standard query response 0x%04x".format(id) else "Standard query 0x%04x".format(id)) +
            " " + questions.joinToString(" ") + (if (response && answers.isNotEmpty()) " → " + answers.joinToString(", ") { it.substringAfter(' ') } else "") +
            (if (rcode == 3) " No such name" else "")
        p.tree += "Domain Name System (${if (response) "response" else "query"})" to
            (listOf("Transaction ID: 0x%04x".format(id)) + questions.map { "Query: $it" } + answers.map { "Answer: $it" })
    }

    private fun dnsName(d: ByteArray, start: Int, base: Int): Pair<String, Int> {
        val parts = mutableListOf<String>()
        var off = start; var jumped = false; var next = start; var guard = 0
        while (guard++ < 64) {
            val len = d[off].toInt() and 0xFF
            if (len == 0) { if (!jumped) next = off + 1; break }
            if (len and 0xC0 == 0xC0) {
                if (!jumped) next = off + 2
                off = base + (((len and 0x3F) shl 8) or (d[off + 1].toInt() and 0xFF)); jumped = true; continue
            }
            parts += String(d, off + 1, len, Charsets.ISO_8859_1); off += len + 1
        }
        return (if (parts.isEmpty()) "<root>" else parts.joinToString(".")) to next
    }

    private fun isTls(d: ByteArray, o: Int, end: Int) = end - o >= 5 && (d[o].toInt() and 0xFF) in 20..23 && d[o + 1].toInt() == 3

    private fun tls(p: Packet, d: ByteArray, o: Int, end: Int) {
        val type = d[o].toInt() and 0xFF
        p.proto = "TLS"
        p.info = when (type) { 20 -> "Change Cipher Spec"; 21 -> "Alert"; 23 -> "Application Data"; else -> "Handshake" }
        if (type == 22 && end - o > 9) {
            val hs = d[o + 5].toInt() and 0xFF
            when (hs) {
                1 -> { val sni = sni(d, o + 5, end); p.info = "Client Hello" + (sni?.let { " (SNI=$it)" } ?: ""); p.tree += "Transport Layer Security" to listOfNotNull("Handshake: Client Hello", sni?.let { "Server name: $it" }) }
                2 -> p.info = "Server Hello"
                11 -> p.info = "Certificate"
                else -> p.info = "Handshake type $hs"
            }
        }
    }

    private fun sni(d: ByteArray, hsStart: Int, end: Int): String? {
        var o = hsStart + 4 + 2 + 32
        if (o >= end) return null
        o += 1 + (d[o].toInt() and 0xFF)              // session id
        o += 2 + u16(d, o)                           // cipher suites
        o += 1 + (d[o].toInt() and 0xFF)              // compression
        if (o + 2 > end) return null
        val extEnd = minOf(end, o + 2 + u16(d, o)); o += 2
        while (o + 4 <= extEnd) {
            val t = u16(d, o); val l = u16(d, o + 2)
            if (t == 0 && l > 5) {
                val nameLen = u16(d, o + 7)
                return String(d, o + 9, minOf(nameLen, extEnd - o - 9), Charsets.US_ASCII)
            }
            o += 4 + l
        }
        return null
    }

    private fun isHttp(d: ByteArray, o: Int, end: Int): Boolean {
        val s = String(d, o, minOf(8, end - o), Charsets.ISO_8859_1)
        return listOf("GET ", "POST ", "PUT ", "HEAD ", "DELETE ", "OPTIONS ", "PATCH ", "CONNECT ", "HTTP/1.").any { s.startsWith(it) }
    }

    private fun dhcpType(d: ByteArray, o: Int, end: Int): String {
        var off = o + 240
        while (off + 2 < end) {
            val opt = d[off].toInt() and 0xFF
            if (opt == 255) break
            if (opt == 0) { off++; continue }
            val len = d[off + 1].toInt() and 0xFF
            if (opt == 53) return when (d[off + 2].toInt()) { 1 -> "Discover"; 2 -> "Offer"; 3 -> "Request"; 5 -> "ACK"; 6 -> "NAK"; 7 -> "Release"; 8 -> "Inform"; else -> "message" }
            off += 2 + len
        }
        return "message"
    }

    // ------------------------------------------------------------ helpers

    fun hexDump(d: ByteArray, max: Int = 4096): String = buildString {
        val n = minOf(d.size, max)
        var i = 0
        while (i < n) {
            append("%04x  ".format(i))
            for (j in 0 until 16) { if (i + j < n) append("%02x ".format(d[i + j].toInt() and 0xFF)) else append("   "); if (j == 7) append(' ') }
            append(' ')
            for (j in 0 until 16) { if (i + j >= n) break; val c = d[i + j].toInt() and 0xFF; append(if (c in 32..126) c.toChar() else '.') }
            append('\n'); i += 16
        }
        if (d.size > n) append("… ${d.size - n} more bytes\n")
    }

    private fun startsWith(d: ByteArray, o: Int, end: Int, s: String) = end - o >= s.length && String(d, o, s.length, Charsets.ISO_8859_1) == s
    private fun text(d: ByteArray, o: Int, end: Int) = String(d, o, minOf(end - o, 2048), Charsets.ISO_8859_1)
    private fun firstLine(d: ByteArray, o: Int, end: Int) = text(d, o, end).substringBefore('\n').trimEnd('\r').take(120)
    private fun u16(d: ByteArray, o: Int) = ((d[o].toInt() and 0xFF) shl 8) or (d[o + 1].toInt() and 0xFF)
    private fun u32(d: ByteArray, o: Int) = (u16(d, o).toLong() shl 16) or u16(d, o + 2).toLong()
    private fun mac(d: ByteArray, o: Int) = (0 until 6).joinToString(":") { "%02x".format(d[o + it].toInt() and 0xFF) }
    private fun ip4(d: ByteArray, o: Int) = (0 until 4).joinToString(".") { (d[o + it].toInt() and 0xFF).toString() }
    private fun ip6(d: ByteArray, o: Int): String = InetAddress.getByAddress(d.copyOfRange(o, o + 16)).hostAddress ?: "?"
    private fun readFully(inp: InputStream, b: ByteArray, from: Int = 0) { var off = from; while (off < b.size) { val n = inp.read(b, off, b.size - off); if (n < 0) throw java.io.EOFException("Truncated file"); off += n } }
    private fun readFullyOrEof(inp: InputStream, b: ByteArray): Boolean { val n0 = inp.read(b, 0, b.size); if (n0 < 0) return false; if (n0 < b.size) readFully(inp, b, n0); return true }

    fun linkName(t: Int) = when (t) { 1 -> "Ethernet"; 101, 228, 229 -> "Raw IP"; 0 -> "BSD loopback"; 113 -> "Linux cooked"; 276 -> "Linux cooked v2"; else -> "type $t" }
    fun ipProtoName(n: Int) = when (n) { 1 -> "ICMP"; 2 -> "IGMP"; 6 -> "TCP"; 17 -> "UDP"; 41 -> "IPv6"; 47 -> "GRE"; 50 -> "ESP"; 58 -> "ICMPv6"; 132 -> "SCTP"; else -> "IP$n" }
    private fun dnsType(t: Int) = when (t) { 1 -> "A"; 2 -> "NS"; 5 -> "CNAME"; 6 -> "SOA"; 12 -> "PTR"; 15 -> "MX"; 16 -> "TXT"; 28 -> "AAAA"; 33 -> "SRV"; 65 -> "HTTPS"; 255 -> "ANY"; else -> "TYPE$t" }
    private fun svc(port: Int) = Services.name(port)?.let { " ($it)" } ?: ""
}

/** Well-known port names (used by the scanner and the packet view). */
object Services {
    private val map = mapOf(
        7 to "echo", 9 to "discard", 13 to "daytime", 20 to "ftp-data", 21 to "ftp", 22 to "ssh", 23 to "telnet", 25 to "smtp",
        37 to "time", 53 to "domain", 67 to "dhcps", 68 to "dhcpc", 69 to "tftp", 79 to "finger", 80 to "http", 81 to "http-alt",
        88 to "kerberos", 106 to "pop3pw", 110 to "pop3", 111 to "rpcbind", 113 to "ident", 119 to "nntp", 123 to "ntp",
        135 to "msrpc", 137 to "netbios-ns", 138 to "netbios-dgm", 139 to "netbios-ssn", 143 to "imap", 144 to "news",
        161 to "snmp", 179 to "bgp", 199 to "smux", 389 to "ldap", 427 to "svrloc", 443 to "https", 444 to "snpp",
        445 to "microsoft-ds", 465 to "smtps", 500 to "isakmp", 513 to "login", 514 to "shell", 515 to "printer",
        543 to "klogin", 544 to "kshell", 548 to "afp", 554 to "rtsp", 587 to "submission", 631 to "ipp", 646 to "ldp",
        853 to "domain-s", 873 to "rsync", 990 to "ftps", 993 to "imaps", 995 to "pop3s", 1025 to "NFS-or-IIS",
        1080 to "socks", 1194 to "openvpn", 1433 to "ms-sql-s", 1521 to "oracle", 1701 to "l2tp", 1720 to "h323q931",
        1723 to "pptp", 1755 to "wms", 1883 to "mqtt", 1900 to "upnp", 2000 to "cisco-sccp", 2049 to "nfs", 2121 to "ccproxy-ftp",
        2375 to "docker", 3000 to "ppp", 3128 to "squid-http", 3306 to "mysql", 3389 to "ms-wbt-server", 3478 to "stun",
        4899 to "radmin", 5000 to "upnp", 5060 to "sip", 5222 to "xmpp", 5353 to "mdns", 5357 to "wsdapi", 5432 to "postgresql",
        5555 to "adb", 5631 to "pcanywheredata", 5666 to "nrpe", 5800 to "vnc-http", 5900 to "vnc", 5901 to "vnc-1",
        6000 to "X11", 6379 to "redis", 6443 to "kubernetes", 7070 to "realserver", 8000 to "http-alt", 8008 to "http",
        8009 to "ajp13", 8080 to "http-proxy", 8081 to "blackice-icecap", 8118 to "privoxy", 8443 to "https-alt",
        8883 to "secure-mqtt", 8888 to "sun-answerbook", 9000 to "cslistener", 9100 to "jetdirect", 9200 to "elasticsearch",
        9999 to "abyss", 10000 to "snet-sensor-mgmt", 11211 to "memcache", 27017 to "mongod", 32400 to "plex",
        49152 to "unknown", 51820 to "wireguard", 62078 to "iphone-sync"
    )

    fun name(port: Int): String? = map[port]
}
