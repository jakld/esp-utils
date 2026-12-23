package com.jakob.esputils.hid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutTest {
    private fun strokes(layout: KeyboardLayout, text: String) = layout.type(text).also { assertEquals(emptyList<String>(), it.skipped) }.strokes

    @Test
    fun germanPositions() {
        assertEquals(listOf(Stroke(0x1D), Stroke(0x1C, Mod.SHIFT)), strokes(KeyboardLayout.GERMAN, "yZ"))
        assertEquals(listOf(Stroke(0x14, Mod.ALT_GR), Stroke(0x08, Mod.ALT_GR)), strokes(KeyboardLayout.GERMAN, "@€"))
        assertEquals(listOf(Stroke(0x35), Stroke(Key.SPACE)), strokes(KeyboardLayout.GERMAN, "^"))
        assertEquals(listOf(Stroke(0x2E), Stroke(0x08)), strokes(KeyboardLayout.GERMAN, "é"))
    }

    @Test
    fun everyAsciiCharacterCanBeTyped() {
        val ascii = (' '..'~').joinToString("") + "\n\t"
        KeyboardLayout.entries.forEach { strokes(it, ascii) }
        strokes(KeyboardLayout.GERMAN, "äöüÄÖÜß§°²³µ´")
    }

    @Test
    fun differentCharactersNeedDifferentKeys() {
        KeyboardLayout.entries.forEach { layout ->
            val seen = (' '..'ÿ').filter { layout.type(it.toString()).skipped.isEmpty() && it != '\u00A0' }.groupBy { layout.type(it.toString()).strokes }
            assertTrue(seen.filter { it.value.size > 1 }.toString(), seen.all { it.value.size == 1 })
        }
    }

    @Test
    fun reportsWhatItCannotType() {
        val typed = KeyboardLayout.US.type("aä😀b")
        assertEquals(listOf("ä", "😀"), typed.skipped)
        assertEquals(2, typed.strokes.size)
    }

    @Test
    fun simplifiesTypography() {
        assertEquals(strokes(KeyboardLayout.GERMAN, "\"it's\" - ..."), strokes(KeyboardLayout.GERMAN, "„it’s“ – …"))
        assertEquals(strokes(KeyboardLayout.GERMAN, "ä\n"), strokes(KeyboardLayout.GERMAN, "a\u0308\r\n"))
    }

    @Test
    fun liveTextFollowsEdits() {
        fun change(before: String, after: String) = LiveText.change(before, after, KeyboardLayout.GERMAN)
        assertEquals(strokes(KeyboardLayout.GERMAN, "o"), change("hall", "hallo").strokes)
        assertEquals(listOf(Stroke(Key.BACKSPACE)), change("hallo", "hall").strokes)
        // Autocorrection replaces the end of the word.
        assertEquals(List(2) { Stroke(Key.BACKSPACE) } + strokes(KeyboardLayout.GERMAN, "llo"), change("haöo", "hallo").strokes)
        // What never arrived must not be deleted, and one emoji is no key press.
        assertEquals(emptyList<Stroke>(), change("a😀", "a").strokes)
        assertEquals(listOf("😁"), change("a😀", "a😁").skipped)
        assertEquals(3, change("a…", "a").strokes.size)
        // One key press more for the accent, but one character.
        assertEquals(1, change("é", "").strokes.size)
    }
}
