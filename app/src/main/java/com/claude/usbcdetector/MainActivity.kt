package com.claude.usbcdetector

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    companion object {
        private const val ACTION_USB_PERMISSION = "com.claude.usbcdetector.USB_PERMISSION"

        private val BG = Color.parseColor("#F4F6F9")
        private val CARD = Color.WHITE
        private val BORDER = Color.parseColor("#E2E6EC")
        private val TEXT = Color.parseColor("#1B1F24")
        private val MUTED = Color.parseColor("#5F6B7A")
        private val ACCENT = Color.parseColor("#1565C0")
        private val GREEN = Color.parseColor("#2E7D32")
        private val AMBER = Color.parseColor("#EF8F00")
        private val GREY = Color.parseColor("#9AA4B2")
    }

    private enum class Status { OK, WARN, NONE }

    private lateinit var usbManager: UsbManager
    private lateinit var connectivity: ConnectivityManager
    private lateinit var container: LinearLayout

    private val handler = Handler(Looper.getMainLooper())
    private val refreshTask = Runnable { refresh() }
    private var report = StringBuilder()
    private var networkCallbackRegistered = false
    private var receiverRegistered = false

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> toast("USB device connected")
                UsbManager.ACTION_USB_DEVICE_DETACHED -> toast("USB device removed")
                ACTION_USB_PERMISSION -> {
                    if (!intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) {
                        toast("Access was not granted")
                    }
                }
            }
            refreshSoon()
        }
    }

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = refreshSoon()
        override fun onLost(network: Network) = refreshSoon()
        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) = refreshSoon()
    }

    // ---------------------------------------------------------------- lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        usbManager = getSystemService(Context.USB_SERVICE) as UsbManager
        connectivity = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        setContentView(buildLayout())
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            addAction(ACTION_USB_PERMISSION)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(usbReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(usbReceiver, filter)
        }
        receiverRegistered = true

        try {
            val request = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
                .apply { if (Build.VERSION.SDK_INT >= 31) addTransportType(NetworkCapabilities.TRANSPORT_USB) }
                .build()
            connectivity.registerNetworkCallback(request, networkCallback)
            networkCallbackRegistered = true
        } catch (e: Exception) {
            networkCallbackRegistered = false
        }
        refresh()
    }

    override fun onStop() {
        if (receiverRegistered) {
            try { unregisterReceiver(usbReceiver) } catch (e: Exception) {}
            receiverRegistered = false
        }
        if (networkCallbackRegistered) {
            try { connectivity.unregisterNetworkCallback(networkCallback) } catch (e: Exception) {}
            networkCallbackRegistered = false
        }
        handler.removeCallbacks(refreshTask)
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        refreshSoon()
    }

    private fun refreshSoon() {
        handler.removeCallbacks(refreshTask)
        handler.postDelayed(refreshTask, 400)
    }

    // ---------------------------------------------------------------- layout

    private fun buildLayout(): View {
        val scroll = ScrollView(this).apply {
            fitsSystemWindows = true
            setBackgroundColor(BG)
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(32))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(this).apply {
            text = getString(R.string.app_name)
            textSize = 22f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(TEXT)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(smallButton("Copy report") { copyReport() })
        header.addView(smallButton("Refresh") { refresh(); toast("Refreshed") })
        root.addView(header)

        container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(container)
        scroll.addView(root)
        return scroll
    }

    // ---------------------------------------------------------------- scan + render

    private fun refresh() {
        handler.removeCallbacks(refreshTask)

        val devices: List<UsbDevice> = try {
            usbManager.deviceList?.values?.sortedBy { it.deviceName }.orEmpty()
        } catch (e: Exception) {
            emptyList()
        }
        val analysed = devices.map { it to UsbClassifier.classify(it) }
        val serialDevices = analysed.filter { it.second.serial != null }
        val networkDevices = analysed.filter { it.second.network != null }
        val otherDevices = analysed.filter { it.second.serial == null && it.second.network == null }

        val links = NetworkInspector.wiredLinks(connectivity)
        val kernelIfaces = NetworkInspector.kernelInterfaces(links.mapNotNull { it.interfaceName }.toSet())

        container.removeAllViews()
        report = StringBuilder()
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        report.append("USB-C Detector report – $now\n")
        report.append("Device: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n")

        // Summary
        val hostSupported = packageManager.hasSystemFeature(PackageManager.FEATURE_USB_HOST)
        val linksUp = links.count { it.addresses.isNotEmpty() }
        val anyFound = serialDevices.isNotEmpty() || networkDevices.isNotEmpty() || links.isNotEmpty()
        section("Summary")
        card(
            title = if (anyFound) "Something detected" else "Nothing detected yet",
            subtitle = "Last checked $now",
            status = if (anyFound) Status.OK else Status.NONE,
            lines = listOf(
                "USB host (OTG)" to if (hostSupported) "Supported" else "Not reported by this tablet",
                "USB devices" to devices.size.toString(),
                "Serial ports" to serialDevices.size.toString(),
                "USB network adapters" to networkDevices.size.toString(),
                "Wired network links" to "${links.size} (${linksUp} with an IP address)"
            ),
            note = if (devices.isEmpty()) "Plug a device into the USB-C port. Some tablets need OTG turned on in Settings, or a USB-C OTG adapter." else null
        )

        // Serial
        section("Serial devices", serialDevices.size)
        if (serialDevices.isEmpty()) {
            emptyNote("No USB serial device found. Arduino, ESP32, Raspberry Pi Pico, and FTDI / CP210x / CH340 / PL2303 adapters appear here.")
        }
        for ((d, r) in serialDevices) deviceCard(d, r.serial!!, Status.OK, r.notes)

        // USB network adapters
        section("USB network adapters", networkDevices.size)
        if (networkDevices.isEmpty()) {
            emptyNote("No USB network adapter found. USB-C Ethernet adapters, docks with Ethernet, and phones with USB tethering on appear here.")
        }
        for ((d, r) in networkDevices) deviceCard(d, r.network!!, Status.OK, r.notes)

        // Android network links
        section("Wired network links (Android)", links.size)
        if (links.isEmpty()) {
            emptyNote(
                if (networkDevices.isNotEmpty())
                    "An adapter is plugged in, but Android has not started a wired network on it yet. Check the cable is connected to a router. If nothing appears after a minute, this tablet may not have a driver for that adapter chip."
                else
                    "No wired network is active."
            )
        }
        for (l in links) linkCard(l)
        for (k in kernelIfaces) {
            card(
                title = k.name,
                subtitle = "Kernel network interface",
                status = if (k.isUp) Status.WARN else Status.NONE,
                lines = listOf(
                    "State" to if (k.isUp) "Up" else "Down",
                    "Addresses" to k.addresses.joinToString("\n").ifEmpty { "none" }
                ),
                note = "Present at system level but not managed by Android as a network. rndis0 / ncm0 usually mean the tablet itself is offering USB tethering."
            )
        }

        // Other
        if (otherDevices.isNotEmpty()) {
            section("Other USB devices", otherDevices.size)
            for ((d, r) in otherDevices) deviceCard(d, "Not a serial or network device", Status.NONE, r.notes)
        }
    }

    private fun deviceCard(d: UsbDevice, kind: String, status: Status, notes: List<String>) {
        val needsPermission = Build.VERSION.SDK_INT >= 29 && !usbManager.hasPermission(d)
        val lines = mutableListOf<Pair<String, String>>()
        lines += "Detected as" to kind
        lines += "VID:PID" to String.format(Locale.US, "%04X:%04X", d.vendorId, d.productId)
        d.manufacturerName?.let { lines += "Manufacturer" to it }
        lines += "USB version" to d.version
        lines += "Serial number" to serialNumberOf(d, needsPermission)
        lines += "System path" to d.deviceName
        lines += "Interfaces" to UsbClassifier.describeInterfaces(d)

        val action = if (needsPermission) smallButton("Allow access (shows serial number)") { requestAccess(d) } else null
        card(
            title = d.productName ?: "Unnamed USB device",
            subtitle = kind,
            status = status,
            lines = lines,
            note = notes.joinToString("\n").ifEmpty { null },
            action = action
        )
    }

    private fun linkCard(l: NetworkInspector.WiredLink) {
        val connected = l.addresses.isNotEmpty()
        val lines = mutableListOf<Pair<String, String>>()
        lines += "Type" to l.transports
        lines += "IP addresses" to l.addresses.joinToString("\n").ifEmpty { "none yet" }
        if (l.gateways.isNotEmpty()) lines += "Gateway" to l.gateways.joinToString("\n")
        if (l.dns.isNotEmpty()) lines += "DNS" to l.dns.joinToString("\n")
        lines += "Internet" to when {
            l.validated -> "Working"
            l.hasInternet -> "Offered, not yet confirmed"
            else -> "No"
        }
        lines += "Default network" to if (l.isDefault) "Yes" else "No"
        if (l.downKbps > 0) lines += "Link speed" to "${formatSpeed(l.downKbps)} down / ${formatSpeed(l.upKbps)} up"
        l.mtu?.takeIf { it > 0 }?.let { lines += "MTU" to it.toString() }

        card(
            title = l.interfaceName ?: "Wired network",
            subtitle = if (connected) "Connected" else "Link present, waiting for an address",
            status = if (l.validated) Status.OK else Status.WARN,
            lines = lines
        )
    }

    private fun serialNumberOf(d: UsbDevice, needsPermission: Boolean): String {
        if (needsPermission) return "Tap \"Allow access\" to read it"
        return try {
            d.serialNumber ?: "Not reported by device"
        } catch (e: SecurityException) {
            "Tap \"Allow access\" to read it"
        }
    }

    private fun requestAccess(d: UsbDevice) {
        val intent = Intent(ACTION_USB_PERMISSION).setPackage(packageName)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
        val pending = PendingIntent.getBroadcast(this, d.deviceId, intent, flags)
        try {
            usbManager.requestPermission(d, pending)
        } catch (e: Exception) {
            toast("Could not request access: ${e.message}")
        }
    }

    private fun copyReport() {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("USB-C Detector report", report.toString()))
        if (Build.VERSION.SDK_INT < 33) toast("Report copied")
    }

    // ---------------------------------------------------------------- view helpers

    private fun section(title: String, count: Int? = null) {
        val label = if (count != null) "$title  ($count)" else title
        container.addView(TextView(this).apply {
            text = label
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(MUTED)
            letterSpacing = 0.04f
            setPadding(dp(4), dp(20), dp(4), dp(8))
        })
        report.append("\n== ").append(label).append(" ==\n")
    }

    private fun emptyNote(text: String) {
        container.addView(TextView(this).apply {
            this.text = text
            textSize = 14f
            setTextColor(MUTED)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = cardBackground()
        })
        report.append(text).append('\n')
    }

    private fun card(
        title: String,
        subtitle: String?,
        status: Status,
        lines: List<Pair<String, String>>,
        note: String? = null,
        action: View? = null
    ) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = cardBackground()
        }

        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleRow.addView(View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(
                    when (status) {
                        Status.OK -> GREEN
                        Status.WARN -> AMBER
                        Status.NONE -> GREY
                    }
                )
            }
        }, LinearLayout.LayoutParams(dp(10), dp(10)).apply { rightMargin = dp(10) })
        titleRow.addView(TextView(this).apply {
            text = title
            textSize = 17f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(TEXT)
        })
        card.addView(titleRow)

        if (subtitle != null) {
            card.addView(TextView(this).apply {
                text = subtitle
                textSize = 14f
                setTextColor(ACCENT)
                setPadding(dp(20), dp(2), 0, dp(8))
            })
        }

        for ((label, value) in lines) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(3), 0, dp(3))
            }
            row.addView(TextView(this).apply {
                text = label
                textSize = 13f
                setTextColor(MUTED)
            }, LinearLayout.LayoutParams(dp(150), ViewGroup.LayoutParams.WRAP_CONTENT))
            row.addView(TextView(this).apply {
                text = value
                textSize = 13f
                setTextColor(TEXT)
                setTextIsSelectable(true)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            card.addView(row)
        }

        if (note != null) {
            card.addView(TextView(this).apply {
                text = note
                textSize = 13f
                setTextColor(MUTED)
                setPadding(0, dp(8), 0, 0)
            })
        }
        if (action != null) {
            card.addView(action, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) })
        }

        container.addView(card, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(10) })

        // Plain-text copy for "Copy report"
        report.append("- ").append(title)
        if (subtitle != null) report.append(" (").append(subtitle).append(")")
        report.append('\n')
        for ((label, value) in lines) {
            report.append("    ").append(label).append(": ").append(value.replace("\n", "\n      ")).append('\n')
        }
        if (note != null) report.append("    Note: ").append(note).append('\n')
    }

    private fun cardBackground() = GradientDrawable().apply {
        setColor(CARD)
        cornerRadius = dp(12).toFloat()
        setStroke(dp(1), BORDER)
    }

    private fun smallButton(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 14f
        setOnClickListener { onClick() }
    }

    private fun formatSpeed(kbps: Int): String = when {
        kbps >= 1_000_000 -> String.format(Locale.US, "%.1f Gbps", kbps / 1_000_000.0)
        kbps >= 1_000 -> String.format(Locale.US, "%.0f Mbps", kbps / 1_000.0)
        else -> "$kbps kbps"
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    private fun toast(msg: String) {
        handler.post { Toast.makeText(this, msg, Toast.LENGTH_SHORT).show() }
    }
}
