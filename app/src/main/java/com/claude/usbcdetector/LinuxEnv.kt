package com.claude.usbcdetector

import android.content.Context
import android.os.Build
import android.system.Os
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.GZIPInputStream

/**
 * Full Linux (Alpine) running under proot: no root needed.
 * proot + loader come from Termux packages and are shipped as native libs (so Android lets us run them);
 * the Alpine mini root filesystem is shipped in assets and unpacked on first use.
 */
class LinuxEnv(private val ctx: Context) {

    val rootfs = File(ctx.filesDir, "alpine")
    private val marker = File(rootfs, ".usbc-installed")
    private val nativeDir = File(ctx.applicationInfo.nativeLibraryDir)
    private val proot = File(nativeDir, "libproot.so")
    private val loader = File(nativeDir, "libproot-loader.so")
    private val loader32 = File(nativeDir, "libproot-loader32.so")
    private val tmp = File(ctx.cacheDir, "proot-tmp")

    private val assetName: String? by lazy {
        val available = try { ctx.assets.list("linux")?.toSet().orEmpty() } catch (e: Exception) { emptySet() }
        // The build tools may store "x.tar.gz" uncompressed as "x.tar", so accept either
        Build.SUPPORTED_ABIS.flatMap { listOf("alpine-$it.tar.gz", "alpine-$it.tgz", "alpine-$it.tar") }
            .firstOrNull { it in available }?.let { "linux/$it" }
    }

    val isSupported: Boolean get() = proot.exists() && loader.exists() && assetName != null
    val isInstalled: Boolean get() = marker.exists()

    fun unsupportedReason(): String = when {
        !proot.exists() -> "This build has no Linux engine for this tablet's CPU (${Build.SUPPORTED_ABIS.joinToString()})."
        assetName == null -> "This build has no Linux image for this tablet's CPU (${Build.SUPPORTED_ABIS.joinToString()})."
        else -> ""
    }

    /** Unpacks Alpine. Calls [progress] with lines of text to show. Throws on failure. */
    fun install(progress: (String) -> Unit) {
        val asset = assetName ?: throw IllegalStateException(unsupportedReason())
        if (rootfs.exists()) rootfs.deleteRecursively()
        rootfs.mkdirs()
        progress("Unpacking Alpine Linux for ${Build.SUPPORTED_ABIS.firstOrNull() ?: "this CPU"} …\r\n")
        var count = 0
        ctx.assets.open(asset).use { raw ->
            val gz = asset.endsWith(".gz") || asset.endsWith(".tgz")
            untar(if (gz) GZIPInputStream(raw, 65536) else raw, rootfs) { name ->
                count++
                if (count % 150 == 0) progress("  $count files  ($name)\r\n")
            }
        }
        progress("  $count files unpacked\r\n")

        // Networking and a friendly prompt
        File(rootfs, "etc/resolv.conf").apply { delete(); writeText("nameserver 8.8.8.8\nnameserver 1.1.1.1\n") }
        File(rootfs, "etc/hosts").writeText("127.0.0.1 localhost\n::1 localhost ip6-localhost ip6-loopback\n")
        File(rootfs, "etc/profile.d").mkdirs()
        File(rootfs, "etc/profile.d/usbc.sh").writeText(
            """
            export PS1='\[\e[1;32m\]alpine\[\e[0m\]:\[\e[1;36m\]\w\[\e[0m\]# '
            export TERM=xterm-256color
            export LANG=C.UTF-8
            alias ll='ls -la'
            """.trimIndent() + "\n"
        )
        File(rootfs, "etc/motd").writeText(
            "\n  USB-C DETECTOR // ALPINE LINUX\n" +
                "  Install tools with:  apk update && apk add bash nano vim git python3 openssh curl htop\n" +
                "  Your tablet's files are not visible here; this is a separate Linux system.\n\n"
        )
        File(rootfs, "root").mkdirs()
        File(rootfs, "tmp").mkdirs()
        writeFakeProc()
        marker.writeText("ok\n")
        progress("Done.\r\n\r\n")
    }

    /** Runs before every Linux session: refreshes the helper commands (ip, ifconfig, netinfo, lsusb). */
    fun prepare(netInfoDir: File) {
        netInfoDir.mkdirs()
        File(rootfs, "run/usbc").mkdirs()
        File(rootfs, "etc/profile.d").mkdirs()
        File(rootfs, "etc/profile.d/usbc-net.sh").writeText(
            "# Android blocks ip/ifconfig for apps; these read the app's network report instead\n" +
                NetInfo.shellFunctions("/run/usbc")
        )
    }

    fun uninstall() {
        rootfs.deleteRecursively()
    }

    /** argv for the terminal session (argv[0] first). */
    fun command(): Array<String> {
        val args = mutableListOf(
            "proot", "--kill-on-exit", "--link2symlink", "-0",
            "-r", rootfs.absolutePath,
            "-b", "/dev", "-b", "/proc", "-b", "/sys",
            "-b", "${File(rootfs, "tmp").absolutePath}:/dev/shm",
            "-b", "${File(ctx.filesDir, ".usbc").absolutePath}:/run/usbc",
            "-w", "/root"
        )
        // Android hides some /proc files from apps; give Linux tools harmless stand-ins
        for (name in FAKE_PROC.keys) {
            if (!File("/proc/$name").canRead()) {
                args += listOf("-b", "${File(rootfs, "proc/.fake-$name").absolutePath}:/proc/$name")
            }
        }
        args += listOf(
            "/usr/bin/env", "-i",
            "HOME=/root", "USER=root", "TERM=xterm-256color", "LANG=C.UTF-8",
            "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
            "/bin/sh", "-l"
        )
        return args.toTypedArray()
    }

    fun executable(): String = proot.absolutePath

    fun environment(): Array<String> {
        tmp.mkdirs()
        val env = mutableListOf(
            "PROOT_LOADER=${loader.absolutePath}",
            "PROOT_TMP_DIR=${tmp.absolutePath}",
            "LD_LIBRARY_PATH=${nativeDir.absolutePath}",
            "HOME=${ctx.filesDir.absolutePath}",
            "TERM=xterm-256color",
            "LANG=C.UTF-8"
        )
        if (loader32.exists()) env += "PROOT_LOADER_32=${loader32.absolutePath}"
        return env.toTypedArray()
    }

    // ------------------------------------------------------------ tar.gz

    private fun untar(input: InputStream, dest: File, onFile: (String) -> Unit) {
        val tar = BufferedInputStream(input, 65536)
        val header = ByteArray(512)
        var longName: String? = null
        var longLink: String? = null
        val hardLinks = mutableListOf<Pair<File, String>>()

        while (true) {
            if (!readFully(tar, header)) break
            if (header.all { it.toInt() == 0 }) break

            var name = str(header, 0, 100)
            val prefix = str(header, 345, 155)
            if (prefix.isNotEmpty() && String(header, 257, 5, Charsets.US_ASCII) == "ustar") name = "$prefix/$name"
            val mode = oct(header, 100, 8).toInt()
            val size = oct(header, 124, 12)
            val type = header[156].toInt().toChar()
            var link = str(header, 157, 100)

            longName?.let { name = it; longName = null }
            longLink?.let { link = it; longLink = null }

            when (type) {
                'L', 'K' -> { // GNU long name / long link
                    val text = String(readBytes(tar, size), Charsets.UTF_8).trimEnd('\u0000')
                    if (type == 'L') longName = text else longLink = text
                    skipPadding(tar, size)
                    continue
                }
                'x' -> { // PAX extended header
                    val pax = String(readBytes(tar, size), Charsets.UTF_8)
                    for (line in pax.split('\n')) {
                        val kv = line.substringAfter(' ', "")
                        if (kv.startsWith("path=")) longName = kv.removePrefix("path=")
                        if (kv.startsWith("linkpath=")) longLink = kv.removePrefix("linkpath=")
                    }
                    skipPadding(tar, size)
                    continue
                }
                'g' -> { skip(tar, size); skipPadding(tar, size); continue }
            }

            val clean = name.removePrefix("./").trimEnd('/')
            if (clean.isEmpty()) { skip(tar, size); skipPadding(tar, size); continue }
            val out = File(dest, clean)
            if (clean.startsWith("/") || clean.split('/').any { it == ".." }) {
                // never write outside the root filesystem
                skip(tar, size); skipPadding(tar, size); continue
            }

            when (type) {
                '5' -> {
                    out.mkdirs()
                    chmod(out, (mode or 0x1C0)) // keep owner rwx
                }
                '2' -> {
                    out.parentFile?.mkdirs()
                    try { Os.remove(out.absolutePath) } catch (e: Exception) {}
                    try { Os.symlink(link, out.absolutePath) } catch (e: Exception) {}
                }
                '1' -> hardLinks += out to link.removePrefix("./")
                '0', '\u0000', '7' -> {
                    out.parentFile?.mkdirs()
                    if (out.exists() || isSymlink(out)) out.delete()
                    FileOutputStream(out).use { fos -> copy(tar, fos, size) }
                    chmod(out, mode or 0x180) // keep owner rw
                    onFile(clean)
                }
                else -> skip(tar, size)
            }
            skipPadding(tar, size)
        }

        // Hard links are not allowed for apps: copy the target instead
        for ((out, target) in hardLinks) {
            val src = File(dest, target)
            if (src.isFile) {
                out.parentFile?.mkdirs()
                src.copyTo(out, overwrite = true)
                if (src.canExecute()) out.setExecutable(true, false)
            }
        }
    }

    private fun isSymlink(f: File): Boolean = try {
        android.system.OsConstants.S_ISLNK(Os.lstat(f.absolutePath).st_mode)
    } catch (e: Exception) { false }

    private fun chmod(f: File, mode: Int) {
        try { Os.chmod(f.absolutePath, mode and 0xFFF) } catch (e: Exception) {}
    }

    private fun str(b: ByteArray, off: Int, len: Int): String {
        var end = off
        while (end < off + len && b[end].toInt() != 0) end++
        return String(b, off, end - off, Charsets.UTF_8)
    }

    private fun oct(b: ByteArray, off: Int, len: Int): Long {
        // GNU base-256 for big numbers
        if (b[off].toInt() and 0x80 != 0) {
            var v = 0L
            for (i in off + 1 until off + len) v = (v shl 8) or (b[i].toLong() and 0xFF)
            return v
        }
        val s = str(b, off, len).trim().trim('\u0000')
        return if (s.isEmpty()) 0 else s.toLong(8)
    }

    private fun readFully(input: InputStream, buf: ByteArray): Boolean {
        var read = 0
        while (read < buf.size) {
            val n = input.read(buf, read, buf.size - read)
            if (n < 0) return false
            read += n
        }
        return true
    }

    private fun readBytes(input: InputStream, size: Long): ByteArray {
        val buf = ByteArray(size.toInt())
        if (!readFully(input, buf)) throw IllegalStateException("Linux image is truncated")
        return buf
    }

    private fun copy(input: InputStream, out: FileOutputStream, size: Long) {
        val buf = ByteArray(65536)
        var left = size
        while (left > 0) {
            val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
            if (n < 0) throw IllegalStateException("Linux image is truncated")
            out.write(buf, 0, n)
            left -= n
        }
    }

    private fun skip(input: InputStream, size: Long) {
        var left = size
        val buf = ByteArray(8192)
        while (left > 0) {
            val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
            if (n < 0) return
            left -= n
        }
    }

    private fun skipPadding(input: InputStream, size: Long) {
        val pad = ((512 - (size % 512)) % 512)
        skip(input, pad)
    }

    private fun writeFakeProc() {
        val dir = File(rootfs, "proc")
        dir.mkdirs()
        for ((name, content) in FAKE_PROC) {
            File(dir, ".fake-$name").writeText(content)
        }
    }

    companion object {
        private val FAKE_PROC = mapOf(
            "loadavg" to "0.12 0.07 0.02 2/165 765\n",
            "stat" to """
                cpu  1957 0 2877 93280 262 342 254 87 0 0
                cpu0 31 0 226 12027 82 10 4 9 0 0
                intr 63361 0 9 0 0 0 0 3 0 1 0 0 0 0 0 0
                ctxt 38014093
                btime 1694292441
                processes 26442
                procs_running 1
                procs_blocked 0
                softirq 75663 0 5903 6 25375 10774 0 243 11685 0 21677
            """.trimIndent() + "\n",
            "uptime" to "124.08 932.80\n",
            "version" to "Linux version 6.1.0 (proot) #1 SMP PREEMPT\n",
            "vmstat" to """
                nr_free_pages 1743136
                nr_zone_inactive_anon 179281
                nr_zone_active_anon 7183
                nr_zone_inactive_file 22858
                nr_zone_active_file 51328
                pgpgin 890508
                pgpgout 0
                pswpin 0
                pswpout 0
            """.trimIndent() + "\n"
        )
    }
}
