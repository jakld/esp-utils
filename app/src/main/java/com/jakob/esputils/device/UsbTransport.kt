package com.jakob.esputils.device

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import androidx.core.content.ContextCompat
import com.hoho.android.usbserial.driver.CdcAcmSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.util.SerialInputOutputManager
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The ESP32-S3's built-in USB serial port. Everything that touches the port runs on one worker thread;
 * only reading has its own thread inside the library.
 */
class UsbTransport(private val context: Context) : DeviceTransport {
    override val state = MutableStateFlow(LinkState.ABSENT)
    override val lines = MutableSharedFlow<String>(extraBufferCapacity = 256, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    private val usb = context.getSystemService(Context.USB_SERVICE) as? UsbManager
    private val worker = Handler(HandlerThread("usb").apply { start() }.looper)
    private val permissionAction = "${context.packageName}.USB_PERMISSION"

    // Worker thread only.
    private var link: Link? = null

    private class Link(val device: UsbDevice, val port: UsbSerialPort, val io: SerialInputOutputManager)

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                // The manifest filter grants access while starting the activity. Give it a moment before asking.
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> worker.postDelayed({ connect(ask = true) }, ATTACH_DELAY_MS)
                UsbManager.ACTION_USB_DEVICE_DETACHED -> worker.post { onDetached() }
                permissionAction -> worker.post { connect(ask = false) }
            }
        }
    }

    override fun start() {
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            addAction(permissionAction)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        // Already plugged in when the app starts. Ask only if starting it did not grant access.
        worker.postDelayed({ connect(ask = true) }, ATTACH_DELAY_MS)
    }

    override fun rescan(askForPermission: Boolean) {
        worker.post { connect(askForPermission) }
    }

    override fun send(line: String) {
        worker.post {
            val current = link ?: return@post
            try {
                current.port.write((line + "\n").toByteArray(), WRITE_TIMEOUT_MS)
            } catch (e: Exception) {
                Log.w(TAG, "write failed", e)
                close(LinkState.FAILED)
            }
        }
    }

    private fun findDevice(): UsbDevice? =
        usb?.deviceList?.values?.firstOrNull { it.vendorId == VENDOR_ESPRESSIF && it.productId == PRODUCT_SERIAL_JTAG }

    private fun onDetached() {
        val current = link
        if (findDevice() == null || (current != null && usb?.deviceList?.containsKey(current.device.deviceName) != true)) {
            close(LinkState.ABSENT)
        }
    }

    private fun connect(ask: Boolean) {
        val manager = usb ?: return
        val device = findDevice() ?: return close(LinkState.ABSENT)
        link?.let { current ->
            if (current.device.deviceName == device.deviceName) return
            close(LinkState.ABSENT)
        }
        if (!manager.hasPermission(device)) {
            state.value = LinkState.NEEDS_PERMISSION
            if (ask) {
                val intent = Intent(permissionAction).setPackage(context.packageName)
                // Mutable, because the system adds the answer to the intent.
                val flags = if (android.os.Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                manager.requestPermission(device, PendingIntent.getBroadcast(context, 0, intent, flags))
            }
            return
        }
        state.value = LinkState.OPENING
        var opened: UsbSerialPort? = null
        try {
            val connection = manager.openDevice(device) ?: error("openDevice returned null")
            val port = CdcAcmSerialDriver(device).ports.first()
            port.open(connection)
            opened = port
            port.setParameters(115_200, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
            // One request with both lines off. RTS without DTR would reset the chip.
            port.dtr = false
            val io = SerialInputOutputManager(port, LineReader(device.deviceName))
            io.start()
            link = Link(device, port, io)
            state.value = LinkState.OPEN
        } catch (e: Exception) {
            Log.w(TAG, "open failed", e)
            if (link == null) runCatching { opened?.close() }
            close(LinkState.FAILED)
        }
    }

    private fun close(next: LinkState) {
        link?.let { current ->
            current.io.listener = null
            current.io.stop()
            runCatching { current.port.close() }
        }
        link = null
        state.value = next
    }

    private inner class LineReader(private val deviceName: String) : SerialInputOutputManager.Listener {
        private val buffer = java.io.ByteArrayOutputStream()

        override fun onNewData(data: ByteArray) {
            for (byte in data) {
                if (byte == '\n'.code.toByte()) {
                    lines.tryEmit(buffer.toString("UTF-8").trim())
                    buffer.reset()
                } else if (buffer.size() < MAX_LINE) {
                    buffer.write(byte.toInt())
                }
            }
        }

        override fun onRunError(e: Exception) {
            worker.post { if (link?.device?.deviceName == deviceName) close(if (findDevice() == null) LinkState.ABSENT else LinkState.FAILED) }
        }
    }

    private companion object {
        const val TAG = "UsbTransport"
        const val VENDOR_ESPRESSIF = 0x303A
        const val PRODUCT_SERIAL_JTAG = 0x1001
        const val ATTACH_DELAY_MS = 700L
        const val WRITE_TIMEOUT_MS = 1000
        const val MAX_LINE = 64 * 1024
    }
}
