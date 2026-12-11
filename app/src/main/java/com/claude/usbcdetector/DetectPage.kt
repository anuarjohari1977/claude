package com.claude.usbcdetector

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import java.util.Locale

/** Tab 1: what is plugged into the USB-C port and which wired networks are up. */
class DetectPage(private val act: Activity, private val host: Host) {

    private val container = act.vCol()
    val view: View = ScrollView(act).apply {
        isFillViewport = true
        addView(container.apply { setPadding(act.dp(16), act.dp(4), act.dp(16), act.dp(32)) })
    }
    private var report = StringBuilder()

    private enum class Status { OK, WARN, NONE }

    fun render(scan: ScanResult) {
        container.removeAllViews()
        report = StringBuilder()
        report.append("Anuar-TUNNEL USB report – ${scan.time}\n")
        report.append("Device: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n")

        // ---- summary tiles
        val tiles = act.hRow()
        tiles.addView(tile("SERIAL", scan.serial.size.toString(), scan.serial.isNotEmpty()), act.lp(0, wrap(), 1f, r = 8))
        tiles.addView(tile("USB NET", scan.network.size.toString(), scan.network.isNotEmpty()), act.lp(0, wrap(), 1f, r = 8))
        val up = scan.links.count { it.addresses.isNotEmpty() }
        tiles.addView(tile("LINKS UP", up.toString(), up > 0), act.lp(0, wrap(), 1f, r = 8))
        tiles.addView(tile("USB TOTAL", scan.devices.size.toString(), scan.devices.isNotEmpty()), act.lp(0, wrap(), 1f))
        container.addView(tiles, act.lp(match(), wrap(), t = 8))

        val toolbar = act.hRow()
        toolbar.addView(act.neoText("SCAN ${scan.time} · USB HOST ${if (scan.hostSupported) "OK" else "NOT REPORTED"}", 9f, Neo.MUTED),
            act.lp(0, wrap(), 1f))
        toolbar.addView(act.neoButton("COPY REPORT") { copyReport() }, act.lp(wrap(), wrap(), r = 8))
        toolbar.addView(act.neoButton("RESCAN", primary = true) { host.rescan(); host.toast("Rescanned") })
        container.addView(toolbar, act.lp(match(), wrap(), t = 10))
        report.append("Summary: serial ${scan.serial.size}, USB network ${scan.network.size}, wired links ${scan.links.size} ($up with IP), USB devices ${scan.devices.size}, USB host ${scan.hostSupported}\n")

        if (scan.devices.isEmpty()) {
            note("Plug a device into the USB-C port. Some tablets need OTG switched on in Settings, or a USB-C OTG adapter.")
        }

        // ---- serial
        section("Serial devices", scan.serial.size)
        if (scan.serial.isEmpty()) note("No USB serial device. Arduino, ESP32, Raspberry Pi Pico and FTDI / CP210x / CH340 / PL2303 adapters appear here.")
        for (d in scan.serial) deviceCard(d, d.info.serial!!, Status.OK, serialAction = true)

        // ---- network adapters
        section("USB network adapters", scan.network.size)
        if (scan.network.isEmpty()) note("No USB network adapter. USB-C Ethernet adapters, docks with Ethernet and phones with USB tethering appear here.")
        for (d in scan.network) deviceCard(d, d.info.network!!, Status.OK, serialAction = false)

        // ---- links
        section("Wired network links", scan.links.size)
        if (scan.links.isEmpty()) {
            note(
                if (scan.network.isNotEmpty())
                    "An adapter is plugged in but Android has not started a wired network on it yet. Check the cable goes to a router. If nothing appears after a minute, this tablet may not have a driver for that adapter chip."
                else "No wired network is active."
            )
        }
        for (l in scan.links) linkCard(l)
        for (k in scan.kernelInterfaces) {
            card(
                k.name, "Kernel network interface", if (k.isUp) Status.WARN else Status.NONE,
                listOf("State" to if (k.isUp) "Up" else "Down", "Addresses" to k.addresses.joinToString("\n").ifEmpty { "none" }),
                note = "Exists at system level but Android does not manage it as a network. rndis0 / ncm0 usually mean the tablet itself is sharing its connection over USB."
            )
        }

        // ---- other
        if (scan.other.isNotEmpty()) {
            section("Other USB devices", scan.other.size)
            for (d in scan.other) deviceCard(d, "Not a serial or network device", Status.NONE, serialAction = false)
        }
    }

    // ------------------------------------------------------------ cards

    private fun deviceCard(d: ScannedDevice, kind: String, status: Status, serialAction: Boolean) {
        val dev = d.device
        val needsPermission = Build.VERSION.SDK_INT >= 29 && !host.usbManager.hasPermission(dev)
        val lines = mutableListOf<Pair<String, String>>()
        lines += "Detected as" to kind
        lines += "VID:PID" to String.format(Locale.US, "%04X:%04X", dev.vendorId, dev.productId)
        dev.manufacturerName?.let { lines += "Maker" to it }
        lines += "USB version" to dev.version
        lines += "Serial no." to serialNumberOf(dev, needsPermission)
        lines += "Path" to dev.deviceName
        lines += "Interfaces" to UsbClassifier.describeInterfaces(dev)

        val actions = mutableListOf<View>()
        if (serialAction) actions += act.neoButton("▶ OPEN IN TERMINAL", primary = true) { host.openSerialInTerminal(dev) }
        if (needsPermission) actions += act.neoButton("ALLOW ACCESS") { host.requestUsbAccess(dev) }

        card(d.name, kind, status, lines, d.info.notes.joinToString("\n").ifEmpty { null }, actions)
    }

    private fun linkCard(l: NetworkInspector.WiredLink) {
        val lines = mutableListOf<Pair<String, String>>()
        lines += "Type" to l.transports
        lines += "IP" to l.addresses.joinToString("\n").ifEmpty { "none yet" }
        if (l.gateways.isNotEmpty()) lines += "Gateway" to l.gateways.joinToString("\n")
        if (l.dns.isNotEmpty()) lines += "DNS" to l.dns.joinToString("\n")
        lines += "Internet" to when {
            l.validated -> "Working"
            l.hasInternet -> "Offered, not confirmed"
            else -> "No"
        }
        lines += "Default" to if (l.isDefault) "Yes" else "No"
        if (l.downKbps > 0) lines += "Speed" to "${formatSpeed(l.downKbps)} ↓  ${formatSpeed(l.upKbps)} ↑"
        l.mtu?.takeIf { it > 0 }?.let { lines += "MTU" to it.toString() }

        val actions = mutableListOf<View>()
        l.gateways.firstOrNull { !it.contains(':') }?.let { gw ->
            actions += act.neoButton("▶ OPEN ROUTER PAGE", primary = true) { host.openInBrowser("http://$gw") }
        }
        card(
            l.interfaceName ?: "wired", if (l.addresses.isNotEmpty()) "Connected" else "Link present, waiting for address",
            if (l.validated) Status.OK else Status.WARN, lines, null, actions
        )
    }

    private fun serialNumberOf(d: android.hardware.usb.UsbDevice, needsPermission: Boolean): String {
        if (needsPermission) return "Tap ALLOW ACCESS"
        return try { d.serialNumber ?: "Not reported" } catch (e: SecurityException) { "Tap ALLOW ACCESS" }
    }

    // ------------------------------------------------------------ building blocks

    private fun tile(title: String, value: String, on: Boolean): View {
        val c = act.vCol().apply {
            background = act.panel(if (on) Neo.PANEL_HI else Neo.PANEL, if (on) Neo.NEON_DIM else Neo.LINE, 12)
            setPadding(act.dp(14), act.dp(10), act.dp(14), act.dp(12))
        }
        c.addView(act.label(title))
        c.addView(act.neoText(value, 18f, if (on) Neo.NEON else Neo.OFF, bold = true, glow = on))
        return c
    }

    private fun section(title: String, count: Int) {
        val row = act.hRow().apply { setPadding(act.dp(2), act.dp(22), 0, act.dp(8)) }
        row.addView(act.neoText("◢ ", 12f, Neo.NEON, bold = true))
        row.addView(act.label("$title  [$count]"))
        row.addView(View(act).apply { setBackgroundColor(Neo.LINE) }, act.lp(0, act.dp(1), 1f, l = 10))
        container.addView(row, act.lp(match(), wrap()))
        report.append("\n== $title ($count) ==\n")
    }

    private fun note(text: String) {
        container.addView(act.neoText(text, 10.5f, Neo.MUTED).apply {
            background = act.panel(Neo.BG_2, Neo.LINE, 8)
            setPadding(act.dp(14), act.dp(12), act.dp(14), act.dp(12))
            setLineSpacing(0f, 1.15f)
        }, act.lp(match(), wrap(), b = 8))
        report.append(text).append('\n')
    }

    private fun card(
        title: String,
        subtitle: String?,
        status: Status,
        lines: List<Pair<String, String>>,
        note: String? = null,
        actions: List<View> = emptyList()
    ) {
        val color = when (status) { Status.OK -> Neo.NEON; Status.WARN -> Neo.AMBER; Status.NONE -> Neo.OFF }
        val card = act.vCol().apply {
            background = act.panel(Neo.PANEL, if (status == Status.OK) Neo.NEON_DIM else Neo.LINE, 14)
            setPadding(act.dp(16), act.dp(12), act.dp(16), act.dp(14))
        }
        val head = act.hRow()
        head.addView(act.dot(color, 9), act.lp(act.dp(9), act.dp(9), r = 10))
        head.addView(act.neoText(title, 12.5f, Neo.TEXT, bold = true), act.lp(0, wrap(), 1f))
        card.addView(head)
        if (subtitle != null) {
            card.addView(act.neoText(subtitle, 10f, color, glow = status == Status.OK).apply {
                setPadding(act.dp(19), act.dp(2), 0, act.dp(8))
            })
        }
        for ((k, v) in lines) {
            val r = act.hRow(Gravity.TOP).apply { setPadding(0, act.dp(2), 0, act.dp(2)) }
            r.addView(act.neoText(k.uppercase(), 9f, Neo.MUTED), act.lp(act.dp(96), wrap()))
            r.addView(act.neoText(v, 10.5f, Neo.TEXT).apply { setTextIsSelectable(true) }, act.lp(0, wrap(), 1f))
            card.addView(r)
        }
        if (note != null) card.addView(act.neoText(note, 10f, Neo.AMBER).apply { setPadding(0, act.dp(8), 0, 0) })
        if (actions.isNotEmpty()) {
            val ar = act.hRow()
            actions.forEachIndexed { i, v -> ar.addView(v, act.lp(wrap(), wrap(), r = if (i < actions.size - 1) 8 else 0)) }
            card.addView(ar, act.lp(match(), wrap(), t = 10))
        }
        container.addView(card, LinearLayout.LayoutParams(match(), wrap()).apply { bottomMargin = act.dp(10) })

        report.append("- ").append(title)
        if (subtitle != null) report.append(" (").append(subtitle).append(")")
        report.append('\n')
        for ((k, v) in lines) report.append("    ").append(k).append(": ").append(v.replace("\n", "\n      ")).append('\n')
        if (note != null) report.append("    Note: ").append(note).append('\n')
    }

    private fun copyReport() {
        val cb = act.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cb.setPrimaryClip(ClipData.newPlainText("Anuar-TUNNEL USB report", report.toString()))
        if (Build.VERSION.SDK_INT < 33) host.toast("Report copied")
    }

    private fun formatSpeed(kbps: Int): String = when {
        kbps >= 1_000_000 -> String.format(Locale.US, "%.1f Gbps", kbps / 1_000_000.0)
        kbps >= 1_000 -> String.format(Locale.US, "%.0f Mbps", kbps / 1_000.0)
        else -> "$kbps kbps"
    }
}
