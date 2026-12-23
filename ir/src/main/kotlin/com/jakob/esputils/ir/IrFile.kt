package com.jakob.esputils.ir

/** Reads and writes the `.ir` text format of the Flipper Zero, which most public code collections use. */
object IrFile {
    data class Result(val buttons: List<IrButton>, val skipped: Int)

    private const val MAX_BUTTONS = 500

    fun parse(text: String): Result {
        val buttons = mutableListOf<IrButton>()
        var skipped = 0
        var fields = mutableMapOf<String, String>()

        fun flush() {
            if ("name" !in fields) return
            val code = runCatching { code(fields)?.takeIf { WaveLimits.accepts(it.toWave()) } }.getOrNull()
            if (code != null && buttons.size < MAX_BUTTONS) {
                buttons += IrButton(fields.getValue("name").ifBlank { "?" }.take(40), code)
            } else {
                skipped++
            }
            fields = mutableMapOf()
        }

        for (line in text.lineSequence()) {
            val trimmed = line.trim()
            val colon = trimmed.indexOf(':')
            if (trimmed.startsWith("#") || colon < 0) continue
            val key = trimmed.substring(0, colon).trim().lowercase()
            if (key == "name") flush()
            fields[key] = trimmed.substring(colon + 1).trim()
        }
        flush()
        return Result(buttons, skipped)
    }

    private fun code(f: Map<String, String>): IrCode? = when (f["type"]) {
        "parsed" -> IrProtocol.byLabel(f.getValue("protocol"))?.let {
            IrCode.Parsed(it, littleEndian(f.getValue("address")), littleEndian(f.getValue("command")))
        }
        "raw" -> IrCode.Raw(
            carrierHz = f.getValue("frequency").toInt(),
            dutyPercent = ((f["duty_cycle"]?.toFloat() ?: 0.33f) * 100).toInt().coerceIn(10, 50),
            timings = f.getValue("data").split(' ').filter { it.isNotEmpty() }.map { it.toInt() },
        )
        else -> null
    }

    private fun littleEndian(hex: String): Long =
        hex.split(' ').filter { it.isNotEmpty() }.foldIndexed(0L) { i, acc, byte -> acc or (byte.toLong(16) shl (8 * i)) }

    fun write(buttons: List<IrButton>, comments: List<String> = emptyList()): String = buildString {
        append("Filetype: IR signals file\nVersion: 1\n")
        comments.forEach { append("# ").append(oneLine(it)).append('\n') }
        for ((name, code) in buttons) {
            append("#\nname: ").append(oneLine(name)).append('\n')
            when (code) {
                is IrCode.Parsed -> append("type: parsed\nprotocol: ${code.protocol.label}\n")
                    .append("address: ${bytes(code.address)}\ncommand: ${bytes(code.command)}\n")
                is IrCode.Raw -> append("type: raw\nfrequency: ${code.carrierHz}\n")
                    .append("duty_cycle: 0.${code.dutyPercent.toString().padStart(2, '0')}0000\n")
                    .append("data: ${code.timings.joinToString(" ")}\n")
            }
        }
    }

    private fun oneLine(text: String) = text.replace('\n', ' ').replace('\r', ' ')
    private fun bytes(value: Long) = (0..3).joinToString(" ") { "%02X".format((value shr (8 * it)) and 0xFF) }
}
