package com.jakob.esputils.feature.ir

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.jakob.esputils.FakeKeys
import com.jakob.esputils.FakeTransport
import com.jakob.esputils.data.AppPreferences
import com.jakob.esputils.device.DeviceSession
import com.jakob.esputils.device.LinkState
import com.jakob.esputils.device.SendSource
import com.jakob.esputils.ir.IrButton
import com.jakob.esputils.ir.IrCode
import com.jakob.esputils.ir.IrProtocol
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class IrControllerTest {
    @get:Rule val folder = TemporaryFolder()

    private val buttons = listOf(
        IrButton("Power", IrCode.Parsed(IrProtocol.NEC, 0x5A, 0xC3)),
        IrButton("Mute", IrCode.Parsed(IrProtocol.NEC, 0x5A, 0xC4)),
    )

    private inner class Setup(scope: TestScope, val transport: FakeTransport = FakeTransport()) {
        private val io = StandardTestDispatcher(scope.testScheduler)
        val library = RemoteLibrary(folder.root.resolve("remotes"), io)
        val prefs = AppPreferences(
            PreferenceDataStoreFactory.create(scope = kotlinx.coroutines.CoroutineScope(scope.backgroundScope.coroutineContext + io)) {
                folder.root.resolve("${System.nanoTime()}.preferences_pb")
            },
        )
        private val session = DeviceSession(transport, FakeKeys(), scope.backgroundScope)
        val controller = IrController(session, library, prefs, scope.backgroundScope)

        fun start() {
            controller.start()
            session.start()
        }
    }

    private fun TestScope.plugIn(transport: FakeTransport) {
        runCurrent()
        transport.state.value = LinkState.OPEN
        advanceTimeBy(200)
    }

    @Test
    fun `arms the device with the last selection, also after plugging in again`() = runTest {
        val setup = Setup(this)
        val remote = setup.library.add("TV", RemoteCategory.TV, buttons)!!
        setup.prefs.saveSelection(remote.id, "Mute")
        setup.start()
        plugIn(setup.transport)
        assertEquals("Mute", setup.controller.selection.value?.button)
        assertEquals("ir.arm", setup.transport.types.last())
        setup.transport.state.value = LinkState.SEARCHING
        runCurrent()
        setup.transport.sent.clear()
        plugIn(setup.transport)
        assertEquals(listOf("hello", "ir.arm"), setup.transport.types)
    }

    @Test
    fun `holding keeps the device sending until released`() = runTest {
        val setup = Setup(this)
        setup.start()
        plugIn(setup.transport)
        setup.transport.sent.clear()
        setup.controller.press(Selection("Power", "TV", buttons[0].code))
        advanceTimeBy(1_050)
        setup.controller.release()
        advanceTimeBy(1_000)
        val types = setup.transport.types.filter { it != "ir.arm" }
        assertEquals(listOf("ir.hold") + List(5) { "ir.keep" } + "ir.release", types)
    }

    @Test
    fun `a deleted remote is no longer armed`() = runTest {
        val setup = Setup(this)
        val remote = setup.library.add("TV", RemoteCategory.TV, buttons)!!
        setup.start()
        plugIn(setup.transport)
        setup.controller.select(Selection("Power", "TV", buttons[0].code, remote.id))
        runCurrent()
        setup.library.delete(remote.id)
        runCurrent()
        assertNull(setup.controller.selection.value)
        assertEquals("ir.disarm", setup.transport.types.last())
    }

    @Test
    fun `follows changes of the remote`() = runTest {
        val setup = Setup(this)
        val remote = setup.library.add("TV", RemoteCategory.TV, buttons)!!
        setup.start()
        plugIn(setup.transport)
        setup.controller.select(Selection("Power", "TV", buttons[0].code, remote.id))
        setup.library.update(remote.id) { it.copy(name = "Beamer") }
        runCurrent()
        assertEquals("Beamer", setup.controller.selection.value?.source)
        setup.library.update(remote.id) { it.copy(buttons = it.buttons.drop(1)) }
        runCurrent()
        assertNull(setup.controller.selection.value)
    }

    @Test
    fun `arms again when the chip restarted on its own`() = runTest {
        val setup = Setup(this)
        setup.start()
        plugIn(setup.transport)
        setup.controller.select(Selection("Power", "TV", buttons[0].code))
        runCurrent()
        setup.transport.sent.clear()
        setup.transport.lines.tryEmit("""{"t":"info","proto":2,"fw":"1.0.0","board":"atoms3-lite","caps":[],"boot":77}""")
        runCurrent()
        assertEquals(listOf("ir.arm"), setup.transport.types)
    }

    @Test
    fun `learning ends when the device is unplugged`() = runTest {
        val setup = Setup(this)
        setup.start()
        plugIn(setup.transport)
        val result = async { setup.controller.learn(1, 60_000) }
        advanceTimeBy(100)
        setup.transport.state.value = LinkState.SEARCHING
        advanceTimeBy(100)
        assertTrue(result.isCompleted)
        assertNull(result.await())
    }

    @Test
    fun `shows who is sending and forgets it when unplugged`() = runTest {
        val setup = Setup(this)
        setup.start()
        plugIn(setup.transport)
        setup.transport.lines.tryEmit("""{"t":"ir.sent","src":"button","phase":"start"}""")
        runCurrent()
        assertEquals(SendSource.BUTTON, setup.controller.sending.value)
        setup.transport.state.value = LinkState.SEARCHING
        runCurrent()
        assertNull(setup.controller.sending.value)
    }

    @Test
    fun `learns a signal, or nothing`() = runTest {
        val setup = Setup(this)
        setup.start()
        plugIn(setup.transport)
        val heard = async { setup.controller.learn(1, 5_000) }
        advanceTimeBy(100)
        setup.transport.lines.tryEmit("""{"t":"ir.learned","raw":[9000,4500,560]}""")
        assertEquals(listOf(9000, 4500, 560), heard.await())

        val nothing = async { setup.controller.learn(1, 5_000) }
        advanceTimeBy(100)
        setup.transport.lines.tryEmit("""{"t":"ir.learn_timeout"}""")
        assertNull(nothing.await())
        setup.transport.rejected["ir.learn"] = "busy"
        assertNull(setup.controller.learn(1, 5_000))
        assertTrue(setup.transport.types.contains("ir.learn"))
    }
}
