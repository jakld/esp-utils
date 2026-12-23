package com.jakob.esputils.feature.ir

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jakob.esputils.R
import com.jakob.esputils.ir.IrButton
import com.jakob.esputils.ir.IrKey
import com.jakob.esputils.ui.components.Icons
import com.jakob.esputils.ui.components.pressable
import com.jakob.esputils.ui.theme.Ink
import com.jakob.esputils.ui.theme.LocalAccent
import com.jakob.esputils.ui.theme.Type

/** What the keypad needs to know about sending. */
class KeypadActions(
    val selected: String?,
    val press: (IrButton) -> Unit,
    val release: () -> Unit,
    val tap: (IrButton) -> Unit,
)

private val digits = listOf(
    IrKey.DIGIT_1, IrKey.DIGIT_2, IrKey.DIGIT_3, IrKey.DIGIT_4, IrKey.DIGIT_5,
    IrKey.DIGIT_6, IrKey.DIGIT_7, IrKey.DIGIT_8, IrKey.DIGIT_9, IrKey.DIGIT_0,
)
private val colors = listOf(
    IrKey.RED, IrKey.ORANGE, IrKey.YELLOW, IrKey.GREEN, IrKey.CYAN, IrKey.BLUE, IrKey.PURPLE, IrKey.PINK, IrKey.WHITE,
)
private val media = listOf(IrKey.PREVIOUS, IrKey.PLAY_PAUSE, IrKey.PAUSE, IrKey.STOP, IrKey.NEXT)

/** The few keys everybody needs, laid out by what the remote has. Everything else waits behind "More". */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Keypad(remote: Remote, actions: KeypadActions, modifier: Modifier = Modifier) {
    val keys = remember(remote) { IrKey.assign(remote.buttons) }
    val light = remote.category == RemoteCategory.LIGHT
    val hasPad = listOf(IrKey.UP, IrKey.DOWN, IrKey.LEFT, IrKey.RIGHT).count { it in keys } >= 3
    val hasDigits = digits.count { it in keys } >= 8
    val hasColors = colors.count { it in keys } >= 3
    val placed = remember(remote) {
        buildSet {
            addAll(listOf(IrKey.POWER, IrKey.SOURCE, IrKey.MUTE, IrKey.VOL_UP, IrKey.VOL_DOWN, IrKey.CH_UP, IrKey.CH_DOWN, IrKey.BACK, IrKey.HOME, IrKey.MENU))
            if (IrKey.POWER !in keys) addAll(listOf(IrKey.POWER_ON, IrKey.POWER_OFF))
            if (light) addAll(listOf(IrKey.BRIGHTER, IrKey.DARKER))
            if (hasPad) addAll(listOf(IrKey.UP, IrKey.DOWN, IrKey.LEFT, IrKey.RIGHT, IrKey.OK))
            if (hasDigits) addAll(digits)
            if (hasColors) addAll(colors)
            addAll(media)
        }.mapNotNull { keys[it]?.name }.toSet()
    }
    val rest = remember(remote) { remote.buttons.filter { it.name !in placed } }
    var showDigits by rememberSaveable(remote.id) { mutableStateOf(false) }
    var showRest by rememberSaveable(remote.id) { mutableStateOf(placed.size < 6) }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val top = listOf(IrKey.POWER, IrKey.POWER_ON, IrKey.POWER_OFF, IrKey.SOURCE, IrKey.MUTE)
        if (top.any { it in keys }) Row(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
            val power = keys[IrKey.POWER]
            if (power != null) {
                RoundKey(keys[IrKey.SOURCE], actions)
                RoundKey(power, actions, size = 76, strong = true)
                RoundKey(keys[IrKey.MUTE], actions)
            } else {
                keys[IrKey.SOURCE]?.let { RoundKey(it, actions) }
                keys[IrKey.POWER_ON]?.let { RoundKey(it, actions, size = 68, strong = true, text = true) }
                keys[IrKey.POWER_OFF]?.let { RoundKey(it, actions, size = 68, text = true) }
                keys[IrKey.MUTE]?.let { RoundKey(it, actions) }
            }
        }
        if (light && (IrKey.BRIGHTER in keys || IrKey.DARKER in keys)) {
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                listOf(IrKey.DARKER, IrKey.BRIGHTER).mapNotNull { keys[it] }.forEach { RoundKey(it, actions, size = 64) }
            }
        }
        if (hasPad) DirectionPad(keys, actions)
        val nav = listOf(IrKey.BACK, IrKey.HOME, IrKey.MENU).mapNotNull { keys[it] }
        val volume = IrKey.VOL_UP in keys || IrKey.VOL_DOWN in keys
        val channel = IrKey.CH_UP in keys || IrKey.CH_DOWN in keys
        if (volume || channel || nav.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                if (volume) Rocker(keys[IrKey.VOL_UP], keys[IrKey.VOL_DOWN], stringResource(R.string.keypad_volume), actions)
                if (nav.isNotEmpty() && (volume || channel)) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { nav.forEach { RoundKey(it, actions, size = 52) } }
                } else {
                    nav.forEach { RoundKey(it, actions) }
                }
                if (channel) Rocker(keys[IrKey.CH_UP], keys[IrKey.CH_DOWN], stringResource(R.string.keypad_channel), actions)
            }
        }
        val mediaKeys = media.mapNotNull { keys[it] }
        if (mediaKeys.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { mediaKeys.forEach { RoundKey(it, actions, size = 52) } }
        if (hasColors) {
            FlowRow(
                Modifier.widthIn(max = 320.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) { colors.forEach { key -> keys[key]?.let { ColorKey(it, keyColor(key)!!, actions, if (light) 56 else 48) } } }
        }
        if (hasDigits) {
            Expander(stringResource(R.string.keypad_digits), showDigits) { showDigits = !showDigits }
            AnimatedVisibility(showDigits) {
                FlowRow(
                    Modifier.width(248.dp), maxItemsInEachRow = 3,
                    horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) { digits.forEach { RoundKey(keys[it], actions, size = 64, text = true) } }
            }
        }
        if (rest.isNotEmpty()) {
            if (placed.isNotEmpty()) Expander(stringResource(R.string.keypad_more, rest.size), showRest) { showRest = !showRest }
            AnimatedVisibility(showRest || placed.isEmpty()) {
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) { rest.forEach { TextKey(it, actions) } }
            }
        }
    }
}

@Composable
private fun Expander(text: String, open: Boolean, onClick: () -> Unit) {
    val turn by animateFloatAsState(if (open) 180f else 0f, label = "turn")
    Row(
        Modifier.pressable(onClick).heightIn(min = 48.dp).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = Type.item, color = Ink.muted)
        Icon(Icons.Down, null, Modifier.size(18.dp).graphicsLayer { rotationZ = turn }, Ink.muted)
    }
}

/**
 * Sends while pressed. The keypad scrolls, so a touch only counts once it is a tap or rests for a moment;
 * otherwise every scroll would send something.
 */
@Composable
private fun KeySurface(
    button: IrButton,
    actions: KeypadActions,
    shape: Shape,
    modifier: Modifier = Modifier,
    fill: Color = Ink.surface,
    label: String = spokenLabelFor(button.name),
    content: @Composable (tint: Color) -> Unit,
) {
    val current by rememberUpdatedState(actions)
    val haptics = LocalHapticFeedback.current
    val accent = LocalAccent.current
    var down by remember { mutableStateOf(false) }
    val glow by animateFloatAsState(if (down) 1f else 0f, spring(stiffness = 900f), label = "glow")
    val scale by animateFloatAsState(if (down) 0.93f else 1f, spring(0.5f, 900f), label = "scale")
    val isSelected = actions.selected == button.name
    Box(
        modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .drawBehind { drawRect(lerp(fill, accent, 0.55f * glow)) }
            .border(1.25.dp, if (isSelected) accent else if (fill == Color.Transparent) Color.Transparent else Ink.line, shape)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = label
                selected = isSelected
                onClick {
                    current.tap(button)
                    true
                }
            }
            .pointerInput(button) {
                awaitEachGesture {
                    awaitFirstDown()
                    val quick = try {
                        withTimeout(HOLD_AFTER_MS) { waitForUpOrCancellation() }
                    } catch (_: PointerEventTimeoutCancellationException) {
                        down = true
                        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                        current.press(button)
                        try {
                            do {
                                val event = awaitPointerEvent()
                                event.changes.forEach { it.consume() }
                            } while (event.changes.any { it.pressed })
                        } finally {
                            down = false
                            current.release()
                        }
                        null
                    }
                    if (quick != null) {
                        quick.consume()
                        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                        current.tap(button)
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) { content(if (isSelected) lerp(accent, Ink.text, glow) else Ink.text) }
}

private const val HOLD_AFTER_MS = 90L

@Composable
private fun RoundKey(button: IrButton?, actions: KeypadActions, size: Int = 60, strong: Boolean = false, text: Boolean = false) {
    if (button == null) {
        Box(Modifier.size(size.dp))
        return
    }
    val fill = if (strong) lerp(Ink.surface, LocalAccent.current, 0.16f) else Ink.surface
    KeySurface(button, actions, CircleShape, Modifier.size(size.dp), fill) { tint ->
        val icon = if (text) null else iconFor(button.name)
        if (icon != null) Icon(icon, null, Modifier.size((size * 0.42f).dp), if (strong) LocalAccent.current else tint)
        else Text(labelFor(button.name), Modifier.padding(4.dp), style = Type.item, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ColorKey(button: IrButton, color: Color, actions: KeypadActions, size: Int) {
    KeySurface(button, actions, CircleShape, Modifier.size(size.dp)) {
        Box(Modifier.size((size * 0.56f).dp).background(color, CircleShape))
    }
}

@Composable
private fun TextKey(button: IrButton, actions: KeypadActions) {
    KeySurface(button, actions, RoundedCornerShape(16.dp), Modifier.heightIn(min = 48.dp).widthIn(min = 56.dp, max = 200.dp), label = labelFor(button.name)) { tint ->
        Text(labelFor(button.name), Modifier.padding(horizontal = 16.dp), style = Type.small, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Rocker(up: IrButton?, down: IrButton?, label: String, actions: KeypadActions) {
    if (up == null || down == null) {
        RoundKey(up ?: down, actions)
        return
    }
    val shape = RoundedCornerShape(36.dp)
    Column(
        Modifier.width(72.dp).height(176.dp).clip(shape).background(Ink.surface).border(1.25.dp, Ink.line, shape),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        RockerHalf(up, actions, Modifier.weight(1f))
        Text(label, style = Type.small, color = Ink.muted, maxLines = 1)
        RockerHalf(down, actions, Modifier.weight(1f))
    }
}

@Composable
private fun RockerHalf(button: IrButton, actions: KeypadActions, modifier: Modifier) {
    KeySurface(button, actions, RoundedCornerShape(34.dp), modifier.fillMaxWidth(), Color.Transparent) { tint ->
        Icon(iconFor(button.name), null, Modifier.size(26.dp), tint)
    }
}

@Composable
private fun DirectionPad(keys: Map<IrKey, IrButton>, actions: KeypadActions) {
    Box(Modifier.size(216.dp).background(Ink.surface, CircleShape).border(1.25.dp, Ink.line, CircleShape)) {
        @Composable
        fun arrow(key: IrKey, alignment: Alignment) {
            val button = keys[key] ?: return
            KeySurface(button, actions, CircleShape, Modifier.align(alignment).padding(5.dp).size(64.dp), Color.Transparent) { tint ->
                Icon(iconFor(button.name), null, Modifier.size(28.dp), tint)
            }
        }
        arrow(IrKey.UP, Alignment.TopCenter)
        arrow(IrKey.LEFT, Alignment.CenterStart)
        arrow(IrKey.RIGHT, Alignment.CenterEnd)
        arrow(IrKey.DOWN, Alignment.BottomCenter)
        keys[IrKey.OK]?.let { ok ->
            KeySurface(ok, actions, CircleShape, Modifier.align(Alignment.Center).size(72.dp), Ink.raised) { tint -> Text("OK", style = Type.item, color = tint) }
        }
    }
}
