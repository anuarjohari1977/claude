package com.claude.usbcdetector

import com.jcraft.jsch.Channel
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

/**
 * SSH tunnel (no Android dependencies, so it can be tested on a desktop JVM).
 *  - local port forwards  (-L)  127.0.0.1:lport -> host:port via the SSH server
 *  - SOCKS5 proxy         (-D)  for any app that supports SOCKS
 *  - HTTP proxy                 for the built-in browser (CONNECT + plain HTTP)
 *  - openStream(host, port)     for the VNC viewer
 */
class SshTunnel(private val knownHosts: File, private val log: (String) -> Unit) {

    data class Config(
        val host: String,
        val port: Int = 22,
        val user: String,
        val password: String? = null,
        val privateKey: String? = null,
        val passphrase: String? = null
    )

    data class Forward(val localPort: Int, val remoteHost: String, val remotePort: Int)

    data class Conn(
        val id: Long,
        val started: Long,
        val via: String,           // SOCKS, HTTP, VNC, L:8080 …
        val target: String,        // host:port
        val up: AtomicLong = AtomicLong(),
        val down: AtomicLong = AtomicLong(),
        @Volatile var ended: Long = 0,
        @Volatile var error: String? = null
    )

    @Volatile private var session: Session? = null
    @Volatile var config: Config? = null
        private set
    @Volatile var hostKeyFingerprint: String? = null
        private set
    val forwards = CopyOnWriteArrayList<Forward>()
    val connections = CopyOnWriteArrayList<Conn>()
    private val ids = AtomicLong()
    private var socksServer: ServerSocket? = null
    private var httpServer: ServerSocket? = null
    var socksPort = 0
        private set
    var httpPort = 0
        private set

    val isConnected: Boolean get() = session?.isConnected == true

    /** Connects (blocking). Throws with a readable message on failure. */
    fun connect(cfg: Config) {
        disconnect()
        val jsch = JSch()
        knownHosts.parentFile?.mkdirs()
        if (!knownHosts.exists()) knownHosts.writeText("")
        jsch.setKnownHosts(knownHosts.absolutePath)
        if (!cfg.privateKey.isNullOrBlank()) {
            jsch.addIdentity(
                "key", cfg.privateKey.trim().toByteArray(), null,
                cfg.passphrase?.takeIf { it.isNotEmpty() }?.toByteArray()
            )
        }
        val s = jsch.getSession(cfg.user, cfg.host, cfg.port)
        if (!cfg.password.isNullOrEmpty()) s.setPassword(cfg.password)
        // Trust on first use: new host keys are saved; a changed key is refused.
        s.setConfig("StrictHostKeyChecking", "accept-new")
        s.setConfig("PreferredAuthentications", "publickey,keyboard-interactive,password")
        s.setUserInfo(object : com.jcraft.jsch.UserInfo, com.jcraft.jsch.UIKeyboardInteractive {
            override fun getPassphrase(): String? = cfg.passphrase
            override fun getPassword(): String? = cfg.password
            override fun promptPassword(message: String?) = !cfg.password.isNullOrEmpty()
            override fun promptPassphrase(message: String?) = !cfg.passphrase.isNullOrEmpty()
            override fun promptYesNo(message: String?) = true
            override fun showMessage(message: String?) { if (message != null) log(message) }
            override fun promptKeyboardInteractive(
                destination: String?, name: String?, instruction: String?, prompt: Array<out String>?, echo: BooleanArray?
            ): Array<String>? = if (cfg.password.isNullOrEmpty()) null else Array(prompt?.size ?: 0) { cfg.password }
        })
        s.serverAliveInterval = 15_000
        s.serverAliveCountMax = 3
        log("Connecting to ${cfg.user}@${cfg.host}:${cfg.port} …")
        try {
            s.connect(15_000)
        } catch (e: Exception) {
            throw IllegalStateException(friendly(e), e)
        }
        session = s
        config = cfg
        hostKeyFingerprint = try { s.hostKey?.getFingerPrint(jsch) } catch (e: Exception) { null }
        log("Connected. Server: ${s.serverVersion}")
        hostKeyFingerprint?.let { log("Host key ${s.hostKey.type}: $it") }
        for (f in forwards) applyForward(s, f)
    }

    fun disconnect() {
        stopProxies()
        val s = session
        session = null
        if (s != null) {
            try { s.disconnect() } catch (e: Exception) {}
            log("Disconnected.")
        }
    }

    // ------------------------------------------------------------ local forwards (-L)

    fun addForward(f: Forward) {
        forwards.removeAll { it.localPort == f.localPort }
        forwards += f
        session?.takeIf { it.isConnected }?.let { applyForward(it, f) }
    }

    fun removeForward(localPort: Int) {
        forwards.removeAll { it.localPort == localPort }
        try { session?.delPortForwardingL("127.0.0.1", localPort) } catch (e: Exception) {}
    }

    private fun applyForward(s: Session, f: Forward) {
        try {
            s.setPortForwardingL("127.0.0.1", f.localPort, f.remoteHost, f.remotePort)
            log("Forward 127.0.0.1:${f.localPort} → ${f.remoteHost}:${f.remotePort}")
        } catch (e: Exception) {
            log("Forward ${f.localPort} failed: ${friendly(e)}")
        }
    }

    // ------------------------------------------------------------ streams through the tunnel

    class TunnelStream(val input: InputStream, val output: OutputStream, private val channel: Channel) : Closeable {
        override fun close() { try { channel.disconnect() } catch (e: Exception) {} }
    }

    /** Opens a TCP stream to host:port from the SSH server's side (direct-tcpip). */
    fun openStream(host: String, port: Int): TunnelStream {
        val s = session?.takeIf { it.isConnected } ?: throw IllegalStateException("SSH tunnel is not connected")
        val ch = s.getStreamForwarder(host, port)
        val input = ch.inputStream
        val output = ch.outputStream
        ch.connect(10_000)
        return TunnelStream(input, output, ch)
    }

    /** Runs one command on the SSH server and returns "exit code N" + its output (for Maya). */
    fun exec(command: String, timeoutSec: Int): String {
        val s = session?.takeIf { it.isConnected } ?: return "SSH tunnel is not connected – connect in the TUNNEL tab first."
        val ch = s.openChannel("exec") as com.jcraft.jsch.ChannelExec
        ch.setCommand(command)
        ch.setPty(false)
        val out = java.io.ByteArrayOutputStream()
        ch.setErrStream(out, true)
        val input = ch.inputStream
        ch.connect(10_000)
        val buf = ByteArray(8192)
        val deadline = System.currentTimeMillis() + timeoutSec * 1000L
        while (true) {
            while (input.available() > 0) { val n = input.read(buf); if (n < 0) break; out.write(buf, 0, n) }
            if (ch.isClosed) { while (input.available() > 0) { val n = input.read(buf); if (n < 0) break; out.write(buf, 0, n) }; break }
            if (System.currentTimeMillis() > deadline) break
            Thread.sleep(150)
        }
        val code = if (ch.isClosed) ch.exitStatus.toString() else "still running after ${timeoutSec}s"
        ch.disconnect()
        return "exit code $code\n" + String(out.toByteArray(), Charsets.UTF_8)
    }

    /** Interactive shell on the SSH server, for the terminal. Caller connects it after taking the streams. */
    fun openShell(cols: Int, rows: Int): com.jcraft.jsch.ChannelShell {
        val s = session?.takeIf { it.isConnected } ?: throw IllegalStateException("SSH tunnel is not connected")
        val ch = s.openChannel("shell") as com.jcraft.jsch.ChannelShell
        ch.setPtyType("xterm-256color", cols, rows, 0, 0)
        ch.setEnv("LANG", "C.UTF-8")
        return ch
    }

    // ------------------------------------------------------------ proxies

    fun startProxies(socks: Int = 1080, http: Int = 8118) {
        stopProxies()
        socksServer = listen(socks) { client -> handleSocks(client) }
        socksPort = socks
        httpServer = listen(http) { client -> handleHttp(client) }
        httpPort = http
        log("SOCKS5 proxy on 127.0.0.1:$socks, HTTP proxy on 127.0.0.1:$http")
    }

    fun stopProxies() {
        try { socksServer?.close() } catch (e: Exception) {}
        try { httpServer?.close() } catch (e: Exception) {}
        if (socksServer != null || httpServer != null) log("Proxies stopped.")
        socksServer = null
        httpServer = null
        socksPort = 0
        httpPort = 0
    }

    val proxiesRunning: Boolean get() = httpServer?.isClosed == false

    private fun listen(port: Int, handler: (Socket) -> Unit): ServerSocket {
        val server = ServerSocket(port, 50, InetAddress.getByName("127.0.0.1"))
        thread(name = "proxy-$port", isDaemon = true) {
            while (!server.isClosed) {
                val client = try { server.accept() } catch (e: Exception) { break }
                thread(name = "proxy-client", isDaemon = true) {
                    try { handler(client) } catch (e: Exception) {} finally { try { client.close() } catch (e: Exception) {} }
                }
            }
        }
        return server
    }

    private fun handleSocks(client: Socket) {
        val inp = client.getInputStream()
        val out = client.getOutputStream()
        val ver = inp.read()
        if (ver == 4) { handleSocks4(client, inp, out); return }
        if (ver != 5) return
        val n = inp.read()
        repeat(n) { inp.read() }
        out.write(byteArrayOf(5, 0)); out.flush()
        if (inp.read() != 5) return
        val cmd = inp.read(); inp.read()
        val host = when (inp.read()) {
            1 -> ByteArray(4).also { readFully(inp, it) }.joinToString(".") { (it.toInt() and 0xFF).toString() }
            3 -> String(ByteArray(inp.read()).also { readFully(inp, it) }, Charsets.US_ASCII)
            4 -> InetAddress.getByAddress(ByteArray(16).also { readFully(inp, it) }).hostAddress ?: return
            else -> return
        }
        val port = (inp.read() shl 8) or inp.read()
        if (cmd != 1) { out.write(byteArrayOf(5, 7, 0, 1, 0, 0, 0, 0, 0, 0)); return }
        val conn = Conn(ids.incrementAndGet(), System.currentTimeMillis(), "SOCKS", "$host:$port")
        connections += conn; trim()
        val stream = try { openStream(host, port) } catch (e: Exception) {
            conn.error = friendly(e); conn.ended = System.currentTimeMillis()
            out.write(byteArrayOf(5, 5, 0, 1, 0, 0, 0, 0, 0, 0)); return
        }
        out.write(byteArrayOf(5, 0, 0, 1, 0, 0, 0, 0, 0, 0)); out.flush()
        pipe(client, inp, out, stream, conn, ByteArray(0))
    }

    private fun handleSocks4(client: Socket, inp: InputStream, out: OutputStream) {
        val cmd = inp.read()
        val port = (inp.read() shl 8) or inp.read()
        val ip = ByteArray(4).also { readFully(inp, it) }
        while (inp.read() > 0) { /* user id */ }
        var host = ip.joinToString(".") { (it.toInt() and 0xFF).toString() }
        if (ip[0].toInt() == 0 && ip[3].toInt() != 0) { // SOCKS4a: hostname follows
            val sb = StringBuilder()
            while (true) { val c = inp.read(); if (c <= 0) break; sb.append(c.toChar()) }
            host = sb.toString()
        }
        if (cmd != 1) { out.write(byteArrayOf(0, 91, 0, 0, 0, 0, 0, 0)); return }
        val conn = Conn(ids.incrementAndGet(), System.currentTimeMillis(), "SOCKS4", "$host:$port")
        connections += conn; trim()
        val stream = try { openStream(host, port) } catch (e: Exception) {
            conn.error = friendly(e); conn.ended = System.currentTimeMillis()
            out.write(byteArrayOf(0, 91, 0, 0, 0, 0, 0, 0)); return
        }
        out.write(byteArrayOf(0, 90, 0, 0, 0, 0, 0, 0)); out.flush()
        pipe(client, inp, out, stream, conn, ByteArray(0))
    }

    private fun handleHttp(client: Socket) {
        val inp = client.getInputStream()
        val out = client.getOutputStream()
        val head = readHead(inp) ?: return
        val lines = head.split("\r\n")
        val parts = lines[0].split(" ")
        if (parts.size < 3) return
        val method = parts[0]
        val target = parts[1]
        val version = parts[2]

        if (method.equals("CONNECT", ignoreCase = true)) {
            val host = target.substringBeforeLast(':')
            val port = target.substringAfterLast(':').toIntOrNull() ?: 443
            val conn = Conn(ids.incrementAndGet(), System.currentTimeMillis(), "HTTPS", "$host:$port")
            connections += conn; trim()
            val stream = try { openStream(host.trim('[', ']'), port) } catch (e: Exception) {
                conn.error = friendly(e); conn.ended = System.currentTimeMillis()
                out.write("HTTP/1.1 502 Bad Gateway\r\nContent-Type: text/plain\r\nConnection: close\r\n\r\nSSH tunnel: ${conn.error}\n".toByteArray())
                return
            }
            out.write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray()); out.flush()
            pipe(client, inp, out, stream, conn, ByteArray(0))
            return
        }

        // Plain HTTP: "GET http://host[:port]/path HTTP/1.1"
        if (!target.startsWith("http://", ignoreCase = true)) {
            out.write("HTTP/1.1 400 Bad Request\r\nConnection: close\r\n\r\n".toByteArray())
            return
        }
        val rest = target.substring(7)
        val hostPort = rest.substringBefore('/')
        val path = "/" + rest.substringAfter('/', "")
        val host = if (hostPort.startsWith("[")) hostPort.substringBefore(']').trim('[') else hostPort.substringBefore(':')
        val port = hostPort.substringAfterLast(':', "").takeIf { !hostPort.endsWith("]") }?.toIntOrNull() ?: 80
        val headers = lines.drop(1).filter {
            it.isNotEmpty() && !it.startsWith("Proxy-", ignoreCase = true) && !it.startsWith("Connection:", ignoreCase = true)
        }
        val request = buildString {
            append("$method $path $version\r\n")
            headers.forEach { append(it).append("\r\n") }
            append("Connection: close\r\n\r\n")
        }
        val conn = Conn(ids.incrementAndGet(), System.currentTimeMillis(), "HTTP", "$host:$port")
        connections += conn; trim()
        val stream = try { openStream(host, port) } catch (e: Exception) {
            conn.error = friendly(e); conn.ended = System.currentTimeMillis()
            out.write("HTTP/1.1 502 Bad Gateway\r\nContent-Type: text/plain\r\nConnection: close\r\n\r\nSSH tunnel: ${conn.error}\n".toByteArray())
            return
        }
        pipe(client, inp, out, stream, conn, request.toByteArray())
    }

    /** Copies both ways until either side closes. */
    private fun pipe(client: Socket, cin: InputStream, cout: OutputStream, s: TunnelStream, conn: Conn, first: ByteArray) {
        try {
            if (first.isNotEmpty()) { s.output.write(first); s.output.flush(); conn.up.addAndGet(first.size.toLong()) }
            val up = thread(name = "pipe-up", isDaemon = true) {
                val buf = ByteArray(16384)
                try {
                    while (true) {
                        val n = cin.read(buf); if (n < 0) break
                        s.output.write(buf, 0, n); s.output.flush(); conn.up.addAndGet(n.toLong())
                    }
                } catch (e: Exception) {}
                s.close()
            }
            val buf = ByteArray(16384)
            try {
                while (true) {
                    val n = s.input.read(buf); if (n < 0) break
                    cout.write(buf, 0, n); cout.flush(); conn.down.addAndGet(n.toLong())
                }
            } catch (e: Exception) {}
            try { client.shutdownOutput() } catch (e: Exception) {}
            up.join(2000)
        } finally {
            s.close()
            conn.ended = System.currentTimeMillis()
        }
    }

    private fun readHead(inp: InputStream): String? {
        val sb = StringBuilder()
        while (sb.length < 65536) {
            val c = inp.read()
            if (c < 0) return null
            sb.append(c.toChar())
            if (sb.endsWith("\r\n\r\n")) return sb.substring(0, sb.length - 4)
        }
        return null
    }

    private fun readFully(inp: InputStream, b: ByteArray) {
        var off = 0
        while (off < b.size) { val n = inp.read(b, off, b.size - off); if (n < 0) throw java.io.EOFException(); off += n }
    }

    private fun trim() { while (connections.size > 300) connections.removeAt(0) }

    fun forgetHostKey(host: String) {
        try {
            val jsch = JSch()
            jsch.setKnownHosts(knownHosts.absolutePath)
            jsch.hostKeyRepository.remove(host, null)
            log("Forgot saved host key for $host")
        } catch (e: Exception) {
            log("Could not forget host key: ${e.message}")
        }
    }

    companion object {
        fun friendly(e: Throwable): String {
            val m = (e.message ?: e.javaClass.simpleName)
            return when {
                m.contains("Auth fail", true) || m.contains("Auth cancel", true) ||
                    m.contains("authentication failures", true) -> "Login refused – check user name, password or key"
                m.contains("HostKey has been changed", true) || e is com.jcraft.jsch.JSchChangedHostKeyException ->
                    "Server's host key CHANGED – possible attack, or the server was reinstalled. Use FORGET KEY if you trust it."
                m.contains("UnknownHost", true) -> "Unknown host name"
                m.contains("timeout", true) || m.contains("timed out", true) -> "Connection timed out"
                m.contains("Connection refused", true) -> "Connection refused (is SSH running on that port?)"
                m.contains("invalid privatekey", true) -> "Private key not recognised (use OpenSSH or PEM format)"
                else -> m
            }
        }
    }
}
