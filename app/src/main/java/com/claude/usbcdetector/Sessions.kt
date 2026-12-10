package com.claude.usbcdetector

import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import com.hoho.android.usbserial.driver.CdcAcmSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import com.hoho.android.usbserial.util.SerialInputOutputManager

/** One open USB serial port, using the bundled usb-serial-for-android drivers. */
class SerialSession(
    private val usbManager: UsbManager,
    private val onData: (ByteArray) -> Unit,
    private val onError: (String) -> Unit
) {
    private var port: UsbSerialPort? = null
    private var io: SerialInputOutputManager? = null
    var device: UsbDevice? = null
        private set
    var driverName: String = ""
        private set

    val isOpen get() = port != null

    /** Returns null on success, or an error message. */
    fun open(dev: UsbDevice, baud: Int): String? {
        close()
        val driver = UsbSerialProber.getDefaultProber().probeDevice(dev) ?: CdcAcmSerialDriver(dev)
        val p = driver.ports.firstOrNull() ?: return "This device has no serial port"
        val conn = usbManager.openDevice(driver.device) ?: return "Could not open the device – access not granted?"
        try {
            p.open(conn)
            p.setParameters(baud, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
            try { p.setDTR(true) } catch (e: Exception) {}
            try { p.setRTS(true) } catch (e: Exception) {}
        } catch (e: Exception) {
            try { p.close() } catch (x: Exception) {}
            try { conn.close() } catch (x: Exception) {}
            return "Open failed: ${e.message}"
        }
        val manager = SerialInputOutputManager(p, object : SerialInputOutputManager.Listener {
            override fun onNewData(data: ByteArray) = onData(data)
            override fun onRunError(e: Exception) {
                if (port != null) onError("Connection lost: ${e.message ?: e.javaClass.simpleName}")
            }
        })
        manager.start()
        port = p
        io = manager
        device = dev
        driverName = driver.javaClass.simpleName.removeSuffix("SerialDriver")
        return null
    }

    fun setBaud(baud: Int): String? = try {
        port?.setParameters(baud, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE); null
    } catch (e: Exception) { e.message ?: "Could not change speed" }

    fun write(bytes: ByteArray) {
        val m = io ?: return
        try { m.writeAsync(bytes) } catch (e: Exception) { onError("Write failed: ${e.message}") }
    }

    fun close() {
        val p = port
        port = null
        try { io?.stop() } catch (e: Exception) {}
        io = null
        try { p?.close() } catch (e: Exception) {}
        device = null
    }
}
