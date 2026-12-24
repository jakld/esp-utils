package com.jakob.esputils.feature.radio

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioSignalTest {
    private fun sub(protocol: String, more: String, hz: Int = 433_920_000) =
        SubFile.parse("Filetype: Flipper SubGhz Key File\nVersion: 1\nFrequency: $hz\nPreset: FuriHalSubGhzPresetOok650Async\nProtocol: $protocol\n$more")

    private fun signal(result: SubFile.Result) = (result as SubFile.Result.Signal).signal

    @Test
    fun `reads a Princeton key`() {
        val found = signal(sub("Princeton", "Bit: 24\nKey: 00 00 00 00 00 95 D5 D4\nTE: 400"))
        assertEquals(433_920_000, found.hz)
        assertEquals(50, found.raw.size)
        // 0x95 begins with 1, 0, 0, 1
        assertEquals(listOf(1200, 400, 400, 1200, 400, 1200, 1200, 400), found.raw.take(8))
        assertEquals(listOf(400, 12_000), found.raw.takeLast(2))
    }

    @Test
    fun `finds the repeated frame of a recording`() {
        val frame = List(20) { if (it % 2 == 0) 400 else -800 }.dropLast(1) + -9_000
        val text = "RAW_Data: " + (listOf(-300, 120, -5_000) + frame + frame + frame + listOf(400, -800)).joinToString(" ")
        val found = signal(sub("RAW", text))
        assertEquals(frame.map { kotlin.math.abs(it) }, found.raw)
    }

    @Test
    fun `never takes changing codes`() {
        for (protocol in listOf("KeeLoq", "Somfy Telis", "Security+ 2.0", "Star Line")) assertEquals(SubFile.Result.Rolling, sub(protocol, "Bit: 64\nKey: 01 02 03 04 05 06 07 08"))
    }

    @Test
    fun `refuses what it cannot use`() {
        assertEquals(SubFile.Result.Unusable, SubFile.parse("Filetype: IR signals file\nVersion: 1"))
        assertEquals(SubFile.Result.Unusable, sub("Magellan", "Bit: 32\nKey: 00 00 00 00 00 00 00 01"))
        assertEquals(SubFile.Result.Unusable, sub("RAW", "RAW_Data: 100 -100"))
        assertEquals(SubFile.Result.Unusable, SubFile.parse("Filetype: Flipper SubGhz RAW File\nFrequency: 433920000\nPreset: FuriHalSubGhzPreset2FSKDev238Async\nProtocol: RAW\nRAW_Data: 1 -1"))
    }

    @Test
    fun `sends only where it is allowed`() {
        fun ok(hz: Int) = RadioSignal(hz, listOf(1, 2)).sendable
        assertTrue(ok(433_920_000) && ok(434_790_000) && ok(868_350_000))
        assertFalse(ok(315_000_000) || ok(434_800_000) || ok(869_000_000) || ok(433_000_000))
    }

    @Test
    fun `compares recordings like a receiver`() {
        val one = RadioSignal(433_920_000, listOf(400, 1200, 400, 1200, 1200, 9_000))
        assertTrue(one.matches(one.copy(raw = listOf(430, 1150, 370, 1260, 1190, 14_000))))
        assertFalse(one.matches(one.copy(raw = listOf(400, 1200, 1200, 400, 1200, 9_000))))
        assertFalse(one.matches(one.copy(raw = one.raw.drop(2))))
    }

    @Test
    fun `survives storage`() {
        val one = RadioSignal(868_350_000, listOf(400, 1200, 9_000, 40), repeats = 3)
        assertEquals(one, RadioSignal.of(JSONObject(one.toJson().toString())))
    }

    @Test
    fun `nothing in silence`() = assertNull(SubFile.frame(listOf(-100, -200)))
}
