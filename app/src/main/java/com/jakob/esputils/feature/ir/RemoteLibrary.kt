package com.jakob.esputils.feature.ir

import com.jakob.esputils.ir.IrButton
import com.jakob.esputils.ir.IrFile
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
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

    suspend fun load() = lock.withLock {
        _remotes.value = withContext(io) {
            folder.listFiles { file -> file.extension == "ir" }.orEmpty()
                .sortedByDescending { it.lastModified() }
                .mapNotNull { file -> runCatching { read(file) }.getOrNull() }
        }
    }

    suspend fun add(name: String, category: RemoteCategory, buttons: List<IrButton>): Remote =
        Remote(UUID.randomUUID().toString(), name.trim().ifEmpty { "?" }.take(MAX_NAME), category, unique(buttons)).also { save(it) }

    suspend fun save(remote: Remote) = lock.withLock {
        withContext(io) {
            folder.mkdirs()
            val target = folder.resolve("${remote.id}.ir")
            val temp = folder.resolve("${remote.id}.tmp")
            temp.writeText(text(remote))
            check(temp.renameTo(target)) { "cannot write ${target.name}" }
        }
        val old = _remotes.value.orEmpty()
        _remotes.value = if (old.any { it.id == remote.id }) old.map { if (it.id == remote.id) remote else it } else listOf(remote) + old
    }

    suspend fun delete(id: String) = lock.withLock {
        withContext(io) { folder.resolve("$id.ir").delete() }
        _remotes.value = _remotes.value.orEmpty().filter { it.id != id }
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
                val name = generateSequence(1) { it + 1 }.map { if (it == 1) button.name else "${button.name} $it" }.first { it !in used }
                used += name
                button.copy(name = name)
            }
        }
    }
}
