package com.jakob.esputils.device

import com.jakob.esputils.FakeKeys
import com.jakob.esputils.FakeTransport
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DeviceSessionTest {
    @Test
    fun `is ready after the handshake and forgets the device when it is gone`() = runTest {
        val transport = FakeTransport()
        val session = DeviceSession(transport, FakeKeys(), backgroundScope).apply { start() }
        runCurrent()
        assertEquals(DeviceState.Offline(LinkState.SEARCHING), session.state.value)
        transport.state.value = LinkState.OPEN
        advanceTimeBy(100)
        assertTrue(session.state.value is DeviceState.Ready)
        assertEquals(1, transport.types.count { it == "hello" })
        transport.state.value = LinkState.SEARCHING
        runCurrent()
        assertEquals(DeviceState.Offline(LinkState.SEARCHING), session.state.value)
    }

    @Test
    fun `says what is missing`() = runTest {
        val transport = FakeTransport()
        val session = DeviceSession(transport, FakeKeys(), backgroundScope).apply { start() }
        listOf(LinkState.BLUETOOTH_OFF, LinkState.NEEDS_PERMISSION, LinkState.PRESS_BUTTON, LinkState.FORGOTTEN).forEach {
            transport.state.value = it
            runCurrent()
            assertEquals(DeviceState.Offline(it), session.state.value)
        }
    }

    @Test
    fun `recognises another protocol version`() = runTest {
        for (version in listOf(1, 3)) {
            val transport = FakeTransport(protocol = version)
            val session = DeviceSession(transport, FakeKeys(), backgroundScope).apply { start() }
            runCurrent()
            transport.state.value = LinkState.OPEN
            advanceTimeBy(100)
            assertEquals(DeviceState.WrongFirmware, session.state.value)
        }
    }

    @Test
    fun `starts over when the device does not answer`() = runTest {
        val transport = FakeTransport(answers = false)
        val session = DeviceSession(transport, FakeKeys(), backgroundScope).apply { start() }
        runCurrent()
        transport.state.value = LinkState.OPEN
        advanceTimeBy(10_000)
        assertEquals(1, transport.reconnects)
        assertEquals(DeviceState.Offline(LinkState.SEARCHING), session.state.value)
    }

    @Test
    fun `requests report success, refusal and a lost connection`() = runTest {
        val transport = FakeTransport()
        val session = DeviceSession(transport, FakeKeys(), backgroundScope).apply { start() }
        runCurrent()
        assertFalse("nothing connected", session.request(Wire.message("x")))
        transport.state.value = LinkState.OPEN
        advanceTimeBy(100)
        assertTrue(session.request(Wire.message("x")))
        transport.rejected["x"] = "busy"
        assertFalse(session.request(Wire.message("x")))

        val mute = FakeTransport(answers = false)
        val waiting = DeviceSession(mute, FakeKeys(), backgroundScope).apply { start() }
        runCurrent()
        mute.state.value = LinkState.OPEN
        runCurrent()
        mute.lines.tryEmit("""{"t":"info","proto":2}""")
        advanceTimeBy(100)
        val result = async { waiting.request(Wire.message("x")) }
        runCurrent()
        mute.state.value = LinkState.SEARCHING
        advanceUntilIdle()
        assertFalse(result.await())
    }
}
