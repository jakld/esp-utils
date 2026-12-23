package com.jakob.esputils

import android.content.Context
import com.jakob.esputils.data.AppPreferences
import com.jakob.esputils.data.settingsStore
import com.jakob.esputils.device.DeviceSession
import com.jakob.esputils.device.UsbTransport
import com.jakob.esputils.feature.ir.IrController
import com.jakob.esputils.feature.ir.IrDatabase
import com.jakob.esputils.feature.ir.RemoteLibrary
import com.jakob.esputils.feature.led.LedController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Everything that lives as long as the app. */
class AppContainer(context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs = AppPreferences(context.settingsStore)

    val session = DeviceSession(UsbTransport(context), scope)
    val led = LedController(session, prefs, scope)
    val library = RemoteLibrary(context.filesDir.resolve("remotes"))
    val database = IrDatabase { name -> context.assets.open("irdb/$name").bufferedReader().use { it.readText() } }
    val ir = IrController(session, library, prefs, scope)

    fun start() {
        led.start()
        ir.start()
        session.start()
    }
}
