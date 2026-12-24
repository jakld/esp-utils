package com.jakob.esputils.ui.stage

import android.widget.Toast
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jakob.esputils.AppContainer
import com.jakob.esputils.R
import com.jakob.esputils.device.Device
import com.jakob.esputils.device.DeviceKind
import com.jakob.esputils.device.DeviceMessage
import com.jakob.esputils.device.DeviceState
import com.jakob.esputils.device.LinkState
import com.jakob.esputils.feature.nfc.NfcState
import com.jakob.esputils.feature.radio.Recording
import com.jakob.esputils.feature.sound.MicMode
import com.jakob.esputils.ui.theme.LocalMotion
import com.jakob.esputils.ui.theme.readableAccent
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

/** Lets the model of [device] do what the real one does: light, button, knob, display. */
@Composable
fun DevicePresence(app: AppContainer, stage: StageState, device: Device) {
    val model = stage.models.getValue(device.kind)
    val motion = LocalMotion.current
    val haptics = LocalHapticFeedback.current
    val current by rememberUpdatedState(app.device == device)
    val state by device.session.state.collectAsStateWithLifecycle()
    val atPhone by app.usb.atPhone.collectAsStateWithLifecycle()
    val switching by device.input.switching.collectAsStateWithLifecycle()
    val led by device.led.config.collectAsStateWithLifecycle()
    val infrared by device.ir.sending.collectAsStateWithLifecycle()
    val radio by device.radio.sending.collectAsStateWithLifecycle()
    var buttonDown by remember { mutableStateOf(false) }
    // The device restarts to change its role. That is expected and no reason to put the lights out.
    val connected = state is DeviceState.Ready || switching != null
    val sending = infrared != null || radio != null
    val waiting = (state as? DeviceState.Offline)?.reason.let { it == LinkState.PRESS_BUTTON || it == LinkState.HOLD_BUTTON }

    LaunchedEffect(connected, atPhone == device.kind) {
        model.show(connected, atPhone == device.kind, motion) {
            if (!current) return@show
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            if (motion) stage.wave(2.4f)
        }
    }
    LaunchedEffect(device) {
        device.session.events.collect { event ->
            when (event) {
                is DeviceMessage.Button -> {
                    buttonDown = event.down
                    if (event.down && current) haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                }
                // Very short signals would be over before the effect below notices them.
                is DeviceMessage.SendStarted -> if (motion && current) stage.wave()
                is DeviceMessage.Module -> if (event.type == "sub.sent" && event.data.optString("phase") == "start" && motion && current) stage.wave()
                is DeviceMessage.Knob -> {
                    if (current) haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                    launch { model.knob.animateTo(model.knob.targetValue + event.steps, spring(0.7f, 900f)) }
                }
                else -> Unit
            }
        }
    }
    LaunchedEffect(connected) { if (!connected) buttonDown = false }
    LaunchedEffect(sending) {
        model.signalSince = if (sending) stage.time else null
        while (sending && motion) {
            delay(WAVE_INTERVAL_MS)
            if (current) stage.wave(0.7f)
        }
    }
    LaunchedEffect(buttonDown, waiting) {
        while (waiting && !buttonDown && motion) {
            model.press.animateTo(1f, tween(260))
            model.press.animateTo(0f, spring(0.5f, 500f))
            delay(900)
        }
        model.press.animateTo(if (buttonDown) 1f else 0f, spring(0.5f, 1400f))
    }
    val level = ledLevel(led, sending)
    SideEffect {
        model.led = led
        model.held = buttonDown
        model.level = level
    }
    val context = LocalContext.current
    val switchFailed = stringResource(R.string.input_failed, device.kind.shortName)
    LaunchedEffect(device, switchFailed) {
        device.input.switchFailed.collect { Toast.makeText(context, switchFailed, Toast.LENGTH_LONG).show() }
    }
    if (device.kind == DeviceKind.T_EMBED) {
        val picture = panelPicture(device, connected, sending)
        SideEffect { model.picture = picture }
    }
}

/** What the real display shows at this moment, as far as the app knows. */
@Composable
private fun panelPicture(device: Device, connected: Boolean, sending: Boolean): PanelPicture {
    val battery by device.battery.state.collectAsStateWithLifecycle()
    val led by device.led.config.collectAsStateWithLifecycle()
    val hid by device.input.hid.collectAsStateWithLifecycle()
    val armed by device.ir.selection.collectAsStateWithLifecycle()
    val config by device.panel.config.collectAsStateWithLifecycle()
    val recording by device.radio.recording.collectAsStateWithLifecycle()
    val bands by device.radio.spectrum.collectAsStateWithLifecycle()
    val channels by device.spectrum.channels.collectAsStateWithLifecycle()
    val mic by device.sound.mic.collectAsStateWithLifecycle()
    val sound by device.sound.level.collectAsStateWithLifecycle()
    val nfc by device.nfc.state.collectAsStateWithLifecycle()
    val time by produceState("", Unit) {
        val format = DateFormat.getTimeInstance(DateFormat.SHORT)
        while (true) {
            value = format.format(Date())
            delay(5_000)
        }
    }
    val accent = readableAccent(androidx.compose.ui.graphics.Color(0xFF000000 or led.color.toLong())).toArgb()
    val base = PanelPicture(
        on = connected, connected = connected, status = stringResource(R.string.home_ready), battery = battery?.percent,
        charging = battery?.charging == true, accent = accent, sending = sending,
    )
    val heard = recording
    return when {
        !connected -> base.copy(on = false)
        mic != MicMode.OFF -> base.copy(title = stringResource(if (mic == MicMode.RECORD) R.string.sound_recording else R.string.sound_mic), bars = sound?.bands ?: List(24) { 0.02f }, warning = true)
        channels != null -> base.copy(title = "2,4 GHz", bars = channels.orEmpty())
        bands != null -> base.copy(title = stringResource(R.string.radio_spectrum), bars = bands?.dbm.orEmpty().map { ((it + 110) / 70f).coerceIn(0.02f, 1f) })
        heard is Recording.Listening || heard is Recording.Once -> base.copy(title = stringResource(R.string.radio_title), detail = stringResource(R.string.radio_listening))
        nfc != NfcState.Off -> base.copy(title = "NFC", detail = stringResource(R.string.nfc_title))
        hid.on -> base.copy(title = stringResource(R.string.input_short), detail = stringResource(R.string.input_title))
        armed != null -> base.copy(title = armed?.button.orEmpty(), detail = stringResource(R.string.ir_title))
        else -> base.copy(title = time, detail = config.text)
    }
}

private const val WAVE_INTERVAL_MS = 330L
