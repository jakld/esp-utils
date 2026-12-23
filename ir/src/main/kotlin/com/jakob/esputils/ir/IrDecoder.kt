package com.jakob.esputils.ir

import com.jakob.esputils.ir.IrProtocol.*
import kotlin.math.abs

/**
 * Turns a learned recording into a known protocol. Every guess is encoded again and compared with the
 * recording, so a signal is only named when the clean version is really the same.
 */
object IrDecoder {
    fun decode(timings: List<Int>): IrCode.Parsed? =
        // NEC and Pioneer are close enough to both match, so the smallest deviation wins.
        candidates(timings).mapNotNull { code -> deviation(code, timings)?.let { code to it } }.minByOrNull { it.second }?.first

    /**
     * Decoded if possible, otherwise the recording itself. Receivers remove the carrier, so 38 kHz is assumed.
     * A key that was held too long gives several frames in one recording: one is enough to recognise it, and
     * an unknown signal is cut to as many whole frames as can be sent. Null if there is nothing to send.
     */
    fun fromRecording(timings: List<Int>): IrCode? {
        val gaps = timings.indices.filter { it % 2 == 1 && timings[it] >= FRAME_GAP }
        decode(timings)?.let { return it }
        gaps.firstOrNull()?.let { decode(timings.take(it)) }?.let { return it }
        return (listOf(timings.size) + gaps.reversed()).asSequence()
            .filter { it in 1..<MAX_RECORDING }.map { IrCode.Raw(38_000, 33, timings.take(it)) }
            .firstOrNull { WaveLimits.accepts(it.toWave()) }
    }

    /** Longer than any space inside a frame. */
    private const val FRAME_GAP = 6_000

    /** The device stops recording here, in the middle of a frame. */
    private const val MAX_RECORDING = 1_190

    private fun candidates(t: List<Int>): Sequence<IrCode.Parsed> = sequence {
        pulseBits(t, NEC_TIMING)?.let { (bits, count) ->
            if (count == 32) {
                yield(IrCode.Parsed(NEC, bits and 0xFF, (bits shr 16) and 0xFF))
                yield(IrCode.Parsed(NEC_EXT, bits and 0xFFFF, (bits shr 16) and 0xFFFF))
            } else if (count == 42) {
                yield(IrCode.Parsed(NEC42, bits and 0x1FFF, (bits shr 26) and 0xFF))
                yield(IrCode.Parsed(NEC42_EXT, bits and 0x3FFFFFF, (bits shr 26) and 0xFFFF))
            }
        }
        pulseBits(t, SAMSUNG_TIMING)?.let { (bits, _) ->
            yield(IrCode.Parsed(SAMSUNG32, bits and 0xFF, (bits shr 16) and 0xFF))
        }
        pulseBits(t, PIONEER_TIMING)?.let { (bits, _) ->
            yield(IrCode.Parsed(PIONEER, bits and 0xFF, (bits shr 16) and 0xFF))
        }
        pulseBits(t, KASEIKYO_TIMING)?.let { (bits, _) ->
            val address = ((bits shr 24) and 0xF) or (((bits shr 20) and 0xF) shl 4) or
                ((bits and 0xFFFF) shl 8) or (((bits shr 38) and 3) shl 24)
            yield(IrCode.Parsed(KASEIKYO, address, ((bits shr 28) and 0xF) or (((bits shr 32) and 0x3F) shl 4)))
        }
        pulseBits(t, RCA_TIMING)?.let { (bits, _) -> yield(IrCode.Parsed(RCA, bits and 0xF, (bits shr 4) and 0xFF)) }
        widthBits(t)?.let { (bits, count) ->
            val protocol = mapOf(12 to SIRC, 15 to SIRC15, 20 to SIRC20)[count]
            if (protocol != null) yield(IrCode.Parsed(protocol, bits shr 7, bits and 0x7F))
        }
        halfBits(t, RC5_HALF_BIT)?.let { halves ->
            // The invisible first half belongs back in front, a trailing space may be missing.
            val full = listOf(false) + halves
            if (full.size in 27..28) {
                val bits = (0 until 14).map { !full[2 * it] }
                yield(IrCode.Parsed(if (bits[1]) RC5 else RC5X, number(bits.subList(3, 8)), number(bits.subList(8, 14))))
            }
        }
        if (t.size > 4 && near(t[0], 2666) && near(t[1], 889)) {
            halfBits(t.drop(2), RC6_HALF_BIT)?.let { halves ->
                if (halves.size in 43..44) {
                    val data = halves.drop(12)
                    val bits = (0 until 16).map { data[2 * it] }
                    yield(IrCode.Parsed(RC6, number(bits.subList(0, 8)), number(bits.subList(8, 16))))
                }
            }
        }
    }

    /** Sum of all timing errors, or null if this is a different signal. */
    private fun deviation(code: IrCode.Parsed, recorded: List<Int>): Int? = code.toWave().frames.mapNotNull { frame ->
        val clean = frame.once.dropLast(1)
        val same = recorded.size - clean.size in 0..1 && clean.indices.all { near(recorded[it], clean[it]) }
        if (same) clean.indices.sumOf { abs(recorded[it] - clean[it]) } else null
    }.minOrNull()

    /** Receivers stretch marks and shorten spaces by up to about 100 µs. */
    private fun near(actual: Int, expected: Int) = abs(actual - expected) <= maxOf(expected / 5, 160)

    private fun pulseBits(t: List<Int>, p: PulseTiming): Pair<Long, Int>? {
        if (t.size < 10 || !near(t[0], p.headerMark) || !near(t[1], p.headerSpace)) return null
        val count = minOf((t.size - 3) / 2, 48)
        val threshold = (p.zeroSpace + p.oneSpace) / 2
        var bits = 0L
        for (i in 0 until count) if (t[3 + 2 * i] > threshold) bits = bits or (1L shl i)
        return bits to count
    }

    private fun widthBits(t: List<Int>): Pair<Long, Int>? {
        if (t.size < 10 || !near(t[0], SIRC_TIMING.headerMark) || !near(t[1], SIRC_TIMING.headerSpace)) return null
        val count = (t.size - 1) / 2
        if (count > 20) return null
        var bits = 0L
        for (i in 0 until count) if (t[2 + 2 * i] > 900) bits = bits or (1L shl i)
        return bits to count
    }

    private fun halfBits(t: List<Int>, half: Int): List<Boolean>? = buildList {
        t.forEachIndexed { i, us ->
            val n = ((us + half / 2) / half).coerceAtMost(4)
            if (n == 0) return null
            repeat(n) { add(i % 2 == 0) }
            if (size > 60) return null
        }
    }

    private fun number(bits: List<Boolean>) = bits.fold(0L) { acc, bit -> (acc shl 1) or (if (bit) 1L else 0L) }
}
