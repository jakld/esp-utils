package com.jakob.esputils.ir

import com.jakob.esputils.ir.IrProtocol.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class IrTest {
    private fun once(p: IrProtocol, a: Long, c: Long, variant: Int = 0) =
        IrCode.Parsed(p, a, c).toWave().frames[variant].once

    private fun pulseBits(t: List<Int>, threshold: Int) =
        t.drop(2).chunked(2).filter { it.size == 2 }.dropLast(1).joinToString("") { if (it[1] > threshold) "1" else "0" }

    @Test fun `NEC sends address, inverse, command, inverse, LSB first`() {
        val t = once(NEC, 0x04, 0x08)
        assertEquals(listOf(9000, 4500, 560, 560), t.take(4))
        assertEquals("00100000" + "11011111" + "00010000" + "11101111", pulseBits(t, 1000))
        assertEquals(68, t.size)
        assertEquals(110_000, t.sum())
    }

    @Test fun `Samsung repeats the address`() {
        // Samsung TV power is known as 0xE0E040BF, MSB first.
        val bits = pulseBits(once(SAMSUNG32, 0x07, 0x02), 1000)
        assertEquals("E0E040BF", bits.chunked(4).joinToString("") { it.toInt(2).toString(16).uppercase() })
    }

    @Test fun `Sony power is 0xA90 and sent three times`() {
        val wave = IrCode.Parsed(SIRC, 0x01, 0x15).toWave()
        val t = wave.frames[0].once
        assertEquals(2400, t[0])
        assertEquals("101010010000", t.drop(2).chunked(2).joinToString("") { if (it[0] == 1200) "1" else "0" })
        assertEquals(2, wave.minRepeats)
        assertEquals(45_000, t.sum())
    }

    @Test fun `Panasonic TV power is 0x40040100BCBD`() {
        // Address of the code collections: vendor 0x2002, genre 8/0.
        val bits = pulseBits(once(KASEIKYO, 0x00200280, 0x3D0), 800)
        assertEquals("40040100BCBD", bits.chunked(4).joinToString("") { it.toInt(2).toString(16).uppercase() })
    }

    @Test fun `RC5 toggles and has 14 bits`() {
        val wave = IrCode.Parsed(RC5, 0, 12).toWave()
        assertEquals(2, wave.frames.size)
        assertEquals(36_000, wave.carrierHz)
        // Philips TV power: 11 T 00000 001100. Start bits give mark, space, mark.
        assertEquals(listOf(889, 889, 1778, 889, 889, 889, 889), wave.frames[0].once.take(7))
        assertFalse(wave.frames[0].once == wave.frames[1].once)
        assertEquals(113_778, wave.frames[0].once.sum())
    }

    @Test fun `RC6 has a leader and a double width toggle`() {
        val t = once(RC6, 0, 12)
        assertEquals(listOf(2666, 889, 444, 888, 444, 444, 444, 444, 444, 888, 888), t.take(11))
    }

    @Test fun `every protocol survives encoding, distortion and decoding`() {
        val random = Random(7)
        val masks = mapOf(
            NEC to (0xFFL to 0xFFL), NEC_EXT to (0xFFFFL to 0xFFFFL), NEC42 to (0x1FFFL to 0xFFL), NEC42_EXT to (0x3FFFFFFL to 0xFFFFL),
            SAMSUNG32 to (0xFFL to 0xFFL), RC5 to (0x1FL to 0x3FL), RC5X to (0x1FL to 0x3FL), RC6 to (0xFFL to 0xFFL),
            SIRC to (0x1FL to 0x7FL), SIRC15 to (0xFFL to 0x7FL), SIRC20 to (0x1FFFL to 0x7FL),
            KASEIKYO to (0x3FFFFFFL to 0x3FFL), RCA to (0xFL to 0xFFL), PIONEER to (0xFFL to 0xFFL),
        )
        assertEquals(IrProtocol.entries.toSet(), masks.keys)
        for ((protocol, mask) in masks) repeat(200) {
            val code = IrCode.Parsed(protocol, random.nextLong() and mask.first, random.nextLong() and mask.second)
            val wave = code.toWave()
            assertTrue("$code", WaveLimits.accepts(wave))
            wave.frames.forEach { frame ->
                // A typical receiver: marks 60 µs longer, spaces 60 µs shorter, some noise.
                val seen = frame.once.dropLast(1).mapIndexed { i, us -> us + (if (i % 2 == 0) 60 else -60) + random.nextInt(-25, 26) }
                val decoded = IrDecoder.decode(seen)
                assertNotNull("$code not decoded", decoded)
                // A NECext or NEC42ext code can be a valid plain one, the pulses are what counts.
                assertEquals("$code vs $decoded", wave, decoded!!.toWave())
            }
        }
    }

    @Test fun `unknown signals stay raw`() {
        val t = listOf(700, 300, 1500, 300, 700, 900, 700, 300, 1500, 300, 700)
        assertNull(IrDecoder.decode(t))
        assertEquals(IrCode.Raw(38_000, 33, t), IrDecoder.fromRecording(t))
        assertNull(IrDecoder.decode(emptyList()))
        assertNull(IrDecoder.decode(List(600) { 5 }))
    }

    @Test fun `ir files round trip and broken entries are skipped`() {
        val buttons = listOf(
            IrButton("Power", IrCode.Parsed(NEC_EXT, 0xBF00, 0xF20D)),
            IrButton("Odd: name", IrCode.Raw(38_000, 33, listOf(500, 600, 700))),
        )
        assertEquals(IrFile.Result(buttons, 0), IrFile.parse(IrFile.write(buttons, listOf("a\nname: x"))))
        val broken = "name: A\ntype: parsed\nprotocol: Nope\naddress: 00\ncommand: 00\n" +
            "name: B\ntype: raw\nfrequency: 38000\ndata: 1 x\nname: C\ntype: raw\nfrequency: 1\ndata: 500 500\n" +
            "name: D\r\ntype: parsed\r\nprotocol: NEC\r\naddress: 04 00 00 00\r\ncommand: 08 00 00 00\r\n"
        assertEquals(IrFile.Result(listOf(IrButton("D", IrCode.Parsed(NEC, 4, 8))), 3), IrFile.parse(broken))
    }

    @Test fun `raw signals get a gap`() {
        assertEquals(listOf(500, 40_000), IrCode.Raw(38_000, 33, listOf(500)).toWave().frames[0].once)
        assertEquals(listOf(500, 90_000), IrCode.Raw(38_000, 33, listOf(500, 90_000)).toWave().frames[0].once)
        assertFalse(WaveLimits.accepts(IrCode.Raw(38_000, 33, listOf(40_000, 100)).toWave()))
    }

    @Test fun `keys are recognised by their aliases`() {
        assertEquals(IrKey.VOL_UP, IrKey.of("Vol_up"))
        assertEquals(IrKey.VOL_DOWN, IrKey.of("VOLUME DOWN"))
        assertNull(IrKey.of("Netflix"))
        val power = IrButton("Power", IrCode.Parsed(NEC, 1, 1))
        val standby = IrButton("Standby", IrCode.Parsed(NEC, 1, 2))
        assertEquals(power, IrKey.assign(listOf(standby, power))[IrKey.POWER])
        assertEquals(IrKey.entries.sumOf { it.aliases.size }, IrKey.entries.flatMap { it.aliases.toList() }.toSet().size)
    }

    @Test
    fun `button names of different remotes map to the same key`() {
        assertEquals(IrKey.DIGIT_1, IrKey.of("Num_1"))
        assertEquals(IrKey.RED, IrKey.of("Color_red"))
        assertEquals(IrKey.CH_UP, IrKey.of("P_max"))
        assertEquals(IrKey.VOL_UP, IrKey.of(" Vol  up "))
        assertEquals(null, IrKey.of("Color_mode"))
        val aliases = IrKey.entries.flatMap { it.aliases.toList() }
        assertEquals("an alias belongs to one key only", emptySet<String>(), aliases.groupBy { it }.filterValues { it.size > 1 }.keys)
    }

    @Test
    fun `a key held while learning still gives one code`() {
        val code = IrCode.Parsed(IrProtocol.SIRC20, 0x1A5A, 0x15)
        val frame = code.toWave().frames[0].once.dropLast(1)
        val held = List(28) { frame + 12_000 }.flatten()
        assertEquals(code, IrDecoder.fromRecording(held))
        assertEquals(code, IrDecoder.fromRecording(held.take(1_200)))
    }

    @Test
    fun `an unknown signal is cut to whole frames that can be sent`() {
        val frame = listOf(1000, 2000, 300, 700, 300, 1500, 900, 400, 300)
        assertEquals(IrCode.Raw(38_000, 33, frame), IrDecoder.fromRecording(frame))
        val long = IrDecoder.fromRecording(List(200) { frame + 10_000 }.flatten().take(1_200)) as IrCode.Raw
        assertTrue(WaveLimits.accepts(long.toWave()))
        assertEquals(9, long.timings.size % 10)
        assertEquals(null, IrDecoder.fromRecording(listOf(31_000, 500, 500)))
    }

    @Test
    fun `raw signals survive any phone language`() {
        val button = IrButton("A", IrCode.Raw(38_000, 33, listOf(900, 450, 560)))
        val before = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.forLanguageTag("ar-EG"))
            assertEquals(listOf(button), IrFile.parse(IrFile.write(listOf(button))).buttons)
        } finally {
            java.util.Locale.setDefault(before)
        }
    }

    @Test
    fun `an empty entry does not spoil the file`() {
        val text = "name: Bad\ntype: raw\nfrequency: 38000\ndata:\nname: Good\ntype: parsed\nprotocol: NEC\naddress: 01 00 00 00\ncommand: 02 00 00 00\n"
        val result = IrFile.parse(text)
        assertEquals(listOf("Good"), result.buttons.map { it.name })
        assertEquals(1, result.skipped)
    }
}
