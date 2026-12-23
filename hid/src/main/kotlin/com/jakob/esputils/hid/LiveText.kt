package com.jakob.esputils.hid

/** Repeats on the computer what happens in a text field on the phone, including autocorrection. */
object LiveText {
    fun change(before: String, after: String, layout: KeyboardLayout): Typed {
        var same = before.commonPrefixWith(after).length
        // Do not cut a character in half.
        if (same > 0 && before[same - 1].isHighSurrogate()) same--
        val typed = layout.type(after.substring(same))
        val backspaces = List(layout.typedLength(before.substring(same))) { Stroke(Key.BACKSPACE) }
        return Typed(backspaces + typed.strokes, typed.skipped)
    }
}
