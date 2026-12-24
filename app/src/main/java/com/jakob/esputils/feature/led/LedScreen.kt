package com.jakob.esputils.feature.led

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jakob.esputils.R
import com.jakob.esputils.device.DeviceKind
import com.jakob.esputils.device.LedConfig
import com.jakob.esputils.device.LedEffect
import com.jakob.esputils.device.LedMode
import com.jakob.esputils.ui.components.Chip
import com.jakob.esputils.ui.components.Icons
import com.jakob.esputils.ui.components.LightSlider
import com.jakob.esputils.ui.components.TopBar
import com.jakob.esputils.ui.components.pressable
import com.jakob.esputils.ui.stage.DomeSpace
import com.jakob.esputils.ui.stage.LED_CENTRE
import com.jakob.esputils.ui.stage.LocalStage
import com.jakob.esputils.ui.theme.Ink
import com.jakob.esputils.ui.theme.LocalAccent
import com.jakob.esputils.ui.theme.LocalMotion
import com.jakob.esputils.ui.theme.Type
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun LedScreen(controller: LedController, kind: DeviceKind, onBack: () -> Unit) {
    val config by controller.config.collectAsStateWithLifecycle()
    // Hue has no meaning for white, so it is kept here instead of being read back from the colour.
    var hue by remember { mutableFloatStateOf(0f) }
    var saturation by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(config.color) {
        if (Color.hsv(hue, saturation, 1f).toArgb() and 0xFFFFFF != config.color) {
            val hsv = FloatArray(3).also { android.graphics.Color.colorToHSV(config.color or (0xFF shl 24), it) }
            if (hsv[1] > 0.01f) hue = hsv[0]
            saturation = hsv[1]
        }
    }
    fun pick(newHue: Float, newSaturation: Float) {
        hue = newHue.coerceIn(0f, 359.9f)
        saturation = newSaturation
        controller.update(config.copy(color = Color.hsv(hue, saturation, 1f).toArgb() and 0xFFFFFF))
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val ring = minOf(maxWidth - 40.dp, maxHeight * 0.40f)
        val centre = maxHeight * LED_CENTRE
        HueRing(
            hue, { pick(it, if (saturation < 0.05f) 1f else saturation) },
            Modifier.align(Alignment.TopCenter).offset(y = centre - ring / 2).size(ring),
        )
        ModelTouch(Modifier.align(Alignment.TopCenter).offset(y = centre - ring * 0.36f).size(ring * 0.72f))
        TopBar(stringResource(R.string.led_title), onBack, stringResource(R.string.back), Modifier.statusBarsPadding())
        Column(
            Modifier
                .fillMaxSize()
                .padding(top = centre + ring / 2 + 8.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            LightSlider(
                saturation, { pick(hue, it) }, stringResource(R.string.led_saturation), Icons.Led,
                Brush.horizontalGradient(listOf(Color.White, Color.hsv(hue, 1f, 1f))),
            )
            LightSlider(
                config.brightness / 255f, { controller.update(config.copy(brightness = (it * 255).toInt())) },
                stringResource(R.string.led_brightness), Icons.Sun,
                Brush.horizontalGradient(listOf(Ink.raised, Color.hsv(hue, saturation, 1f))),
            )
            if (kind == DeviceKind.T_EMBED) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LedEffect.entries.forEach { effect ->
                    Chip(stringResource(effect.title()), (config.effect ?: LedEffect.SOLID) == effect, { controller.update(config.copy(effect = effect)) })
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LedMode.entries.forEach { mode ->
                    ModeCard(mode, config, { controller.update(config.copy(mode = mode)) }, Modifier.weight(1f))
                }
            }
            Spacer(Modifier.height(DomeSpace))
        }
    }
}

private fun LedEffect.title(): Int = when (this) {
    LedEffect.SOLID -> R.string.led_fx_solid
    LedEffect.BREATHE -> R.string.led_fx_breathe
    LedEffect.COMET -> R.string.led_fx_comet
    LedEffect.RAINBOW -> R.string.led_fx_rainbow
    LedEffect.KNOB -> R.string.led_fx_knob
}

/** Inside the ring a finger turns the model around. */
@Composable
private fun ModelTouch(modifier: Modifier) {
    val turn = LocalStage.current.turn
    Box(
        modifier.pointerInput(turn) {
            awaitEachGesture {
                val down = awaitFirstDown()
                turn.start()
                var last = down.uptimeMillis
                drag(down.id) {
                    val moved = it.positionChange()
                    it.consume()
                    // Half a turn across the area
                    turn.drag(moved.x / size.width * PI.toFloat(), moved.y / size.height * PI.toFloat(), (it.uptimeMillis - last) / 1000f)
                    last = it.uptimeMillis
                }
                turn.end()
            }
        },
    )
}

@Composable
private fun HueRing(hue: Float, onChange: (Float) -> Unit, modifier: Modifier) {
    val change by rememberUpdatedState(onChange)
    val haptics = LocalHapticFeedback.current
    val label = stringResource(R.string.led_hue)
    val colors = remember { List(37) { Color.hsv((it * 10f) % 360f, 1f, 1f) } }
    Canvas(
        modifier
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(hue, 0f..360f)
                setProgress {
                    change(it)
                    true
                }
            }
            .pointerInput(Unit) {
                fun angle(at: Offset): Float {
                    val d = at - Offset(size.width / 2f, size.height / 2f)
                    return (Math.toDegrees(atan2(d.y, d.x).toDouble()).toFloat() + 360f) % 360f
                }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    // Only the ring itself reacts, not the device inside it.
                    val r = (down.position - Offset(size.width / 2f, size.height / 2f)).getDistance()
                    if (abs(r - size.width / 2f + 14.dp.toPx()) > 30.dp.toPx()) return@awaitEachGesture
                    down.consume()
                    var step = -1
                    fun move(at: Offset) {
                        val a = angle(at)
                        change(a)
                        if ((a / 15).toInt() != step) {
                            step = (a / 15).toInt()
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                        }
                    }
                    move(down.position)
                    drag(down.id) {
                        it.consume()
                        move(it.position)
                    }
                }
            },
    ) {
        val band = 14.dp.toPx()
        val radius = size.width / 2 - 14.dp.toPx()
        drawCircle(Brush.sweepGradient(colors), radius, alpha = 0.18f, style = Stroke(band * 2.1f))
        drawCircle(Brush.sweepGradient(colors), radius, style = Stroke(band))
        val a = hue / 180f * PI.toFloat()
        val knob = center + Offset(cos(a), sin(a)) * radius
        drawCircle(Ink.background, 17.dp.toPx(), knob)
        drawCircle(Color.White, 14.dp.toPx(), knob)
        drawCircle(Color.hsv(hue, 1f, 1f), 10.5.dp.toPx(), knob)
    }
}

/** Shows what the mode does: every two seconds a signal goes out and the light reacts. */
@Composable
private fun ModeCard(mode: LedMode, config: LedConfig, onClick: () -> Unit, modifier: Modifier) {
    val active = config.mode == mode
    val accent = LocalAccent.current
    val motion = LocalMotion.current
    var time by remember { mutableFloatStateOf(0f) }
    if (motion) LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        while (true) withFrameNanos { time = (it - start) / 1e9f }
    }
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier
            .pressable(onClick, role = Role.RadioButton)
            .clip(shape)
            .background(if (active) accent.copy(alpha = 0.10f) else Ink.surface)
            .border(1.dp, if (active) accent else Ink.line, shape)
            .semantics { selected = active }
            .padding(horizontal = 8.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Canvas(Modifier.size(44.dp, 36.dp)) {
            val phase = time % 2f
            val sending = motion && phase < 0.45f
            val lit = when (mode) {
                LedMode.ON -> 1f
                LedMode.DIP -> if (sending) 0.08f else 1f
                LedMode.FLASH -> if (sending || !motion) 1f else 0.08f
            }
            val led = Color(0xFF000000 or config.color.toLong())
            if (motion && phase < 1f) {
                drawCircle(Ink.faint.copy(alpha = 0.7f * (1f - phase)), 7.dp.toPx() + phase * 12.dp.toPx(), style = Stroke(1.25.dp.toPx()))
            }
            drawCircle(Brush.radialGradient(listOf(led.copy(alpha = 0.6f * lit), Color.Transparent), center, 18.dp.toPx()), 18.dp.toPx())
            drawCircle(Ink.line, 6.dp.toPx())
            drawCircle(led.copy(alpha = lit), 6.dp.toPx())
        }
        Text(
            stringResource(mode.title()), style = Type.small, color = if (active) Ink.text else Ink.muted,
            textAlign = TextAlign.Center, minLines = 2, maxLines = 3,
        )
    }
}
