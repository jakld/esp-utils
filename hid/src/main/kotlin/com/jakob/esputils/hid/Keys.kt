package com.jakob.esputils.hid

/** Modifier bits of a USB keyboard report. */
object Mod {
    const val CTRL = 0x01
    const val SHIFT = 0x02
    const val ALT = 0x04
    const val WIN = 0x08
    const val ALT_GR = 0x40
}

/** USB key codes. They name positions on the keyboard, the computer's layout decides what appears. */
object Key {
    const val A = 0x04
    const val ONE = 0x1E
    const val ZERO = 0x27
    const val ENTER = 0x28
    const val ESC = 0x29
    const val BACKSPACE = 0x2A
    const val TAB = 0x2B
    const val SPACE = 0x2C
    const val F1 = 0x3A
    const val F5 = 0x3E
    const val INSERT = 0x49
    const val HOME = 0x4A
    const val PAGE_UP = 0x4B
    const val DELETE = 0x4C
    const val END = 0x4D
    const val PAGE_DOWN = 0x4E
    const val RIGHT = 0x4F
    const val LEFT = 0x50
    const val DOWN = 0x51
    const val UP = 0x52

    /** B, as in "black screen" of presentation programs. The same position on every layout here. */
    const val B = 0x05

    fun letter(char: Char): Int = A + (char.lowercaseChar() - 'a')
    fun function(number: Int): Int = F1 + number - 1
}

/** Media keys, from the "consumer" page. */
object Media {
    const val NEXT = 0xB5
    const val PREVIOUS = 0xB6
    const val STOP = 0xB7
    const val PLAY_PAUSE = 0xCD
    const val MUTE = 0xE2
    const val VOLUME_UP = 0xE9
    const val VOLUME_DOWN = 0xEA
}

/** One key press together with its modifiers. */
data class Stroke(val key: Int, val modifiers: Int = 0)
