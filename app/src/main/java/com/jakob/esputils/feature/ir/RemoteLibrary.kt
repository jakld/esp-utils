package com.jakob.esputils.feature.ir

import com.jakob.esputils.ir.IrButton
import com.jakob.esputils.ir.IrFile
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
import java.io.File
import java.io.IOException
import java.util.UUID

enum class RemoteCategory(val id: String) {
    TV("tv"), AUDIO("audio"), PROJECTOR("projector"), LIGHT("light"), OTHER("other");

    companion object {
        fun of(id: String?) = entries.firstOrNull { it.id == id } ?: OTHER
    }
}

data class Remote(
    val id: String,
    val name: String,
    val category: RemoteCategory,
    val buttons: List<IrButton>,
)

/** The user's remotes, one `.ir` file each, so they can be shared and read by other tools. */
class RemoteLibrary(private val folder: File, private val io: CoroutineDispatcher = Dispatchers.IO) {
    private val _remotes = MutableStateFlow<List<Remote>?>(null)

    /** Null until loaded. Newest first. */
    val remotes: StateFlow<List<Remote>?> = _remotes.asStateFlow()
    private val lock = Mutex()

    private val _failures = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Something could not be stored, usually because the phone is full. */
    val failures: SharedFlow<Unit> = _failures.asSharedFlow()

    suspend fun load() = lock.withLock {
        _remotes.value = withContext(io) {
            folder.listFiles { file -> file.extension == "ir" }.orEmpty()
                .sortedByDescending { it.lastModified() }
                .mapNotNull { file -> runCatching { read(file) }.getOrNull() }
        }
    }

    /** Null if it could not be stored, see [failures]. */
    suspend fun add(name: String, category: RemoteCategory, buttons: List<IrButton>): Remote? = change {
        val remote = Remote(UUID.randomUUID().toString(), name.trim().ifEmpty { "?" }.take(MAX_NAME), category, unique(buttons))
        write(remote)
        _remotes.value = listOf(remote) + _remotes.value.orEmpty()
        remote
    }

    /** Changes the current version of a remote, so quick changes in a row do not undo each other. */
    suspend fun update(id: String, transform: (Remote) -> Remote): Remote? = change {
        val old = find(id) ?: return@change null
        val new = transform(old).let { it.copy(id = id, name = it.name.trim().ifEmpty { "?" }.take(MAX_NAME), buttons = unique(it.buttons)) }
        write(new)
        _remotes.value = _remotes.value.orEmpty().map { if (it.id == id) new else it }
        new
    }

    suspend fun delete(id: String) {
        change {
            withContext(io) {
                val file = folder.resolve("$id.ir")
                if (!file.delete() && file.exists()) throw IOException("cannot delete ${file.name}")
            }
            _remotes.value = _remotes.value.orEmpty().filter { it.id != id }
        }
    }

    /** One at a time, and always to the end, even if the screen that asked for it is gone. */
    private suspend fun <T> change(block: suspend () -> T): T? = withContext(NonCancellable) {
        lock.withLock {
            try {
                block()
            } catch (_: IOException) {
                _failures.tryEmit(Unit)
                null
            }
        }
    }

    private suspend fun write(remote: Remote) = withContext(io) {
        folder.mkdirs()
        val target = folder.resolve("${remote.id}.ir")
        val temp = folder.resolve("${remote.id}.tmp")
        temp.writeText(text(remote))
        if (!temp.renameTo(target)) throw IOException("cannot write ${target.name}")
    }

    fun find(id: String): Remote? = _remotes.value?.firstOrNull { it.id == id }

    fun text(remote: Remote): String =
        IrFile.write(remote.buttons, listOf("$NAME${remote.name}", "$CATEGORY${remote.category.id}"))

    private fun read(file: File): Remote {
        val text = file.readText()
        fun field(key: String) = text.lineSequence().take(8).firstOrNull { it.startsWith("# $key") }?.removePrefix("# $key")?.trim()
        return Remote(file.nameWithoutExtension, field(NAME) ?: "?", RemoteCategory.of(field(CATEGORY)), IrFile.parse(text).buttons)
    }

    companion object {
        const val MAX_NAME = 40
        private const val NAME = "name="
        private const val CATEGORY = "category="

        /** Buttons are addressed by name, so names must differ. */
        fun unique(buttons: List<IrButton>): List<IrButton> {
            val used = mutableSetOf<String>()
            return buttons.map { button ->
                val name = generateSequence(1) { it + 1 }.map { n ->
                    val suffix = if (n == 1) "" else " $n"
                    button.name.take(MAX_NAME - suffix.length) + suffix
                }.first { it !in used }
                used += name
                button.copy(name = name)
            }
        }
    }
}
