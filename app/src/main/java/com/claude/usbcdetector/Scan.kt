package com.claude.usbcdetector

import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.net.ConnectivityManager

/** One snapshot of everything plugged in and every wired link. */
data class ScanResult(
    val devices: List<ScannedDevice>,
    val links: List<NetworkInspector.WiredLink>,
    val kernelInterfaces: List<NetworkInspector.KernelInterface>,
    val hostSupported: Boolean,
    val time: String
) {
    val serial get() = devices.filter { it.info.serial != null }
    val network get() = devices.filter { it.info.network != null }
    val other get() = devices.filter { it.info.serial == null && it.info.network == null }

    /** First IPv4 gateway of a wired link – usually the router's admin page. */
    val wiredGateway: String?
        get() = links.firstNotNullOfOrNull { l -> l.gateways.firstOrNull { !it.contains(':') } }
}

data class ScannedDevice(val device: UsbDevice, val info: UsbClassifier.Result) {
    val name: String get() = device.productName ?: "USB device"
}

/** What the pages need from the activity that hosts them. */
interface Host {
    val usbManager: UsbManager
    val connectivity: ConnectivityManager
    val lastScan: ScanResult?
    fun openSerialInTerminal(device: UsbDevice)
    fun openInBrowser(url: String)
    fun requestUsbAccess(device: UsbDevice, then: (() -> Unit)? = null)
    fun toast(msg: String)
    fun rescan()
    /** Rewrites the files behind the terminal's ip / ifconfig / netinfo / lsusb commands. */
    fun refreshNetInfo()

    /** The one SSH tunnel shared by TUNNEL, VNC, BROWSER and TERMINAL. */
    val tunnel: SshTunnel
    /** Route the built-in browser through the tunnel's HTTP proxy (port), or direct (null). */
    fun setBrowserProxy(port: Int?)
    fun openSshShell()
    /** Switches to TERMINAL › LINUX and types [command]. */
    fun runInLinux(command: String)
    fun startForResult(intent: android.content.Intent, onResult: (Int, android.content.Intent?) -> Unit)
    /** One-paragraph status for Maya: networks, USB devices, tunnel. */
    fun statusSummary(): String
    fun onTunnelChanged()
    /** Use this private key for the app's own SSH (TUNNEL / SSH tab). */
    fun setTunnelKey(key: String)
    /** Runs a command for Maya in TERMINAL (target linux | android | ssh); [done] gets the real output. */
    fun runForMaya(target: String, command: String, timeoutSec: Int, done: (String) -> Unit)
    /** Asks Android for a runtime permission; [done] gets true when granted. */
    fun requestPermission(permission: String, done: (Boolean) -> Unit)
}
