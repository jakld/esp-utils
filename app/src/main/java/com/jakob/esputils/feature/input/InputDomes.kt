package com.jakob.esputils.feature.input

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.jakob.esputils.AppContainer
import com.jakob.esputils.R
import com.jakob.esputils.hid.Key
import com.jakob.esputils.hid.Media
import com.jakob.esputils.ui.components.Icons
import com.jakob.esputils.ui.stage.DomeFrame
import com.jakob.esputils.ui.stage.DomeLabel
import com.jakob.esputils.ui.stage.StageState
import com.jakob.esputils.ui.stage.domeArea
import com.jakob.esputils.ui.theme.Ink
import com.jakob.esputils.ui.theme.LocalAccent
import com.jakob.esputils.ui.theme.Type
import kotlinx.coroutines.delay
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** The half circle while the keyboard and mouse screen is open: switches the mode on, then does what fits the open tab. */
@Composable
fun InputDome(app: AppContainer, stage: StageState, modifier: Modifier = Modifier) {
    val input = app.input
    val hid by input.hid.collectAsStateWithLifecycle()
    val switching by input.switching.collectAsStateWithLifecycle()
    val tab by input.tab.collectAsStateWithLifecycle()
    val typing by input.typing.collectAsStateWithLifecycle()
    val atPhone by app.usb.atPhone.collectAsStateWithLifecycle()
    // "Stop" stays for a moment after the end. A tap that comes too late must not become Enter.
    var stoppable by remember { mutableStateOf(false) }
    LaunchedEffect(typing) {
        if (!typing) delay(STOP_STAYS_MS)
        stoppable = typing
    }
    when {
        switching != null || !hid.on -> HoldDome(stage, enabled = atPhone != app.device.kind, busy = switching != null, { input.setMode(true) }, modifier)
        tab == InputTab.TOUCHPAD -> MouseDome(stage, input, modifier)
        tab == InputTab.KEYBOARD -> KeyDome(stage, Icons.Enter, stringResource(R.string.input_enter), { input.press(Key.ENTER) }, { input.release(Key.ENTER) }, modifier)
        tab == InputTab.PRESENTATION ->
            KeyDome(stage, Icons.Right, stringResource(R.string.slides_next), { input.press(SlideKey.NEXT) }, { input.release(SlideKey.NEXT) }, modifier)
        tab == InputTab.MEDIA -> KeyDome(stage, Icons.PlayPause, stringResource(R.string.media_play), { input.media(Media.PLAY_PAUSE) }, {}, modifier)
        typing || stoppable -> KeyDome(stage, Icons.Stop, stringResource(R.string.text_stop), input::stopTyping, {}, modifier)
        else -> KeyDome(stage, Icons.Enter, stringResource(R.string.input_enter), { input.press(Key.ENTER) }, { input.release(Key.ENTER) }, modifier)
    }
}

/** Has to be held until the ring is closed, so nobody turns the device into a keyboard by accident. */
@Composable
private fun HoldDome(stage: StageState, enabled: Boolean, busy: Boolean, onDone: () -> Unit, modifier: Modifier) {
    val haptics = LocalHapticFeedback.current
    val done by rememberUpdatedState(onDone)
    val usable = enabled && !busy
    var held by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(held, busy) {
        var last = withFrameNanos { it }
        while (if (held && !busy) progress < 1f else progress > 0f) withFrameNanos { now ->
            val step = (now - last) / 1e6f / HOLD_MS
            last = now
            progress = (progress + if (held && !busy) step else -4 * step).coerceIn(0f, 1f)
        }
        if (held && !busy) {
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            stage.wave(2.4f)
            held = false
            done()
        }
    }
    val fill by animateFloatAsState(if (busy) 1f else if (held) 0.45f else 0f, tween(300), label = "fill")
    val ready by animateFloatAsState(if (enabled) 1f else 0f, tween(300), label = "ready")
    val scale by animateFloatAsState(if (held) 0.96f else 1f, spring(0.5f, 600f), label = "scale")
    val text = stringResource(if (busy) R.string.input_switching else if (enabled) R.string.input_hold else R.string.input_not_here)
    val spoken = stringResource(R.string.input_turn_on)
    DomeFrame(stage, ready, fill, modifier, scale, running = busy, progress = { progress }) {
        Box(
            Modifier
                .domeArea()
                .semantics(mergeDescendants = true) {
                    role = Role.Button
                    contentDescription = if (usable) spoken else text
                    if (!usable) disabled()
                    onClick {
                        if (usable) done()
                        usable
                    }
                }
                .pointerInput(usable) {
                    if (!usable) return@pointerInput
                    awaitEachGesture {
                        awaitFirstDown().consume()
                        held = true
                        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                        try {
                            waitForUpOrCancellation()
                        } finally {
                            held = false
                        }
                    }
                },
            contentAlignment = Alignment.TopCenter,
        ) { DomeLabel(Icons.Power, null, text, fill, tint = if (enabled) LocalAccent.current else Ink.faint) }
    }
}

/** One key for the open tab. Holding it repeats, like on a keyboard. */
@Composable
private fun KeyDome(stage: StageState, icon: ImageVector, label: String, onPress: () -> Unit, onRelease: () -> Unit, modifier: Modifier) {
    var down by remember { mutableStateOf(false) }
    val fill by animateFloatAsState(if (down) 1f else 0f, tween(if (down) 60 else 320), label = "fill")
    val scale by animateFloatAsState(if (down) 0.95f else 1f, spring(0.45f, 700f), label = "scale")
    DomeFrame(stage, 1f, fill, modifier, scale) {
        Box(
            Modifier.domeArea().holdable(label, onPress = {
                down = true
                onPress()
            }, onRelease = {
                down = false
                onRelease()
            }),
            contentAlignment = Alignment.TopCenter,
        ) { DomeLabel(icon, label, null, fill) }
    }
}

/** Left and right mouse button. Both can be held while another finger moves the pointer. */
@Composable
private fun MouseDome(stage: StageState, input: InputController, modifier: Modifier) {
    var left by remember { mutableStateOf(false) }
    var right by remember { mutableStateOf(false) }
    DomeFrame(stage, 1f, 0f, modifier) {
        Row(Modifier.domeArea()) {
            MouseHalf(stringResource(R.string.mouse_left), left, Modifier.weight(1f)) { down ->
                left = down
                input.button("left", MouseButton.LEFT, down)
            }
            Box(Modifier.padding(top = 22.dp).width(1.25.dp).fillMaxHeight().background(LocalAccent.current.copy(alpha = 0.4f)))
            MouseHalf(stringResource(R.string.mouse_right), right, Modifier.weight(1f)) { down ->
                right = down
                input.button("right", MouseButton.RIGHT, down)
            }
        }
    }
}

@Composable
private fun MouseHalf(label: String, down: Boolean, modifier: Modifier, onChange: (Boolean) -> Unit) {
    val accent = LocalAccent.current
    val glow by animateFloatAsState(if (down) 1f else 0f, tween(if (down) 50 else 260), label = "glow")
    Box(
        modifier
            .fillMaxHeight()
            .drawBehind { drawRect(accent.copy(alpha = 0.55f * glow)) }
            .holdable(label, onPress = { onChange(true) }, onRelease = { onChange(false) }),
        contentAlignment = Alignment.Center,
    ) { Text(label, Modifier.padding(top = 14.dp).height(22.dp), style = Type.item, color = lerp(Ink.muted, Ink.text, glow)) }
}

private const val HOLD_MS = 900f
private const val STOP_STAYS_MS = 1_000L
