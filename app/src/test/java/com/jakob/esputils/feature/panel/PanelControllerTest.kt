package com.jakob.esputils.feature.panel

import com.jakob.esputils.FakeKeys
import com.jakob.esputils.FakeTransport
import com.jakob.esputils.device.DeviceSession
import com.jakob.esputils.device.LinkState
import com.jakob.esputils.feature.ir.RemoteLibrary
import com.jakob.esputils.feature.radio.RadioLibrary
import com.jakob.esputils.feature.radio.RadioSignal
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class PanelControllerTest {
    @get:Rule val folder = TemporaryFolder()

    private inner class Phone(scope: TestScope, val transport: FakeTransport) {
        private val io = StandardTestDispatcher(scope.testScheduler)
        val radio = RadioLibrary(folder.root.resolve("radio.json"), io)
        private val remotes = RemoteLibrary(folder.root.resolve("remotes"), io)
        private val session = DeviceSession(transport, FakeKeys(), scope.backgroundScope)
        val panel = PanelController(session, remotes, radio, folder.root.resolve("favourites.json"), scope.backgroundScope, io)

        suspend fun load() {
            radio.load()
            remotes.load()
            panel.start()
            session.start()
        }
    }

    @Test
    fun `favourites reach the device once and not again after a restart`() = runTest {
        val transport = FakeTransport().apply { capabilities += "fav" }
        val phone = Phone(this, transport).apply { load() }
        val key = phone.radio.add("Lampe", RadioSignal(433_920_000, List(10) { 400 }))!!
        phone.panel.toggle(Favourite(key.id))
        advanceTimeBy(1_000)
        transport.state.value = LinkState.OPEN
        advanceTimeBy(5_000)
        assertEquals(listOf("fav.clear", "fav.add", "fav.save"), transport.types.filter { it.startsWith("fav") })
        assertEquals("Lampe", transport.sent.first { it.getString("t") == "fav.add" }.getString("name"))
        val revision = transport.sent.last { it.getString("t") == "fav.save" }.getLong("rev")

        val later = FakeTransport().apply { capabilities += "fav"; favourites = revision }
        Phone(this, later).load()
        later.state.value = LinkState.OPEN
        advanceTimeBy(5_000)
        assertFalse(later.types.any { it.startsWith("fav") })
    }

    @Test
    fun `adding and removing one again reaches the device`() = runTest {
        val transport = FakeTransport().apply { capabilities += "fav" }
        val phone = Phone(this, transport).apply { load() }
        val key = phone.radio.add("Lampe", RadioSignal(433_920_000, List(10) { 400 }))!!
        transport.state.value = LinkState.OPEN
        advanceTimeBy(2_000)
        phone.panel.toggle(Favourite(key.id))
        advanceTimeBy(2_000)
        phone.panel.toggle(Favourite(key.id))
        advanceTimeBy(2_000)
        assertEquals(listOf("fav.clear", "fav.add", "fav.save", "fav.clear", "fav.save"), transport.types.filter { it.startsWith("fav") })
    }

    @Test
    fun `a favourite that is gone is taken off the device`() = runTest {
        val transport = FakeTransport().apply { capabilities += "fav"; favourites = 77 }
        Phone(this, transport).load()
        transport.state.value = LinkState.OPEN
        advanceTimeBy(5_000)
        assertEquals(listOf("fav.clear", "fav.save"), transport.types.filter { it.startsWith("fav") })
        assertEquals(0L, transport.sent.last { it.getString("t") == "fav.save" }.getLong("rev"))
    }
}
