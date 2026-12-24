package com.jakob.esputils.feature.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CleanNameTest {
    @Test
    fun `stays inside its folder`() {
        assertEquals("____etc_passwd", FilesController.cleanName("../../etc/passwd"))
        listOf("../x", "a/b", "a\\b", "..", "a:b*?.txt", "\u0000", "").forEach { name ->
            val clean = FilesController.cleanName(name)
            assertTrue(clean, clean.isNotEmpty() && clean.none { it in "/\\:*?\"<>|" } && ".." !in clean)
        }
    }

    @Test
    fun `keeps the ending of long names`() {
        val clean = FilesController.cleanName("x".repeat(200) + ".wav")
        assertTrue(clean.length <= 60 && clean.endsWith(".wav"))
        assertEquals("Mein Lied.wav", FilesController.cleanName("Mein Lied.wav"))
    }
}
