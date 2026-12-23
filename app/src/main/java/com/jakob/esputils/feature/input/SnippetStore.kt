package com.jakob.esputils.feature.input

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID

data class Snippet(val id: String, val name: String, val text: String)

/** Texts to type with one tap. They never leave the phone: [file] belongs in a folder that is not backed up. */
class SnippetStore(private val file: File, private val io: CoroutineDispatcher = Dispatchers.IO) {
    private val _snippets = MutableStateFlow<List<Snippet>?>(null)

    /** Null until loaded. */
    val snippets: StateFlow<List<Snippet>?> = _snippets.asStateFlow()

    private val _failures = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val failures: SharedFlow<Unit> = _failures.asSharedFlow()

    private val lock = Mutex()

    suspend fun load() = lock.withLock { _snippets.value = withContext(io) { read() } }

    suspend fun save(id: String?, name: String, text: String) = change { all ->
        val snippet = Snippet(id ?: UUID.randomUUID().toString(), name.trim().take(MAX_NAME), text.take(MAX_TEXT))
        if (all.any { it.id == id }) all.map { if (it.id == id) snippet else it } else all + snippet
    }

    suspend fun delete(id: String) = change { all -> all.filter { it.id != id } }

    private suspend fun change(edit: (List<Snippet>) -> List<Snippet>) = withContext(NonCancellable) {
        lock.withLock {
            val edited = edit(_snippets.value ?: withContext(io) { read() })
            try {
                withContext(io) { write(edited) }
                _snippets.value = edited
            } catch (_: IOException) {
                _failures.tryEmit(Unit)
            }
        }
    }

    private fun write(snippets: List<Snippet>) {
        val json = JSONArray(snippets.map { JSONObject().put("id", it.id).put("name", it.name).put("text", it.text) })
        val temp = File(file.path + ".tmp")
        temp.writeText(json.toString())
        if (!temp.renameTo(file)) throw IOException("cannot write ${file.name}")
    }

    private fun read(): List<Snippet> = try {
        val json = JSONArray(file.readText())
        List(json.length()) { i -> json.getJSONObject(i).let { Snippet(it.getString("id"), it.optString("name"), it.getString("text")) } }
    } catch (_: IOException) {
        emptyList()
    } catch (_: JSONException) {
        emptyList()
    }

    companion object {
        const val MAX_NAME = 40
        const val MAX_TEXT = 4000
    }
}
