package com.jakob.esputils.feature.radio

import com.jakob.esputils.FakePreferences
import com.jakob.esputils.FakeKeys
import com.jakob.esputils.FakeTransport
import com.jakob.esputils.device.DeviceSession
import com.jakob.esputils.device.LinkState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class RecordingTest {
    @get:Rule val folder = TemporaryFolder()
    private val transport = FakeTransport()

    private fun TestScope.listening(): RadioController {
        val session = DeviceSession(transport, FakeKeys(), backgroundScope)
        val library = RadioLibrary(folder.root.resolve("radio.json"), StandardTestDispatcher(testScheduler))
        return RadioController(session, library, FakePreferences.create(), backgroundScope).also {
            it.start()
            session.start()
            advanceTimeBy(100)
            transport.state.value = LinkState.OPEN
            advanceTimeBy(500)
            it.listen(433_920_000)
            advanceTimeBy(100)
        }
    }

    private fun TestScope.hear(raw: List<Int>, rolling: Boolean = false) {
        transport.lines.tryEmit("""{"t":"sub.signal","hz":433920000,"rssi":-40,"rolling":$rolling,"raw":$raw}""")
        advanceTimeBy(100)
    }

    /** 64 bits, short or long. */
    private fun code(bits: Long) = List(128) { i -> if ((bits shr (i / 2) and 1 == 1L) == (i % 2 == 0)) 800 else 400 }

    @Test
    fun `the same code twice can be saved`() = runTest {
        val radio = listening()
        hear(code(0x5AC3))
        assertTrue(radio.recording.value is Recording.Once)
        hear(code(0x5AC3).map { it + 20 })
        assertEquals(code(0x5AC3), (radio.recording.value as Recording.Done).signal.raw)
    }

    @Test
    fun `a code that changes with every press is refused`() = runTest {
        val radio = listening()
        hear(code(0x5AC3))
        hear(code(0x1234_5678_9ABC))
        assertEquals(Recording.Rolling, radio.recording.value)
    }

    @Test
    fun `so is one that the device recognises`() = runTest {
        val radio = listening()
        hear(code(1), rolling = true)
        assertEquals(Recording.Rolling, radio.recording.value)
    }

    @Test
    fun `what was recorded survives a lost connection and the pause of the app`() = runTest {
        val radio = listening()
        repeat(2) { hear(code(0x5AC3)) }
        radio.endListening()
        transport.state.value = LinkState.SEARCHING
        advanceTimeBy(100)
        assertTrue(radio.recording.value is Recording.Done)
        radio.stopListening()
        assertEquals(Recording.Off, radio.recording.value)
    }

    @Test
    fun `gives up after a while`() = runTest {
        val radio = listening()
        advanceTimeBy(46_000)
        assertEquals(Recording.Nothing, radio.recording.value)
    }
}
