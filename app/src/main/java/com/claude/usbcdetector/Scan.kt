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
}
