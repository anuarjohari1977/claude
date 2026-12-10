package com.claude.usbcdetector

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbInterface
import java.util.Locale

/**
 * Works out whether a USB device is a serial port, a network adapter, or something else,
 * from its interface classes plus a table of well-known chip vendors.
 */
object UsbClassifier {

    data class Result(
        val serial: String?,   // description if the device offers a serial port
        val network: String?,  // description if the device offers a network interface
        val notes: List<String>
    )

    private const val CLASS_COMM = 0x02
    private const val CLASS_HUB = 0x09
    private const val CLASS_BILLBOARD = 0x11
    private const val CLASS_WIRELESS = 0xE0
    private const val CLASS_MISC = 0xEF
    private const val CLASS_VENDOR = 0xFF

    /** USB-to-UART bridge chips that use their own (vendor-specific) protocol. */
    private val serialBridgeChips = mapOf(
        0x0403 to "FTDI USB-serial (FT232 / FT2232 / FT-X)",
        0x10C4 to "Silicon Labs CP210x USB-serial",
        0x067B to "Prolific PL2303 USB-serial",
        0x1A86 to "WCH CH340 / CH341 USB-serial"
    )

    /** Boards that usually show up as CDC-ACM serial; used only to add a friendly name. */
    private val serialBoardVendors = mapOf(
        0x2341 to "Arduino",
        0x2A03 to "Arduino",
        0x239A to "Adafruit",
        0x2E8A to "Raspberry Pi (Pico / RP2040)",
        0x303A to "Espressif (ESP32)",
        0x0483 to "STMicroelectronics",
        0x1366 to "SEGGER J-Link",
        0x0D28 to "Arm DAPLink / micro:bit",
        0x1915 to "Nordic Semiconductor",
        0x16C0 to "Teensy / V-USB",
        0x1FC9 to "NXP",
        0x04D8 to "Microchip",
        0x1A86 to "WCH",
        0x10C4 to "Silicon Labs"
    )

    private data class EthChip(val vendorId: Int, val productIds: Set<Int>?, val name: String)

    /** USB Ethernet chips that need a vendor driver (no standard CDC interface by default). */
    private val ethernetChips = listOf(
        EthChip(0x0B95, null, "ASIX AX88xxx USB Ethernet"),
        EthChip(0x0BDA, setOf(0x8150, 0x8151, 0x8152, 0x8153, 0x8155, 0x8156, 0x8157), "Realtek RTL815x USB Ethernet"),
        EthChip(0x0424, setOf(0xEC00, 0x9500, 0x9E00, 0x7500, 0x7800, 0x7850), "Microchip / SMSC LAN USB Ethernet"),
        EthChip(0x0A46, setOf(0x9601), "Davicom DM9601 USB Ethernet"),
        EthChip(0x17EF, setOf(0x7205, 0x720A, 0x720B, 0x720C, 0x7214, 0x3054, 0x3062, 0x3069, 0x3082, 0xA387), "Lenovo USB Ethernet (Realtek chip)"),
        EthChip(0x2357, setOf(0x0601, 0x0602), "TP-Link USB Ethernet (Realtek chip)"),
        EthChip(0x05AC, setOf(0x1402), "Apple USB Ethernet"),
        EthChip(0x13B1, setOf(0x0041), "Linksys USB Ethernet"),
        EthChip(0x2001, setOf(0x4A00, 0xB301), "D-Link USB Ethernet")
    )

    fun classify(device: UsbDevice): Result {
        val interfaces = (0 until device.interfaceCount).map { device.getInterface(it) }
        var serial: String? = null
        var network: String? = null
        val notes = mutableListOf<String>()

        for (i in interfaces) {
            val c = i.interfaceClass
            val s = i.interfaceSubclass
            val p = i.interfaceProtocol
            when {
                // RNDIS control interfaces look like ACM but with protocol 0xFF
                c == CLASS_COMM && s == 0x02 && p == 0xFF ->
                    network = network ?: "RNDIS network (e.g. phone USB tethering)"
                c == CLASS_COMM && s == 0x02 ->
                    serial = serial ?: "CDC-ACM virtual serial port"
                c == CLASS_COMM && s == 0x06 ->
                    network = network ?: "CDC-ECM Ethernet"
                c == CLASS_COMM && s == 0x0C ->
                    network = network ?: "CDC-EEM Ethernet"
                c == CLASS_COMM && s == 0x0D ->
                    network = network ?: "CDC-NCM Ethernet"
                c == CLASS_COMM && s == 0x0E ->
                    network = network ?: "MBIM mobile-broadband modem"
                c == CLASS_WIRELESS && s == 0x01 && p == 0x03 ->
                    network = network ?: "RNDIS network (e.g. phone USB tethering)"
                c == CLASS_MISC && s == 0x04 && p == 0x01 ->
                    network = network ?: "RNDIS network (e.g. phone USB tethering)"
                c == CLASS_BILLBOARD ->
                    notes += "USB-C Billboard: the accessory offered an alternate mode (such as DisplayPort video) that the tablet did not enter."
                c == CLASS_HUB ->
                    notes += "USB hub (common inside USB-C docks)."
            }
        }

        val vid = device.vendorId
        val pid = device.productId

        if (serial == null && interfaces.any { it.interfaceClass == CLASS_VENDOR && hasBulkInAndOut(it) }) {
            serialBridgeChips[vid]?.let { serial = it }
        }

        ethernetChips.firstOrNull { it.vendorId == vid && (it.productIds == null || pid in it.productIds) }
            ?.let { chip ->
                val mode = network
                network = if (mode != null) "${chip.name} – $mode mode" else chip.name
            }

        val currentSerial = serial
        if (currentSerial != null && currentSerial.startsWith("CDC")) {
            serialBoardVendors[vid]?.let { serial = "$currentSerial – $it" }
        }

        return Result(serial, network, notes.distinct())
    }

    private fun hasBulkInAndOut(i: UsbInterface): Boolean {
        var hasIn = false
        var hasOut = false
        for (e in 0 until i.endpointCount) {
            val ep = i.getEndpoint(e)
            if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                if (ep.direction == UsbConstants.USB_DIR_IN) hasIn = true else hasOut = true
            }
        }
        return hasIn && hasOut
    }

    fun describeInterfaces(device: UsbDevice): String {
        if (device.interfaceCount == 0) return "none reported"
        return (0 until device.interfaceCount).joinToString("\n") { idx ->
            val i = device.getInterface(idx)
            val alt = if (i.alternateSetting != 0) " (alt ${i.alternateSetting})" else ""
            val codes = String.format(Locale.US, "%02X/%02X/%02X", i.interfaceClass, i.interfaceSubclass, i.interfaceProtocol)
            "#${i.id}$alt  ${interfaceName(i.interfaceClass, i.interfaceSubclass, i.interfaceProtocol)}  [$codes]"
        }
    }

    private fun interfaceName(c: Int, s: Int, p: Int): String = when (c) {
        0x01 -> "Audio"
        0x02 -> "CDC control – " + commSubclass(s, p)
        0x03 -> "HID (keyboard, mouse, etc.)"
        0x05 -> "Physical"
        0x06 -> "Image / camera (PTP)"
        0x07 -> "Printer"
        0x08 -> "Mass storage"
        0x09 -> "Hub"
        0x0A -> "CDC data"
        0x0B -> "Smart card"
        0x0D -> "Content security"
        0x0E -> "Video (UVC)"
        0x0F -> "Personal healthcare"
        0x10 -> "Audio/video"
        0x11 -> "USB-C Billboard"
        0x12 -> "USB-C bridge"
        0xDC -> "Diagnostic"
        0xE0 -> when {
            s == 0x01 && p == 0x03 -> "RNDIS control"
            s == 0x01 && p == 0x01 -> "Bluetooth"
            else -> "Wireless controller"
        }
        0xEF -> if (s == 0x04 && p == 0x01) "RNDIS control" else "Miscellaneous"
        0xFE -> "Application specific (DFU, IrDA, test)"
        0xFF -> "Vendor specific"
        else -> String.format(Locale.US, "Class 0x%02X", c)
    }

    private fun commSubclass(s: Int, p: Int): String = when (s) {
        0x01 -> "direct line"
        0x02 -> if (p == 0xFF) "RNDIS" else "ACM (serial port)"
        0x03 -> "telephone"
        0x04 -> "multi-channel"
        0x05 -> "CAPI"
        0x06 -> "ECM (Ethernet)"
        0x07 -> "ATM"
        0x08 -> "wireless handset"
        0x09 -> "device management"
        0x0A -> "mobile direct line"
        0x0B -> "OBEX"
        0x0C -> "EEM (Ethernet)"
        0x0D -> "NCM (Ethernet)"
        0x0E -> "MBIM (mobile broadband)"
        else -> String.format(Locale.US, "subclass 0x%02X", s)
    }
}
