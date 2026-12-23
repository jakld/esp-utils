package com.jakob.esputils.device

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
    fun `is ready after the handshake and forgets the device when unplugged`() = runTest {
        val transport = FakeTransport()
        val session = DeviceSession(transport, backgroundScope).apply { start() }
        runCurrent()
        assertEquals(DeviceState.Disconnected, session.state.value)
        transport.state.value = LinkState.OPEN
        advanceTimeBy(100)
        assertTrue(session.state.value is DeviceState.Ready)
        assertEquals(1, transport.types.count { it == "hello" })
        transport.state.value = LinkState.ABSENT
        runCurrent()
        assertEquals(DeviceState.Disconnected, session.state.value)
    }

    @Test
    fun `recognises a device without our firmware`() = runTest {
        val silent = FakeTransport(answers = false)
        val session = DeviceSession(silent, backgroundScope).apply { start() }
        runCurrent()
        silent.state.value = LinkState.OPEN
        advanceTimeBy(10_000)
        assertEquals(DeviceState.WrongFirmware, session.state.value)

        val newer = FakeTransport(protocol = 2)
        val other = DeviceSession(newer, backgroundScope).apply { start() }
        runCurrent()
        newer.state.value = LinkState.OPEN
        advanceTimeBy(100)
        assertEquals(DeviceState.WrongFirmware, other.state.value)
    }

    @Test
    fun `keeps trying after a failure`() = runTest {
        val transport = FakeTransport()
        val session = DeviceSession(transport, backgroundScope).apply { start() }
        runCurrent()
        transport.state.value = LinkState.FAILED
        advanceTimeBy(5_000)
        assertTrue(transport.rescans >= 3)
        transport.state.value = LinkState.OPEN
        advanceTimeBy(100)
        assertTrue(session.state.value is DeviceState.Ready)
        val rescans = transport.rescans
        advanceTimeBy(5_000)
        assertEquals(rescans, transport.rescans)
    }

    @Test
    fun `requests report success, refusal and a lost connection`() = runTest {
        val transport = FakeTransport()
        val session = DeviceSession(transport, backgroundScope).apply { start() }
        runCurrent()
        assertFalse("nothing connected", session.request(Wire.message("x")))
        transport.state.value = LinkState.OPEN
        advanceTimeBy(100)
        assertTrue(session.request(Wire.message("x")))
        transport.rejected += "x"
        assertFalse(session.request(Wire.message("x")))

        val mute = FakeTransport(answers = false)
        val waiting = DeviceSession(mute, backgroundScope).apply { start() }
        runCurrent()
        mute.state.value = LinkState.OPEN
        runCurrent()
        mute.lines.tryEmit("""{"t":"info","proto":1}""")
        advanceTimeBy(100)
        val result = async { waiting.request(Wire.message("x")) }
        runCurrent()
        mute.state.value = LinkState.ABSENT
        advanceUntilIdle()
        assertFalse(result.await())
    }
}
