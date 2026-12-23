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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** Where the device model is while a screen is open. */
enum class Scene { HOME, LED, HIDDEN }

/** The animated world behind the screens: clock, waves, plugging in, phone tilt. */
@Stable
class StageState {
    class Wave(val bornAt: Float, val strength: Float)
    class VisibleWave(val progress: Float, val strength: Float)

    /** Seconds since start, advances every frame while the app is visible. */
    var time by mutableFloatStateOf(0f)
        internal set
    var scene by mutableStateOf(Scene.HOME)

    /** 0 floating, 1 connected. */
    val docked = Animatable(0f)

    /** 1 while the model dives onto the port. */
    val dive = Animatable(0f)

    /** Room light and LED, 0..1. */
    val power = Animatable(0f)
    val press = Animatable(0f)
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

    /** The model dives to the port, snaps in, light runs up through the app, then it settles. */
    suspend fun plugIn(motion: Boolean, onSnap: () -> Unit) {
        if (!motion) {
            docked.snapTo(1f)
            power.snapTo(1f)
            onSnap()
            return
        }
        dive.animateTo(1f, tween(360, easing = FastOutLinearInEasing))
        onSnap()
        wave(2.4f)
        coroutineScope {
            launch { docked.animateTo(1f, spring(0.7f, 260f)) }
            launch { dive.animateTo(0f, spring(0.62f, 190f)) }
            launch { power.animateTo(1f, tween(700)) }
        }
    }

    suspend fun unplug(motion: Boolean) {
        if (!motion) {
            docked.snapTo(0f)
            power.snapTo(0f)
            dive.snapTo(0f)
            return
        }
        coroutineScope {
            launch { power.animateTo(0f, tween(260)) }
            launch { dive.animateTo(0f, spring(0.8f, 200f)) }
            launch { docked.animateTo(0f, spring(0.75f, 120f)) }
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
                    stage.time += ((now - last) / 1e9f).coerceIn(0f, 0.1f)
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
