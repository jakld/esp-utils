package com.jakob.esputils.feature.led

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.jakob.esputils.FakeKeys
import com.jakob.esputils.FakeTransport
import com.jakob.esputils.data.AppPreferences
import com.jakob.esputils.device.DeviceSession
import com.jakob.esputils.device.LedConfig
import com.jakob.esputils.device.LedMode
import com.jakob.esputils.device.LinkState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class LedControllerTest {
    @get:Rule val folder = TemporaryFolder()
    private val transport = FakeTransport()
    private val mine = LedConfig(LedMode.FLASH, 0xFF0000, 200)

    private fun TestScope.controller(): LedController {
        val io = CoroutineScope(backgroundScope.coroutineContext + StandardTestDispatcher(testScheduler))
        val prefs = AppPreferences(PreferenceDataStoreFactory.create(scope = io) { folder.root.resolve("led.preferences_pb") })
        val session = DeviceSession(transport, FakeKeys(), backgroundScope)
        return LedController(session, prefs, backgroundScope).also {
            it.start()
            session.start()
            advanceTimeBy(100)
        }
    }

    @Test
    fun `takes over what the device has stored`() = runTest {
        val led = controller()
        transport.state.value = LinkState.OPEN
        advanceTimeBy(1_000)
        assertEquals(LedConfig(LedMode.ON, 0x112233, 50), led.config.value)
        assertEquals(listOf("hello"), transport.types)
    }

    @Test
    fun `a change made without a device is sent once there is one`() = runTest {
        val led = controller()
        led.update(mine)
        advanceTimeBy(1_000)
        transport.state.value = LinkState.OPEN
        advanceTimeBy(1_000)
        assertEquals(mine, led.config.value)
        assertEquals(listOf("hello", "led.set"), transport.types)
        assertEquals("FF0000", transport.sent.last().getString("color"))
    }

    @Test
    fun `dragging a slider sends at a sensible rate and ends on the last value`() = runTest {
        val led = controller()
        transport.state.value = LinkState.OPEN
        advanceTimeBy(1_000)
        transport.sent.clear()
        for (brightness in 1..100) {
            led.update(mine.copy(brightness = brightness))
            advanceTimeBy(5)
        }
        advanceTimeBy(1_000)
        assertEquals(100, transport.sent.last().getInt("bri"))
        assertEquals(true, transport.sent.size in 5..20)
    }
}
