package com.claude.usbcdetector

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.Inflater

/**
 * VNC (RFB 3.3 / 3.7 / 3.8) viewer engine with no Android dependencies.
 * Security: None, VNC password. Encodings: ZRLE, CopyRect, Raw, DesktopSize.
 * The framebuffer is an IntArray of opaque ARGB pixels, ready for Bitmap.setPixels.
 */
class RfbClient(
    input: InputStream,
    output: OutputStream,
    private val closer: Closeable?,
    private val listener: Listener
) {
    interface Listener {
        fun onConnected(name: String, width: Int, height: Int)
        fun onResize(width: Int, height: Int)
        fun onUpdate(x: Int, y: Int, w: Int, h: Int)
        fun onFrameDone() {}
        fun onBell() {}
        fun onClipboard(text: String) {}
        fun onDisconnected(error: String?)
    }

    private val inp = DataInputStream(BufferedInputStream(input, 65536))
    private val out = DataOutputStream(BufferedOutputStream(output, 8192))
    private val inflater = Inflater()

    @Volatile var width = 0; private set
    @Volatile var height = 0; private set
    @Volatile var pixels = IntArray(0); private set
    @Volatile var desktopName = ""; private set
    @Volatile var running = false; private set
    @Volatile var bytesReceived = 0L; private set

    private val writeLock = Any()

    /** Handshake (blocking). [password] is used when the server asks for VNC authentication. */
    fun handshake(password: String?) {
        val ver = String(readN(12), Charsets.US_ASCII)
        if (!ver.startsWith("RFB ")) throw IllegalStateException("Not a VNC server (got \"${ver.trim()}\")")
        val major = ver.substring(4, 7).toIntOrNull() ?: 3
        val minor = ver.substring(8, 11).toIntOrNull() ?: 3
        val useMinor = if (major > 3) 8 else when { minor >= 8 -> 8; minor == 7 -> 7; else -> 3 }
        out.write("RFB 003.00$useMinor\n".toByteArray(Charsets.US_ASCII)); out.flush()

        val secType: Int
        if (useMinor == 3) {
            secType = inp.readInt()
            if (secType == 0) throw IllegalStateException("Server refused: ${readReason()}")
        } else {
            val n = inp.readUnsignedByte()
            if (n == 0) throw IllegalStateException("Server refused: ${readReason()}")
            val types = IntArray(n) { inp.readUnsignedByte() }
            secType = when {
                2 in types && !password.isNullOrEmpty() -> 2
                1 in types -> 1
                2 in types -> 2
                else -> throw IllegalStateException(
                    "Server needs an unsupported login type (${types.joinToString()}). " +
                        "Set the VNC server to use a plain VNC password."
                )
            }
            out.writeByte(secType); out.flush()
        }
        if (secType == 2) {
            if (password.isNullOrEmpty()) throw IllegalStateException("This VNC server needs a password")
            val challenge = readN(16)
            out.write(VncDes.encryptChallenge(password, challenge)); out.flush()
        }
        if (secType == 2 || useMinor == 8) {
            val result = inp.readInt()
            if (result != 0) {
                val reason = if (useMinor == 8) readReason() else ""
                throw IllegalStateException(if (secType == 2) "Wrong VNC password${if (reason.isNotEmpty()) " ($reason)" else ""}" else "Login failed $reason")
            }
        }

        out.writeByte(1) // shared session: don't kick other viewers
        out.flush()

        width = inp.readUnsignedShort()
        height = inp.readUnsignedShort()
        readN(16) // server pixel format – we set our own
        val nameLen = inp.readInt()
        desktopName = String(readN(nameLen), Charsets.UTF_8)
        pixels = IntArray(width * height)

        // 32-bit little-endian true colour: bytes B,G,R,X
        synchronized(writeLock) {
            out.writeByte(0); out.write(ByteArray(3))
            out.writeByte(32); out.writeByte(24); out.writeByte(0); out.writeByte(1)
            out.writeShort(255); out.writeShort(255); out.writeShort(255)
            out.writeByte(16); out.writeByte(8); out.writeByte(0)
            out.write(ByteArray(3))
            val encodings = intArrayOf(16, 1, 0, -223)
            out.writeByte(2); out.writeByte(0); out.writeShort(encodings.size)
            encodings.forEach { out.writeInt(it) }
            out.flush()
        }
        listener.onConnected(desktopName, width, height)
        requestUpdate(false)
    }

    /** Reads server messages until disconnected. Run on a background thread. */
    fun run() {
        running = true
        var error: String? = null
        try {
            while (running) {
                when (val type = inp.readUnsignedByte()) {
                    0 -> { readUpdate(); listener.onFrameDone(); requestUpdate(true) }
                    1 -> { inp.readUnsignedByte(); inp.readUnsignedShort(); val n = inp.readUnsignedShort(); readN(n * 6) }
                    2 -> listener.onBell()
                    3 -> { readN(3); val len = inp.readInt(); listener.onClipboard(String(readN(len), Charsets.ISO_8859_1)) }
                    else -> throw IllegalStateException("Unknown VNC message $type")
                }
            }
        } catch (e: Exception) {
            if (running) error = e.message ?: e.javaClass.simpleName
        } finally {
            running = false
            close()
            listener.onDisconnected(error)
        }
    }

    fun close() {
        running = false
        try { closer?.close() } catch (e: Exception) {}
    }

    // ------------------------------------------------------------ input

    fun pointer(x: Int, y: Int, buttons: Int) = send {
        it.writeByte(5); it.writeByte(buttons)
        it.writeShort(x.coerceIn(0, maxOf(0, width - 1))); it.writeShort(y.coerceIn(0, maxOf(0, height - 1)))
    }

    fun key(keysym: Int, down: Boolean) = send {
        it.writeByte(4); it.writeByte(if (down) 1 else 0); it.writeShort(0); it.writeInt(keysym)
    }

    fun tapKey(keysym: Int) { key(keysym, true); key(keysym, false) }

    fun clipboard(text: String) = send {
        val b = text.toByteArray(Charsets.ISO_8859_1)
        it.writeByte(6); it.write(ByteArray(3)); it.writeInt(b.size); it.write(b)
    }

    fun requestUpdate(incremental: Boolean) = send {
        it.writeByte(3); it.writeByte(if (incremental) 1 else 0)
        it.writeShort(0); it.writeShort(0); it.writeShort(width); it.writeShort(height)
    }

    private fun send(block: (DataOutputStream) -> Unit) {
        try {
            synchronized(writeLock) { block(out); out.flush() }
        } catch (e: Exception) { /* reader thread reports the disconnect */ }
    }

    // ------------------------------------------------------------ updates

    private fun readUpdate() {
        inp.readUnsignedByte()
        val rects = inp.readUnsignedShort()
        for (i in 0 until rects) {
            val x = inp.readUnsignedShort(); val y = inp.readUnsignedShort()
            val w = inp.readUnsignedShort(); val h = inp.readUnsignedShort()
            when (val enc = inp.readInt()) {
                0 -> raw(x, y, w, h)
                1 -> copyRect(x, y, w, h)
                16 -> zrle(x, y, w, h)
                -223 -> resize(w, h)
                else -> throw IllegalStateException("Server sent unsupported encoding $enc")
            }
            if (w > 0 && h > 0) listener.onUpdate(x, y, w, h)
        }
    }

    private fun resize(w: Int, h: Int) {
        width = w; height = h
        pixels = IntArray(w * h)
        listener.onResize(w, h)
    }

    private fun raw(x: Int, y: Int, w: Int, h: Int) {
        val row = ByteArray(w * 4)
        val px = pixels; val fw = width
        for (j in 0 until h) {
            inp.readFully(row)
            var o = (y + j) * fw + x
            var k = 0
            for (i in 0 until w) {
                px[o++] = -0x1000000 or ((row[k + 2].toInt() and 0xFF) shl 16) or ((row[k + 1].toInt() and 0xFF) shl 8) or (row[k].toInt() and 0xFF)
                k += 4
            }
        }
        bytesReceived += w.toLong() * h * 4
    }

    private fun copyRect(x: Int, y: Int, w: Int, h: Int) {
        val sx = inp.readUnsignedShort(); val sy = inp.readUnsignedShort()
        val px = pixels; val fw = width
        val tmp = IntArray(w * h)
        for (j in 0 until h) System.arraycopy(px, (sy + j) * fw + sx, tmp, j * w, w)
        for (j in 0 until h) System.arraycopy(tmp, j * w, px, (y + j) * fw + x, w)
    }

    private var zbuf = ByteArray(1 shl 16)
    private var zin = ByteArray(0)

    private fun zrle(x: Int, y: Int, w: Int, h: Int) {
        val len = inp.readInt()
        if (zin.size < len) zin = ByteArray(len)
        inp.readFully(zin, 0, len)
        bytesReceived += len
        inflater.setInput(zin, 0, len)
        val outStream = ByteArrayOutputStream(maxOf(1024, w * h * 2))
        while (true) {
            val n = inflater.inflate(zbuf)
            if (n > 0) outStream.write(zbuf, 0, n)
            if (n == 0 && (inflater.needsInput() || inflater.finished())) break
        }
        val d = outStream.toByteArray()
        var p = 0
        val px = pixels; val fw = width
        val palette = IntArray(128)

        fun cpixel(): Int {
            val v = -0x1000000 or ((d[p + 2].toInt() and 0xFF) shl 16) or ((d[p + 1].toInt() and 0xFF) shl 8) or (d[p].toInt() and 0xFF)
            p += 3
            return v
        }

        var ty = y
        while (ty < y + h) {
            val th = minOf(64, y + h - ty)
            var tx = x
            while (tx < x + w) {
                val tw = minOf(64, x + w - tx)
                val sub = d[p++].toInt() and 0xFF
                when {
                    sub == 0 -> for (j in 0 until th) { var o = (ty + j) * fw + tx; repeat(tw) { px[o++] = cpixel() } }
                    sub == 1 -> { val c = cpixel(); for (j in 0 until th) java.util.Arrays.fill(px, (ty + j) * fw + tx, (ty + j) * fw + tx + tw, c) }
                    sub in 2..16 -> {
                        for (k in 0 until sub) palette[k] = cpixel()
                        val bits = when { sub == 2 -> 1; sub <= 4 -> 2; else -> 4 }
                        val mask = (1 shl bits) - 1
                        for (j in 0 until th) {
                            var o = (ty + j) * fw + tx
                            var byte = 0; var left = 0
                            repeat(tw) {
                                if (left == 0) { byte = d[p++].toInt() and 0xFF; left = 8 }
                                left -= bits
                                px[o++] = palette[(byte shr left) and mask]
                            }
                        }
                    }
                    sub == 128 -> {
                        var i = 0; val total = tw * th
                        while (i < total) {
                            val c = cpixel()
                            var run = 1
                            while (true) { val b = d[p++].toInt() and 0xFF; run += b; if (b != 255) break }
                            repeat(run) { if (i < total) { px[(ty + i / tw) * fw + tx + i % tw] = c; i++ } }
                        }
                    }
                    sub >= 130 -> {
                        val n = sub - 128
                        for (k in 0 until n) palette[k] = cpixel()
                        var i = 0; val total = tw * th
                        while (i < total) {
                            var idx = d[p++].toInt() and 0xFF
                            var run = 1
                            if (idx and 128 != 0) {
                                idx = idx and 127
                                while (true) { val b = d[p++].toInt() and 0xFF; run += b; if (b != 255) break }
                            }
                            val c = palette[idx]
                            repeat(run) { if (i < total) { px[(ty + i / tw) * fw + tx + i % tw] = c; i++ } }
                        }
                    }
                    else -> throw IllegalStateException("Bad ZRLE tile type $sub")
                }
                tx += 64
            }
            ty += 64
        }
    }

    private fun readN(n: Int): ByteArray = ByteArray(n).also { inp.readFully(it) }

    private fun readReason(): String = try { String(readN(inp.readInt()), Charsets.UTF_8) } catch (e: Exception) { "" }

    companion object {
        // X11 keysyms for keys that are not plain characters
        const val XK_BACKSPACE = 0xff08
        const val XK_TAB = 0xff09
        const val XK_RETURN = 0xff0d
        const val XK_ESCAPE = 0xff1b
        const val XK_HOME = 0xff50
        const val XK_LEFT = 0xff51
        const val XK_UP = 0xff52
        const val XK_RIGHT = 0xff53
        const val XK_DOWN = 0xff54
        const val XK_PAGE_UP = 0xff55
        const val XK_PAGE_DOWN = 0xff56
        const val XK_END = 0xff57
        const val XK_INSERT = 0xff63
        const val XK_F1 = 0xffbe
        const val XK_SHIFT_L = 0xffe1
        const val XK_CONTROL_L = 0xffe3
        const val XK_ALT_L = 0xffe9
        const val XK_SUPER_L = 0xffeb
        const val XK_DELETE = 0xffff

        /** Keysym for a typed character. */
        fun keysymFor(ch: Int): Int = when {
            ch == '\n'.code || ch == '\r'.code -> XK_RETURN
            ch == '\t'.code -> XK_TAB
            ch == 8 -> XK_BACKSPACE
            ch in 0x20..0x7e || ch in 0xa0..0xff -> ch
            else -> 0x01000000 or ch
        }
    }
}

/** DES for the VNC password challenge (bit-reversed key bytes), small and dependency-free. */
object VncDes {
    fun encryptChallenge(password: String, challenge: ByteArray): ByteArray {
        val key = ByteArray(8)
        val pw = password.toByteArray(Charsets.ISO_8859_1)
        for (i in 0 until 8) {
            val b = if (i < pw.size) pw[i].toInt() and 0xFF else 0
            key[i] = Integer.reverse(b).ushr(24).toByte() // reverse bit order in the byte
        }
        val sub = subkeys(key)
        return crypt(challenge.copyOfRange(0, 8), sub) + crypt(challenge.copyOfRange(8, 16), sub)
    }

    private val PC1 = intArrayOf(57, 49, 41, 33, 25, 17, 9, 1, 58, 50, 42, 34, 26, 18, 10, 2, 59, 51, 43, 35, 27, 19, 11, 3, 60, 52, 44, 36,
        63, 55, 47, 39, 31, 23, 15, 7, 62, 54, 46, 38, 30, 22, 14, 6, 61, 53, 45, 37, 29, 21, 13, 5, 28, 20, 12, 4)
    private val PC2 = intArrayOf(14, 17, 11, 24, 1, 5, 3, 28, 15, 6, 21, 10, 23, 19, 12, 4, 26, 8, 16, 7, 27, 20, 13, 2,
        41, 52, 31, 37, 47, 55, 30, 40, 51, 45, 33, 48, 44, 49, 39, 56, 34, 53, 46, 42, 50, 36, 29, 32)
    private val SHIFTS = intArrayOf(1, 1, 2, 2, 2, 2, 2, 2, 1, 2, 2, 2, 2, 2, 2, 1)
    private val IP = intArrayOf(58, 50, 42, 34, 26, 18, 10, 2, 60, 52, 44, 36, 28, 20, 12, 4, 62, 54, 46, 38, 30, 22, 14, 6, 64, 56, 48, 40, 32, 24, 16, 8,
        57, 49, 41, 33, 25, 17, 9, 1, 59, 51, 43, 35, 27, 19, 11, 3, 61, 53, 45, 37, 29, 21, 13, 5, 63, 55, 47, 39, 31, 23, 15, 7)
    private val FP = intArrayOf(40, 8, 48, 16, 56, 24, 64, 32, 39, 7, 47, 15, 55, 23, 63, 31, 38, 6, 46, 14, 54, 22, 62, 30, 37, 5, 45, 13, 53, 21, 61, 29,
        36, 4, 44, 12, 52, 20, 60, 28, 35, 3, 43, 11, 51, 19, 59, 27, 34, 2, 42, 10, 50, 18, 58, 26, 33, 1, 41, 9, 49, 17, 57, 25)
    private val E = intArrayOf(32, 1, 2, 3, 4, 5, 4, 5, 6, 7, 8, 9, 8, 9, 10, 11, 12, 13, 12, 13, 14, 15, 16, 17,
        16, 17, 18, 19, 20, 21, 20, 21, 22, 23, 24, 25, 24, 25, 26, 27, 28, 29, 28, 29, 30, 31, 32, 1)
    private val P = intArrayOf(16, 7, 20, 21, 29, 12, 28, 17, 1, 15, 23, 26, 5, 18, 31, 10, 2, 8, 24, 14, 32, 27, 3, 9, 19, 13, 30, 6, 22, 11, 4, 25)
    private val S = arrayOf(
        intArrayOf(14, 4, 13, 1, 2, 15, 11, 8, 3, 10, 6, 12, 5, 9, 0, 7, 0, 15, 7, 4, 14, 2, 13, 1, 10, 6, 12, 11, 9, 5, 3, 8, 4, 1, 14, 8, 13, 6, 2, 11, 15, 12, 9, 7, 3, 10, 5, 0, 15, 12, 8, 2, 4, 9, 1, 7, 5, 11, 3, 14, 10, 0, 6, 13),
        intArrayOf(15, 1, 8, 14, 6, 11, 3, 4, 9, 7, 2, 13, 12, 0, 5, 10, 3, 13, 4, 7, 15, 2, 8, 14, 12, 0, 1, 10, 6, 9, 11, 5, 0, 14, 7, 11, 10, 4, 13, 1, 5, 8, 12, 6, 9, 3, 2, 15, 13, 8, 10, 1, 3, 15, 4, 2, 11, 6, 7, 12, 0, 5, 14, 9),
        intArrayOf(10, 0, 9, 14, 6, 3, 15, 5, 1, 13, 12, 7, 11, 4, 2, 8, 13, 7, 0, 9, 3, 4, 6, 10, 2, 8, 5, 14, 12, 11, 15, 1, 13, 6, 4, 9, 8, 15, 3, 0, 11, 1, 2, 12, 5, 10, 14, 7, 1, 10, 13, 0, 6, 9, 8, 7, 4, 15, 14, 3, 11, 5, 2, 12),
        intArrayOf(7, 13, 14, 3, 0, 6, 9, 10, 1, 2, 8, 5, 11, 12, 4, 15, 13, 8, 11, 5, 6, 15, 0, 3, 4, 7, 2, 12, 1, 10, 14, 9, 10, 6, 9, 0, 12, 11, 7, 13, 15, 1, 3, 14, 5, 2, 8, 4, 3, 15, 0, 6, 10, 1, 13, 8, 9, 4, 5, 11, 12, 7, 2, 14),
        intArrayOf(2, 12, 4, 1, 7, 10, 11, 6, 8, 5, 3, 15, 13, 0, 14, 9, 14, 11, 2, 12, 4, 7, 13, 1, 5, 0, 15, 10, 3, 9, 8, 6, 4, 2, 1, 11, 10, 13, 7, 8, 15, 9, 12, 5, 6, 3, 0, 14, 11, 8, 12, 7, 1, 14, 2, 13, 6, 15, 0, 9, 10, 4, 5, 3),
        intArrayOf(12, 1, 10, 15, 9, 2, 6, 8, 0, 13, 3, 4, 14, 7, 5, 11, 10, 15, 4, 2, 7, 12, 9, 5, 6, 1, 13, 14, 0, 11, 3, 8, 9, 14, 15, 5, 2, 8, 12, 3, 7, 0, 4, 10, 1, 13, 11, 6, 4, 3, 2, 12, 9, 5, 15, 10, 11, 14, 1, 7, 6, 0, 8, 13),
        intArrayOf(4, 11, 2, 14, 15, 0, 8, 13, 3, 12, 9, 7, 5, 10, 6, 1, 13, 0, 11, 7, 4, 9, 1, 10, 14, 3, 5, 12, 2, 15, 8, 6, 1, 4, 11, 13, 12, 3, 7, 14, 10, 15, 6, 8, 0, 5, 9, 2, 6, 11, 13, 8, 1, 4, 10, 7, 9, 5, 0, 15, 14, 2, 3, 12),
        intArrayOf(13, 2, 8, 4, 6, 15, 11, 1, 10, 9, 3, 14, 5, 0, 12, 7, 1, 15, 13, 8, 10, 3, 7, 4, 12, 5, 6, 11, 0, 14, 9, 2, 7, 11, 4, 1, 9, 12, 14, 2, 0, 6, 10, 13, 15, 3, 5, 8, 2, 1, 14, 7, 4, 10, 8, 13, 15, 12, 9, 0, 3, 5, 6, 11)
    )

    private fun bit(src: Long, pos: Int, width: Int): Long = (src ushr (width - pos)) and 1L

    private fun permute(src: Long, table: IntArray, width: Int): Long {
        var r = 0L
        for (p in table) r = (r shl 1) or bit(src, p, width)
        return r
    }

    private fun subkeys(key: ByteArray): LongArray {
        var k = 0L
        for (b in key) k = (k shl 8) or (b.toLong() and 0xFF)
        val cd = permute(k, PC1, 64)
        var c = (cd ushr 28) and 0xFFFFFFF
        var d = cd and 0xFFFFFFF
        return LongArray(16) { i ->
            repeat(SHIFTS[i]) {
                c = ((c shl 1) or (c ushr 27)) and 0xFFFFFFF
                d = ((d shl 1) or (d ushr 27)) and 0xFFFFFFF
            }
            permute((c shl 28) or d, PC2, 56)
        }
    }

    private fun f(r: Long, k: Long): Long {
        val x = permute(r, E, 32) xor k
        var out = 0L
        for (i in 0 until 8) {
            val six = ((x ushr (42 - 6 * i)) and 0x3F).toInt()
            val row = ((six and 0x20) ushr 4) or (six and 1)
            val col = (six ushr 1) and 0xF
            out = (out shl 4) or S[i][row * 16 + col].toLong()
        }
        return permute(out, P, 32)
    }

    private fun crypt(block: ByteArray, sub: LongArray): ByteArray {
        var v = 0L
        for (b in block) v = (v shl 8) or (b.toLong() and 0xFF)
        v = permute(v, IP, 64)
        var l = (v ushr 32) and 0xFFFFFFFFL
        var r = v and 0xFFFFFFFFL
        for (i in 0 until 16) {
            val t = r
            r = l xor f(r, sub[i])
            l = t
        }
        val out = permute((r shl 32) or l, FP, 64)
        return ByteArray(8) { i -> (out ushr (56 - 8 * i)).toByte() }
    }
}
