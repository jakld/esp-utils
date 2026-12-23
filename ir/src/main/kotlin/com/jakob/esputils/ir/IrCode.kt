package com.jakob.esputils.ir

enum class IrProtocol(val label: String) {
    NEC("NEC"), NEC_EXT("NECext"), NEC42("NEC42"), NEC42_EXT("NEC42ext"), SAMSUNG32("Samsung32"),
    RC5("RC5"), RC5X("RC5X"), RC6("RC6"), SIRC("SIRC"), SIRC15("SIRC15"), SIRC20("SIRC20"),
    KASEIKYO("Kaseikyo"), RCA("RCA"), PIONEER("Pioneer");

    companion object {
        fun byLabel(label: String): IrProtocol? = entries.firstOrNull { it.label.equals(label, ignoreCase = true) }
    }
}

/** What a remote button means, independent of how it is sent. */
sealed interface IrCode {
    data class Parsed(val protocol: IrProtocol, val address: Long, val command: Long) : IrCode

    /** [timings] in µs, alternating mark and space, starting with a mark. */
    data class Raw(val carrierHz: Int, val dutyPercent: Int, val timings: List<Int>) : IrCode
}

data class IrButton(val name: String, val code: IrCode)

/** The exact pulses, as the firmware expects them (docs/PROTOCOL.md). */
data class IrWave(
    val carrierHz: Int,
    val dutyPercent: Int,
    /** Repeats that belong to every press. */
    val minRepeats: Int,
    /** Cycled per press, for protocols with a toggle bit. */
    val frames: List<Frame>,
) {
    /** Both lists end with the gap. An empty [repeat] means: repeat [once]. */
    data class Frame(val once: List<Int>, val repeat: List<Int> = emptyList())
}

/** What the firmware accepts, so that a broken code is caught before it is sent. */
object WaveLimits {
    const val MAX_ENTRIES = 1200
    const val MAX_MARK_US = 30_000
    const val MAX_ENTRY_US = 500_000
    const val MAX_FRAME_US = 1_500_000

    fun accepts(wave: IrWave): Boolean {
        val lists = wave.frames.flatMap { listOf(it.once, it.repeat) }
        return wave.carrierHz in 20_000..60_000 && wave.dutyPercent in 10..50 &&
            wave.minRepeats in 0..10 && wave.frames.size in 1..4 &&
            wave.frames.all { it.once.isNotEmpty() } && lists.sumOf { it.size } <= MAX_ENTRIES &&
            lists.all { list ->
                list.size % 2 == 0 && list.sumOf { it.toLong() } <= MAX_FRAME_US &&
                    list.withIndex().all { (i, us) -> us in 1..(if (i % 2 == 0) MAX_MARK_US else MAX_ENTRY_US) }
            }
    }
}
