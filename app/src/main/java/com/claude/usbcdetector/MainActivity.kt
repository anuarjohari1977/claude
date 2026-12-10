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
        private const val TAB_BROWSER = 2
    }

    override lateinit var usbManager: UsbManager
    override lateinit var connectivity: ConnectivityManager
    override var lastScan: ScanResult? = null

    private lateinit var detect: DetectPage
    private lateinit var terminal: TerminalPage
    private lateinit var browser: BrowserPage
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

        detect = DetectPage(this, this)
        terminal = TerminalPage(this, this)
        browser = BrowserPage(this, this)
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
        super.onStop()
    }

    override fun onDestroy() {
        terminal.shutdown()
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
        val header = hRow().apply { setPadding(dp(16), dp(12), dp(16), dp(4)) }
        val titles = vCol()
        titles.addView(neoText("◢ USB-C DETECTOR", 20f, Neo.NEON, bold = true, glow = true).apply { letterSpacing = 0.1f })
        titles.addView(neoText("// SERIAL · NETWORK · TERMINAL · BROWSER", 10f, Neo.MUTED).apply { letterSpacing = 0.12f })
        header.addView(titles, lp(0, wrap(), 1f))
        headerStatus = neoText("", 12f, Neo.MUTED, bold = true).apply { letterSpacing = 0.08f }
        header.addView(headerStatus)
        root.addView(header, lp(match(), wrap()))

        // tab bar
        val tabRow = hRow().apply { setPadding(dp(16), dp(8), dp(16), dp(4)) }
        tabs = listOf("DETECT", "TERMINAL", "BROWSER").mapIndexed { i, name ->
            neoButton(name) { showTab(i) }.also { tabRow.addView(it, lp(0, wrap(), 1f, r = if (i < 2) 8 else 0)) }
        }
        root.addView(tabRow, lp(match(), wrap()))
        root.addView(View(this).apply { setBackgroundColor(Neo.LINE) }, lp(match(), dp(1), l = 16, t = 6, r = 16))

        // pages
        val content = FrameLayout(this)
        pages = listOf(detect.view, terminal.view, browser.view)
        pages.forEach { content.addView(it, FrameLayout.LayoutParams(match(), match())) }
        root.addView(content, lp(match(), 0, 1f))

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

    override fun toast(msg: String) {
        handler.post { Toast.makeText(this, msg, Toast.LENGTH_SHORT).show() }
    }
}
