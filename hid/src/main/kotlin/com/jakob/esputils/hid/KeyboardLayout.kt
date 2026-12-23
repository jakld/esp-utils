package com.jakob.esputils.hid

import java.text.Normalizer

/** What has to be pressed for a text. [skipped] are the characters this layout cannot type. */
data class Typed(val strokes: List<Stroke>, val skipped: List<String>)

/**
 * Turns text into key presses. A USB keyboard only reports positions, so this must match the layout
 * that is set on the computer.
 */
enum class KeyboardLayout(private val table: Map<Char, List<Stroke>>) {
    GERMAN(german()),
    US(us());

    fun type(text: String): Typed {
        val strokes = mutableListOf<Stroke>()
        val skipped = mutableListOf<String>()
        forEachCharacter(text) { character, keys -> if (keys != null) strokes += keys else skipped += character }
        return Typed(strokes, skipped)
    }

    /** How many characters [text] leaves on the computer, i.e. how often backspace is needed to remove them. */
    fun typedLength(text: String): Int {
        var count = 0
        forEachCharacter(text) { _, keys -> if (keys != null) count++ }
        return count
    }

    private inline fun forEachCharacter(text: String, use: (String, List<Stroke>?) -> Unit) {
        val plain = plain(text)
        var i = 0
        while (i < plain.length) {
            val size = Character.charCount(plain.codePointAt(i))
            use(plain.substring(i, i + size), if (size == 1) table[plain[i]] else null)
            i += size
        }
    }

    private companion object {
        /** Phone keyboards like typographic characters, which no key exists for. */
        val simpler = mapOf(
            '\u2018' to "'", '\u2019' to "'", '\u201A' to "'", '\u201C' to "\"", '\u201D' to "\"", '\u201E' to "\"",
            '\u2013' to "-", '\u2014' to "-", '\u2026' to "...", '\u00A0' to " ", '\u202F' to " ",
        )

        fun plain(text: String): String = buildString {
            for (char in Normalizer.normalize(text.replace("\r\n", "\n").replace('\r', '\n'), Normalizer.Form.NFC)) {
                append(simpler[char] ?: char)
            }
        }
    }
}

private class TableBuilder {
    val table = mutableMapOf<Char, List<Stroke>>(
        ' ' to listOf(Stroke(Key.SPACE)),
        '\n' to listOf(Stroke(Key.ENTER)),
        '\t' to listOf(Stroke(Key.TAB)),
    )

    /** The characters of one key: plain, with shift, with AltGr. A space means there is none. */
    fun key(code: Int, characters: String) {
        val modifiers = listOf(0, Mod.SHIFT, Mod.ALT_GR)
        characters.forEachIndexed { i, char -> if (char != ' ') table[char] = listOf(Stroke(code, modifiers[i])) }
    }

    fun letters(swapYZ: Boolean) {
        for (char in 'a'..'z') {
            val position = when {
                swapYZ && char == 'y' -> 'z'
                swapYZ && char == 'z' -> 'y'
                else -> char
            }
            key(Key.letter(position), "$char${char.uppercaseChar()}")
        }
    }

    /** A key that waits for the next letter and puts its accent on it. */
    fun accent(dead: Stroke, alone: Char, pairs: String) {
        table[alone] = listOf(dead, Stroke(Key.SPACE))
        pairs.split(' ').forEach { pair -> table[pair[1]] = listOf(dead) + table.getValue(pair[0]) }
    }
}

private fun digits(rows: List<String>, builder: TableBuilder) =
    rows.forEachIndexed { i, characters -> builder.key(Key.ONE + i, characters) }

private fun german(): Map<Char, List<Stroke>> = TableBuilder().apply {
    letters(swapYZ = true)
    digits(listOf("1!", "2\"²", "3§³", "4$", "5%", "6&", "7/{", "8([", "9)]", "0=}"), this)
    key(0x2D, "ß?\\")
    key(0x2F, "üÜ")
    key(0x30, "+*~")
    key(0x32, "#'")
    key(0x33, "öÖ")
    key(0x34, "äÄ")
    key(0x35, " °")
    key(0x36, ",;")
    key(0x37, ".:")
    key(0x38, "-_")
    key(0x64, "<>|")
    key(Key.letter('q'), "qQ@")
    key(Key.letter('e'), "eE€")
    key(Key.letter('m'), "mMµ")
    accent(Stroke(0x2E), '´', "aá eé ií oó uú AÁ EÉ IÍ OÓ UÚ yý YÝ")
    accent(Stroke(0x2E, Mod.SHIFT), '`', "aà eè iì oò uù AÀ EÈ IÌ OÒ UÙ")
    accent(Stroke(0x35), '^', "aâ eê iî oô uû AÂ EÊ IÎ OÔ UÛ")
}.table

private fun us(): Map<Char, List<Stroke>> = TableBuilder().apply {
    letters(swapYZ = false)
    digits(listOf("1!", "2@", "3#", "4$", "5%", "6^", "7&", "8*", "9(", "0)"), this)
    key(0x2D, "-_")
    key(0x2E, "=+")
    key(0x2F, "[{")
    key(0x30, "]}")
    key(0x31, "\\|")
    key(0x33, ";:")
    key(0x34, "'\"")
    key(0x35, "`~")
    key(0x36, ",<")
    key(0x37, ".>")
    key(0x38, "/?")
}.table
