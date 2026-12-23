package com.claude.usbcdetector

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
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
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity(), Host {

    companion object {
        private const val ACTION_USB_PERMISSION = "com.claude.usbcdetector.USB_PERMISSION"
        private const val EXTRA_ID = "device_id"
        private const val TAB_DETECT = 0
        private const val TAB_TERMINAL = 1
        private const val TAB_TUNNEL = 2
        private const val TAB_VNC = 3
        private const val TAB_SCAN = 4
        private const val TAB_GEO = 5
        private const val TAB_PACKETS = 6
        private const val TAB_BROWSER = 7
        private const val TAB_SERIAL = 8
        private val TAB_NAMES = listOf("DETECT", "TERMINAL", "TUNNEL", "VNC", "SCAN", "IP-GEO", "PACKETS", "BROWSER", "RS485/232")
    }

    override lateinit var usbManager: UsbManager
    override lateinit var connectivity: ConnectivityManager
    override var lastScan: ScanResult? = null

    private lateinit var detect: DetectPage
    private lateinit var terminal: TerminalPage
    private lateinit var browser: BrowserPage
    private lateinit var tunnelPage: TunnelPage
    private lateinit var vnc: VncPage
    private lateinit var scan: ScanPage
    private lateinit var geo: IpGeoPage
    private lateinit var serialPage: Rs485Page
    private lateinit var packets: PacketsPage
    private lateinit var maya: MayaPage
    private lateinit var monitor: SystemMonitor
    override lateinit var tunnel: SshTunnel
    private val resultHandlers = mutableMapOf<Int, (Int, Intent?) -> Unit>()
    private var nextRequest = 100
    private val tunnelTick = object : Runnable {
        override fun run() {
            if (currentTab == TAB_TUNNEL) { tunnelPage.tick(); handler.postDelayed(this, 2000) }
        }
    }
    private lateinit var tabs: List<TextView>
    private lateinit var pages: List<View>
    private lateinit var headerStatus: TextView
    private var currentTab = TAB_DETECT

    private val handler = Handler(Looper.getMainLooper())
    private val rescanTask = Runnable { rescan() }
    private val netInfoTask = object : Runnable {
        override fun run() {
            refreshNetInfo()
            if (currentTab == TAB_TERMINAL) handler.postDelayed(this, 4000)
        }
    }
    private val pendingAccess = mutableMapOf<Int, () -> Unit>()
    private var receiverRegistered = false
    private var callbackRegistered = false

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> toast("USB device connected")
                UsbManager.ACTION_USB_DEVICE_DETACHED -> toast("USB device removed")
                ACTION_USB_PERMISSION -> {
                    val id = intent.getIntExtra(EXTRA_ID, -1)
                    val then = pendingAccess.remove(id)
                    if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) {
                        rescan()
                        then?.invoke()
                        return
                    } else {
                        toast("USB access was not granted")
                    }
                }
            }
            rescanSoon()
        }
    }

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = rescanSoon()
        override fun onLost(network: Network) = rescanSoon()
        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) = rescanSoon()
    }

    // ------------------------------------------------------------ lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        usbManager = getSystemService(Context.USB_SERVICE) as UsbManager
        connectivity = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

        tunnel = SshTunnel(java.io.File(filesDir, "ssh/known_hosts")) { msg -> runOnUiThread { if (::tunnelPage.isInitialized) tunnelPage.log(msg) } }
        detect = DetectPage(this, this)
        terminal = TerminalPage(this, this)
        tunnelPage = TunnelPage(this, this)
        vnc = VncPage(this, this)
        scan = ScanPage(this, this)
        geo = IpGeoPage(this, this)
        serialPage = Rs485Page(this, this)
        packets = PacketsPage(this, this)
        browser = BrowserPage(this, this)
        maya = MayaPage(this, this)
        monitor = SystemMonitor(this)
        goEdgeToEdge()
        setContentView(buildLayout())
        showTab(TAB_DETECT)
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            addAction(ACTION_USB_PERMISSION)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(usbReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(usbReceiver, filter)
        receiverRegistered = true

        try {
            val request = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
                .apply { if (Build.VERSION.SDK_INT >= 31) addTransportType(NetworkCapabilities.TRANSPORT_USB) }
                .build()
            connectivity.registerNetworkCallback(request, networkCallback)
            callbackRegistered = true
        } catch (e: Exception) {
            callbackRegistered = false
        }
        rescan()
        if (currentTab == TAB_TERMINAL) handler.post(netInfoTask)
        monitor.start()
    }

    override fun onResume() {
        super.onResume()
        browser.onResume()
    }

    override fun onPause() {
        browser.onPause()
        super.onPause()
    }

    override fun onStop() {
        if (receiverRegistered) {
            try { unregisterReceiver(usbReceiver) } catch (e: Exception) {}
            receiverRegistered = false
        }
        if (callbackRegistered) {
            try { connectivity.unregisterNetworkCallback(networkCallback) } catch (e: Exception) {}
            callbackRegistered = false
        }
        handler.removeCallbacks(rescanTask)
        handler.removeCallbacks(netInfoTask)
        monitor.stop()
        maya.onStop()
        super.onStop()
    }

    override fun onDestroy() {
        if (isFinishing) maya.clearOnClose()
        terminal.shutdown()
        packets.shutdown()
        vnc.disconnect()
        Thread { tunnel.disconnect() }.start()
        browser.destroy()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        rescanSoon()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (currentTab == TAB_BROWSER && browser.goBack()) return
        if (currentTab != TAB_DETECT) { showTab(TAB_DETECT); return }
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    // ------------------------------------------------------------ layout

    private fun buildLayout(): View {
        val root = vCol().apply { background = GridDrawable(dpf(28f)) }

        // header
        val header = hRow().apply { setPadding(dp(16), dp(8), dp(16), dp(2)) }
        val titles = vCol()
        titles.addView(neoText("◢ ANUAR-TUNNEL", 15f, Neo.NEON, bold = true, glow = true).apply { letterSpacing = 0.1f })
        titles.addView(neoText("// USB-C · TERMINAL · SSH TUNNEL · VNC · SCAN · PACKETS · MAYA", 8.5f, Neo.MUTED).apply { letterSpacing = 0.12f })
        header.addView(titles, lp(0, wrap(), 1f))
        headerStatus = neoText("", 10f, Neo.MUTED, bold = true).apply { letterSpacing = 0.08f }
        header.addView(headerStatus)
        root.addView(header, lp(match(), wrap()))

        // tab bar
        val tabRow = hRow().apply { setPadding(dp(16), dp(6), dp(16), dp(2)) }
        tabs = TAB_NAMES.mapIndexed { i, name ->
            neoButton(name) { showTab(i) }.also { tabRow.addView(it, lp(0, wrap(), 1f, r = if (i < TAB_NAMES.size - 1) 6 else 0)) }
        }
        root.addView(tabRow, lp(match(), wrap()))
        root.addView(View(this).apply { setBackgroundColor(Neo.LINE) }, lp(match(), dp(1), l = 16, t = 6, r = 16))

        // pages on the left, side panel (Maya + system monitor) always open on the right
        val body = hRow(android.view.Gravity.TOP)
        val content = FrameLayout(this)
        pages = listOf(detect.view, terminal.view, tunnelPage.view, vnc.view, scan.view, geo.view, packets.view, browser.view, serialPage.view)
        pages.forEach { content.addView(it, FrameLayout.LayoutParams(match(), match())) }
        body.addView(content, lp(0, match(), 0.69f))
        val side = vCol().apply { setPadding(0, dp(6), dp(16), dp(10)) }
        side.addView(monitor.view, lp(match(), 0, 1f))
        side.addView(maya.view, lp(match(), 0, 1.6f, t = 8))
        body.addView(side, lp(0, match(), 0.31f))
        root.addView(body, lp(match(), 0, 1f))

        // keep clear of status bar, navigation bar and keyboard
        root.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val b = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime() or WindowInsets.Type.displayCutout())
                v.setPadding(b.left, b.top, b.right, b.bottom)
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            insets
        }
        return root
    }

    /** Draw behind the system bars on every Android version; the insets listener adds the padding. */
    @Suppress("DEPRECATION")
    private fun goEdgeToEdge() {
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
        } else {
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
    }

    private fun showTab(i: Int) {
        currentTab = i
        tabs.forEachIndexed { idx, t -> styleNeoButton(t, idx == i) }
        pages.forEachIndexed { idx, p -> p.visibility = if (idx == i) View.VISIBLE else View.GONE }
        handler.removeCallbacks(netInfoTask)
        handler.removeCallbacks(tunnelTick)
        if (i == TAB_TUNNEL) handler.post(tunnelTick)
        if (i == TAB_TERMINAL) {
            terminal.onShown()
            handler.post(netInfoTask)
        }
    }

    // ------------------------------------------------------------ scanning

    private fun rescanSoon() {
        handler.removeCallbacks(rescanTask)
        handler.postDelayed(rescanTask, 400)
    }

    override fun rescan() {
        handler.removeCallbacks(rescanTask)
        val devices = try {
            usbManager.deviceList?.values?.sortedBy { it.deviceName }.orEmpty()
        } catch (e: Exception) { emptyList() }
        val scanned = devices.map { ScannedDevice(it, UsbClassifier.classify(it)) }
        val links = NetworkInspector.wiredLinks(connectivity)
        val kernel = NetworkInspector.kernelInterfaces(links.mapNotNull { it.interfaceName }.toSet())
        val scan = ScanResult(
            devices = scanned,
            links = links,
            kernelInterfaces = kernel,
            hostSupported = packageManager.hasSystemFeature(PackageManager.FEATURE_USB_HOST),
            time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        )
        lastScan = scan

        val up = links.any { it.addresses.isNotEmpty() }
        headerStatus.text = "SER ${scan.serial.size} · NET ${scan.network.size} · LINK ${if (up) "●" else "○"}"
        headerStatus.setTextColor(if (scan.serial.isNotEmpty() || scan.network.isNotEmpty() || up) Neo.NEON else Neo.MUTED)

        NetInfo.write(this, connectivity, scan)
        detect.render(scan)
        terminal.onScan(scan)
        browser.onScan(scan)
    }

    // ------------------------------------------------------------ Host

    override fun refreshNetInfo() {
        NetInfo.write(this, connectivity, lastScan)
    }

    override fun openSerialInTerminal(device: UsbDevice) {
        showTab(TAB_TERMINAL)
        terminal.openSerial(device)
    }

    override fun openInBrowser(url: String) {
        showTab(TAB_BROWSER)
        browser.open(url)
    }

    override fun requestUsbAccess(device: UsbDevice, then: (() -> Unit)?) {
        if (usbManager.hasPermission(device)) { then?.invoke(); return }
        if (then != null) pendingAccess[device.deviceId] = then
        val intent = Intent(ACTION_USB_PERMISSION).setPackage(packageName).putExtra(EXTRA_ID, device.deviceId)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
        val pending = PendingIntent.getBroadcast(this, device.deviceId, intent, flags)
        try {
            usbManager.requestPermission(device, pending)
        } catch (e: Exception) {
            pendingAccess.remove(device.deviceId)
            toast("Could not ask for USB access: ${e.message}")
        }
    }

    // ------------------------------------------------------------ tunnel, proxy, Maya

    override fun runForMaya(target: String, command: String, timeoutSec: Int, done: (String) -> Unit) {
        if (target != "ssh") showTab(TAB_TERMINAL)
        terminal.runForMaya(target, command, timeoutSec, done)
    }

    private val permissionHandlers = mutableMapOf<Int, (Boolean) -> Unit>()

    override fun requestPermission(permission: String, done: (Boolean) -> Unit) {
        if (checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) { done(true); return }
        val code = nextRequest++
        permissionHandlers[code] = done
        // Android 12+ ignores a fine-location request unless coarse location is asked for together
        val perms = if (permission == android.Manifest.permission.ACCESS_FINE_LOCATION)
            arrayOf(permission, android.Manifest.permission.ACCESS_COARSE_LOCATION) else arrayOf(permission)
        requestPermissions(perms, code)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        permissionHandlers.remove(requestCode)?.invoke(grantResults.any { it == PackageManager.PERMISSION_GRANTED })
    }

    override fun setTunnelKey(key: String) {
        tunnelPage.setPrivateKey(key)
    }

    override fun setBrowserProxy(port: Int?) {
        browser.setProxy(port)
    }

    override fun openSshShell() {
        showTab(TAB_TERMINAL)
        terminal.openSsh()
    }

    override fun runInLinux(command: String) {
        showTab(TAB_TERMINAL)
        terminal.runInLinux(command)
    }

    override fun onTunnelChanged() {
        if (::tunnelPage.isInitialized) tunnelPage.refreshUi()
        if (!tunnel.isConnected) browser.setProxy(null)
    }

    override fun startForResult(intent: Intent, onResult: (Int, Intent?) -> Unit) {
        val code = nextRequest++
        resultHandlers[code] = onResult
        @Suppress("DEPRECATION")
        startActivityForResult(intent, code)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        resultHandlers.remove(requestCode)?.invoke(resultCode, data)
    }

    override fun statusSummary(): String = buildString {
        val s = lastScan
        if (s != null) {
            append("USB devices: ").append(if (s.devices.isEmpty()) "none" else s.devices.joinToString("; ") {
                "${it.name} ${"%04X:%04X".format(it.device.vendorId, it.device.productId)}" + (it.info.serial?.let { k -> " [$k]" } ?: "") + (it.info.network?.let { k -> " [$k]" } ?: "")
            }).append('\n')
            append("Wired links: ").append(if (s.links.isEmpty()) "none" else s.links.joinToString("; ") { "${it.interfaceName} ${it.addresses.joinToString()} gw ${it.gateways.joinToString()}" }).append('\n')
        }
        try {
            val lp = connectivity.getLinkProperties(connectivity.activeNetwork)
            val caps = connectivity.getNetworkCapabilities(connectivity.activeNetwork)
            if (lp != null) append("Active network: ${lp.interfaceName} ${lp.linkAddresses.joinToString()} dns ${lp.dnsServers.joinToString { it.hostAddress ?: "" }}" +
                (if (caps?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) == true) " (Wi-Fi)" else "") + "\n")
        } catch (e: Exception) {}
        try { java.io.File(NetInfo.dir(this@MainActivity), "public-ip").takeIf { it.exists() }?.readText()?.let { append("Public IP: ").append(it.trim().replace("\n", ", ")).append('\n') } } catch (e: Exception) {}
        append("SSH tunnel: ").append(if (tunnel.isConnected) "connected to ${tunnel.config?.user}@${tunnel.config?.host}, proxies ${if (tunnel.proxiesRunning) "on" else "off"}, forwards ${tunnel.forwards.joinToString { "${it.localPort}->${it.remoteHost}:${it.remotePort}" }.ifEmpty { "none" }}" else "not connected").append('\n')
        append("Device: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}")
    }

    override fun toast(msg: String) {
        handler.post { Toast.makeText(this, msg, Toast.LENGTH_SHORT).show() }
    }
}
