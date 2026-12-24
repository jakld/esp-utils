package com.jakob.esputils.feature.sound

import com.jakob.esputils.FakeKeys
import com.jakob.esputils.FakeTransport
import com.jakob.esputils.device.DeviceSession
import com.jakob.esputils.device.LinkState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** What the app shows as off has to be off. */
@OptIn(ExperimentalCoroutinesApi::class)
class MicrophoneTest {
    private val transport = FakeTransport()

    private fun TestScope.connected(): SoundController {
        val session = DeviceSession(transport, FakeKeys(), backgroundScope)
        return SoundController(session, backgroundScope).also {
            it.start()
            session.start()
            advanceTimeBy(100)
            transport.state.value = LinkState.OPEN
            advanceTimeBy(500)
        }
    }

    /** "on", "rec" or "off" for every order. */
    private val orders get() = transport.sent.filter { it.getString("t") == "mic.listen" }.map { if (!it.optBoolean("on", true)) "off" else if (it.optBoolean("rec")) "rec" else "on" }

    @Test
    fun `recording waits until listening has ended`() = runTest {
        val sound = connected()
        sound.listen(record = false)
        advanceTimeBy(100)
        sound.listen(record = true)
        advanceTimeBy(100)
        assertEquals(listOf("on", "off"), orders)
        transport.lines.tryEmit("""{"t":"mic.idle"}""")
        advanceTimeBy(100)
        assertEquals(listOf("on", "off", "rec"), orders)
        assertEquals(MicMode.RECORD, sound.mic.value)
    }

    @Test
    fun `a refusal also switches it off`() = runTest {
        val sound = connected()
        transport.rejected["mic.listen"] = "busy"
        sound.listen(record = true)
        advanceTimeBy(500)
        assertEquals(listOf("rec", "off"), orders)
        assertEquals(MicMode.OFF, sound.mic.value)
    }

    @Test
    fun `stopping always reaches the device`() = runTest {
        connected().stopListening()
        advanceTimeBy(100)
        assertEquals(listOf("off"), orders)
    }
}
