package com.claude.usbcdetector

import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import com.hoho.android.usbserial.driver.CdcAcmSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber

/** USB-serial adapter (CP2102, FTDI, CH340, PL2303, CDC…) as a synchronous [Link]. RS232, RS485 and RS422 all look the same here. */
class UsbLink(private val mgr: UsbManager, private val dev: UsbDevice) : Link {
    private val port: UsbSerialPort
    override val description: String

    init {
        val driver = UsbSerialProber.getDefaultProber().probeDevice(dev) ?: CdcAcmSerialDriver(dev)
        port = driver.ports.firstOrNull() ?: throw IllegalStateException("adapter has no serial port")
        val conn = mgr.openDevice(dev) ?: throw IllegalStateException("no USB permission for ${chipName(dev)}")
        try {
            port.open(conn)
        } catch (e: Exception) {
            try { conn.close() } catch (x: Exception) {}
            throw IllegalStateException("port busy or not usable (${e.message}). If TERMINAL › SERIAL is open on this adapter, close it first.")
        }
        description = "USB ${chipName(dev)}"
    }

    override fun configure(baud: Int, parity: Char, stopBits: Int) {
        val p = when (parity.uppercaseChar()) { 'E' -> UsbSerialPort.PARITY_EVEN; 'O' -> UsbSerialPort.PARITY_ODD; else -> UsbSerialPort.PARITY_NONE }
        port.setParameters(baud, 8, if (stopBits == 2) UsbSerialPort.STOPBITS_2 else UsbSerialPort.STOPBITS_1, p)
        try { port.dtr = true } catch (e: Exception) {}
        try { port.rts = true } catch (e: Exception) {}
    }

    override fun write(data: ByteArray) = port.write(data, 2000)

    override fun read(buf: ByteArray, timeoutMs: Int): Int = try {
        maxOf(0, port.read(buf, maxOf(1, timeoutMs)))
    } catch (e: java.io.IOException) {
        if (!port.isOpen) throw e else 0
    }

    override fun close() { try { port.close() } catch (e: Exception) {} }

    companion object {
        fun chipName(d: UsbDevice): String {
            val vid = d.vendorId; val pid = d.productId
            val chip = when (vid) {
                0x10C4 -> "CP210x"; 0x0403 -> "FTDI"; 0x1A86 -> "CH340"; 0x067B -> "PL2303"; 0x2341 -> "Arduino"
                else -> d.productName ?: "serial"
            }
            return String.format("%s %04x:%04x", chip, vid, pid)
        }

        /** USB devices that look like serial adapters. */
        fun serialDevices(mgr: UsbManager): List<UsbDevice> = mgr.deviceList.values.filter { d ->
            UsbSerialProber.getDefaultProber().probeDevice(d) != null ||
                (0 until d.interfaceCount).any { d.getInterface(it).interfaceClass in listOf(2, 10) }
        }
    }
}
