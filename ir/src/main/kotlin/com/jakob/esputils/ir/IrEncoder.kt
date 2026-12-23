package com.jakob.esputils.ir

import com.jakob.esputils.ir.IrProtocol.*

/** Pulse-distance and pulse-width protocols: a header, then one mark/space pair per bit, LSB first. */
internal data class PulseTiming(
    val headerMark: Int,
    val headerSpace: Int,
    val zeroMark: Int,
    val zeroSpace: Int,
    val oneMark: Int,
    val oneSpace: Int,
    /** Closing mark after the last bit; 0 if the last bit's mark already ends the frame. */
    val stopMark: Int,
)

internal val NEC_TIMING = PulseTiming(9000, 4500, 560, 560, 560, 1690, 560)
internal val SAMSUNG_TIMING = PulseTiming(4500, 4500, 550, 550, 550, 1650, 550)
internal val KASEIKYO_TIMING = PulseTiming(3456, 1728, 432, 432, 432, 1296, 432)
internal val RCA_TIMING = PulseTiming(4000, 4000, 500, 1000, 500, 2000, 500)
internal val PIONEER_TIMING = PulseTiming(8500, 4225, 500, 500, 500, 1500, 500)
internal val SIRC_TIMING = PulseTiming(2400, 600, 600, 600, 1200, 600, 0)

internal const val RC5_HALF_BIT = 889
internal const val RC6_HALF_BIT = 444

fun IrCode.toWave(): IrWave = when (this) {
    is IrCode.Raw -> rawWave(this)
    is IrCode.Parsed -> parsedWave(this)
}

private const val RAW_GAP = 40_000

private fun rawWave(code: IrCode.Raw): IrWave {
    // An even count means the recording already ends with its gap.
    val once = if (code.timings.size % 2 == 0) {
        code.timings.dropLast(1) + maxOf(code.timings.last(), RAW_GAP)
    } else {
        code.timings + RAW_GAP
    }
    return IrWave(code.carrierHz, code.dutyPercent, 0, listOf(IrWave.Frame(once)))
}

private fun parsedWave(code: IrCode.Parsed): IrWave {
    val a = code.address
    val c = code.command
    return when (code.protocol) {
        NEC -> nec(inverted(a, 8) or (inverted(c, 8) shl 16), 32)
        NEC_EXT -> nec((a and 0xFFFF) or ((c and 0xFFFF) shl 16), 32)
        NEC42 -> nec(inverted(a, 13) or (inverted(c, 8) shl 26), 42)
        NEC42_EXT -> nec((a and 0x3FFFFFF) or ((c and 0xFFFF) shl 26), 42)
        SAMSUNG32 -> {
            val address = a and 0xFF
            val bits = address or (address shl 8) or (inverted(c, 8) shl 16)
            single(38_000, withPeriod(pulses(SAMSUNG_TIMING, bits, 32), 108_000))
        }
        SIRC -> sirc(a and 0x1F, c, 12)
        SIRC15 -> sirc(a and 0xFF, c, 15)
        SIRC20 -> sirc(a and 0x1FFF, c, 20)
        KASEIKYO -> single(37_000, withPeriod(pulses(KASEIKYO_TIMING, kaseikyoBits(a, c), 48), 130_000))
        RCA -> {
            val data = (a and 0xF) or ((c and 0xFF) shl 4)
            single(56_000, withPeriod(pulses(RCA_TIMING, data or ((data xor 0xFFF) shl 12), 24), 64_000))
        }
        PIONEER -> {
            // The receiver expects a 33rd zero bit and every frame twice.
            val bits = inverted(a, 8) or (inverted(c, 8) shl 16)
            single(40_000, pulses(PIONEER_TIMING.copy(stopMark = 0), bits, 33).dropLast(1) + 26_000, minRepeats = 1)
        }
        RC5, RC5X -> toggled { t -> withPeriod(rc5(a, c, extended = code.protocol == RC5X, toggle = t), 113_778) }
        RC6 -> toggled { t -> withPeriod(rc6(a, c, toggle = t), 106_667) }
    }
}

/** [value] followed by its complement, both [width] bits. */
private fun inverted(value: Long, width: Int): Long {
    val mask = (1L shl width) - 1
    return (value and mask) or ((value.inv() and mask) shl width)
}

private fun nec(bits: Long, count: Int): IrWave {
    val repeat = listOf(9000, 2250, 560, 110_000 - 9000 - 2250 - 560)
    return IrWave(38_000, 33, 0, listOf(IrWave.Frame(withPeriod(pulses(NEC_TIMING, bits, count), 110_000), repeat)))
}

private fun sirc(address: Long, command: Long, count: Int): IrWave =
    single(40_000, withPeriod(pulses(SIRC_TIMING, (command and 0x7F) or (address shl 7), count).dropLast(1), 45_000), minRepeats = 2)

private fun kaseikyoBits(address: Long, command: Long): Long {
    val vendor = (address shr 8) and 0xFFFF
    val genre1 = (address shr 4) and 0xF
    val genre2 = address and 0xF
    val id = (address shr 24) and 3
    val folded = (vendor and 0xFF) xor (vendor shr 8)
    val parity = (folded and 0xF) xor (folded shr 4)
    val b2 = parity or (genre1 shl 4)
    val b3 = genre2 or ((command and 0xF) shl 4)
    val b4 = ((command shr 4) and 0x3F) or (id shl 6)
    return vendor or (b2 shl 16) or (b3 shl 24) or (b4 shl 32) or ((b2 xor b3 xor b4) shl 40)
}

private fun pulses(t: PulseTiming, bits: Long, count: Int): List<Int> = buildList {
    add(t.headerMark)
    add(t.headerSpace)
    for (i in 0 until count) {
        val one = (bits shr i) and 1L == 1L
        add(if (one) t.oneMark else t.zeroMark)
        add(if (one) t.oneSpace else t.zeroSpace)
    }
    if (t.stopMark > 0) add(t.stopMark)
}

private fun rc5(address: Long, command: Long, extended: Boolean, toggle: Boolean): List<Int> {
    val bits = buildList {
        add(true)
        add(!extended)
        add(toggle)
        addAll(msbFirst(address, 5))
        addAll(msbFirst(command, 6))
    }
    // One is space then mark. The leading space of the start bit is invisible.
    return manchester(bits.flatMap { listOf(!it to RC5_HALF_BIT, it to RC5_HALF_BIT) }.drop(1))
}

private fun rc6(address: Long, command: Long, toggle: Boolean): List<Int> {
    val halves = buildList {
        add(true to 2666)
        add(false to 889)
        fun bit(value: Boolean, width: Int = RC6_HALF_BIT) {
            add(value to width)
            add(!value to width)
        }
        bit(true)
        repeat(3) { bit(false) }
        bit(toggle, 2 * RC6_HALF_BIT)
        (msbFirst(address, 8) + msbFirst(command, 8)).forEach { bit(it) }
    }
    return manchester(halves)
}

private fun msbFirst(value: Long, width: Int) = (width - 1 downTo 0).map { (value shr it) and 1L == 1L }

/** Merges neighbouring halves of the same level and drops a trailing space. */
private fun manchester(halves: List<Pair<Boolean, Int>>): List<Int> {
    val out = mutableListOf<Int>()
    var level: Boolean? = null
    for ((mark, us) in halves) {
        if (mark == level) out[out.lastIndex] += us else out += us
        level = mark
    }
    if (level == false) out.removeAt(out.lastIndex)
    return out
}

private fun withPeriod(frame: List<Int>, period: Int): List<Int> = frame + maxOf(period - frame.sum(), 10_000)

private fun single(hz: Int, frame: List<Int>, minRepeats: Int = 0) =
    IrWave(hz, 33, minRepeats, listOf(IrWave.Frame(frame)))

private fun toggled(frame: (Boolean) -> List<Int>) =
    IrWave(36_000, 33, 0, listOf(IrWave.Frame(frame(false)), IrWave.Frame(frame(true))))
