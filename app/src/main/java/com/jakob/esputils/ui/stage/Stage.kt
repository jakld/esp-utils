package com.jakob.esputils.ui.stage

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.jakob.esputils.device.LedConfig
import com.jakob.esputils.device.LedMode
import com.jakob.esputils.ui.theme.LocalAccent
import com.jakob.esputils.ui.theme.LocalMotion
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

/** Light rising from the port. Fills the screen behind everything else. */
@Composable
fun Backdrop(stage: StageState, modifier: Modifier = Modifier) {
    val accent = LocalAccent.current
    Canvas(modifier.fillMaxSize()) {
        val port = Offset(size.width / 2, size.height)
        val strength = 0.05f + 0.13f * stage.power.value
        drawRect(
            Brush.radialGradient(
                0f to accent.copy(alpha = strength), 0.45f to accent.copy(alpha = strength * 0.28f), 1f to Color.Transparent,
                center = port, radius = size.height * 0.75f,
            ),
        )
    }
}

/** The rings that run from the port through the whole screen while a signal is sent. */
@Composable
fun Waves(stage: StageState, modifier: Modifier = Modifier) {
    val accent = LocalAccent.current
    Canvas(modifier.fillMaxSize()) {
        val port = Offset(size.width / 2, size.height)
        for (wave in stage.visibleWaves()) {
            val fade = (1f - wave.progress).pow(1.8f) * minOf(1f, wave.progress * 8f) * minOf(1f, wave.strength)
            val radius = wave.progress * size.height * 1.15f
            drawCircle(
                Brush.radialGradient(
                    0f to Color.Transparent, 0.80f to Color.Transparent, 0.97f to accent.copy(alpha = 0.16f * fade), 1f to Color.Transparent,
                    center = port, radius = radius.coerceAtLeast(1f),
                ),
                radius, port,
            )
            drawCircle(accent.copy(alpha = 0.55f * fade), radius * 0.97f, port, style = Stroke((1f + 1.5f * fade).dp.toPx()))
        }
    }
}

/** How bright the LED is right now, following the same rules as the firmware. */
@Composable
fun ledLevel(led: LedConfig, sending: Boolean): Float {
    val signal = remember { Animatable(0f) }
    LaunchedEffect(sending) {
        if (sending) signal.animateTo(1f, tween(40)) else signal.animateTo(0f, tween(160, delayMillis = 110))
    }
    val lit = when (led.mode) {
        LedMode.ON -> 1f
        LedMode.DIP -> 1f - signal.value
        LedMode.FLASH -> signal.value
    }
    // The real LED is dazzling long before the slider ends, so the curve is steep at the bottom.
    return lit * (led.brightness / 255f).pow(0.45f)
}

/** Moves the device model between the places the screens want it at. */
@Composable
fun DeviceStage(stage: StageState, led: LedConfig, sending: Boolean, buttonDown: Boolean, modifier: Modifier = Modifier) {
    val level by rememberUpdatedState(ledLevel(led, sending))
    val color by rememberUpdatedState(Color(0xFF000000 or led.color.toLong()))
    LaunchedEffect(buttonDown) { stage.press.animateTo(if (buttonDown) 1f else 0f, spring(0.5f, 1400f)) }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val height = maxHeight
        val density = LocalDensity.current
        // The canvas is larger than the device, its halo needs the room.
        val canvas = minOf(maxWidth, height * 0.46f)
        val scene = stage.scene
        val motion = LocalMotion.current
        val move = spring<Float>(0.78f, 170f)
        val centre by animateFloatAsState(
            when (scene) {
                Scene.HOME -> 0.655f
                Scene.LED -> LED_CENTRE
                Scene.HIDDEN -> 1.02f
            },
            if (motion) move else tween(0), label = "centre",
        )
        val scale by animateFloatAsState(
            when (scene) {
                Scene.HOME -> 1f
                Scene.LED -> 0.80f
                Scene.HIDDEN -> 0.25f
            },
            if (motion) move else tween(0), label = "scale",
        )
        val alpha by animateFloatAsState(if (scene == Scene.HIDDEN) 0f else 1f, tween(if (scene == Scene.HIDDEN) 180 else 260), label = "alpha")
        val pose = remember(stage, motion) {
            DevicePose(
                yaw = { (if (motion) 0.16f * sin(stage.time * 0.5f) * (1f - 0.75f * stage.docked.value) else 0f) - 0.35f * stage.tilt.x },
                pitch = { 0.62f + (if (motion) 0.05f * sin(stage.time * 0.8f) * (1f - stage.docked.value) else 0f) + 0.30f * stage.tilt.y },
                press = { stage.press.value },
                led = { color },
                glow = { level * stage.power.value },
                light = { 0.42f + 0.58f * stage.power.value },
            )
        }
        if (alpha > 0.01f) {
            LightLink(stage, scene == Scene.HOME)
            Box(
                Modifier
                    .size(canvas)
                    .align(Alignment.TopCenter)
                    .graphicsLayer {
                        val h = with(density) { height.toPx() }
                        val floating = if (motion) 5.dp.toPx() * sin(stage.time * 2f * PI.toFloat() / 5f) * (1f - stage.docked.value) else 0f
                        val lift = -h * 0.045f * (1f - stage.docked.value) * (if (scene == Scene.HOME) 1f else 0f)
                        val rest = h * centre + lift + floating
                        val dive = stage.dive.value
                        translationY = rest + (h * 1.0f - rest) * dive - size.height / 2
                        val s = scale * (1f - 0.62f * dive.coerceIn(-0.1f, 1f))
                        scaleX = s
                        scaleY = s
                        this.alpha = alpha
                    },
            ) { DeviceModel(pose, Modifier.fillMaxSize()) }
        }
    }
}

const val LED_CENTRE = 0.335f

/** The connection made visible: light running between the device's port and the phone's. */
@Composable
private fun LightLink(stage: StageState, visible: Boolean) {
    val accent = LocalAccent.current
    val motion = LocalMotion.current
    val shown by animateFloatAsState(if (visible) 1f else 0f, tween(200), label = "link")
    Canvas(Modifier.fillMaxSize()) {
        val strength = shown * stage.power.value * (1f - stage.dive.value.coerceIn(0f, 1f))
        if (strength <= 0.01f) return@Canvas
        val top = size.height * 0.74f
        val bottom = size.height - (DomeRadius - 10.dp).toPx()
        val x = size.width / 2
        fun line(width: Float, alpha: Float) = drawLine(accent.copy(alpha = alpha * strength), Offset(x, top), Offset(x, bottom), width, StrokeCap.Round)
        line(14.dp.toPx(), 0.10f)
        line(6.dp.toPx(), 0.22f)
        line(2.dp.toPx(), 0.9f)
        if (motion) repeat(2) { i ->
            val phase = (stage.time * 0.55f + i / 2f) % 1f
            val y = bottom + (top - bottom) * phase
            drawCircle(Color.White.copy(alpha = sin(phase * PI.toFloat()) * strength), 2.5.dp.toPx(), Offset(x, y))
        }
    }
}

/** Shown around the port while nothing is connected: this is where the device goes. */
@Composable
fun PlugHint(stage: StageState, modifier: Modifier = Modifier) {
    val accent = LocalAccent.current
    val motion = LocalMotion.current
    Canvas(modifier.fillMaxSize()) {
        val visible = 1f - stage.docked.value
        if (visible <= 0.01f) return@Canvas
        val port = Size(58.dp.toPx(), 9.dp.toPx())
        val x = size.width / 2
        val y = size.height - 40.dp.toPx()
        drawRoundRect(
            accent.copy(alpha = 0.9f * visible), Offset(x - port.width / 2, y), port,
            androidx.compose.ui.geometry.CornerRadius(port.height / 2), style = Stroke(1.75.dp.toPx()),
        )
        repeat(3) { i ->
            val phase = if (motion) ((stage.time * 0.7f + i / 3f) % 1f) else (i + 1) / 4f
            val cy = y - 58.dp.toPx() + phase * 44.dp.toPx()
            val a = sin(phase * PI.toFloat()) * 0.8f * visible
            val w = 9.dp.toPx()
            drawLine(accent.copy(alpha = a), Offset(x - w, cy - w * 0.55f), Offset(x, cy), 2.dp.toPx(), StrokeCap.Round)
            drawLine(accent.copy(alpha = a), Offset(x + w, cy - w * 0.55f), Offset(x, cy), 2.dp.toPx(), StrokeCap.Round)
        }
    }
}
