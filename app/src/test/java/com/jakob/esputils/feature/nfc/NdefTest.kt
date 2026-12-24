package com.jakob.esputils.feature.nfc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NdefTest {
    @Test
    fun `writes a link the way phones expect it`() =
        // Well-known record "U", prefix 4 for https://
        assertEquals("D1010C55046578616D706C652E6F7267", Ndef.write(NfcContent.Link("https://example.org")).toHex())

    @Test
    fun `reads what it writes`() {
        listOf(
            NfcContent.Link("https://www.example.org/a?b=c"), NfcContent.Link("geo:48.2,16.4"), NfcContent.Text("Grüße aus Wien", "de"),
            NfcContent.Text("x".repeat(400)), NfcContent.Wifi("Zuhause", "geheim & lang"), NfcContent.Wifi("Offen", ""),
        ).forEach { assertEquals(listOf(it), Ndef.read(Ndef.write(it))) }
    }

    @Test
    fun `broken tags are no reason to fail`() {
        val whole = Ndef.write(NfcContent.Wifi("a", "12345678"))
        for (size in 1 until whole.size) Ndef.read(whole.copyOf(size))
        assertNull(Ndef.read(byteArrayOf(0xD1.toByte(), 1)))
        assertNull(Ndef.read("D101FF55".hexToBytes()!!))
        assertEquals(emptyList<NfcContent>(), Ndef.read("D00000".hexToBytes()!!))
        assertNull("ABC".hexToBytes())
        assertNull("XY".hexToBytes())
    }
}
