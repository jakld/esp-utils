package com.jakob.esputils.device

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** Which device is plugged into this phone. The conversation itself always runs over Bluetooth. */
class UsbPresence(private val context: Context, private val devices: Collection<Device>, private val scope: CoroutineScope) {
    private val usb = context.getSystemService(Context.USB_SERVICE) as? UsbManager

    /** When something with an ESP32 was plugged in, null if nothing is. */
    private val pluggedAt = MutableStateFlow<Long?>(null)

    private val _atPhone = MutableStateFlow<DeviceKind?>(null)
    val atPhone: StateFlow<DeviceKind?> = _atPhone.asStateFlow()

    fun start() {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = look()
        }
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        look()
        val embed = devices.first { it.kind == DeviceKind.T_EMBED }
        val atom = devices.first { it.kind == DeviceKind.ATOM_S3 }
        var powered = false
        var poweredAt = 0L
        scope.launch {
            combine(pluggedAt, embed.battery.state, atom.session.state) { at, power, atomState ->
                val now = SystemClock.elapsedRealtime()
                if ((power?.usb == true) != powered) {
                    powered = !powered
                    poweredAt = now
                }
                // Both look the same on USB. The one with a battery says when it gets power: at the same moment, it is that one.
                when {
                    at == null -> null
                    !powered -> DeviceKind.ATOM_S3
                    atomState !is DeviceState.Ready || kotlin.math.abs(poweredAt - at) < SAME_MOMENT_MS -> DeviceKind.T_EMBED
                    else -> DeviceKind.ATOM_S3
                }
            }.collect { _atPhone.value = it }
        }
    }

    private fun look() {
        val there = usb?.deviceList?.values.orEmpty().any { it.vendorId == VENDOR_ESPRESSIF && it.productId in PRODUCTS }
        if (there != (pluggedAt.value != null)) pluggedAt.value = if (there) SystemClock.elapsedRealtime() else null
    }

    private companion object {
        const val VENDOR_ESPRESSIF = 0x303A
        const val SAME_MOMENT_MS = 8_000L

        /** As a serial port, and as keyboard and mouse. */
        val PRODUCTS = setOf(0x1001, 0x0002)
    }
}
