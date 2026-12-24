package com.jakob.esputils.ui.stage

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.jakob.esputils.device.DeviceKind
import com.jakob.esputils.device.LedConfig
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Where the device model is while a screen is open. */
enum class Scene { HOME, LED, HIDDEN }

/** What the model of one device shows and how it moves. */
@Stable
class ModelState(val kind: DeviceKind) {
    /** 0 floating, 1 at the phone's port. */
    val docked = Animatable(0f)

    /** 0 no connection, 1 connected. */
    val linked = Animatable(0f)

    /** 1 while the model dives onto the port. */
    val dive = Animatable(0f)

    /** Room light and LED, 0..1. */
    val power = Animatable(0f)
    val press = Animatable(0f)

    var led by mutableStateOf(LedConfig())

    /** The real button is held right now. */
    var held by mutableStateOf(false)

    /** When the last signal began, on the clock of the stage. Null while nothing is sent. */
    var signalSince by mutableStateOf<Float?>(null)

    /** How bright the LEDs are allowed to be right now, 0..1. */
    var level by mutableFloatStateOf(0f)

    /** Where the knob stands, in steps. */
    val knob = Animatable(0f)
    var picture by mutableStateOf(PanelPicture())

    /**
     * Plugged into the phone, the model dives to the port and snaps in. Anywhere else it stays in the air and only
     * lights up. [onNew] runs with a new connection.
     */
    suspend fun show(connected: Boolean, atPhone: Boolean, motion: Boolean, onNew: () -> Unit) {
        val dock = if (atPhone) 1f else 0f
        val link = if (connected) 1f else 0f
        val isNew = connected && linked.value < 0.5f
        if (!motion) {
            docked.snapTo(dock)
            dive.snapTo(0f)
            linked.snapTo(link)
            power.snapTo(link)
            if (isNew) onNew()
            return
        }
        if (atPhone && docked.value < 0.5f) dive.animateTo(1f, tween(360, easing = FastOutLinearInEasing))
        if (isNew) onNew()
        coroutineScope {
            launch { docked.animateTo(dock, if (atPhone) spring(0.7f, 260f) else spring(0.75f, 120f)) }
            launch { dive.animateTo(0f, spring(0.62f, 190f)) }
            launch { linked.animateTo(link, if (connected) spring(0.7f, 260f) else tween(260)) }
            launch { power.animateTo(link, tween(if (connected) 700 else 260)) }
        }
    }
}

/** The animated world behind the screens: clock, waves, the devices, phone tilt. */
@Stable
class StageState {
    class Wave(val bornAt: Float, val strength: Float)
    class VisibleWave(val progress: Float, val strength: Float)

    /** Seconds since start, advances every frame while the app is visible. */
    var time by mutableFloatStateOf(0f)
        internal set
    var scene by mutableStateOf(Scene.HOME)

    val models = DeviceKind.entries.associateWith { ModelState(it) }

    /** Which device is in the middle. In between while it is swiped. */
    var page by mutableFloatStateOf(0f)

    /** The device in the middle. Everything around it belongs to it. */
    val model: ModelState get() = models.getValue(DeviceKind.entries[page.roundToInt().coerceIn(DeviceKind.entries.indices)])
    val docked get() = model.docked
    val linked get() = model.linked
    val dive get() = model.dive
    val power get() = model.power

    /** How far the finger has turned the model. */
    val turn = Turn()
    var tilt by mutableStateOf(Offset.Zero)
        internal set

    private val waves = mutableStateListOf<Wave>()

    fun wave(strength: Float = 1f) {
        waves.removeAll { time - it.bornAt > WAVE_SECONDS }
        waves += Wave(time, strength)
    }

    fun visibleWaves(): List<VisibleWave> {
        if (waves.isEmpty()) return emptyList()
        val now = time
        return waves.mapNotNull { wave ->
            val progress = (now - wave.bornAt) / WAVE_SECONDS
            if (progress in 0f..1f) VisibleWave(progress, wave.strength) else null
        }
    }

    companion object {
        const val WAVE_SECONDS = 1.25f
    }
}

@Composable
fun rememberStageState(motion: Boolean): StageState {
    val stage = remember { StageState() }
    val lifecycle = LocalLifecycleOwner.current
    LaunchedEffect(stage) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var last = withFrameNanos { it }
            while (true) {
                withFrameNanos { now ->
                    val step = ((now - last) / 1e9f).coerceIn(0f, 0.1f)
                    stage.time += step
                    stage.turn.advance(step, held = stage.scene == Scene.LED)
                    last = now
                }
            }
        }
    }
    if (motion) TiltSensor(stage)
    return stage
}

@Composable
private fun TiltSensor(stage: StageState) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current
    DisposableEffect(stage, lifecycle) {
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = manager?.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val listener = object : SensorEventListener {
            private var rest: Offset? = null

            override fun onSensorChanged(event: SensorEvent) {
                val now = Offset(event.values[0], event.values[1]) / SensorManager.GRAVITY_EARTH
                // The usual way of holding the phone becomes the neutral position within seconds.
                val neutral = rest?.let { it + (now - it) * 0.012f } ?: now
                rest = neutral
                val target = now - neutral
                stage.tilt += (Offset(target.x.coerceIn(-0.5f, 0.5f), target.y.coerceIn(-0.5f, 0.5f)) - stage.tilt) * 0.14f
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && sensor != null) manager?.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
            if (event == Lifecycle.Event.ON_PAUSE) manager?.unregisterListener(listener)
        }
        lifecycle.lifecycle.addObserver(observer)
        onDispose {
            lifecycle.lifecycle.removeObserver(observer)
            manager?.unregisterListener(listener)
        }
    }
}

/** For screens that touch the model themselves. */
val LocalStage = staticCompositionLocalOf<StageState> { error("no stage") }
