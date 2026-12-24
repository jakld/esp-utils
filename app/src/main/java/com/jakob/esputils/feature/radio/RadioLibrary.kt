package com.jakob.esputils.feature.radio

import com.jakob.esputils.data.ListStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import java.io.File
import java.util.UUID

data class RadioKey(val id: String, val name: String, val signal: RadioSignal)

/** The radio buttons the user has saved. */
class RadioLibrary(file: File, io: CoroutineDispatcher = Dispatchers.IO) {
    private val store = ListStore(
        file,
        encode = { it.signal.toJson().put("id", it.id).put("name", it.name) },
        decode = { RadioKey(it.getString("id"), it.getString("name"), RadioSignal.of(it)) },
        io,
    )

    /** Null until loaded. Newest first. */
    val keys = store.items
    val failures = store.failures

    suspend fun load() = store.load()

    /** Null if it could not be stored. */
    suspend fun add(name: String, signal: RadioSignal): RadioKey? {
        val key = RadioKey(UUID.randomUUID().toString(), clean(name), signal)
        return key.takeIf { store.change { listOf(key) + it } }
    }

    suspend fun rename(id: String, name: String) = store.change { all -> all.map { if (it.id == id) it.copy(name = clean(name)) else it } }

    suspend fun delete(id: String) = store.change { all -> all.filter { it.id != id } }

    private fun clean(name: String) = name.trim().ifEmpty { "?" }.take(MAX_NAME)

    companion object {
        const val MAX_NAME = 40
    }
}
