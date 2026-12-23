package com.jakob.esputils.feature.input

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.jakob.esputils.R
import com.jakob.esputils.ui.theme.Ink
import com.jakob.esputils.ui.theme.LocalAccent
import com.jakob.esputils.ui.theme.Type

private class Spark(val finger: Long, val at: Offset, val time: Long)
private class Ring(val at: Offset, val time: Long)

/** A dark surface where light follows the fingers. */
@Composable
fun Touchpad(input: InputController, modifier: Modifier = Modifier) {
    val accent = LocalAccent.current
    val haptics = LocalHapticFeedback.current
    val sparks = remember { mutableStateListOf<Spark>() }
    val rings = remember { mutableStateListOf<Ring>() }
    var last by remember { mutableStateOf(Offset.Zero) }
    var now by remember { mutableLongStateOf(0L) }
    var used by remember { mutableStateOf(false) }
    val gestures = remember(input) {
        TouchpadGestures(object : TouchpadGestures.Output {
            override fun move(dx: Float, dy: Float, speed: Float) {
                // Slow is precise, fast crosses the screen.
                val gain = 1.4f + (speed * 1.6f).coerceAtMost(3.2f)
                input.move(dx * gain, dy * gain)
            }

            override fun scroll(dx: Float, dy: Float) = input.scroll(dx, dy)

            override fun button(button: Int, down: Boolean) {
                input.button("pad", button, down)
                if (down) {
                    haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                    rings += Ring(last, SystemClock.uptimeMillis())
                }
            }
        })
    }
    DisposableEffect(gestures) { onDispose { gestures.cancel() } }

    val glowing = sparks.isNotEmpty() || rings.isNotEmpty()
    LaunchedEffect(glowing) {
        while (sparks.isNotEmpty() || rings.isNotEmpty()) withFrameNanos {
            now = SystemClock.uptimeMillis()
            sparks.removeAll { now - it.time > SPARK_MS }
            rings.removeAll { now - it.time > RING_MS }
        }
    }

    val label = stringResource(R.string.pad_label)
    val shape = RoundedCornerShape(28.dp)
    Box(
        modifier
            .fillMaxSize()
            .clip(shape)
            .border(1.dp, Ink.line, shape)
            .systemGestureExclusion()
            .semantics {
                contentDescription = label
                onClick {
                    input.button("pad", MouseButton.LEFT, true)
                    input.button("pad", MouseButton.LEFT, false)
                    true
                }
            }
            .pointerInput(gestures) {
                awaitPointerEventScope {
                    while (true) {
                        val wait = gestures.deadline?.let { it - SystemClock.uptimeMillis() }
                        val event = when {
                            wait == null -> awaitPointerEvent()
                            wait <= 0 -> null
                            else -> withTimeoutOrNull(wait) { awaitPointerEvent() }
                        }
                        if (event == null) {
                            gestures.onTime(SystemClock.uptimeMillis())
                            continue
                        }
                        // The system took the touch away, e.g. for a call. That is no tap.
                        if (event.changes.any { !it.pressed && it.isConsumed }) {
                            gestures.cancel()
                            continue
                        }
                        val time = event.changes.maxOf { it.uptimeMillis }
                        val down = event.changes.filter { it.pressed }
                        down.forEach { change ->
                            last = change.position
                            sparks += Spark(change.id.value, change.position, SystemClock.uptimeMillis())
                        }
                        if (down.isNotEmpty()) used = true
                        gestures.onTouch(time, down.map { TouchpadGestures.Finger(it.id.value, it.position.x / density, it.position.y / density) })
                        event.changes.forEach { it.consume() }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            // A fine grid of points, brighter around the finger.
            val step = 26.dp.toPx()
            val reach = 130.dp.toPx()
            val finger = sparks.lastOrNull()
            val fresh = finger?.let { 1f - (now - it.time) / SPARK_MS.toFloat() }?.coerceIn(0f, 1f) ?: 0f
            val columns = (size.width / step).toInt()
            val rows = (size.height / step).toInt()
            val offset = Offset((size.width - (columns - 1) * step) / 2, (size.height - (rows - 1) * step) / 2)
            for (row in 0 until rows) for (column in 0 until columns) {
                val at = offset + Offset(column * step, row * step)
                val near = if (finger == null) 0f else (1f - (at - finger.at).getDistance() / reach).coerceAtLeast(0f) * fresh
                drawCircle(if (near > 0f) accent.copy(alpha = 0.14f + 0.7f * near) else Ink.line, (1f + 1.2f * near).dp.toPx(), at)
            }
            sparks.groupBy { it.finger }.values.forEach { trail ->
                trail.zipWithNext { a, b ->
                    val age = (1f - (now - b.time) / SPARK_MS.toFloat()).coerceIn(0f, 1f)
                    drawLine(accent.copy(alpha = 0.10f * age), a.at, b.at, 34.dp.toPx() * age, StrokeCap.Round)
                    drawLine(accent.copy(alpha = 0.75f * age), a.at, b.at, 5.dp.toPx() * age, StrokeCap.Round)
                }
                val head = trail.last()
                val age = (1f - (now - head.time) / SPARK_MS.toFloat()).coerceIn(0f, 1f)
                val radius = 54.dp.toPx()
                drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = 0.45f * age), Color.Transparent), head.at, radius), radius, head.at)
            }
            rings.forEach { ring ->
                val progress = ((now - ring.time) / RING_MS.toFloat()).coerceIn(0f, 1f)
                drawCircle(accent.copy(alpha = 0.8f * (1f - progress)), (14 + 60 * progress).dp.toPx(), ring.at, style = Stroke(2.dp.toPx()))
            }
        }
        if (!used) Text(stringResource(R.string.pad_hint), Modifier.padding(32.dp), style = Type.body, color = Ink.muted, textAlign = TextAlign.Center)
    }
}

private const val SPARK_MS = 420L
private const val RING_MS = 380L
