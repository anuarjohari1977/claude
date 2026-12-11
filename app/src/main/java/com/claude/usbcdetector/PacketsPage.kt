package com.claude.usbcdetector

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Tab: Wireshark-style packet viewer.
 * Live capture comes from PCAPdroid (no root needed) via its UDP exporter on 127.0.0.1:5123;
 * saved .pcap files can be opened and captures saved for Wireshark on a PC.
 */
class PacketsPage(private val act: Activity, private val host: Host) {

    companion object {
        const val PCAPDROID = "com.emanuelef.remote_capture"
        const val PORT = 5123
        const val MAX = 30_000
    }

    private val all = ArrayList<Packet>()
    private var shown: List<Packet> = emptyList()
    private var filter = ""
    @Volatile private var socket: DatagramSocket? = null
    @Volatile private var header: PacketDecoder.Header? = null
    private var counter = 0
    private var t0 = 0L
    private var selected: Packet? = null
    private var follow = true

    private val root = act.vCol().apply { setPadding(act.dp(16), act.dp(6), act.dp(16), act.dp(10)) }
    val view: View get() = root

    private val status = act.neoText("○ IDLE", 10f, Neo.MUTED, bold = true)
    private val captureBtn = act.neoButton("START CAPTURE", primary = true) { toggleCapture() }
    private val filterIn = act.neoInput("filter: dns · tcp · 443 · 192.168.1.5 · google").apply {
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { filter = s?.toString()?.trim()?.lowercase(Locale.US) ?: ""; applyFilter() }
        })
    }
    private val appIn = act.neoInput("only app (package), optional").apply { setText(act.prefs().getString("pcap_app", "")) }

    private val adapter = object : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(i: Int) = shown[i]
        override fun getItemId(i: Int) = shown[i].no.toLong()
        override fun getView(i: Int, convert: View?, parent: ViewGroup?): View {
            val tv = (convert as? TextView) ?: act.neoText("", 10f).apply {
                isSingleLine = true
                setPadding(act.dp(8), act.dp(2), act.dp(8), act.dp(2))
            }
            val p = shown[i]
            val t = (p.tsMicros - t0) / 1e6
            tv.text = String.format(Locale.US, "%6d %9.3f  %-22s %-22s %-6s %5d  %s",
                p.no, t, endpoint(p.src, p.srcPort), endpoint(p.dst, p.dstPort), p.proto, p.length, p.info)
            tv.setTextColor(colorFor(p))
            tv.setBackgroundColor(if (p === selected) 0xFF0C3A27.toInt() else 0)
            return tv
        }
    }
    private val list = ListView(act).apply {
        adapter = this@PacketsPage.adapter
        divider = null
        isFastScrollEnabled = true
        setOnItemClickListener { _, _, pos, _ -> select(shown[pos]) }
        setOnScrollListener(object : android.widget.AbsListView.OnScrollListener {
            override fun onScrollStateChanged(v: android.widget.AbsListView?, state: Int) {
                if (state == android.widget.AbsListView.OnScrollListener.SCROLL_STATE_TOUCH_SCROLL) follow = false
            }
            override fun onScroll(v: android.widget.AbsListView?, first: Int, visible: Int, total: Int) {
                if (total > 0 && first + visible >= total) follow = true
            }
        })
    }
    private val detail = act.neoText("Tap a packet to see its layers and bytes.", 10f, Neo.TEXT).apply {
        setTextIsSelectable(true)
        setPadding(act.dp(12), act.dp(10), act.dp(12), act.dp(10))
    }

    init {
        val buttons = act.hRow()
        buttons.addView(captureBtn, act.lp(wrap(), wrap(), r = 8))
        buttons.addView(act.neoButton("OPEN .PCAP") { openFile() }, act.lp(wrap(), wrap(), r = 8))
        buttons.addView(act.neoButton("SAVE .PCAP") { saveFile() }, act.lp(wrap(), wrap(), r = 8))
        buttons.addView(act.neoButton("CLEAR") { clear() }, act.lp(wrap(), wrap()))
        root.addView(android.widget.HorizontalScrollView(act).apply { isHorizontalScrollBarEnabled = false; addView(buttons) }, act.lp(match(), wrap(), t = 8))
        val row = act.hRow(Gravity.BOTTOM)
        row.addField(act.field("FILTER", filterIn, 2f))
        row.addField(act.field("APP", appIn, 1.2f, right = 0))
        root.addView(row, act.lp(match(), wrap(), t = 8))
        root.addView(status, act.lp(match(), wrap(), t = 8))

        val head = act.neoText(String.format(Locale.US, "%6s %9s  %-22s %-22s %-6s %5s  %s", "No.", "Time", "Source", "Destination", "Proto", "Len", "Info"), 10f, Neo.NEON, bold = true)
        head.setPadding(act.dp(10), act.dp(6), act.dp(8), act.dp(4))
        val listBox = act.vCol().apply {
            background = act.panel(0xFF020905.toInt(), Neo.NEON_DIM, 14)
            setPadding(act.dp(2), act.dp(2), act.dp(2), act.dp(2))
            addView(head)
            addView(list, act.lp(match(), 0, 1f))
        }
        root.addView(listBox, act.lp(match(), 0, 1.6f, t = 8))
        root.addView(ScrollView(act).apply {
            background = act.panel(Neo.BG_2, Neo.LINE, 12)
            addView(detail)
        }, act.lp(match(), 0, 1f, t = 8))
    }

    // ------------------------------------------------------------ capture via PCAPdroid

    private fun installed(): Boolean = try { act.packageManager.getPackageInfo(PCAPDROID, 0); true } catch (e: Exception) { false }

    private fun toggleCapture() {
        if (socket != null) { stopCapture(); return }
        if (!installed()) { askInstall(); return }
        try {
            val s = DatagramSocket(PORT, InetAddress.getByName("127.0.0.1"))
            s.receiveBufferSize = 4 shl 20
            socket = s
            header = null
            thread(name = "pcap-udp", isDaemon = true) { receive(s) }
        } catch (e: Exception) {
            host.toast("Could not listen on port $PORT: ${e.message}"); return
        }
        val app = appIn.text.toString().trim()
        act.prefs().edit().putString("pcap_app", app).apply()
        val i = Intent(Intent.ACTION_VIEW).setClassName(PCAPDROID, "$PCAPDROID.activities.CaptureCtrl")
            .putExtra("action", "start")
            .putExtra("pcap_dump_mode", "udp_exporter")
            .putExtra("collector_host", "127.0.0.1")
            .putExtra("collector_ip_address", "127.0.0.1")
            .putExtra("collector_port", PORT.toString())
        if (app.isNotEmpty()) i.putExtra("app_filter", app)
        try {
            host.startForResult(i) { code, _ ->
                if (code == Activity.RESULT_OK) {
                    setStatus("● CAPTURING via PCAPdroid → 127.0.0.1:$PORT", true)
                } else {
                    closeSocket()
                    setStatus("○ PCAPdroid did not start the capture (permission denied?)", false)
                }
                updateButton()
            }
            setStatus("◌ Asking PCAPdroid to start…", true)
        } catch (e: ActivityNotFoundException) {
            closeSocket(); askInstall()
        }
        updateButton()
    }

    private fun stopCapture() {
        val i = Intent(Intent.ACTION_VIEW).setClassName(PCAPDROID, "$PCAPDROID.activities.CaptureCtrl").putExtra("action", "stop")
        try { host.startForResult(i) { _, _ -> } } catch (e: Exception) {}
        closeSocket()
        setStatus("○ STOPPED – ${all.size} packets", false)
        updateButton()
    }

    private fun closeSocket() {
        try { socket?.close() } catch (e: Exception) {}
        socket = null
    }

    private fun receive(s: DatagramSocket) {
        val buf = ByteArray(65536 + 64)
        val pending = ArrayList<Packet>()
        var lastFlush = 0L
        while (!s.isClosed) {
            val dp = DatagramPacket(buf, buf.size)
            try { s.receive(dp) } catch (e: Exception) { break }
            val h = header
            if (h == null || dp.length == 24) {
                val parsed = PacketDecoder.parseHeader(buf, 0, dp.length)
                if (parsed != null) { header = parsed; continue }
            }
            val hh = header ?: PacketDecoder.Header(java.nio.ByteOrder.LITTLE_ENDIAN, false, PacketDecoder.LINKTYPE_RAW, 65535).also { header = it }
            PacketDecoder.parseRecord(hh, ++counter, buf, 0, dp.length)?.let { pending += it }
            val now = System.currentTimeMillis()
            if (now - lastFlush > 300 || pending.size > 500) {
                val batch = ArrayList(pending); pending.clear(); lastFlush = now
                act.runOnUiThread { addPackets(batch) }
            }
        }
        if (pending.isNotEmpty()) act.runOnUiThread { addPackets(pending) }
    }

    private fun askInstall() {
        android.app.AlertDialog.Builder(act, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Install PCAPdroid")
            .setMessage("Live capture without root uses the free PCAPdroid app. It captures the tablet's traffic and streams it here, where you see it Wireshark-style.\n\nInstall it, open it once, then tap START CAPTURE again.")
            .setPositiveButton("Get PCAPdroid") { _, _ ->
                try { act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$PCAPDROID"))) }
                catch (e: Exception) { act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://f-droid.org/packages/$PCAPDROID/"))) }
            }
            .setNegativeButton("Later", null).show()
    }

    // ------------------------------------------------------------ files

    private fun openFile() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
        host.startForResult(i) { code, data ->
            val uri = data?.data ?: return@startForResult
            if (code != Activity.RESULT_OK) return@startForResult
            clear()
            setStatus("◌ Reading file…", true)
            thread {
                val got = ArrayList<Packet>()
                val err = try {
                    act.contentResolver.openInputStream(uri)!!.use { PacketDecoder.readPcap(it.buffered(1 shl 16), MAX) { p -> got += p } }; null
                } catch (e: Exception) { e.message }
                act.runOnUiThread {
                    addPackets(got)
                    setStatus(if (err != null) "✗ $err" else "● FILE – ${got.size} packets", err == null)
                }
            }
        }
    }

    private fun saveFile() {
        if (all.isEmpty()) { host.toast("Nothing to save"); return }
        val i = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/vnd.tcpdump.pcap").putExtra(Intent.EXTRA_TITLE, "anuar-tunnel-capture.pcap")
        host.startForResult(i) { code, data ->
            val uri = data?.data ?: return@startForResult
            if (code != Activity.RESULT_OK) return@startForResult
            val copy = ArrayList(all)
            thread {
                val err = try { act.contentResolver.openOutputStream(uri)!!.use { PacketDecoder.writePcap(it.buffered(), copy) }; null } catch (e: Exception) { e.message }
                act.runOnUiThread { host.toast(err?.let { "Save failed: $it" } ?: "Saved ${copy.size} packets – opens in Wireshark") }
            }
        }
    }

    // ------------------------------------------------------------ list

    private fun addPackets(batch: List<Packet>) {
        if (batch.isEmpty()) return
        if (all.isEmpty()) t0 = batch.first().tsMicros
        all.addAll(batch)
        if (all.size > MAX) all.subList(0, all.size - MAX).clear()
        applyFilter()
        if (socket != null) setStatus("● CAPTURING – ${all.size} packets", true)
    }

    private fun applyFilter() {
        val f = filter
        shown = if (f.isEmpty()) ArrayList(all) else all.filter { matches(it, f) }
        adapter.notifyDataSetChanged()
        if (follow && shown.isNotEmpty()) list.setSelection(shown.size - 1)
    }

    private fun matches(p: Packet, f: String): Boolean {
        for (term in f.split(' ').filter { it.isNotBlank() }) {
            val ok = when {
                term.toIntOrNull() != null -> p.srcPort == term.toInt() || p.dstPort == term.toInt()
                else -> p.proto.lowercase(Locale.US).contains(term) || p.src.contains(term) || p.dst.contains(term) ||
                    p.info.lowercase(Locale.US).contains(term)
            }
            if (!ok) return false
        }
        return true
    }

    private fun select(p: Packet) {
        selected = p
        adapter.notifyDataSetChanged()
        detail.text = buildString {
            for ((title, fields) in p.tree) {
                append("▾ ").append(title).append('\n')
                fields.forEach { append("    ").append(it).append('\n') }
            }
            append('\n').append(PacketDecoder.hexDump(p.data))
        }
    }

    private fun clear() {
        all.clear(); shown = emptyList(); selected = null; counter = 0
        adapter.notifyDataSetChanged()
        detail.text = "Tap a packet to see its layers and bytes."
        if (socket == null) setStatus("○ IDLE", false)
    }

    private fun setStatus(text: String, on: Boolean) {
        status.text = text
        status.setTextColor(if (on) Neo.NEON else Neo.MUTED)
    }

    private fun updateButton() {
        captureBtn.text = if (socket != null) "STOP CAPTURE" else "START CAPTURE"
        act.styleNeoButton(captureBtn, socket == null)
    }

    private fun endpoint(ip: String, port: Int) = if (port >= 0) (if (ip.contains(':')) "[$ip]:$port" else "$ip:$port") else ip

    private fun colorFor(p: Packet): Int = when (p.proto) {
        "DNS", "MDNS", "LLMNR" -> 0xFF7CC4FF.toInt()
        "TLS", "QUIC" -> 0xFFC9A9FF.toInt()
        "HTTP" -> 0xFF5CFFB0.toInt()
        "ICMP", "ICMPv6" -> 0xFFFFD98A.toInt()
        "ARP", "DHCP", "SSDP", "NTP" -> 0xFF7AF5EA.toInt()
        "SSH", "VNC" -> 0xFF00E58A.toInt()
        "TCP" -> if (p.info.contains("RST")) 0xFFFF8A96.toInt() else if (p.info.contains("SYN") || p.info.contains("FIN")) 0xFF9AA4B2.toInt() else Neo.TEXT
        else -> Neo.MUTED
    }

    fun shutdown() = closeSocket()
}
