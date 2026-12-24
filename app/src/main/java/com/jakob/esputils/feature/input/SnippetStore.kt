package com.jakob.esputils.feature.input

import com.jakob.esputils.data.ListStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class Snippet(val id: String, val name: String, val text: String)

/** Texts to type with one tap. They never leave the phone: [file] belongs in a folder that is not backed up. */
class SnippetStore(file: File, io: CoroutineDispatcher = Dispatchers.IO) {
    private val store = ListStore(
        file,
        encode = { JSONObject().put("id", it.id).put("name", it.name).put("text", it.text) },
        decode = { Snippet(it.getString("id"), it.optString("name"), it.getString("text")) },
        io,
    )

    /** Null until loaded. */
    val snippets = store.items
    val failures = store.failures

    suspend fun load() = store.load()

    suspend fun save(id: String?, name: String, text: String) = store.change { all ->
        val snippet = Snippet(id ?: UUID.randomUUID().toString(), name.trim().take(MAX_NAME), text.take(MAX_TEXT))
        if (all.any { it.id == id }) all.map { if (it.id == id) snippet else it } else all + snippet
    }

    suspend fun delete(id: String) = store.change { all -> all.filter { it.id != id } }

    companion object {
        const val MAX_NAME = 40
        const val MAX_TEXT = 4000
    }
}
