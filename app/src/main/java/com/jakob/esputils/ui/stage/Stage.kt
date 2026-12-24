package com.jakob.esputils.ui.stage

import android.opengl.Matrix
import android.util.Log
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.jakob.esputils.device.DeviceKind
import com.jakob.esputils.device.LedConfig
import com.jakob.esputils.device.LedMode
import com.jakob.esputils.ui.theme.LocalAccent
import com.jakob.esputils.ui.theme.LocalMotion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlin.math.PI
import kotlin.math.abs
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
internal fun ledLevel(led: LedConfig, sending: Boolean): Float {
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

/** Moves the device models between the places the screens want them at. Both are drawn while one is swiped to the other. */
@Composable
fun DeviceStage(
    stage: StageState, modifier: Modifier = Modifier,
    /** Shows on the model that its button has to be pressed. */
    askForPress: Boolean = false,
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val height = maxHeight
        val density = LocalDensity.current
        val canvas = minOf(maxWidth, height * 0.46f)
        val scene = stage.scene
        val motion = LocalMotion.current
        val move = spring<Float>(0.78f, 170f)
        val centre by animateFloatAsState(
            when (scene) {
                Scene.HOME -> 0.675f
                Scene.LED -> LED_CENTRE
                Scene.HIDDEN -> 1.02f
            },
            if (motion) move else tween(0), label = "centre",
        )
        val scale by animateFloatAsState(
            when (scene) {
                Scene.HOME -> 0.88f
                Scene.LED -> 0.80f
                Scene.HIDDEN -> 0.25f
            },
            if (motion) move else tween(0), label = "scale",
        )
        val alpha by animateFloatAsState(if (scene == Scene.HIDDEN) 0f else 1f, tween(if (scene == Scene.HIDDEN) 180 else 260), label = "alpha")
        val poses = remember { stage.models.mapValues { Pose() } }
        val renderer = rememberRenderer()

        LightLink(stage, scene == Scene.HOME)
        Box(
            Modifier
                .fillMaxWidth()
                .height(canvas * VIEW_HEIGHT)
                .align(Alignment.TopCenter)
                .graphicsLayer {
                    val h = with(density) { height.toPx() }
                    val floating = if (motion) 5.dp.toPx() * sin(stage.time * 2f * PI.toFloat() / 5f) * (1f - stage.docked.value) else 0f
                    val lift = -h * 0.045f * (1f - stage.docked.value) * (if (scene == Scene.HOME) 1f else 0f)
                    val rest = h * centre + lift + floating
                    translationY = rest + (h * 1.0f - rest) * stage.dive.value - size.height / 2
                    this.alpha = alpha
                },
        ) {
            Halo(stage, poses, Modifier.fillMaxSize())
            if (renderer != null) AndroidView({ renderer.view }, Modifier.fillMaxSize())
        }
        if (askForPress && scene == Scene.HOME) PressRings(stage, centre)

        val lifecycle = LocalLifecycleOwner.current
        LaunchedEffect(renderer, motion) {
            if (renderer == null) return@LaunchedEffect
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) withFrameNanos { now ->
                    if (alpha <= 0.01f) return@withFrameNanos
                    stage.models.values.forEach { model -> poses.getValue(model.kind).follow(stage, model, scale, motion) }
                    val panel = stage.models.getValue(DeviceKind.T_EMBED)
                    renderer.frame(now, poses, panel.picture, 0.25f + 0.75f * panel.power.value)
                }
            }
        }
    }
}

/** The 3D view with its models. They are read while the rest of the app is already on the screen. Null if the phone cannot show it. */
@Composable
private fun rememberRenderer(): DeviceRenderer? {
    val context = LocalContext.current
    val renderer = remember {
        try {
            DeviceRenderer(context)
        } catch (e: RuntimeException) {
            Log.w("DeviceStage", "no 3D view", e)
            null
        } catch (e: LinkageError) {
            Log.w("DeviceStage", "no 3D view", e)
            null
        }
    } ?: return null
    var broken by remember { mutableStateOf(false) }
    LaunchedEffect(renderer) {
        renderer.view.alpha = 0f
        try {
            coroutineScope {
                val room = async(Dispatchers.IO) { ModelAssets.read(context.assets, "models/room.light") }
                val models = DeviceKind.entries.map { kind -> async(Dispatchers.IO) { ModelAssets.load(context.assets, kind) } }
                renderer.setRoom(room.await())
                models.forEach { renderer.add(it.await(), context.assets) }
            }
            renderer.view.animate().alpha(1f).setDuration(300)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("DeviceStage", "no models", e)
            broken = true
        } catch (e: OutOfMemoryError) {
            Log.w("DeviceStage", "no models", e)
            broken = true
        }
    }
    DisposableEffect(renderer) { onDispose { renderer.destroy() } }
    return renderer.takeUnless { broken }
}

private const val VIEW_HEIGHT = 1.15f

/** How far apart the models stand, in millimetres of the view. */
private const val SPACING = 48f

private class Size3D(val fit: Float, val led: Float, val docked: Float, val middle: Float)

private val DeviceKind.size get() = when (this) {
    DeviceKind.ATOM_S3 -> Size3D(1f, 1f, 1f, -2f)
    // Four times as long. Lying across the screen it has the most room, at the phone's port it stands up.
    DeviceKind.T_EMBED -> Size3D(0.385f, 0.96f, 0.72f, -11f)
}

private val scratch = FloatArray(16)
private val turned = FloatArray(16)

private fun Pose.follow(stage: StageState, model: ModelState, scale: Float, motion: Boolean) {
    val beside = model.kind.ordinal - stage.page
    visible = abs(beside) < 0.98f
    if (!visible) return
    val docked = model.docked.value
    val dive = model.dive.value
    val calm = 1f - 0.75f * docked
    val yaw = (if (motion) 0.16f * sin(stage.time * 0.5f) * calm else 0f) - 0.35f * stage.tilt.x
    val pitch = 0.62f + (if (motion) 0.05f * sin(stage.time * 0.8f) * (1f - docked) else 0f) + 0.30f * stage.tilt.y
    val size = model.kind.size
    val onLight = ((0.88f - scale) / 0.08f).coerceIn(0f, 1f)
    val grown = size.fit * scale * (1f - 0.62f * dive.coerceIn(-0.1f, 1f)) * lerp(1f, size.led, onLight) * lerp(1f, size.docked, docked.coerceIn(0f, 1f) * (1f - onLight))
    Matrix.setIdentityM(scratch, 0)
    Matrix.translateM(scratch, 0, beside * SPACING, 0f, -14f * abs(beside))
    Matrix.scaleM(scratch, 0, grown, grown, grown)
    stage.turn.matrix(turned)
    Matrix.multiplyMM(place, 0, scratch, 0, turned, 0)
    // Swiping turns it like something on a table that is pushed at its edge.
    Matrix.rotateM(place, 0, degrees(beside * 0.95f), 0f, 1f, 0f)
    Matrix.rotateM(place, 0, degrees(-pitch), 1f, 0f, 0f)
    Matrix.rotateM(place, 0, degrees(yaw) - if (model.kind == DeviceKind.T_EMBED) 90f * docked else 0f, 0f, 0f, 1f)
    Matrix.translateM(place, 0, 0f, 0f, -size.middle)

    light = 0.30f + 0.70f * model.power.value
    press = model.press.value
    knob = model.knob.value
    leds.fill(0f)
    val count = if (model.kind == DeviceKind.T_EMBED) 8 else 1
    ringLight(count, model.led, model.level * model.power.value * LED_STRENGTH, stage.time, model.signalSince, model.knob.value, model.press.value > 0.5f, leds)
}

private const val LED_STRENGTH = 1.5f

private fun degrees(radians: Float) = radians * 57.29578f

/** The light of the LEDs in the air around the devices. */
@Composable
private fun Halo(stage: StageState, poses: Map<DeviceKind, Pose>, modifier: Modifier) {
    Canvas(modifier) {
        stage.time  // Drawn with every frame, like the models.
        for ((kind, pose) in poses) {
            if (!pose.visible) continue
            val count = if (kind == DeviceKind.T_EMBED) 8 else 1
            val rgb = FloatArray(3) { c -> (0 until count).sumOf { pose.leds[it * 3 + c].toDouble() }.toFloat() / count / LED_STRENGTH }
            val strength = rgb.max()
            if (strength < 0.004f) continue
            val color = Color(encoded(rgb[0] / strength), encoded(rgb[1] / strength), encoded(rgb[2] / strength))
            // The knob on one, the middle of the button on the other.
            val x = if (kind == DeviceKind.T_EMBED) DeviceRenderer.KNOB_X else 0f
            val away = DeviceRenderer.DISTANCE.toFloat() - (pose.place[2] * x + pose.place[14])
            val unit = size.height / 2 / DeviceRenderer.HALF_HEIGHT.toFloat() * DeviceRenderer.DISTANCE.toFloat() / away
            val at = Offset(size.width / 2 + (pose.place[0] * x + pose.place[12]) * unit, size.height / 2 - (pose.place[1] * x + pose.place[13]) * unit)
            val radius = size.height * 0.5f
            val glow = 0.42f * encoded(strength.coerceAtMost(1f))
            drawCircle(
                Brush.radialGradient(0f to color.copy(alpha = glow), 0.35f to color.copy(alpha = glow * 0.42f), 0.7f to color.copy(alpha = glow * 0.08f), 1f to Color.Transparent, center = at, radius = radius),
                radius, at,
            )
        }
    }
}

private fun encoded(linear: Float) = linear.coerceIn(0f, 1f).pow(1 / 2.2f)

const val LED_CENTRE = 0.335f

/** The connection made visible: light in a cable at the phone's port, radio waves anywhere else. */
@Composable
private fun LightLink(stage: StageState, visible: Boolean) {
    val accent = LocalAccent.current
    val motion = LocalMotion.current
    val shown by animateFloatAsState(if (visible) 1f else 0f, tween(200), label = "link")
    Canvas(Modifier.fillMaxSize()) {
        val strength = shown * stage.power.value * (1f - stage.dive.value.coerceIn(0f, 1f))
        radio(stage, accent, strength * (1f - stage.docked.value), motion)
        val cable = strength * stage.docked.value.coerceIn(0f, 1f)
        if (cable <= 0.01f) return@Canvas
        val top = size.height * 0.74f
        val bottom = size.height - (DomeRadius - 10.dp).toPx()
        val x = size.width / 2
        fun line(width: Float, alpha: Float) = drawLine(accent.copy(alpha = alpha * cable), Offset(x, top), Offset(x, bottom), width, StrokeCap.Round)
        line(14.dp.toPx(), 0.10f)
        line(6.dp.toPx(), 0.22f)
        line(2.dp.toPx(), 0.9f)
        if (motion) repeat(2) { i ->
            val phase = (stage.time * 0.55f + i / 2f) % 1f
            val y = bottom + (top - bottom) * phase
            drawCircle(Color.White.copy(alpha = sin(phase * PI.toFloat()) * cable), 2.5.dp.toPx(), Offset(x, y))
        }
    }
}

private fun DrawScope.radio(stage: StageState, accent: Color, strength: Float, motion: Boolean) {
    if (strength <= 0.01f) return
    val from = Offset(size.width / 2, size.height * 0.672f)
    val reach = size.height - (DomeRadius - 14.dp).toPx() - from.y
    arcs(from, 62f, 56f, reach * 0.34f, reach, accent, strength, if (motion) stage.time * 0.42f else 0.2f)
}

/** Three arcs that travel outwards from [centre], each fading in and out on its way. */
private fun DrawScope.arcs(centre: Offset, start: Float, sweep: Float, near: Float, far: Float, color: Color, strength: Float, time: Float) {
    repeat(3) { i ->
        val phase = (time + i / 3f) % 1f
        val radius = near + (far - near) * phase
        val alpha = sin(phase * PI.toFloat()) * strength
        val corner = Offset(centre.x - radius, centre.y - radius)
        val box = Size(radius * 2, radius * 2)
        drawArc(color.copy(alpha = 0.16f * alpha), start, sweep, false, corner, box, style = Stroke(9.dp.toPx(), cap = StrokeCap.Round))
        drawArc(color.copy(alpha = 0.95f * alpha), start, sweep, false, corner, box, style = Stroke(2.25.dp.toPx(), cap = StrokeCap.Round))
    }
}

@Composable
private fun PressRings(stage: StageState, centre: Float) {
    val accent = LocalAccent.current
    val motion = LocalMotion.current
    Canvas(Modifier.fillMaxSize()) {
        val at = Offset(size.width / 2, size.height * (centre - 0.09f))
        repeat(2) { i ->
            val phase = if (motion) (stage.time * 0.55f + i / 2f) % 1f else 0.3f + 0.3f * i
            drawCircle(accent.copy(alpha = 0.9f * (1f - phase)), size.width * (0.07f + 0.24f * phase), at, style = Stroke(2.dp.toPx()))
        }
    }
}

/** The phone looking around: arcs that rise from its lower edge while nothing is connected. */
@Composable
fun SearchHint(stage: StageState, searching: Boolean, modifier: Modifier = Modifier) {
    val accent = LocalAccent.current
    val motion = LocalMotion.current
    val shown by animateFloatAsState(if (searching) 1f else 0f, tween(300), label = "search")
    Canvas(modifier.fillMaxSize()) {
        val strength = shown * (1f - stage.linked.value.coerceIn(0f, 1f))
        if (strength <= 0.01f) return@Canvas
        val from = Offset(size.width / 2, size.height + 10.dp.toPx())
        arcs(from, 232f, 76f, 34.dp.toPx(), 150.dp.toPx(), accent, strength, if (motion) stage.time * 0.42f else 0.2f)
    }
}
