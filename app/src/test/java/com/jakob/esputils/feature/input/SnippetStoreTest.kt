package com.jakob.esputils.feature.input

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SnippetStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `keeps texts between starts`() = runBlocking {
        val file = folder.root.resolve("snippets.json")
        val store = SnippetStore(file).apply { load() }
        store.save(null, " Gruß ", "Hallo\nWelt „x“")
        store.save(null, "", "zwei")
        val first = store.snippets.value!!.first()
        store.save(first.id, "Gruß", "Hallo")
        store.delete(store.snippets.value!!.last().id)
        val again = SnippetStore(file).apply { load() }
        assertEquals(listOf(Snippet(first.id, "Gruß", "Hallo")), again.snippets.value)
    }

    @Test
    fun `survives a broken file`() = runBlocking {
        val file = folder.root.resolve("snippets.json").apply { writeText("[{") }
        assertEquals(emptyList<Snippet>(), SnippetStore(file).apply { load() }.snippets.value)
    }
}
