package com.jakob.esputils.ui.stage

import com.jakob.esputils.device.LedConfig
import com.jakob.esputils.device.LedEffect
import com.jakob.esputils.device.LedMode
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.pow

/** The light of each LED, following the same rules as firmware/src/led.cpp. Red, green and blue one after the other, linear. */
fun ringLight(count: Int, led: LedConfig, level: Float, time: Float, signalSince: Float?, knob: Float, pressed: Boolean, out: FloatArray) {
    val color = floatArrayOf(channel(led.color shr 16), channel(led.color shr 8), channel(led.color))
    for (i in 0 until count) {
        val share = when {
            count == 1 -> 1f
            led.mode != LedMode.ON && signalSince != null -> 1 - distance(i, (time - signalSince) / 0.045f, count) / 2.5f
            led.effect == LedEffect.BREATHE -> (0.5f - 0.5f * cos(time * PI.toFloat() / 2)).let { 0.08f + 0.92f * it * it }
            led.effect == LedEffect.COMET -> (1 - (time * 6 - i).mod(count.toFloat()) / count).pow(2.5f)
            led.effect == LedEffect.KNOB -> if (pressed) 1f else 1 - distance(i, knob, count) / 1.8f
            else -> 1f
        }.coerceIn(0f, 1f)
        for (c in 0..2) out[i * 3 + c] = level * if (count > 1 && led.effect == LedEffect.RAINBOW) rainbow(time / 6 + i.toFloat() / count, c) else color[c] * share
    }
}

private fun channel(value: Int) = ((value and 0xFF) / 255f).pow(2.2f)

private fun distance(led: Int, position: Float, count: Int): Float = abs(led - position.mod(count.toFloat())).let { min(it, count - it) }

private fun rainbow(turn: Float, channel: Int): Float {
    val x = (turn - floor(turn)) * 3
    return (1 - min(abs(x - channel), 3 - abs(x - channel))).coerceAtLeast(0f).pow(2.2f)
}
