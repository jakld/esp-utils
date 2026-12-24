package com.jakob.esputils.feature.spectrum

import com.jakob.esputils.FakeKeys
import com.jakob.esputils.FakeTransport
import com.jakob.esputils.device.DeviceKind
import com.jakob.esputils.device.DeviceSession
import com.jakob.esputils.device.LinkState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SpectrumControllerTest {
    private fun TestScope.connected(kind: DeviceKind, transport: FakeTransport): SpectrumController {
        val session = DeviceSession(transport, FakeKeys(), backgroundScope)
        val spectrum = SpectrumController(session, kind, backgroundScope).apply { start() }
        session.start()
        transport.state.value = LinkState.OPEN
        advanceTimeBy(2_000)
        return spectrum
    }

    @Test
    fun `the AtomS3 only has Wi-Fi and is not asked for the rest`() = runTest {
        val transport = FakeTransport().apply { capabilities += "wifi" }
        val spectrum = connected(DeviceKind.ATOM_S3, transport)
        assertEquals(listOf(SpectrumTab.WIFI), SpectrumTab.entries.filter { it.isIn(DeviceKind.ATOM_S3) })
        assertEquals(SpectrumTab.WIFI, spectrum.tab.value)
        spectrum.stop()
        advanceTimeBy(1_000)
        assertFalse("nrf.scan" in transport.types)
        spectrum.searchWifi()
        assertTrue(spectrum.searching.value)
        advanceTimeBy(1_000)
        assertTrue("wifi.scan" in transport.types)
        assertFalse(spectrum.searching.value)
    }

    @Test
    fun `the T-Embed has every band and stops when asked`() = runTest {
        val transport = FakeTransport()
        val spectrum = connected(DeviceKind.T_EMBED, transport)
        assertTrue(SpectrumTab.entries.all { it.isIn(DeviceKind.T_EMBED) })
        assertEquals(SpectrumTab.AIR, spectrum.tab.value)
        spectrum.stop()
        advanceTimeBy(1_000)
        assertTrue("nrf.scan" in transport.types)
    }
}
