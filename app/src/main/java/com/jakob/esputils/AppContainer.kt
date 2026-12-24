package com.jakob.esputils

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.jakob.esputils.data.AppPreferences
import com.jakob.esputils.data.settingsStore
import com.jakob.esputils.device.Device
import com.jakob.esputils.device.DeviceKind
import com.jakob.esputils.device.UsbPresence
import com.jakob.esputils.device.createHub
import com.jakob.esputils.feature.input.SnippetStore
import com.jakob.esputils.feature.ir.IrDatabase
import com.jakob.esputils.feature.ir.RemoteLibrary
import com.jakob.esputils.feature.radio.RadioLibrary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Everything that lives as long as the app. */
class AppContainer(context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs = AppPreferences(context.settingsStore)
    private val hub = createHub(context)

    val library = RemoteLibrary(context.filesDir.resolve("remotes"))
    val radioKeys = RadioLibrary(context.filesDir.resolve("radio.json"))
    val database = IrDatabase { name -> context.assets.open("irdb/$name").bufferedReader().use { it.readText() } }
    val snippets = SnippetStore(context.noBackupFilesDir.resolve("snippets.json"))

    val devices: Map<DeviceKind, Device> = DeviceKind.entries.associateWith { Device(it, hub.transport(it), library, radioKeys, prefs, context.filesDir, scope) }
    val usb = UsbPresence(context, devices.values, scope)

    /** The device on the screen. Screens read it while composing, so they follow when it changes. */
    var device by mutableStateOf(devices.getValue(DeviceKind.ATOM_S3))
        private set

    /** False until the last device is known, so the start screen does not begin with the wrong one. */
    var loaded by mutableStateOf(false)
        private set

    val session get() = device.session
    val led get() = device.led
    val ir get() = device.ir
    val input get() = device.input

    fun start() {
        scope.launch {
            show(prefs.lastDevice())
            loaded = true
        }
        scope.launch { library.load() }
        scope.launch { radioKeys.load() }
        devices.values.forEach { it.start() }
        usb.start()
        hub.start()
    }

    fun show(kind: DeviceKind) {
        if (device.kind == kind) return
        device = devices.getValue(kind)
        hub.focus(kind)
        if (loaded) scope.launch { prefs.saveLastDevice(kind) }
    }

    fun setVisible(visible: Boolean) {
        hub.setVisible(visible)
        if (!visible) devices.values.forEach { it.pause() }
    }
}
