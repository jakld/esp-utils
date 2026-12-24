package com.jakob.esputils.feature.radio

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.max

/** One frame of a radio remote: [raw] are times in µs, on and off in turns, sent [repeats] times. */
data class RadioSignal(val hz: Int, val raw: List<Int>, val repeats: Int = 6) {
    val tag: Int get() = hashCode() and Int.MAX_VALUE

    /** Only the bands where a remote needs no licence in the EU. The device refuses everything else as well. */
    val sendable: Boolean get() = hz in 433_050_000..434_790_000 || hz in 868_000_000..868_600_000

    fun toJson(): JSONObject = JSONObject().put("hz", hz).put("raw", JSONArray(raw)).put("rep", repeats)

    /** The same code, as far as two recordings of it can be the same. */
    fun matches(other: RadioSignal): Boolean =
        abs(hz - other.hz) < 200_000 && raw.size == other.raw.size && raw.indices.all { i ->
            // The last pause is where the recording was cut.
            i == raw.lastIndex || abs(raw[i] - other.raw[i]) <= max(110, max(raw[i], other.raw[i]) * 3 / 10)
        }

    companion object {
        const val MAX_ENTRIES = 1200

        fun of(json: JSONObject) = RadioSignal(json.getInt("hz"), json.getJSONArray("raw").let { raw -> List(raw.length()) { raw.getInt(it) } }, json.optInt("rep", 6))
    }
}

/** Reads `.sub` files, as used by the Flipper Zero: recordings, and the common remotes with a fixed code. */
object SubFile {
    sealed interface Result {
        data class Signal(val signal: RadioSignal) : Result

        /** A code that changes with every press. Sending it again does nothing good. */
        data object Rolling : Result
        data object Unusable : Result
    }

    private val rolling = listOf("keeloq", "star line", "somfy", "faac slh", "security+", "nice flor", "kinggates", "alutech", "bft", "beninca", "came atomo", "came twee", "scher-khan", "phoenix")

    fun parse(text: String): Result {
        val fields = text.lineSequence().mapNotNull { line -> line.split(':', limit = 2).takeIf { it.size == 2 }?.let { it[0].trim().lowercase() to it[1].trim() } }.toList()
        fun field(name: String) = fields.firstOrNull { it.first == name }?.second
        if (field("filetype")?.startsWith("Flipper SubGhz") != true) return Result.Unusable
        val hz = field("frequency")?.toIntOrNull() ?: return Result.Unusable
        // Everything but on-off keying needs another kind of transmitter.
        if (field("preset")?.contains("Ook", ignoreCase = true) == false) return Result.Unusable
        val protocol = field("protocol")?.lowercase() ?: return Result.Unusable
        if (rolling.any { protocol.startsWith(it) }) return Result.Rolling
        val raw = if (protocol == "raw") {
            frame(fields.filter { it.first == "raw_data" }.flatMap { (_, values) -> values.split(' ').mapNotNull { it.toIntOrNull() } })
        } else {
            val bits = field("bit")?.toIntOrNull()?.takeIf { it in 1..64 } ?: return Result.Unusable
            val key = field("key")?.replace(" ", "")?.toULongOrNull(16)?.toLong() ?: return Result.Unusable
            fixed(protocol, List(bits) { key shr (bits - 1 - it) and 1L == 1L }, field("te")?.toIntOrNull())
        }
        return if (raw == null) Result.Unusable else Result.Signal(RadioSignal(hz, raw))
    }

    private fun fixed(protocol: String, bits: List<Boolean>, te: Int?): List<Int>? = when (protocol) {
        "princeton" -> (te ?: 390).let { t -> bits.flatMap { if (it) listOf(3 * t, t) else listOf(t, 3 * t) } + listOf(t, 30 * t) }
        // A start mark, then the pause in front of each mark carries the bit.
        "came" -> marksAfterPauses(bits, te ?: 320, if (bits.size == 24) 76 else 47)
        "nice flo" -> marksAfterPauses(bits, te ?: 700, 36)
        else -> null
    }

    private fun marksAfterPauses(bits: List<Boolean>, t: Int, gap: Int): List<Int> =
        listOf(t) + bits.flatMap { if (it) listOf(2 * t, t) else listOf(t, 2 * t) } + listOf(gap * t)

    /**
     * The frame that a recording repeats. A remote sends the same one again and again as long as its button is down, with
     * a pause in between.
     */
    internal fun frame(recording: List<Int>): List<Int>? {
        val frames = mutableListOf<List<Int>>()
        var current = mutableListOf<Int>()
        for (value in recording) {
            val on = value > 0
            if (current.isEmpty() && !on) continue
            if (on != (current.size % 2 == 0)) {  // Two of the same kind in a row belong together.
                current[current.lastIndex] += abs(value)
                continue
            }
            current += abs(value)
            if (!on && -value >= GAP_US) {
                frames += current
                current = mutableListOf()
            }
        }
        if (current.size % 2 == 1) frames += current + 10_000
        val usable = frames.filter { it.size in 16..RadioSignal.MAX_ENTRIES }
        return usable.groupBy { it.size }.maxByOrNull { (size, same) -> same.size * size }?.value?.first()
            ?.mapIndexed { i, us -> us.coerceIn(40, if (i % 2 == 0) 30_000 else 60_000) }
    }

    private const val GAP_US = 4_000
}
