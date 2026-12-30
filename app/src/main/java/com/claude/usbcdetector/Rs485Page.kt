package com.claude.usbcdetector

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.PopupMenu
import android.widget.TextView
import com.claude.usbcdetector.NetScanner.Companion.C
import com.claude.usbcdetector.NetScanner.Companion.D
import com.claude.usbcdetector.NetScanner.Companion.G
import com.claude.usbcdetector.NetScanner.Companion.N
import com.claude.usbcdetector.NetScanner.Companion.R
import com.claude.usbcdetector.NetScanner.Companion.Y
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Tab: RS485 (Modbus RTU sensors – e.g. on an ECO-I logger) and RS232 (router/switch console report).
 * Uses a USB-serial adapter (CP2102 / FTDI / CH340 …) or an RS485/RS232-to-Ethernet gateway.
 */
class Rs485Page(private val act: Activity, private val host: Host) {

    private val prefs = act.prefs()
    private val console = Console(act, 10000)
    @Volatile private var running = false
    @Volatile private var stopReq = false

    private val root = act.vCol().apply { setPadding(act.dp(16), act.dp(6), act.dp(16), act.dp(10)) }
    val view: View get() = root

    // ---- shared: port + project
    private var portSel = prefs.getString("rs_port", "usb")!!           // "usb", "usb:<deviceName>", "tcp:host:port"
    private val portBtn = act.neoButton("") {}
    private val baudIn = act.neoInput("9600").apply { setText(prefs.getString("rs_baud", "9600")); inputType = android.text.InputType.TYPE_CLASS_NUMBER }
    private var format = prefs.getString("rs_fmt", "8N1")!!
    private val fmtBtn = act.neoButton(format) { cycleFormat() }
    private val projectIn = act.neoInput("project").apply { setText(prefs.getString("rs_project", "")) }
    private val siteIn = act.neoInput("site / station").apply { setText(prefs.getString("rs_site", "")) }
    private val techIn = act.neoInput("devops engineer").apply { setText(prefs.getString("rs_tech", "Anuar Johari")) }
    private val state = act.neoText("", 10f, Neo.MUTED, bold = true)

    // ---- mode
    private var mode = prefs.getInt("rs_mode", 0)      // 0 = RS485 sensors, 1 = RS232 console
    private lateinit var mode485: TextView
    private lateinit var mode232: TextView
    private val panel485 = act.vCol()
    private val panel232 = act.vCol()

    // ---- RS485
    private val idIn = act.neoInput("1").apply { setText(prefs.getString("mb_id", "1")) }
    private val fcIn = act.neoInput("3").apply { setText(prefs.getString("mb_fc", "3")) }
    private val regIn = act.neoInput("0").apply { setText(prefs.getString("mb_reg", "0")) }
    private val cntIn = act.neoInput("10").apply { setText(prefs.getString("mb_cnt", "10")) }
    private val rangeIn = act.neoInput("1-32").apply { setText(prefs.getString("mb_range", "1-32")) }
    private val log485 = ArrayList<Pair<String, String>>()     // report sections
    private val sum485 = ArrayList<String>()

    // ---- RS232
    private var vendor = RouterConsole.Vendor.entries.getOrElse(prefs.getInt("rc_vendor", 0)) { RouterConsole.Vendor.AUTO }
    private val vendorBtn = act.neoButton("") { pickVendor() }
    private val userIn = act.neoInput("username").apply { setText(prefs.getString("rc_user", "admin")) }
    private val passIn = act.neoInput("password").apply { inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD; typeface = Neo.MONO }
    private val enIn = act.neoInput("enable pw").apply { inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD; typeface = Neo.MONO }
    private var hideSecrets = prefs.getBoolean("rc_hide", true)
    private var lastPdf: Uri? = null
    private var lastName = ""
    private var lastBytes: ByteArray? = null
    private var aiLang = prefs.getString("ai_lang", "BM")!!
    @Volatile private var aiClient: MayaClient? = null

    init {
        // row 1: mode
        val r1 = act.hRow()
        mode485 = act.neoButton("RS485 SENSORS") { setMode(0) }
        mode232 = act.neoButton("RS232 ROUTER REPORT") { setMode(1) }
        r1.addView(mode485, act.lp(wrap(), wrap(), r = 8)); r1.addView(mode232, act.lp(wrap(), wrap(), r = 12)); r1.addView(state)
        root.addView(r1, act.lp(match(), wrap(), t = 8))

        // row 2: port
        val r2 = act.hRow(Gravity.BOTTOM)
        r2.addField(act.field("PORT", portBtn, 2.2f))
        r2.addField(act.field("BAUD", baudIn, 0.9f))
        r2.addField(act.field("FORMAT", fmtBtn, 0.7f))
        r2.addField(act.field("PROJECT", projectIn, 1.5f))
        r2.addField(act.field("SITE", siteIn, 1.3f))
        r2.addField(act.field("DEVOPS ENGINEER", techIn, 1.6f, right = 0))
        root.addView(r2, act.lp(match(), wrap(), t = 6))

        buildRs485(); buildRs232()
        root.addView(panel485, act.lp(match(), wrap()))
        root.addView(panel232, act.lp(match(), wrap()))
        root.addView(console.view, act.lp(match(), 0, 1f, t = 8))
        portBtn.setOnClickListener { pickPort(portBtn) }
        updatePortLabel(); updateVendorLabel(); setMode(mode)
        console.print("$G◢ RS485 / RS232$N\r\n")
        console.print("RS485: Modbus RTU sensors (ECO-I logger, meters…) – AUTO-DETECT finds baud/format/ID, BUS SCAN lists devices, MONITOR listens to live traffic.\r\n")
        console.print("RS232: console cable to MikroTik / Cisco / Huawei / Brocade – auto-login, read config, save PDF report to Download/Anuar-TUNNEL.\r\n")
        console.print("${D}Wiring (DTECH adapter terminal block): 485A(+) → sensor A/D+, 485B(-) → sensor B/D-, GND → GND. If nothing answers, swap A/B.$N\r\n\r\n")
    }

    private fun hscroll(v: View) = HorizontalScrollView(act).apply { isHorizontalScrollBarEnabled = false; addView(v) }

    private fun buildRs485() {
        val a = act.hRow(Gravity.BOTTOM)
        a.addField(act.field("SLAVE ID", idIn, 0.8f))
        a.addField(act.field("FUNC 3/4", fcIn, 0.8f))
        a.addField(act.field("REGISTER", regIn, 1f))
        a.addField(act.field("COUNT", cntIn, 0.8f))
        a.addField(act.field("SCAN IDs", rangeIn, 1f, right = 0))
        panel485.addView(a, act.lp(match(), wrap(), t = 6))
        val b = act.hRow()
        b.addView(act.neoButton("AUTO-DETECT", primary = true) { job("Auto-detect") { autoDetect(it) } }, act.lp(wrap(), wrap(), r = 8))
        b.addView(act.neoButton("BUS SCAN") { job("Bus scan") { busScan(it) } }, act.lp(wrap(), wrap(), r = 8))
        b.addView(act.neoButton("READ") { job("Read") { readOnce(it) } }, act.lp(wrap(), wrap(), r = 8))
        b.addView(act.neoButton("POLL") { job("Poll") { poll(it) } }, act.lp(wrap(), wrap(), r = 8))
        lateinit var sens: TextView
        sens = act.neoButton("SENSORS ▾") { sensorMenu(sens) }
        b.addView(sens, act.lp(wrap(), wrap(), r = 8))
        b.addView(act.neoButton("MONITOR") { job("Monitor") { monitor(it) } }, act.lp(wrap(), wrap(), r = 8))
        b.addView(act.neoButton("STOP") { stopReq = true }, act.lp(wrap(), wrap(), r = 8))
        b.addView(act.neoButton("SAVE PDF") { save485() }, act.lp(wrap(), wrap(), r = 8))
        b.addView(act.neoButton("CLEAR") { console.clear(); log485.clear(); sum485.clear() })
        panel485.addView(hscroll(b), act.lp(match(), wrap(), t = 8))
    }

    private fun buildRs232() {
        val a = act.hRow(Gravity.BOTTOM)
        a.addField(act.field("DEVICE", vendorBtn, 1.1f))
        a.addField(act.field("USER", userIn, 1f))
        a.addField(act.field("PASSWORD", passIn, 1f))
        a.addField(act.field("ENABLE PW", enIn, 1f, right = 0))
        panel232.addView(a, act.lp(match(), wrap(), t = 6))
        val b = act.hRow()
        b.addView(act.neoButton("CLAUDE AUTO REPORT", primary = true) { job("Claude report") { grabConfig(it, ai = true) } }, act.lp(wrap(), wrap(), r = 8))
        lateinit var langBtn: TextView
        langBtn = act.neoButton("AI: $aiLang") { aiLang = if (aiLang == "BM") "EN" else "BM"; langBtn.text = "AI: $aiLang"; prefs.edit().putString("ai_lang", aiLang).apply() }
        b.addView(langBtn, act.lp(wrap(), wrap(), r = 8))
        b.addView(act.neoButton("READ CONFIG ONLY") { job("Router report") { grabConfig(it) } }, act.lp(wrap(), wrap(), r = 8))
        b.addView(act.neoToggle("HIDE SECRETS", hideSecrets) { hideSecrets = it; prefs.edit().putBoolean("rc_hide", it).apply() }, act.lp(wrap(), wrap(), r = 8))
        b.addView(act.neoButton("STOP") { stopReq = true; aiClient?.stop() }, act.lp(wrap(), wrap(), r = 8))
        b.addView(act.neoButton("OPEN PDF") { openLast() }, act.lp(wrap(), wrap(), r = 8))
        b.addView(act.neoButton("SHARE") { shareLast() }, act.lp(wrap(), wrap(), r = 8))
        b.addView(act.neoButton("UPLOAD TO BOX") { uploadLast() }, act.lp(wrap(), wrap(), r = 8))
        b.addView(act.neoButton("CLEAR") { console.clear() })
        panel232.addView(hscroll(b), act.lp(match(), wrap(), t = 8))
    }

    private fun setMode(m: Int) {
        mode = m; prefs.edit().putInt("rs_mode", m).apply()
        act.styleNeoButton(mode485, m == 0); act.styleNeoButton(mode232, m == 1)
        panel485.visibility = if (m == 0) View.VISIBLE else View.GONE
        panel232.visibility = if (m == 1) View.VISIBLE else View.GONE
    }

    // ------------------------------------------------------------ port selection

    private fun updatePortLabel() {
        portBtn.text = when {
            portSel.startsWith("tcp:") -> "TCP " + portSel.removePrefix("tcp:") + " ▾"
            else -> {
                val devs = UsbLink.serialDevices(host.usbManager)
                val d = devs.firstOrNull { "usb:" + it.deviceName == portSel } ?: devs.firstOrNull()
                if (d != null) "USB " + UsbLink.chipName(d) + " ▾" else "USB (plug adapter) ▾"
            }
        }
    }

    private fun pickPort(anchor: View) {
        val pm = PopupMenu(act, anchor)
        val devs = UsbLink.serialDevices(host.usbManager)
        devs.forEachIndexed { i, d -> pm.menu.add(0, i, i, "USB  " + UsbLink.chipName(d)) }
        if (devs.isEmpty()) pm.menu.add(0, 900, 0, "USB – no adapter found (plug it in)")
        pm.menu.add(0, 1000, 100, "TCP gateway (RS485/RS232 to Ethernet)…")
        pm.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                in devs.indices -> { portSel = "usb:" + devs[item.itemId].deviceName; save() ; updatePortLabel() }
                1000 -> askTcp()
                else -> { portSel = "usb"; updatePortLabel() }
            }
            true
        }
        pm.show()
    }

    private fun askTcp() {
        val e = EditText(act).apply { hint = "192.168.1.200:4001"; setText(portSel.removePrefix("tcp:").takeIf { portSel.startsWith("tcp:") } ?: "") }
        AlertDialog.Builder(act).setTitle("Serial gateway (raw TCP, not Modbus-TCP)").setView(e)
            .setPositiveButton("USE") { _, _ -> val t = e.text.toString().trim(); if (t.contains(':')) { portSel = "tcp:$t"; save(); updatePortLabel() } else host.toast("Use IP:port") }
            .setNegativeButton("CANCEL", null).show()
    }

    private fun cycleFormat() {
        val all = listOf("8N1", "8E1", "8O1", "8N2")
        format = all[(all.indexOf(format) + 1) % all.size]; fmtBtn.text = format; save()
    }

    private fun pickVendor() {
        val pm = PopupMenu(act, vendorBtn)
        RouterConsole.Vendor.entries.forEachIndexed { i, v -> pm.menu.add(0, i, i, if (v == RouterConsole.Vendor.AUTO) "AUTO (detect)" else "${v.label}  (${v.baud} baud)") }
        pm.setOnMenuItemClickListener { item ->
            vendor = RouterConsole.Vendor.entries[item.itemId]
            if (vendor != RouterConsole.Vendor.AUTO) baudIn.setText(vendor.baud.toString())
            updateVendorLabel(); save(); true
        }
        pm.show()
    }

    private fun updateVendorLabel() { vendorBtn.text = (if (vendor == RouterConsole.Vendor.AUTO) "AUTO" else vendor.label) + " ▾" }

    private fun save() {
        prefs.edit().putString("rs_port", portSel).putString("rs_baud", baudIn.text.toString()).putString("rs_fmt", format)
            .putString("rs_project", projectIn.text.toString()).putString("rs_site", siteIn.text.toString()).putString("rs_tech", techIn.text.toString())
            .putString("mb_id", idIn.text.toString()).putString("mb_fc", fcIn.text.toString()).putString("mb_reg", regIn.text.toString())
            .putString("mb_cnt", cntIn.text.toString()).putString("mb_range", rangeIn.text.toString())
            .putInt("rc_vendor", vendor.ordinal).putString("rc_user", userIn.text.toString()).apply()
    }

    private val baud get() = baudIn.text.toString().trim().toIntOrNull() ?: 9600
    private val parity get() = format[1]
    private val stopBits get() = format[2].digitToIntOrNull() ?: 1

    // ------------------------------------------------------------ job runner

    /** Opens the link (asking for USB permission if needed), runs [work] on a thread, closes the link. */
    private fun job(name: String, work: (Link) -> Unit) {
        if (running) { host.toast("Busy – press STOP first"); return }
        save()
        val openLink: () -> Link
        if (portSel.startsWith("tcp:")) {
            val hp = portSel.removePrefix("tcp:")
            openLink = { TcpLink(hp.substringBeforeLast(':'), hp.substringAfterLast(':').toIntOrNull() ?: 4001) }
        } else {
            val devs = UsbLink.serialDevices(host.usbManager)
            val dev = devs.firstOrNull { "usb:" + it.deviceName == portSel } ?: devs.firstOrNull()
            if (dev == null) { host.toast("No USB-serial adapter – plug it in (or choose TCP gateway)"); console.print("${R}No USB serial adapter found.$N Plug in the RS485/RS232 adapter (OTG), then tap PORT.\r\n"); return }
            if (!host.usbManager.hasPermission(dev)) { host.requestUsbAccess(dev) { job(name, work) }; return }
            openLink = { UsbLink(host.usbManager, dev) }
        }
        running = true; stopReq = false
        act.runOnUiThread { state.text = "● ${name.uppercase()}…"; state.setTextColor(Neo.NEON) }
        thread(name = "rs485") {
            var link: Link? = null
            try {
                link = openLink()
                link.configure(baud, parity, stopBits)
                console.print("$C── $name · ${link.description} · $baud $format ──$N\r\n")
                work(link)
            } catch (e: InterruptedException) {
                console.print("${Y}stopped$N\r\n")
            } catch (e: RouterConsole.LoginFailed) {
                console.print("${R}✘ ${e.message}$N\r\n")
            } catch (e: Exception) {
                console.print("${R}Error: ${e.message ?: e.javaClass.simpleName}$N\r\n")
            } finally {
                link?.close()
                running = false
                act.runOnUiThread { state.text = "" }
            }
        }
    }

    private fun stopped() = stopReq

    private fun ids(): IntRange {
        val t = rangeIn.text.toString().trim()
        val a = t.substringBefore('-').trim().toIntOrNull() ?: 1
        val b = t.substringAfter('-', t).trim().toIntOrNull() ?: a
        return a.coerceIn(1, 247)..b.coerceIn(1, 247)
    }

    // ------------------------------------------------------------ RS485 actions

    private fun autoDetect(link: Link) {
        val r = ids().first..minOf(ids().last, ids().first + 4)
        console.print("Trying ${Modbus.BAUDS.size * 3} line settings × IDs ${r.first}-${r.last} (TCP gateways: set baud on the gateway)…\r\n")
        val res = Modbus.autoDetect(link, r, ::stopped) { console.print(it + "\r\n") }
        if (res == null) {
            console.print("${R}No Modbus device answered.$N\r\n" + hints(timeout = true))
            sum485 += "Auto-detect: no device answered on IDs ${r.first}-${r.last}"
            return
        }
        val (ls, id) = res
        act.runOnUiThread {
            baudIn.setText(ls.baud.toString())
            format = "8${ls.parity}${ls.stop}"; fmtBtn.text = format
            idIn.setText(id.toString()); save()
        }
        console.print("$G✔ Found: ID $id at ${ls.baud} 8${ls.parity}${ls.stop}$N – settings filled in. Next: BUS SCAN or READ.\r\n\r\n")
        sum485 += "Auto-detect: device ID $id answers at ${ls.baud} baud 8${ls.parity}${ls.stop}"
    }

    private fun busScan(link: Link) {
        val r = ids()
        val tmo = if (baud <= 4800) 400 else 200
        console.print("Scanning IDs ${r.first}-${r.last} (${tmo} ms each)…\r\n")
        val sb = StringBuilder()
        val found = Modbus.scan(link, r, tmo, ::stopped) { id, res ->
            if (res != null) {
                val line = "ID %-3d %s".format(id, Modbus.describe(res))
                console.print("$G  ✔ $line$N\r\n"); sb.append(line).append('\n')
            } else if (id % 16 == 0) console.print("$D  … $id$N\r\n")
        }
        val msg = if (found.isEmpty()) "Bus scan ${r.first}-${r.last} @ $baud $format: NO devices answered" else "Bus scan ${r.first}-${r.last} @ $baud $format: ${found.size} device(s): ${found.joinToString(", ")}"
        console.print((if (found.isEmpty()) R else G) + msg + N + "\r\n" + (if (found.isEmpty()) hints(timeout = true) else "") + "\r\n")
        sum485 += msg
        log485 += "Bus scan" to (sb.toString() + msg)
    }

    private fun readOnce(link: Link): Boolean {
        val id = idIn.text.toString().toIntOrNull() ?: 1
        val fc = fcIn.text.toString().toIntOrNull()?.takeIf { it in 1..4 } ?: 3
        val reg = regIn.text.toString().toIntOrNull() ?: 0
        val cnt = (cntIn.text.toString().toIntOrNull() ?: 10).coerceIn(1, 125)
        val req = Modbus.readRequest(id, fc, reg, cnt)
        val (r, raw) = Modbus.transact(link, req, if (baud <= 4800) 800 else 500)
        console.print("${D}TX ${Modbus.hex(req)}$N\r\n${D}RX ${Modbus.hex(raw)}$N\r\n")
        val head = "ID $id ${Modbus.fcName(fc)} reg $reg ×$cnt: ${Modbus.describe(r)}"
        console.print((if (r is Modbus.Result.Ok) G else R) + head + N + "\r\n")
        val body = StringBuilder(head).append('\n')
        if (r is Modbus.Result.Ok) {
            val regs = Modbus.regs(r.data)
            val t = Modbus.interpretations(regs).replace("[", "reg ").let { s ->
                // label with real register numbers
                Regex("""reg (\d+)]""").replace(s) { m -> "reg ${reg + m.groupValues[1].toInt()}]" }
            }
            console.print(t); body.append(t.replace("\r", ""))
        } else {
            if (r is Modbus.Result.Exception && r.code == 2) console.print("${Y}Tip: register maps are often written 1-based (40001 = register 0). Try REGISTER ${maxOf(0, reg - 1)} or a smaller COUNT.$N\r\n")
            console.print(hints(timeout = r is Modbus.Result.Timeout, crc = r is Modbus.Result.CrcError))
        }
        console.print("\r\n")
        log485 += "Read ID $id reg $reg" to body.toString()
        return r is Modbus.Result.Ok
    }

    private fun poll(link: Link) {
        var n = 0; var ok = 0; var tmo = 0; var crc = 0; var exc = 0; var tsum = 0L
        val id = idIn.text.toString().toIntOrNull() ?: 1
        val fc = fcIn.text.toString().toIntOrNull()?.takeIf { it in 1..4 } ?: 3
        val reg = regIn.text.toString().toIntOrNull() ?: 0
        val cnt = (cntIn.text.toString().toIntOrNull() ?: 2).coerceIn(1, 125)
        console.print("Polling ID $id every second – watch for dropouts (STOP to end)…\r\n")
        while (!stopReq) {
            val (r, _) = Modbus.transact(link, Modbus.readRequest(id, fc, reg, cnt), 600)
            n++
            when (r) { is Modbus.Result.Ok -> { ok++; tsum += r.ms }; is Modbus.Result.Timeout -> tmo++; is Modbus.Result.CrcError, is Modbus.Result.Garbled -> crc++; is Modbus.Result.Exception -> exc++ }
            val v = if (r is Modbus.Result.Ok) Modbus.regs(r.data).joinToString(" ") else Modbus.describe(r)
            console.print(String.format(Locale.US, "%s#%-4d %s%s\r\n", if (r is Modbus.Result.Ok) G else R, n, v, N))
            Thread.sleep(1000)
        }
        val s = String.format(Locale.US, "Poll ID %d: %d requests, %d OK (%.1f%%), %d timeouts, %d CRC/garbled, %d exceptions, avg reply %d ms",
            id, n, ok, if (n > 0) ok * 100.0 / n else 0.0, tmo, crc, exc, if (ok > 0) tsum / ok else 0)
        console.print("$C$s$N\r\n"); sum485 += s
        if (n > 0 && ok < n) console.print(hints(timeout = tmo > 0, crc = crc > 0))
    }

    /** Sensor list: name, id, fc, reg, type, scale, unit, min, max */
    data class Sensor(val name: String, val id: Int, val fc: Int, val reg: Int, val type: Modbus.Type, val scale: Double, val unit: String, val min: Double?, val max: Double?)

    private fun parseSensors(text: String): List<Sensor> = text.lines().mapNotNull { l ->
        val t = l.substringBefore('#').trim(); if (t.isEmpty()) return@mapNotNull null
        val p = t.split(',').map { it.trim() }
        if (p.size < 4) return@mapNotNull null
        val type = when (p.getOrElse(4) { "u16" }.lowercase()) {
            "s16", "int16" -> Modbus.Type.S16; "u32", "uint32" -> Modbus.Type.U32; "s32", "int32" -> Modbus.Type.S32
            "f32", "float" -> Modbus.Type.F32; "f32cdab", "float_cdab", "f32sw" -> Modbus.Type.F32_CDAB; else -> Modbus.Type.U16
        }
        Sensor(p[0], p[1].toIntOrNull() ?: return@mapNotNull null, p[2].toIntOrNull() ?: 3, p[3].toIntOrNull() ?: return@mapNotNull null, type,
            p.getOrNull(5)?.toDoubleOrNull() ?: 1.0, p.getOrElse(6) { "" }, p.getOrNull(7)?.toDoubleOrNull(), p.getOrNull(8)?.toDoubleOrNull())
    }

    private val sensorTemplate = """
        # ECO-I sensor list – one line per value. Edit to match the sensor manuals / ECO-I config.
        # name, slave id, function (3=holding 4=input), register (0-based), type (u16 s16 u32 s32 f32 f32cdab), scale, unit, min, max
        Water level, 1, 3, 0, f32, 1, m, 0, 30
        Rainfall, 2, 3, 0, u16, 0.1, mm, 0, 500
        Battery, 3, 4, 0, u16, 0.01, V, 11, 15
    """.trimIndent()

    private fun sensorMenu(anchor: View) {
        val pm = PopupMenu(act, anchor)
        pm.menu.add(0, 1, 1, "READ ALL SENSORS"); pm.menu.add(0, 2, 2, "Edit sensor list…")
        pm.menu.add(0, 3, 3, "Load list from box"); pm.menu.add(0, 4, 4, "Save list to box")
        pm.setOnMenuItemClickListener { when (it.itemId) {
            1 -> job("Read sensors") { readSensors(it) }
            2 -> editSensors()
            3 -> boxSensors(load = true)
            4 -> boxSensors(load = false)
        }; true }
        pm.show()
    }

    private fun editSensors() {
        val e = EditText(act).apply {
            setText(prefs.getString("mb_sensors", sensorTemplate)); typeface = Neo.MONO; textSize = 11f; minLines = 8
            setHorizontallyScrolling(true); gravity = Gravity.TOP
        }
        AlertDialog.Builder(act).setTitle("Sensor list").setView(e)
            .setPositiveButton("SAVE") { _, _ -> prefs.edit().putString("mb_sensors", e.text.toString()).apply(); host.toast("${parseSensors(e.text.toString()).size} sensors saved") }
            .setNeutralButton("TEMPLATE") { _, _ -> prefs.edit().putString("mb_sensors", sensorTemplate).apply(); editSensors() }
            .setNegativeButton("CANCEL", null).show()
    }

    private fun box(): BoxClient = act.prefs().let {
        BoxClient(it.getString("box_link", TerminalPage.DEFAULT_BOX)!!, it.getString("box_pass", "")!!)
    }

    private fun boxSensors(load: Boolean) {
        thread {
            try {
                if (load) {
                    val txt = String(box().download("eco-i-sensors.txt"))
                    prefs.edit().putString("mb_sensors", txt).apply()
                    console.print("${G}Loaded ${parseSensors(txt).size} sensors from box (eco-i-sensors.txt)$N\r\n")
                } else {
                    box().upload("eco-i-sensors.txt", prefs.getString("mb_sensors", sensorTemplate)!!.toByteArray())
                    console.print("${G}Saved sensor list to box as eco-i-sensors.txt$N\r\n")
                }
            } catch (e: Exception) { console.print("${R}Box: ${e.message}$N\r\n") }
        }
    }

    private fun readSensors(link: Link) {
        val list = parseSensors(prefs.getString("mb_sensors", sensorTemplate)!!)
        if (list.isEmpty()) { console.print("${Y}Sensor list is empty – SENSORS ▾ › Edit sensor list$N\r\n"); return }
        val sb = StringBuilder(String.format(Locale.US, "%-18s %4s %6s %14s  %-6s %7s  %s\n", "SENSOR", "ID", "REG", "VALUE", "UNIT", "REPLY", "STATUS"))
        var bad = 0
        for (s in list) {
            if (stopReq) break
            val (r, _) = Modbus.transact(link, Modbus.readRequest(s.id, s.fc, s.reg, s.type.regs), if (baud <= 4800) 800 else 500)
            var value = "–"; var status: String
            if (r is Modbus.Result.Ok) {
                val v = Modbus.value(Modbus.regs(r.data), 0, s.type)?.times(s.scale)
                value = v?.let { Modbus.num(it) } ?: "–"
                status = when {
                    v == null || v.isNaN() -> "BAD VALUE"
                    s.min != null && v < s.min -> "LOW (< ${Modbus.num(s.min)}) – check sensor"
                    s.max != null && v > s.max -> "HIGH (> ${Modbus.num(s.max)}) – check sensor"
                    else -> "OK"
                }
            } else status = when (r) {
                is Modbus.Result.Timeout -> "NO REPLY – sensor off/wiring/ID"
                is Modbus.Result.Exception -> "EXCEPTION ${r.code} – ${Modbus.exceptionText(r.code)}"
                is Modbus.Result.CrcError -> "CRC ERROR – noise/baud"
                else -> "GARBLED"
            }
            if (status != "OK") bad++
            val line = String.format(Locale.US, "%-18s %4d %6d %14s  %-6s %5s ms  %s", s.name.take(18), s.id, s.reg, value, s.unit, if (r is Modbus.Result.Ok) r.ms.toString() else "–", status)
            console.print((if (status == "OK") G else R) + line + N + "\r\n")
            sb.append(line).append('\n')
        }
        val msg = "Sensors: ${list.size - bad}/${list.size} OK" + if (bad > 0) ", $bad with problems" else ""
        console.print("$C$msg$N\r\n\r\n"); sum485 += msg
        log485 += "Sensor readings" to sb.toString()
    }

    private fun monitor(link: Link) {
        console.print("Listening on the bus (no transmit). Shows every request/reply between the ECO-I and its sensors. STOP to end.\r\n")
        val buf = java.io.ByteArrayOutputStream()
        val chunk = ByteArray(512)
        var lastReq: ByteArray? = null
        var lastReqAt = 0L
        val stats = HashMap<Int, IntArray>()   // id → [requests, replies, exceptions, unanswered, totalMs]
        var noise = 0; var frames = 0
        val gap = maxOf(15, (35_000 / baud) + 5)
        val sb = StringBuilder()
        while (!stopReq) {
            val n = link.read(chunk, gap)
            if (n > 0) { buf.write(chunk, 0, n); if (buf.size() < 600) continue }
            if (buf.size() == 0) continue
            val (fr, used) = Modbus.splitFrames(buf.toByteArray(), flush = true)
            val rest = buf.toByteArray().copyOfRange(used, buf.size()); buf.reset(); buf.write(rest)
            val now = System.currentTimeMillis()
            for (f in fr) {
                frames++
                val line = Modbus.decodeFrame(f, lastReq)
                val id = f[0].toInt() and 0xFF
                val st = stats.getOrPut(id) { IntArray(5) }
                val okFrame = Modbus.crcOk(f) && f.size >= 4
                if (!okFrame) noise++
                else if (Modbus.isRequest(f) && (lastReq == null || !f.contentEquals(lastReq) || now - lastReqAt > 5)) {
                    lastReq?.let { pr -> if (now - lastReqAt < 5000) stats[pr[0].toInt() and 0xFF]?.let { s -> if (s[0] > s[1] + s[2] + s[3]) s[3]++ } }
                    st[0]++; lastReq = f; lastReqAt = now
                } else if (okFrame) {
                    if ((f[1].toInt() and 0x80) != 0) st[2]++ else st[1]++
                    st[4] += (now - lastReqAt).toInt()
                }
                val ts = java.text.SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(java.util.Date(now))
                console.print("$D$ts$N " + (if (!okFrame || line.contains("⚠") || line.contains("EXCEPTION")) R else if (line.contains("←")) G else C) + line + N + "\r\n")
                if (sb.length < 200_000) sb.append(ts).append(' ').append(line).append('\n')
            }
        }
        val s = StringBuilder("Monitor summary: $frames frames, $noise bad/noise\n")
        stats.toSortedMap().forEach { (id, v) ->
            if (v[0] + v[1] + v[2] > 0) s.append(String.format(Locale.US, "  ID %-3d requests %d, replies %d, exceptions %d, unanswered %d%s\n",
                id, v[0], v[1], v[2], v[3], if (v[1] > 0) ", ~" + (v[4] / v[1]) + " ms" else ""))
        }
        console.print(C + s.toString().replace("\n", "\r\n") + N)
        if (noise > 0) console.print(hints(timeout = false, crc = true))
        sum485 += s.lines().first()
        log485 += "Bus monitor" to (s.toString() + "\n" + sb)
    }

    private fun hints(timeout: Boolean, crc: Boolean = false): String = buildString {
        append(Y)
        if (timeout) {
            append("  Check: 1) A/B swapped? (try swapping 485A/485B)  2) baud/format & slave ID match the device\r\n")
            append("         3) sensor powered? 4) GND connected  5) only ONE master on the bus (disconnect the ECO-I while testing)\r\n")
        }
        if (crc) {
            append("  CRC/noise: wrong baud or parity, missing 120Ω termination at both ends, long unshielded cable,\r\n")
            append("             shield not grounded, or two devices with the same ID answering together\r\n")
        }
        append(N)
    }

    private fun save485() {
        if (log485.isEmpty() && sum485.isEmpty()) { host.toast("Nothing to save yet – run BUS SCAN / READ / SENSORS first"); return }
        val r = Report("RS485 SENSOR TROUBLESHOOTING REPORT", baseFields() + listOf("Port" to portBtn.text.toString().removeSuffix(" ▾"), "Line" to "$baud $format, Modbus RTU"),
            sum485.toList(), log485.toList())
        savePdf(r, "RS485-${RouterConsole.safeName(siteIn.text.toString().ifEmpty { "site" })}-${RouterConsole.stamp()}", null)
    }

    // ------------------------------------------------------------ RS232 router report

    private fun grabConfig(link: Link, ai: Boolean = false) {
        val o = RouterConsole.Options(vendor, userIn.text.toString().trim(), passIn.text.toString(), enIn.text.toString(), hideSecrets)
        console.print("Waking console and logging in (${if (vendor == RouterConsole.Vendor.AUTO) "auto-detect" else vendor.label})…\r\n")
        val rc = RouterConsole(link, { console.print("$D$it$N\r\n") }, ::stopped)
        val res = rc.grab(o) { i, n, c -> if (i < n) console.print("${C}[${i + 1}/$n] $c$N\r\n") }
        link.close()   // console is no longer needed – free the port while Claude works
        console.print("$G✔ ${res.vendor.label} ${res.role}  ${res.hostname}  ${res.model}  ${res.version}  S/N ${res.serial}$N\r\n")
        res.problems.forEach { console.print("$Y⚠ $it$N\r\n") }

        // ---- Claude analysis
        var analysis: ConfigAnalyst.Analysis? = null
        var modelName = ""
        if (ai) {
            val key = prefs.getString("maya_key", "") ?: ""
            val model = prefs.getString("maya_model", MayaClient.MODELS[0].first)!!
            modelName = MayaClient.MODELS.firstOrNull { it.first == model }?.second ?: model
            if (key.isEmpty()) {
                console.print("$Y⚠ No Claude API key – set it in MAYA › ☰ MENU › Set API key. Saving the report without analysis.$N\r\n")
            } else if (!stopReq) {
                console.print("\r\n$C◆ Claude ($modelName) is reading the configuration… (secrets are masked before sending)$N\r\n\r\n")
                try {
                    analysis = ConfigAnalyst.analyze(key, model, res, aiLang, client = { aiClient = it }) { t -> console.print(t.replace("\n", "\r\n")) }
                    console.print("\r\n\r\n$G✔ Analysis done (${analysis.sections.size} sections)$N\r\n")
                } catch (e: Exception) {
                    console.print("\r\n$R✘ Claude analysis failed: ${e.message}. Saving the report without it.$N\r\n")
                } finally { aiClient = null }
            }
        }

        val fields = baseFields() + listOf(
            "Device" to res.vendor.label, "Role" to res.role, "Hostname" to res.hostname, "Model" to res.model, "Software" to res.version,
            "Serial no." to res.serial, "Connection" to "${link.description}, $baud $format (console)",
            "Secrets" to if (hideSecrets) "hidden (passwords/keys replaced with <hidden>)" else "NOT hidden – keep this report private") +
            (if (analysis != null) listOf("Analysis" to "Claude $modelName") else emptyList())
        val summary = ArrayList<String>()
        summary += "${res.sections.size} commands collected from ${res.hostname.ifEmpty { "the device" }}."
        res.sections.filter { it.output.startsWith("(command not supported") }.forEach { summary += "Not supported on this model: ${it.command}" }
        summary += res.problems
        val note = if (aiLang == "EN") "Written by Claude ($modelName) from the console output below. Check it before relying on it."
            else "Ditulis oleh Claude ($modelName) berdasarkan output console di bawah. Sila semak sebelum digunakan."
        val report = Report("NETWORK DEVICE CONFIGURATION REPORT", fields, summary, res.sections.map { it.command to it.output.ifBlank { "(no output)" } },
            analysis?.sections ?: emptyList(), if (analysis != null) note else "")
        val base = "${res.vendor.label}-${RouterConsole.safeName(res.hostname)}-${RouterConsole.stamp()}"
        // the raw config as a .txt too (handy for restore / diff), with the analysis on top
        val txt = (analysis?.let { it.raw + "\n\n==========\n\n" } ?: "") + res.sections.joinToString("\n\n") { "### ${it.command}\n${it.output}" }
        savePdf(report, base, txt)
    }

    private fun baseFields() = listOf("Project" to projectIn.text.toString(), "Site" to siteIn.text.toString(),
        "DevOps Engineer" to techIn.text.toString(), "Date" to java.text.SimpleDateFormat("d MMM yyyy HH:mm", Locale.US).format(java.util.Date()))

    private fun savePdf(r: Report, base: String, txt: String?) {
        thread {
            try {
                val bytes = java.io.ByteArrayOutputStream().also { PdfReport.write(r, it) }.toByteArray()
                val (uri, path) = PdfReport.saveToDownloads(act, "$base.pdf", "application/pdf") { it.write(bytes) }
                lastPdf = uri; lastName = "$base.pdf"; lastBytes = bytes
                console.print("$G📄 PDF saved: $path$N\r\n")
                if (txt != null) {
                    val (_, p2) = PdfReport.saveToDownloads(act, "$base.txt", "text/plain") { it.write(txt.toByteArray()) }
                    console.print("$G   config text: $p2$N\r\n")
                }
                console.print("${D}OPEN PDF · SHARE · UPLOAD TO BOX$N\r\n\r\n")
            } catch (e: Exception) { console.print("${R}PDF error: ${e.message}$N\r\n") }
        }
    }

    private fun openLast() {
        val u = lastPdf ?: run { host.toast(if (lastName.isEmpty()) "No report yet" else "Saved in app folder – open with Files app"); return }
        try { act.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(u, "application/pdf").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
        catch (e: Exception) { host.toast("No PDF viewer installed") }
    }

    private fun shareLast() {
        val u = lastPdf ?: run { host.toast("No report yet"); return }
        act.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, u)
            .putExtra(Intent.EXTRA_SUBJECT, lastName).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share report"))
    }

    private fun uploadLast() {
        val b = lastBytes ?: run { host.toast("No report yet"); return }
        thread {
            try { box().upload(lastName, b); console.print("${G}Uploaded $lastName to box$N\r\n") }
            catch (e: Exception) { console.print("${R}Box upload failed: ${e.message}$N\r\n") }
        }
    }
}
