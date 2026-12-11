package com.claude.usbcdetector

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.TrafficStats
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import android.view.View
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors

/**
 * htop-style live monitor for the side panel: CPU per core, memory, swap, load, uptime,
 * temperature, battery, network speed, storage and this app's processes.
 * Android hides other apps' processes and (since Android 8) /proc/stat, so CPU falls back to
 * each core's clock speed when usage can't be read.
 */
class SystemMonitor(private val act: Activity) {

    private val console = Console(act, 200, 10f)
    val view: View get() = console.view

    private val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    @Volatile private var running = false

    private val am = act.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    private val cores = File("/sys/devices/system/cpu").listFiles { f -> f.name.matches(Regex("cpu\\d+")) }?.size
        ?.takeIf { it > 0 } ?: Runtime.getRuntime().availableProcessors()
    private val clkTck = try { Os.sysconf(OsConstants._SC_CLK_TCK).takeIf { it > 0 } ?: 100L } catch (e: Exception) { 100L }
    private val pageSize = try { Os.sysconf(OsConstants._SC_PAGESIZE).takeIf { it > 0 } ?: 4096L } catch (e: Exception) { 4096L }

    private var prevCpu: Array<LongArray>? = null
    private var cpuSmooth = -1.0
    private var memSmooth = -1.0
    @Volatile private var level = -1
    private var statusLine = ""
    private var prevProc = HashMap<Int, Long>()
    private var prevTime = 0L
    private var prevRx = -1L; private var prevTx = -1L

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            worker.execute { draw() }
            handler.postDelayed(this, 1500)
        }
    }

    /** Border blinks all the time; faster when CPU/RAM is in warning or high. */
    private val blink = android.animation.ValueAnimator.ofInt(50, 255).apply {
        duration = 1000
        repeatMode = android.animation.ValueAnimator.REVERSE
        repeatCount = android.animation.ValueAnimator.INFINITE
        addUpdateListener { (console.view.background as? ChamferDrawable)?.setStrokeAlpha(it.animatedValue as Int) }
    }

    private fun blinkSpeed(lvl: Int) {
        val d = when (lvl) { 2 -> 350L; 1 -> 600L; else -> 1000L }
        if (blink.duration != d) { blink.cancel(); blink.duration = d; if (running) blink.start() }
    }

    fun start() { if (!running) { running = true; handler.post(tick); blink.start() } }
    fun stop() { running = false; handler.removeCallbacks(tick); blink.cancel() }

    // ------------------------------------------------------------ drawing

    private fun draw() {
        val out = try { render() } catch (e: Exception) { "monitor error: ${e.message}" }
        // no line wrapping, cursor home, redraw, clear the rest – one update, no flicker
        console.print("\u001b[?25l\u001b[?7l\u001b[H$out\u001b[J")
    }

    private fun render(): String {
        val cols = console.columns.takeIf { it >= 20 } ?: 36
        val now = SystemClock.elapsedRealtime()
        val dt = if (prevTime == 0L) 0.0 else (now - prevTime) / 1000.0
        val sb = StringBuilder()
        var count = 0
        fun line(s: String) { sb.append(s).append("\u001b[K\r\n"); count++ }

        line("$G◢ SYSTEM MONITOR$N ${D}(htop)$N  $statusLine")

        // ---- CPU
        val usage = cpuUsage()
        val cpuFracs = ArrayList<Double>()
        if (usage != null) {
            usage.forEachIndexed { i, u -> cpuFracs += u; line(bar(String.format("%2d", i), u, cols, String.format("%3.0f%%", u * 100))) }
        } else {
            for (i in 0 until cores) {
                val cur = readLong("/sys/devices/system/cpu/cpu$i/cpufreq/scaling_cur_freq")
                val max = readLong("/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_max_freq")
                if (cur == null || max == null || max <= 0) line(String.format("%2d$C[$N%s$C]$N", i, " ".repeat(maxOf(1, cols - 12)) + " off"))
                else { cpuFracs += cur.toDouble() / max; line(bar(String.format("%2d", i), cur.toDouble() / max, cols, String.format("%.1fG", cur / 1e6))) }
            }
        }

        // ---- memory
        val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val meminfo = readMeminfo()
        val used = mi.totalMem - mi.availMem
        line(bar("Mem", used.toDouble() / mi.totalMem, cols, "${gb(used)}/${gb(mi.totalMem)}"))

        // ---- overall status → border colour (smoothed so short spikes don't flash)
        val cpuNow = if (cpuFracs.isEmpty()) 0.0 else cpuFracs.average()
        val memNow = used.toDouble() / mi.totalMem
        cpuSmooth = if (cpuSmooth < 0) cpuNow else cpuSmooth * 0.7 + cpuNow * 0.3
        memSmooth = if (memSmooth < 0) memNow else memSmooth * 0.7 + memNow * 0.3
        val worst = maxOf(cpuSmooth, memSmooth)
        val lvl = when { worst >= HIGH -> 2; worst >= WARN -> 1; else -> 0 }
        val (word, col) = when (lvl) { 2 -> "HIGH" to R; 1 -> "WARNING" to O; else -> "NORMAL" to G2 }
        statusLine = "${col}● $word$N  CPU ${String.format("%.0f", cpuSmooth * 100)}%${if (usage == null) "${D}(clock)$N" else ""}  RAM ${String.format("%.0f", memSmooth * 100)}%"
        if (lvl != level) {
            level = lvl
            act.runOnUiThread { console.setBorder(BORDER[lvl], if (lvl == 0) 1.5f else 2.5f); blinkSpeed(lvl) }
        }
        val swapTotal = (meminfo["SwapTotal"] ?: 0L) * 1024
        val swapUsed = swapTotal - (meminfo["SwapFree"] ?: 0L) * 1024
        if (swapTotal > 0) line(bar("Swp", swapUsed.toDouble() / swapTotal, cols, "${gb(swapUsed)}/${gb(swapTotal)}"))
        if (mi.lowMemory) line("${R}  ⚠ Android reports LOW MEMORY$N")

        // ---- load / uptime / tasks
        val procs = ownProcesses()
        val load = readText("/proc/loadavg")?.split(' ')?.take(3)?.joinToString(" ")
        line("${C}Tasks:$N ${procs.size} (this app)  ${C}Load:$N ${load ?: "${D}hidden$N"}")
        line("${C}Uptime:$N ${uptime(now)}${if (usage == null) "  ${D}cpu=clock$N" else ""}")

        // ---- temperature + battery
        val bat = act.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = bat?.let { 100 * it.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) / maxOf(1, it.getIntExtra(BatteryManager.EXTRA_SCALE, 100)) }
        val btemp = bat?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0)?.let { it / 10.0 }
        val plugged = (bat?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val ctemp = cpuTemp()
        line("${C}Batt:$N ${level ?: "?"}%${if (plugged) " ⚡" else ""}  ${btemp?.let { String.format("%.1f°C", it) } ?: ""}" +
            (ctemp?.let { "  ${C}CPU:$N ${tempColor(it)}${String.format("%.0f°C", it)}$N" } ?: ""))

        // ---- network + storage
        val rx = TrafficStats.getTotalRxBytes(); val tx = TrafficStats.getTotalTxBytes()
        if (prevRx >= 0 && dt > 0 && rx >= 0) line("${C}Net:$N ↓${rate((rx - prevRx) / dt)} ↑${rate((tx - prevTx) / dt)}")
        prevRx = rx; prevTx = tx
        try {
            val st = StatFs(act.filesDir.absolutePath)
            val total = st.totalBytes; val free = st.availableBytes
            line(bar("Dsk", (total - free).toDouble() / total, cols, "${gb(total - free)}/${gb(total)}"))
        } catch (e: Exception) {}

        // ---- processes (only this app's are visible on Android)
        line("")
        line("$INV${pad("  PID  CPU%   MEM  COMMAND", cols)}$N")
        val rows = procs.map { p ->
            val prev = prevProc[p.pid]
            val cpu = if (prev != null && dt > 0) (p.ticks - prev) / (dt * clkTck) * 100 else 0.0
            Triple(p, cpu, p.rss)
        }.sortedByDescending { it.second }
        prevProc = HashMap(procs.associate { it.pid to it.ticks })
        val room = (console.rows.takeIf { it > 0 } ?: 30) - count - 1
        for ((p, cpu, rss) in rows.take(room.coerceIn(0, 15))) {
            val text = String.format(Locale.US, "%5d %5.1f %5s  %s", p.pid, cpu, mb(rss), p.name)
            line(if (cpu > 50) "$Y${text.take(cols)}$N" else text.take(cols))
        }
        prevTime = now
        return sb.toString()
    }

    // ------------------------------------------------------------ data sources

    /** Per-core usage 0..1 from /proc/stat, or null when Android hides it. */
    private fun cpuUsage(): DoubleArray? {
        val lines = readText("/proc/stat")?.lines()?.filter { it.startsWith("cpu") && it.length > 3 && it[3].isDigit() } ?: return null
        if (lines.isEmpty()) return null
        val cur = lines.map { l -> l.trim().split(Regex("\\s+")).drop(1).mapNotNull { it.toLongOrNull() }.toLongArray() }.toTypedArray()
        val prev = prevCpu
        prevCpu = cur
        if (prev == null || prev.size != cur.size) return DoubleArray(cur.size)
        return DoubleArray(cur.size) { i ->
            val a = prev[i]; val b = cur[i]
            if (a.size < 4 || b.size < 4) 0.0 else {
                val idleA = a[3] + a.getOrElse(4) { 0 }; val idleB = b[3] + b.getOrElse(4) { 0 }
                val totA = a.sum(); val totB = b.sum()
                val dTot = (totB - totA).toDouble()
                if (dTot <= 0) 0.0 else ((dTot - (idleB - idleA)) / dTot).coerceIn(0.0, 1.0)
            }
        }
    }

    private class Proc(val pid: Int, val name: String, val ticks: Long, val rss: Long)

    private fun ownProcesses(): List<Proc> {
        val dirs = File("/proc").listFiles { f -> f.name.all { it.isDigit() } } ?: return emptyList()
        val list = ArrayList<Proc>()
        for (d in dirs) {
            val stat = try { File(d, "stat").readText() } catch (e: Exception) { continue }
            val close = stat.lastIndexOf(')')
            if (close < 0) continue
            val comm = stat.substring(stat.indexOf('(') + 1, close)
            val f = stat.substring(close + 2).split(' ')
            // fields after ")": state=0 … utime=11 stime=12 … rss=21
            val ticks = (f.getOrNull(11)?.toLongOrNull() ?: 0) + (f.getOrNull(12)?.toLongOrNull() ?: 0)
            val rss = (f.getOrNull(21)?.toLongOrNull() ?: 0) * pageSize
            val cmd = try {
                File(d, "cmdline").readText().split('\u0000').firstOrNull { it.isNotEmpty() }?.substringAfterLast('/')
            } catch (e: Exception) { null }
            val name = when {
                cmd.isNullOrEmpty() -> comm
                cmd.startsWith("libproot") -> "proot (Linux)"
                cmd == act.packageName -> "Anuar-TUNNEL"
                else -> cmd
            }
            list += Proc(d.name.toInt(), name, ticks, rss)
        }
        return list
    }

    private fun cpuTemp(): Double? {
        val zones = File("/sys/class/thermal").listFiles { f -> f.name.startsWith("thermal_zone") } ?: return null
        var best: Double? = null
        for (z in zones) {
            val type = readText("${z.path}/type")?.trim()?.lowercase(Locale.US) ?: continue
            if (!(type.contains("cpu") || type.contains("tsens") || type.contains("soc") || type.contains("cluster"))) continue
            val t = readLong("${z.path}/temp") ?: continue
            val c = if (t > 1000) t / 1000.0 else t.toDouble()
            // ignore trip points / bad sensors (a working CPU is rarely outside 20–100 °C)
            if (c in 20.0..100.0 && (best == null || c > best)) best = c
        }
        return best
    }

    private fun readMeminfo(): Map<String, Long> =
        readText("/proc/meminfo")?.lines()?.mapNotNull { l ->
            val k = l.substringBefore(':'); val v = l.substringAfter(':').trim().split(' ').firstOrNull()?.toLongOrNull()
            if (v != null) k to v else null
        }?.toMap() ?: emptyMap()

    private fun readText(path: String): String? = try { File(path).readText() } catch (e: Exception) { null }
    private fun readLong(path: String): Long? = readText(path)?.trim()?.toLongOrNull()

    // ------------------------------------------------------------ formatting

    /** htop bar:  label[|||||||        ]value */
    private fun bar(label: String, fraction: Double, cols: Int, value: String): String {
        // keep 2 spare columns so the value is never cut at the right edge
        val inner = maxOf(4, cols - label.length - 2 - value.length - 3)
        val filled = (fraction.coerceIn(0.0, 1.0) * inner).toInt()
        val color = when { fraction >= HIGH -> R; fraction >= WARN -> O; else -> G2 }
        return "$C$label$N$C[$N$color${"|".repeat(filled)}$N${" ".repeat(inner - filled)}$C]$N $value"
    }

    private fun pad(s: String, n: Int) = if (s.length >= n) s.take(n) else s + " ".repeat(n - s.length)
    private fun gb(b: Long) = if (b >= 1L shl 30) String.format(Locale.US, "%.1fG", b / (1L shl 30).toDouble()) else String.format(Locale.US, "%.0fM", b / (1L shl 20).toDouble())
    private fun mb(b: Long) = if (b >= 1L shl 30) String.format(Locale.US, "%.1fG", b / (1L shl 30).toDouble()) else String.format(Locale.US, "%.0fM", b / (1L shl 20).toDouble())
    private fun rate(bps: Double) = when {
        bps >= 1e6 -> String.format(Locale.US, "%.1fMB/s", bps / 1e6)
        bps >= 1e3 -> String.format(Locale.US, "%.0fkB/s", bps / 1e3)
        else -> String.format(Locale.US, "%.0fB/s", maxOf(0.0, bps))
    }
    private fun uptime(ms: Long): String {
        val s = ms / 1000; val d = s / 86400; val h = (s % 86400) / 3600; val m = (s % 3600) / 60
        return (if (d > 0) "${d}d " else "") + String.format(Locale.US, "%02d:%02d:%02d", h, m, s % 60)
    }
    private fun tempColor(c: Double) = when { c >= 75 -> R; c >= 60 -> Y; else -> G2 }

    companion object {
        private const val G = "\u001b[1;32m"
        private const val G2 = "\u001b[32m"
        private const val C = "\u001b[36m"
        private const val Y = "\u001b[33m"
        private const val R = "\u001b[31m"
        private const val D = "\u001b[2m"
        private const val N = "\u001b[0m"
        private const val INV = "\u001b[30;42m"
        private const val O = "\u001b[38;5;208m" // orange

        /** Border thresholds on the higher of CPU and RAM use. */
        private const val WARN = 0.60
        private const val HIGH = 0.85
        private val BORDER = intArrayOf(0xFF00E58A.toInt(), 0xFFFF9F1C.toInt(), 0xFFFF3B4E.toInt())
    }
}
