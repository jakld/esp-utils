package com.jakob.esputils

import android.content.Context
import com.jakob.esputils.data.AppPreferences
import com.jakob.esputils.data.settingsStore
import com.jakob.esputils.device.DeviceSession
import com.jakob.esputils.device.UsbPresence
import com.jakob.esputils.device.createTransport
import com.jakob.esputils.feature.input.InputController
import com.jakob.esputils.feature.input.SnippetStore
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

    val session = DeviceSession(createTransport(context), scope)
    val usb = UsbPresence(context)
    val led = LedController(session, prefs, scope)
    val library = RemoteLibrary(context.filesDir.resolve("remotes"))
    val database = IrDatabase { name -> context.assets.open("irdb/$name").bufferedReader().use { it.readText() } }
    val ir = IrController(session, library, prefs, scope)
    val input = InputController(session, prefs, scope)
    val snippets = SnippetStore(context.noBackupFilesDir.resolve("snippets.json"))

    fun start() {
        led.start()
        ir.start()
        input.start()
        usb.start()
        session.start()
    }
}
