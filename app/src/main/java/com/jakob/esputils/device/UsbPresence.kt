package com.jakob.esputils.device

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Whether the device gets its power from this phone. The conversation itself always runs over Bluetooth. */
class UsbPresence(private val context: Context) {
    private val usb = context.getSystemService(Context.USB_SERVICE) as? UsbManager
    private val _atPhone = MutableStateFlow(false)
    val atPhone: StateFlow<Boolean> = _atPhone.asStateFlow()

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
    }

    private fun look() {
        _atPhone.value = usb?.deviceList?.values.orEmpty().any { it.vendorId == VENDOR_ESPRESSIF && it.productId in PRODUCTS }
    }

    private companion object {
        const val VENDOR_ESPRESSIF = 0x303A

        /** As a serial port, and as keyboard and mouse. */
        val PRODUCTS = setOf(0x1001, 0x0002)
    }
}
