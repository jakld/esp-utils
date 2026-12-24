package com.jakob.esputils.data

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

/** A short list the user keeps, in one JSON file. */
class ListStore<T>(
    private val file: File,
    private val encode: (T) -> JSONObject,
    private val decode: (JSONObject) -> T,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val _items = MutableStateFlow<List<T>?>(null)

    /** Null until loaded. */
    val items: StateFlow<List<T>?> = _items.asStateFlow()

    private val _failures = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Something could not be stored, usually because the phone is full. */
    val failures: SharedFlow<Unit> = _failures.asSharedFlow()

    private val lock = Mutex()

    suspend fun load() = lock.withLock { _items.value = withContext(io) { read() } }

    /** One at a time, and always to the end, even if the screen that asked for it is gone. False if it could not be stored. */
    suspend fun change(edit: (List<T>) -> List<T>): Boolean = withContext(NonCancellable) {
        lock.withLock {
            val edited = edit(_items.value ?: withContext(io) { read() })
            try {
                withContext(io) { write(edited) }
                _items.value = edited
                true
            } catch (_: IOException) {
                _failures.tryEmit(Unit)
                false
            }
        }
    }

    private fun write(items: List<T>) {
        val temp = File(file.path + ".tmp")
        temp.writeText(JSONArray(items.map(encode)).toString())
        if (!temp.renameTo(file)) throw IOException("cannot write ${file.name}")
    }

    private fun read(): List<T> = try {
        val json = JSONArray(file.readText())
        List(json.length()) { decode(json.getJSONObject(it)) }
    } catch (_: IOException) {
        emptyList()
    } catch (_: JSONException) {
        emptyList()
    }
}
