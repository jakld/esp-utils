package com.jakob.esputils.feature.ir

import com.jakob.esputils.ir.IrButton
import com.jakob.esputils.ir.IrCode
import com.jakob.esputils.ir.IrKey
import com.jakob.esputils.ir.IrProtocol
import com.jakob.esputils.ir.toWave
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class RemotesTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun `remotes survive a restart`() = runTest {
        val library = RemoteLibrary(folder.root)
        library.load()
        val code = IrCode.Parsed(IrProtocol.NEC, 0x5A, 0xC3)
        val saved = library.add(" Wohnzimmer: Lampe ", RemoteCategory.LIGHT, listOf(IrButton("An", code), IrButton("An", IrCode.Raw(38000, 33, listOf(900, 450, 560)))))!!
        assertEquals(listOf("An", "An 2"), saved.buttons.map { it.name })
        library.update(saved.id) { it.copy(category = RemoteCategory.TV) }

        val again = RemoteLibrary(folder.root).also { it.load() }
        assertEquals(listOf(saved.copy(category = RemoteCategory.TV)), again.remotes.value)
        again.delete(saved.id)
        assertNull(again.find(saved.id))
        assertTrue(folder.root.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun `long names stay different after a restart`() = runTest {
        val code = IrCode.Parsed(IrProtocol.NEC, 1, 2)
        val saved = RemoteLibrary(folder.root).add("A", RemoteCategory.TV, List(12) { IrButton("x".repeat(40), code) })!!
        assertEquals(12, saved.buttons.map { it.name }.toSet().size)
        assertEquals(saved, RemoteLibrary(folder.root).also { it.load() }.find(saved.id))
    }

    @Test
    fun `a failed write is reported and changes nothing`() = runTest {
        val blocked = folder.newFile("file")
        val library = RemoteLibrary(blocked)
        library.load()
        val failure = async(start = CoroutineStart.UNDISPATCHED) { library.failures.first() }
        assertNull(library.add("A", RemoteCategory.TV, listOf(IrButton("A", IrCode.Parsed(IrProtocol.NEC, 1, 2)))))
        failure.await()
        assertTrue(library.remotes.value.orEmpty().isEmpty())
    }

    @Test
    fun `a broken file does not hide the others`() = runTest {
        RemoteLibrary(folder.root).add("Gut", RemoteCategory.TV, listOf(IrButton("A", IrCode.Parsed(IrProtocol.NEC, 1, 2))))
        folder.root.resolve("kaputt.ir").writeBytes(ByteArray(64) { it.toByte() })
        val library = RemoteLibrary(folder.root).also { it.load() }
        assertTrue(library.remotes.value.orEmpty().any { it.name == "Gut" && it.buttons.size == 1 })
    }

    private val database = IrDatabase { File("src/main/assets/irdb/$it").readText() }

    @Test
    fun `every bundled remote can be read and sent`() = runTest {
        val index = database.index()
        assertTrue(index.size > 900)
        for (remote in index) {
            val buttons = database.buttons(remote)
            assertEquals("${remote.brand} ${remote.model}", remote.buttons, buttons.size)
            for (button in buttons) {
                val wave = button.code.toWave()
                val what = "${remote.brand} ${remote.model} ${button.name}"
                // The limits of the firmware.
                assertTrue(what, wave.frames.sumOf { it.once.size + it.repeat.size } <= 1200)
                for (part in wave.frames.flatMap { listOf(it.once, it.repeat) }.filter { it.isNotEmpty() }) {
                    assertEquals(what, 0, part.size % 2)
                    assertTrue(what, part.all { it > 0 } && part.sum() <= 1_500_000)
                    assertTrue(what, part.filterIndexed { i, _ -> i % 2 == 0 }.all { it <= 30_000 })
                }
            }
        }
    }

    @Test
    fun `code search offers each signal once, the common ones first`() = runTest {
        val all = database.candidates(RemoteCategory.TV, null, IrKey.POWER)
        assertEquals(all.size, all.map { it.code }.toSet().size)
        assertEquals(all.map { it.remotes.size }.sortedDescending(), all.map { it.remotes.size })
        val samsung = database.candidates(RemoteCategory.TV, "Samsung", IrKey.POWER)
        assertFalse(samsung.isEmpty())
        assertTrue(samsung.size < all.size)
        assertTrue(samsung.all { hit -> hit.remotes.all { it.brand == "Samsung" } })
    }
}
