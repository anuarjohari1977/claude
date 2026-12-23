package com.claude.usbcdetector

import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Locale

/** A byte pipe to an RS485/RS232 line: a USB serial adapter, or an RS485-to-Ethernet gateway (raw TCP). */
interface Link {
    /** Changes speed/format (ignored by TCP gateways – set those on the gateway). */
    fun configure(baud: Int, parity: Char, stopBits: Int)
    fun write(data: ByteArray)
    /** Reads what has arrived, waiting up to [timeoutMs]. Returns 0 on timeout. */
    fun read(buf: ByteArray, timeoutMs: Int): Int
    fun drain() { val b = ByteArray(512); while (read(b, 15) > 0) {} }
    fun close()
    val description: String
}

/** Raw TCP link (RS485/RS232 serial server, or tests). */
class TcpLink(private val host: String, private val port: Int) : Link {
    private val s: Socket = Socket().also { sock ->
        sock.connect(InetSocketAddress(this.host, this.port), 5000) // note: Socket has its own 'port' property
        sock.tcpNoDelay = true
    }
    private val inp: InputStream = s.getInputStream()
    private val out: OutputStream = s.getOutputStream()
    override val description = "TCP $host:$port"
    override fun configure(baud: Int, parity: Char, stopBits: Int) {}
    override fun write(data: ByteArray) { out.write(data); out.flush() }
    override fun read(buf: ByteArray, timeoutMs: Int): Int {
        s.soTimeout = maxOf(1, timeoutMs)
        return try { val n = inp.read(buf); if (n < 0) throw java.io.EOFException("connection closed") else n } catch (e: java.net.SocketTimeoutException) { 0 }
    }
    override fun close() { try { s.close() } catch (e: Exception) {} }
}

/** Modbus RTU master + bus monitor. No Android dependencies. */
object Modbus {

    fun crc(data: ByteArray, len: Int = data.size): Int {
        var crc = 0xFFFF
        for (i in 0 until len) {
            crc = crc xor (data[i].toInt() and 0xFF)
            repeat(8) { crc = if (crc and 1 != 0) (crc ushr 1) xor 0xA001 else crc ushr 1 }
        }
        return crc
    }

    fun withCrc(body: ByteArray): ByteArray {
        val c = crc(body)
        return body + byteArrayOf((c and 0xFF).toByte(), (c ushr 8).toByte())
    }

    fun crcOk(f: ByteArray): Boolean = f.size >= 4 && crc(f, f.size - 2) == ((f[f.size - 2].toInt() and 0xFF) or ((f[f.size - 1].toInt() and 0xFF) shl 8))

    fun readRequest(id: Int, fc: Int, start: Int, count: Int) =
        withCrc(byteArrayOf(id.toByte(), fc.toByte(), (start ushr 8).toByte(), start.toByte(), (count ushr 8).toByte(), count.toByte()))

    sealed class Result(val ms: Long) {
        class Ok(val data: ByteArray, ms: Long, val raw: ByteArray) : Result(ms)
        class Exception(val code: Int, ms: Long) : Result(ms)
        class Timeout(ms: Long) : Result(ms)
        class CrcError(val raw: ByteArray, ms: Long) : Result(ms)
        class Garbled(val raw: ByteArray, ms: Long) : Result(ms)
    }

    /** One silent-gap-delimited frame transaction. [gapMs] = silence that ends a frame. */
    fun transact(link: Link, req: ByteArray, timeoutMs: Int = 400, gapMs: Int = 25): Pair<Result, ByteArray> {
        link.drain()
        val t0 = System.nanoTime()
        link.write(req)
        val buf = ByteArray(512)
        val got = java.io.ByteArrayOutputStream()
        val deadline = t0 / 1_000_000 + timeoutMs
        var firstMs = -1L
        while (true) {
            val now = System.nanoTime() / 1_000_000
            val wait = if (got.size() == 0) (deadline - now).toInt() else gapMs
            if (wait <= 0) break
            val n = link.read(buf, wait)
            if (n <= 0) { if (got.size() > 0) break else continue }
            if (firstMs < 0) firstMs = (System.nanoTime() - t0) / 1_000_000
            got.write(buf, 0, n)
            if (expectedLength(got.toByteArray(), req) == got.size()) break
        }
        val raw = got.toByteArray()
        val ms = if (firstMs >= 0) firstMs else (System.nanoTime() - t0) / 1_000_000
        // some adapters echo our own request (RS485 with echo) – strip it
        val r = if (raw.size > req.size && raw.copyOfRange(0, req.size).contentEquals(req)) raw.copyOfRange(req.size, raw.size) else raw
        return parseResponse(req, r, ms) to r
    }

    private fun expectedLength(r: ByteArray, req: ByteArray): Int {
        if (r.size < 3) return -1
        val fc = r[1].toInt() and 0xFF
        return when {
            fc and 0x80 != 0 -> 5
            fc in 1..4 -> 5 + (r[2].toInt() and 0xFF)
            fc == 0x11 -> 5 + (r[2].toInt() and 0xFF)
            fc == 5 || fc == 6 || fc == 15 || fc == 16 -> 8
            else -> -1
        }.let { if (r.size >= req.size && r.contentEquals(req.copyOf(r.size))) -1 else it }
    }

    fun parseResponse(req: ByteArray, r: ByteArray, ms: Long): Result {
        if (r.isEmpty()) return Result.Timeout(ms)
        if (r.size < 5) return Result.Garbled(r, ms)
        if (!crcOk(r)) return Result.CrcError(r, ms)
        if (r[0] != req[0]) return Result.Garbled(r, ms)
        val fc = r[1].toInt() and 0xFF
        if (fc and 0x80 != 0) return Result.Exception(r[2].toInt() and 0xFF, ms)
        return if (fc in 1..4 || fc == 0x11) Result.Ok(r.copyOfRange(3, 3 + (r[2].toInt() and 0xFF)), ms, r) else Result.Ok(r.copyOfRange(2, r.size - 2), ms, r)
    }

    fun exceptionText(code: Int) = when (code) {
        1 -> "illegal function"; 2 -> "illegal data address (register doesn't exist)"; 3 -> "illegal data value"
        4 -> "device failure"; 5 -> "acknowledge (busy, try later)"; 6 -> "device busy"; 8 -> "memory parity error"
        10 -> "gateway path unavailable"; 11 -> "gateway target did not respond"; else -> "code $code"
    }

    fun describe(r: Result): String = when (r) {
        is Result.Ok -> "OK (${r.ms} ms)"
        is Result.Exception -> "EXCEPTION ${r.code}: ${exceptionText(r.code)} (${r.ms} ms)"
        is Result.Timeout -> "NO REPLY (timeout)"
        is Result.CrcError -> "CRC ERROR – noise, wrong baud/parity, or two devices answering: ${hex(r.raw)}"
        is Result.Garbled -> "GARBLED reply: ${hex(r.raw)}"
    }

    /** Something real answered at this ID (gateway "no target" exceptions 10/11 don't count). */
    fun present(r: Result) = when (r) {
        is Result.Ok -> true
        is Result.Exception -> r.code !in 10..11
        is Result.CrcError, is Result.Garbled -> true   // something is there but the line is bad
        is Result.Timeout -> false
    }

    /** Polls each ID with a 1-register read (FC03, falling back to FC04). */
    fun scan(link: Link, ids: IntRange, timeoutMs: Int, stop: () -> Boolean, each: (Int, Result?) -> Unit): List<Int> {
        val found = ArrayList<Int>()
        for (id in ids) {
            if (stop()) break
            var (r, _) = transact(link, readRequest(id, 3, 0, 1), timeoutMs)
            if (r is Result.Exception && r.code == 1) r = transact(link, readRequest(id, 4, 0, 1), timeoutMs).first
            if (present(r)) { found += id; each(id, r) } else each(id, null)
        }
        return found
    }

    data class LineSetting(val baud: Int, val parity: Char, val stop: Int) {
        override fun toString() = "$baud ${if (parity == 'N') "8N$stop" else "8${parity}1"}"
    }

    val BAUDS = listOf(9600, 19200, 4800, 2400, 38400, 57600, 115200, 1200)

    /** Tries common line settings × IDs until a clean (CRC-valid) reply comes back. */
    fun autoDetect(link: Link, ids: IntRange, stop: () -> Boolean, log: (String) -> Unit): Pair<LineSetting, Int>? {
        val settings = BAUDS.flatMap { b -> listOf(LineSetting(b, 'N', 1), LineSetting(b, 'E', 1), LineSetting(b, 'N', 2)) }
        for (ls in settings) {
            if (stop()) return null
            link.configure(ls.baud, ls.parity, ls.stop)
            var noise = 0
            for (id in ids) {
                if (stop()) return null
                val r = transact(link, readRequest(id, 3, 0, 1), if (ls.baud < 4800) 500 else 250).first
                when {
                    r is Result.Ok || (r is Result.Exception && r.code !in 10..11) -> { log("✔ $ls  ID $id answered: ${describe(r)}"); return ls to id }
                    r is Result.CrcError || r is Result.Garbled -> noise++
                }
            }
            log("  $ls … ${if (noise > 0) "garbage x$noise (close – wrong baud/parity?)" else "silent"}")
        }
        return null
    }

    // ------------------------------------------------------------ value formats

    enum class Type(val regs: Int, val label: String) {
        U16(1, "uint16"), S16(1, "int16"), U32(2, "uint32"), S32(2, "int32"),
        F32(2, "float32 ABCD"), F32_CDAB(2, "float32 CDAB"), HEX(1, "hex")
    }

    fun regs(data: ByteArray): IntArray = IntArray(data.size / 2) { ((data[2 * it].toInt() and 0xFF) shl 8) or (data[2 * it + 1].toInt() and 0xFF) }

    fun value(regs: IntArray, at: Int, t: Type): Double? {
        if (at + t.regs > regs.size) return null
        val a = regs[at]; val b = if (t.regs > 1) regs[at + 1] else 0
        return when (t) {
            Type.U16, Type.HEX -> a.toDouble()
            Type.S16 -> a.toShort().toDouble()
            Type.U32 -> ((a.toLong() shl 16) or b.toLong()).toDouble()
            Type.S32 -> ((a shl 16) or b).toDouble()
            Type.F32 -> java.lang.Float.intBitsToFloat((a shl 16) or b).toDouble()
            Type.F32_CDAB -> java.lang.Float.intBitsToFloat((b shl 16) or a).toDouble()
        }
    }

    /** All common interpretations of a register block – helps when the register map is unknown. */
    fun interpretations(regs: IntArray): String = buildString {
        regs.forEachIndexed { i, r ->
            append(String.format(Locale.US, "  [%d] 0x%04X  u16=%d  s16=%d", i, r, r, r.toShort().toInt()))
            if (i + 1 < regs.size) {
                val f = value(regs, i, Type.F32)!!; val f2 = value(regs, i, Type.F32_CDAB)!!
                append(String.format(Locale.US, "  f32(ABCD)=%s  f32(CDAB)=%s  u32=%d", num(f), num(f2), value(regs, i, Type.U32)!!.toLong()))
            }
            append("\r\n")
        }
    }

    fun num(v: Double): String = when {
        v.isNaN() || v.isInfinite() -> "–"
        kotlin.math.abs(v) >= 1e7 || (v != 0.0 && kotlin.math.abs(v) < 1e-4) -> String.format(Locale.US, "%.3e", v)
        else -> String.format(Locale.US, "%.4f", v).trimEnd('0').trimEnd('.')
    }

    fun hex(b: ByteArray, max: Int = 64) = b.take(max).joinToString(" ") { String.format("%02X", it.toInt() and 0xFF) } + if (b.size > max) " …" else ""

    // ------------------------------------------------------------ bus monitor (sniffer)

    /**
     * Decodes frames seen on the bus (request or response). Returns a one-line description.
     * [lastReq] is the previous request frame, to pair responses with requests.
     */
    fun decodeFrame(f: ByteArray, lastReq: ByteArray?): String {
        if (f.size < 4 || !crcOk(f) && (f.size > 8 || (f[1].toInt() and 0x7F) !in 1..16)) return "⚠ BAD FRAME / NOISE (${f.size} bytes): ${hex(f, 24)}  – wrong baud/parity, A/B noise, missing termination or 2 devices talking"
        val ok = crcOk(f)
        val id = f[0].toInt() and 0xFF
        val fc = f[1].toInt() and 0xFF
        val tag = if (ok) "" else "  ⚠ CRC ERROR"
        if (fc and 0x80 != 0) return "ID $id  ← EXCEPTION fc ${fc and 0x7F}: ${exceptionText(f[2].toInt() and 0xFF)}$tag"
        val isReqShape = f.size == 8 && fc in 1..6
        val looksResponse = fc in 1..4 && f.size == 5 + (f[2].toInt() and 0xFF)
        return when {
            looksResponse && (lastReq == null || lastReq[0] == f[0]) -> {
                val n = f[2].toInt() and 0xFF
                val data = f.copyOfRange(3, 3 + n)
                "ID $id  ← reply fc $fc, $n bytes: ${regs(data).joinToString(" ") { it.toString() }}$tag"
            }
            isReqShape -> {
                val start = ((f[2].toInt() and 0xFF) shl 8) or (f[3].toInt() and 0xFF)
                val cnt = ((f[4].toInt() and 0xFF) shl 8) or (f[5].toInt() and 0xFF)
                when (fc) {
                    5, 6 -> "ID $id  → write fc $fc reg $start = $cnt$tag"
                    else -> "ID $id  → read ${fcName(fc)} reg $start ×$cnt$tag"
                }
            }
            fc == 16 && f.size == 8 -> "ID $id  ← write multiple OK$tag"
            fc == 16 -> "ID $id  → write multiple reg ${((f[2].toInt() and 0xFF) shl 8) or (f[3].toInt() and 0xFF)}$tag"
            else -> "ID $id  fc $fc  ${hex(f)}$tag"
        }
    }

    /**
     * Splits raw bus bytes into Modbus frames using structure + CRC (works even when the
     * request and the reply arrive glued together in one USB packet). Bytes that don't form a
     * valid frame are returned as noise. Returns frames and the number of bytes consumed;
     * a possibly-incomplete tail is left for the next call unless [flush].
     */
    fun splitFrames(d: ByteArray, flush: Boolean): Pair<List<ByteArray>, Int> {
        val frames = ArrayList<ByteArray>()
        var i = 0
        var junkStart = -1
        fun endJunk(at: Int) { if (junkStart >= 0) { frames += d.copyOfRange(junkStart, at); junkStart = -1 } }
        while (i < d.size) {
            if (d.size - i < 4) { if (flush) { if (junkStart < 0) junkStart = i; i = d.size }; break }
            val fc = d[i + 1].toInt() and 0xFF
            val cands = ArrayList<Int>()
            if (fc and 0x80 != 0) cands += 5
            when (fc) {
                1, 2, 3, 4 -> { cands += 5 + (d[i + 2].toInt() and 0xFF); cands += 8 }
                5, 6 -> cands += 8
                15, 16 -> { cands += 8; if (d.size - i > 6) cands += 9 + (d[i + 6].toInt() and 0xFF) }
                0x11 -> { cands += 4; cands += 5 + (d[i + 2].toInt() and 0xFF) }
            }
            var taken = false
            var needMore = false
            for (len in cands) {
                if (i + len > d.size) { needMore = true; continue }
                val f = d.copyOfRange(i, i + len)
                if (crcOk(f)) { endJunk(i); frames += f; i += len; taken = true; break }
            }
            if (taken) continue
            if (needMore && !flush && junkStart < 0) break
            if (junkStart < 0) junkStart = i
            i++
        }
        if (flush || i >= d.size) endJunk(i) else if (junkStart >= 0) i = junkStart
        return frames to i
    }

    fun fcName(fc: Int) = when (fc) { 1 -> "coils"; 2 -> "inputs"; 3 -> "holding"; 4 -> "input-reg"; else -> "fc$fc" }

    fun isRequest(f: ByteArray) = f.size == 8 && (f[1].toInt() and 0xFF) in 1..6 && crcOk(f)
}
