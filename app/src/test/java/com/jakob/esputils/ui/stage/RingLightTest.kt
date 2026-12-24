package com.jakob.esputils.ui.stage

import com.jakob.esputils.device.LedConfig
import com.jakob.esputils.device.LedEffect
import com.jakob.esputils.device.LedMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RingLightTest {
    private val red = LedConfig(LedMode.ON, 0xFF0000, 255, LedEffect.SOLID)
    private fun ring(led: LedConfig, time: Float = 0f, since: Float? = null, knob: Float = 0f, count: Int = 8) =
        FloatArray(27).also { ringLight(count, led, 1f, time, since, knob, false, it) }

    @Test
    fun `steady light is the same everywhere`() = ring(red).let { light -> repeat(8) { assertEquals(1f, light[it * 3], 1e-5f) } }

    @Test
    fun `the light follows the knob around`() {
        val light = ring(red.copy(effect = LedEffect.KNOB), knob = -1f)
        assertEquals(7, (0..7).maxBy { light[it * 3] })
    }

    @Test
    fun `a signal runs around the ring`() {
        val flash = red.copy(mode = LedMode.FLASH)
        assertEquals(2, ring(flash, time = 5.09f, since = 5f).let { light -> (0..7).maxBy { light[it * 3] } })
    }

    @Test
    fun `one LED is just on`() = assertEquals(1f, ring(red.copy(effect = LedEffect.COMET), time = 1.3f, count = 1)[0], 1e-5f)

    @Test
    fun `the rainbow has every colour`() {
        val light = ring(red.copy(effect = LedEffect.RAINBOW))
        for (channel in 0..2) assertTrue((0..7).maxOf { light[it * 3 + channel] } > 0.6f)
    }
}
