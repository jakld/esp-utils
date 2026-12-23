package com.jakob.esputils.feature.input

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jakob.esputils.R
import com.jakob.esputils.ui.theme.Ink
import com.jakob.esputils.ui.theme.LocalAccent
import com.jakob.esputils.ui.theme.Type

/** Down as long as the finger is, like a real key. Whatever happens, [onRelease] follows [onPress]. */
@Composable
fun Modifier.holdable(label: String, onPress: () -> Unit, onRelease: () -> Unit): Modifier {
    val haptics = LocalHapticFeedback.current
    val press by rememberUpdatedState(onPress)
    val release by rememberUpdatedState(onRelease)
    return this
        .semantics(mergeDescendants = true) {
            role = Role.Button
            contentDescription = label
            onClick {
                press()
                release()
                true
            }
        }
        .pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown().consume()
                haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                press()
                try {
                    // Sliding off the key does not let go of it.
                    do {
                        val event = awaitPointerEvent()
                        event.changes.forEach { it.consume() }
                    } while (event.changes.any { it.pressed })
                } finally {
                    release()
                }
            }
        }
}

@Composable
fun HoldKey(
    label: String,
    onPress: () -> Unit,
    onRelease: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    /** Shown instead of the full name where space is short. */
    text: String = label,
    shape: Shape = RoundedCornerShape(14.dp),
    iconSize: Dp = 20.dp,
    showText: Boolean = icon == null,
) {
    var down by remember { mutableStateOf(false) }
    KeyFace(down, shape, modifier.holdable(label, onPress = {
        down = true
        onPress()
    }, onRelease = {
        down = false
        onRelease()
    })) {
        androidx.compose.foundation.layout.Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (icon != null) Icon(icon, null, Modifier.size(iconSize), Ink.text)
            if (showText) Text(text, style = Type.small, color = Ink.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun latchState(latch: Latch?) =
    stringResource(if (latch == null) R.string.key_state_up else if (latch == Latch.ONCE) R.string.key_state_once else R.string.key_state_locked)

/** Strg, Alt and so on: a tap is for the next key, a long press keeps it down. */
@Composable
fun LatchKey(label: String, latch: Latch?, onToggle: () -> Unit, onLock: () -> Unit, modifier: Modifier = Modifier, state: String = latchState(latch)) {
    val haptics = LocalHapticFeedback.current
    val accent = LocalAccent.current
    val shape = RoundedCornerShape(14.dp)
    KeyFace(
        latch == Latch.LOCKED, shape,
        modifier
            .then(if (latch != null) Modifier.border(1.5.dp, accent, shape) else Modifier)
            .semantics { stateDescription = state }
            .combinedClickable(
                interactionSource = null, indication = null, role = Role.Switch,
                onLongClickLabel = stringResource(R.string.key_lock),
                onLongClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLock()
                },
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                    onToggle()
                },
            ),
    ) { Text(label, style = Type.small, color = if (latch == Latch.ONCE) accent else Ink.text, maxLines = 1) }
}

@Composable
private fun KeyFace(down: Boolean, shape: Shape, modifier: Modifier, content: @Composable () -> Unit) {
    val accent = LocalAccent.current
    val glow by animateFloatAsState(if (down) 1f else 0f, spring(stiffness = 900f), label = "glow")
    val scale by animateFloatAsState(if (down) 0.95f else 1f, spring(0.5f, 900f), label = "scale")
    Box(
        Modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .then(modifier)
            .heightIn(min = 46.dp)
            .clip(shape)
            .drawBehind { drawRect(lerp(Ink.surface, accent, 0.55f * glow)) }
            .border(1.dp, Ink.line, shape),
        contentAlignment = Alignment.Center,
    ) { content() }
}
