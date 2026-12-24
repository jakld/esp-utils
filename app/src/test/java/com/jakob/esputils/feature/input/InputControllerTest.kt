package com.jakob.esputils.feature.input

import com.jakob.esputils.FakePreferences
import com.jakob.esputils.FakeKeys
import com.jakob.esputils.FakeTransport
import com.jakob.esputils.device.DeviceSession
import com.jakob.esputils.device.LinkState
import com.jakob.esputils.hid.Key
import com.jakob.esputils.hid.Mod
import com.jakob.esputils.hid.Stroke
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class InputControllerTest {
    private val transport = FakeTransport()

    private fun TestScope.controller(on: Boolean = true): InputController {
        val session = DeviceSession(transport, FakeKeys(), backgroundScope)
        val input = InputController(session, FakePreferences.create(), backgroundScope)
        transport.hid = on
        input.start()
        session.start()
        runCurrent()
        transport.state.value = LinkState.OPEN
        advanceTimeBy(100)
        transport.sent.clear()
        return input
    }

    private fun sent(type: String) = transport.sent.filter { it.getString("t") == type }
    private fun JSONObject.pressed() = getInt("mod") to getJSONArray("keys").let { keys -> List(keys.length()) { keys.getInt(it) } }

    @Test
    fun `sends nothing while the mode is off`() = runTest {
        val input = controller(on = false)
        input.tap(Key.ENTER)
        input.move(50f, 50f)
        input.button("pad", MouseButton.LEFT, true)
        input.type(listOf(Stroke(Key.A)))
        input.media(0xE9)
        advanceTimeBy(1_000)
        assertTrue(transport.types.toString(), transport.types.none { it.startsWith("hid.") })
    }

    @Test
    fun `switching waits for the device to come back`() = runTest {
        val input = controller(on = false)
        input.setMode(true)
        runCurrent()
        assertEquals(true, input.switching.value)
        transport.state.value = LinkState.SEARCHING
        advanceTimeBy(1_500)
        assertEquals(true, input.switching.value)
        transport.hid = true
        transport.state.value = LinkState.OPEN
        advanceTimeBy(100)
        assertNull(input.switching.value)
        assertTrue(input.hid.value.on)
    }

    @Test
    fun `keeps held keys alive and stops with them`() = runTest {
        val input = controller()
        input.press(Key.RIGHT)
        advanceTimeBy(1_100)
        assertTrue(sent("hid.keep").size >= 4)
        input.release(Key.RIGHT)
        transport.sent.clear()
        advanceTimeBy(2_000)
        assertTrue(sent("hid.keep").isEmpty())
    }

    @Test
    fun `a tapped modifier is for the next key, a locked one stays`() = runTest {
        val input = controller()
        input.toggle(Mod.CTRL)
        input.lock(Mod.ALT)
        input.tap(Key.TAB)
        assertEquals(
            listOf(Mod.CTRL to emptyList(), Mod.CTRL or Mod.ALT to emptyList(), Mod.CTRL or Mod.ALT to listOf(Key.TAB), Mod.ALT to emptyList<Int>()),
            sent("hid.keys").map { it.pressed() },
        )
        assertEquals(mapOf(Mod.ALT to Latch.LOCKED), input.latches.value)
        input.toggle(Mod.ALT)
        assertEquals(0 to emptyList<Int>(), sent("hid.keys").last().pressed())
        transport.sent.clear()
        advanceTimeBy(2_000)
        assertTrue(sent("hid.keep").isEmpty())
    }

    @Test
    fun `movement arrives before the click and nothing gets lost`() = runTest {
        val input = controller()
        runCurrent()
        repeat(10) { input.move(1.5f, -1f) }
        input.button("pad", MouseButton.LEFT, true)
        input.button("left", MouseButton.LEFT, true)
        input.button("pad", MouseButton.LEFT, false)
        advanceTimeBy(100)
        val mouse = sent("hid.mouse")
        val clickAt = mouse.indexOfFirst { it.getInt("b") == 1 }
        assertEquals(15, mouse.take(clickAt).sumOf { it.optInt("x") })
        assertEquals(-10, mouse.sumOf { it.optInt("y") })
        // Two places hold the same button: it is only up when both let go.
        assertEquals(1, mouse.last().getInt("b"))
        input.button("left", MouseButton.LEFT, false)
        assertEquals(0, sent("hid.mouse").last().getInt("b"))
    }

    @Test
    fun `types long texts in parts and in order`() = runTest {
        val input = controller()
        val strokes = List(400) { Stroke(4 + it % 26) }
        input.type(strokes)
        assertTrue(input.typing.value)
        advanceTimeBy(100)
        val keys = sent("hid.type").flatMap { message -> message.getJSONArray("keys").let { keys -> List(keys.length()) { keys.getInt(it) } } }
        assertEquals(strokes.flatMap { listOf(0, it.key) }, keys)
        assertTrue(sent("hid.type").size >= 3)
        transport.lines.tryEmit("""{"t":"hid.typed","ok":true}""")
        runCurrent()
        assertFalse(input.typing.value)
    }

    @Test
    fun `a key waits for the text before it`() = runTest {
        val input = controller()
        input.type(List(300) { Stroke(Key.A) })
        input.tap(Key.ENTER)
        advanceTimeBy(500)
        assertTrue(sent("hid.keys").isEmpty())
        val last = sent("hid.type").last().getJSONArray("keys")
        assertEquals(Key.ENTER, last.getInt(last.length() - 1))
        transport.lines.tryEmit("""{"t":"hid.typed","ok":true}""")
        runCurrent()
        input.tap(Key.ENTER)
        assertEquals(2, sent("hid.keys").size)
    }

    @Test
    fun `stopped text does not come back with the next one`() = runTest {
        val input = controller()
        transport.rejected["hid.type"] = "busy"
        input.type(List(10) { Stroke(Key.A) })
        advanceTimeBy(150)
        input.stopTyping()
        transport.rejected.clear()
        transport.sent.clear()
        input.type(listOf(Stroke(Key.B)))
        advanceTimeBy(1_000)
        assertEquals(listOf("[0,${Key.B}]"), sent("hid.type").map { it.getJSONArray("keys").toString() })
    }

    @Test
    fun `reports when earlier text must not be corrected any more`() = runTest {
        val input = controller()
        var moved = 0
        backgroundScope.launch { input.cursorMoved.collect { moved++ } }
        runCurrent()
        input.type(listOf(Stroke(Key.A)))
        runCurrent()
        assertEquals(0, moved)
        transport.rejected["hid.type"] = "no_host"
        input.type(listOf(Stroke(Key.A)))
        runCurrent()
        assertEquals("dropped text", 1, moved)
        input.tap(Key.ENTER)
        input.button("pad", MouseButton.LEFT, true)
        runCurrent()
        assertEquals("key and click", 3, moved)
    }

    @Test
    fun `leaving the app while switching is no failure`() = runTest {
        val input = controller(on = false)
        var failures = 0
        backgroundScope.launch { input.switchFailed.collect { failures++ } }
        input.setMode(true)
        runCurrent()
        transport.state.value = LinkState.SEARCHING
        runCurrent()
        input.pause()
        advanceTimeBy(30_000)
        assertNull(input.switching.value)
        assertEquals(0, failures)
    }

    @Test
    fun `waits while the device is busy and can be stopped`() = runTest {
        val input = controller()
        transport.rejected["hid.type"] = "busy"
        input.type(List(10) { Stroke(Key.A) })
        advanceTimeBy(1_000)
        assertTrue(sent("hid.type").size > 3)
        input.stopTyping()
        runCurrent()
        transport.sent.clear()
        advanceTimeBy(2_000)
        assertTrue(sent("hid.type").size <= 1)
        assertFalse(input.typing.value)
    }

    @Test
    fun `forgets everything held when the connection is lost`() = runTest {
        val input = controller()
        input.lock(Mod.CTRL)
        input.button("left", MouseButton.LEFT, true)
        transport.state.value = LinkState.SEARCHING
        runCurrent()
        assertTrue(input.latches.value.isEmpty())
        transport.state.value = LinkState.OPEN
        advanceTimeBy(100)
        transport.sent.clear()
        advanceTimeBy(2_000)
        assertTrue(transport.types.toString(), transport.types.none { it.startsWith("hid.") })
    }
}
