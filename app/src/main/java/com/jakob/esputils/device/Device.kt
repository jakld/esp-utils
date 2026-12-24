package com.jakob.esputils.device

import com.jakob.esputils.data.AppPreferences
import com.jakob.esputils.feature.battery.BatteryController
import com.jakob.esputils.feature.files.FilesController
import com.jakob.esputils.feature.input.InputController
import com.jakob.esputils.feature.ir.IrController
import com.jakob.esputils.feature.ir.RemoteLibrary
import com.jakob.esputils.feature.led.LedController
import com.jakob.esputils.feature.nfc.NfcController
import com.jakob.esputils.feature.panel.PanelController
import com.jakob.esputils.feature.radio.RadioController
import com.jakob.esputils.feature.radio.RadioLibrary
import com.jakob.esputils.feature.sound.SoundController
import com.jakob.esputils.feature.spectrum.SpectrumController
import kotlinx.coroutines.CoroutineScope
import java.io.File

/** One device with its own connection and state. What the user saves belongs to all of them. */
class Device(
    val kind: DeviceKind, transport: DeviceTransport, val remotes: RemoteLibrary, val radioKeys: RadioLibrary,
    settings: AppPreferences, files: File, scope: CoroutineScope,
) {
    private val prefs = settings.of(kind)
    val session = DeviceSession(transport, prefs, scope)
    val led = LedController(session, prefs, scope)
    val ir = IrController(session, remotes, prefs, scope)
    val input = InputController(session, prefs, scope)
    val battery = BatteryController(session, scope)
    val radio = RadioController(session, radioKeys, prefs, scope)
    val nfc = NfcController(session, scope)
    val spectrum = SpectrumController(session, kind, scope)
    val sound = SoundController(session, scope)
    val card = FilesController(session, scope)
    val panel = PanelController(session, remotes, radioKeys, files.resolve("favourites.json"), scope)

    fun start() {
        led.start()
        ir.start()
        input.start()
        spectrum.start()
        if (kind == DeviceKind.T_EMBED) {
            battery.start()
            radio.start()
            nfc.start()
            sound.start()
            card.start()
            panel.start()
        }
        session.start()
    }

    /** The app is no longer visible: nothing goes on that only makes sense with someone looking. */
    fun pause() {
        input.pause()
        radio.endListening()
        radio.stopScan()
        nfc.stop()
        spectrum.stop()
        if (sound.mic.value != com.jakob.esputils.feature.sound.MicMode.RECORD) sound.stopListening()
    }
}
