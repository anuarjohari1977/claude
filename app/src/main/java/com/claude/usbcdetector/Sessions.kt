package com.claude.usbcdetector

import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import com.hoho.android.usbserial.driver.CdcAcmSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import com.hoho.android.usbserial.util.SerialInputOutputManager
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import kotlin.concurrent.thread

/** A persistent /system/bin/sh process. Output arrives on a background thread. */
class ShellSession(
    private val home: File,
    private val onOutput: (String) -> Unit,
    private val onExit: (Int) -> Unit
) {
    @Volatile private var process: Process? = null
    private var writer: OutputStreamWriter? = null

    val isRunning get() = process != null

    fun start() {
        if (process != null) return
        val pb = ProcessBuilder("/system/bin/sh").redirectErrorStream(true).directory(home)
        pb.environment().apply {
            put("HOME", home.absolutePath)
            put("TERM", "dumb")
            put("PS1", "")
        }
        val p = try { pb.start() } catch (e: Exception) {
            onOutput("Could not start shell: ${e.message}\n"); return
        }
        process = p
        writer = OutputStreamWriter(p.outputStream, Charsets.UTF_8)
        thread(name = "shell-reader", isDaemon = true) {
            val reader = InputStreamReader(p.inputStream, Charsets.UTF_8)
            val buf = CharArray(4096)
            try {
                while (true) {
                    val n = reader.read(buf)
                    if (n < 0) break
                    if (n > 0) onOutput(String(buf, 0, n))
                }
            } catch (e: Exception) { /* stream closed */ }
            val code = try { p.waitFor() } catch (e: Exception) { -1 }
            if (process === p) { process = null; writer = null; onExit(code) }
        }
    }

    fun run(command: String) {
        if (process == null) start()
        try {
            writer?.apply { write(command); write("\n"); flush() }
        } catch (e: Exception) {
            onOutput("Shell error: ${e.message}\n")
        }
    }

    /** Kills whatever is running (e.g. a ping without -c) and starts a fresh shell. */
    fun restart() {
        stop()
        start()
    }

    fun stop() {
        val p = process ?: return
        process = null
        writer = null
        try { p.destroy() } catch (e: Exception) {}
    }
}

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
