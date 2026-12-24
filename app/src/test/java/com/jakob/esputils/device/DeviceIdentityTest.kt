package com.jakob.esputils.device

import com.jakob.esputils.FakeIdentity
import com.jakob.esputils.FakeKeys
import com.jakob.esputils.FakeTransport
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Nothing the user types may reach a device that only pretends to be theirs. */
@OptIn(ExperimentalCoroutinesApi::class)
class DeviceIdentityTest {
    private val mine = FakeIdentity()
    private val other = FakeIdentity()
    private val transport = FakeTransport()

    private fun TestScope.connect(keys: FakeKeys): DeviceSession = DeviceSession(transport, keys, backgroundScope).also {
        it.start()
        runCurrent()
        transport.state.value = LinkState.OPEN
        advanceTimeBy(1_000)
    }

    private fun answersAs(identity: FakeIdentity) {
        transport.identity = { nonce, id -> identity.answer(nonce, id) }
    }

    private fun DeviceSession.assertSilent() {
        post(Wire.message("hid.type"))
        assertTrue(transport.types.toString(), transport.types.all { it == "hello" || it == "auth" })
    }

    @Test
    fun `remembers the first device and recognises it`() = runTest {
        answersAs(mine)
        val keys = FakeKeys()
        assertTrue((connect(keys).state.value as DeviceState.Ready).verified)
        assertEquals(setOf(mine.key), keys.saved)
        assertTrue((connect(keys).state.value as DeviceState.Ready).verified)
    }

    @Test
    fun `another key gets nothing until the user says so`() = runTest {
        answersAs(other)
        val keys = FakeKeys(mine.key)
        val session = connect(keys)
        assertEquals(DeviceState.Unverified(other.key), session.state.value)
        session.assertSilent()
        assertEquals(setOf(mine.key), keys.saved)
        session.trust()
        runCurrent()
        assertTrue((session.state.value as DeviceState.Ready).verified)
        assertEquals(setOf(mine.key, other.key), keys.saved)
        session.post(Wire.message("hid.type"))
        assertEquals("hid.type", transport.types.last())
    }

    @Test
    fun `the right key without a matching signature proves nothing`() = runTest {
        val old = mine.answer("00".repeat(32), 1)
        val swapped = { nonce: String, id: Int -> JSONObject(other.answer(nonce, id)).put("key", mine.key).toString() }
        val answers = listOf<(String, Int) -> String>(
            { _, id -> JSONObject(old).put("id", id).toString() },
            swapped,
            { nonce, id -> mine.answer(nonce, id, purpose = "something else 1") },
            { _, id -> """{"t":"auth","id":$id,"key":"${mine.key}"}""" },
            { _, id -> """{"t":"auth","id":$id,"key":"04${"11".repeat(64)}","sig":"3006020101020101"}""" },
            { _, id -> """{"t":"err","id":$id,"code":"failed"}""" },
            { _, id -> """{"t":"ack","id":$id}""" },
        )
        for (answer in answers) {
            transport.state.value = LinkState.SEARCHING
            transport.identity = answer
            val session = connect(FakeKeys(mine.key))
            assertEquals(DeviceState.Unverified(null), session.state.value)
            session.assertSilent()
            session.trust()
            session.assertSilent()
        }
    }

    @Test
    fun `old firmware works until a device with a key was there`() = runTest {
        assertEquals(false, (connect(FakeKeys()).state.value as DeviceState.Ready).verified)
        transport.state.value = LinkState.SEARCHING
        transport.sent.clear()
        val session = connect(FakeKeys(mine.key))
        assertEquals(DeviceState.Unverified(null), session.state.value)
        session.assertSilent()
    }

    @Test
    fun `an unreadable storage trusts nobody`() = runTest {
        answersAs(mine)
        assertEquals(DeviceState.Unverified(mine.key), connect(FakeKeys(readable = false)).state.value)
    }

    @Test
    fun `whoever is connected next gets nothing meant for the one before`() = runTest {
        answersAs(mine)
        val session = connect(FakeKeys())
        transport.sent.clear()
        // So quick that nobody noticed the time between.
        transport.connection.value = 2
        answersAs(other)
        session.post(Wire.message("hid.type"))
        assertEquals(emptyList<String>(), transport.types)
        advanceTimeBy(1_000)
        assertEquals(DeviceState.Unverified(other.key), session.state.value)
        session.assertSilent()
    }

    @Test
    fun `starts over without an answer`() = runTest {
        transport.identity = { _, _ -> "" }
        connect(FakeKeys(mine.key)).assertSilent()
        advanceTimeBy(4_000)
        assertEquals(1, transport.reconnects)
    }

    @Test
    fun `events during the check arrive afterwards, and only from a verified device`() = runTest {
        val button = """{"t":"button","down":true}"""
        for ((identity, expected) in listOf(mine to 1, other to 0)) {
            transport.state.value = LinkState.SEARCHING
            transport.identity = { nonce, id -> identity.answer(nonce, id).also { transport.lines.tryEmit(button) } }
            val session = DeviceSession(transport, FakeKeys(mine.key), backgroundScope)
            val seen = mutableListOf<DeviceMessage>()
            backgroundScope.launch { session.events.collect { seen += it } }
            session.start()
            runCurrent()
            transport.state.value = LinkState.OPEN
            advanceTimeBy(1_000)
            assertEquals(expected, seen.size)
        }
    }
}
