package com.jakob.esputils.feature.files

import android.util.Base64
import com.jakob.esputils.device.DeviceMessage
import com.jakob.esputils.device.DeviceSession
import com.jakob.esputils.device.DeviceState
import com.jakob.esputils.device.Wire
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** [size] is null for a folder. */
data class CardEntry(val name: String, val size: Long?)

/** In megabytes. */
data class CardSpace(val used: Int, val total: Int)

sealed interface CardState {
    data object Loading : CardState

    /** The device refused, e.g. because there is no card. */
    data class Failed(val code: String) : CardState
    data class Open(val path: String, val entries: List<CardEntry>) : CardState
}

/** A file on its way, [done] 0..1. */
data class Transfer(val name: String, val upload: Boolean, val done: Float)

/** The memory card. Everything can be read, but only the folder [HOME] is ever changed. */
class FilesController(private val session: DeviceSession, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow<CardState>(CardState.Loading)
    val state: StateFlow<CardState> = _state.asStateFlow()

    private val _space = MutableStateFlow<CardSpace?>(null)
    val space: StateFlow<CardSpace?> = _space.asStateFlow()

    private val _transfer = MutableStateFlow<Transfer?>(null)
    val transfer: StateFlow<Transfer?> = _transfer.asStateFlow()

    private val _problem = MutableStateFlow<String?>(null)

    /** Why the last transfer or deletion did not work. */
    val problem: StateFlow<String?> = _problem.asStateFlow()

    private var opening: Job? = null
    private var moving: Job? = null

    fun start() {
        scope.launch {
            session.state.collect {
                if (it is DeviceState.Ready) return@collect
                _state.value = CardState.Loading
                _space.value = null
            }
        }
    }

    fun open(path: String) {
        opening?.cancel()
        _state.value = CardState.Loading
        opening = scope.launch {
            _state.value = list(path)
            if (_space.value == null) ask("fs.info")?.data?.let { _space.value = CardSpace(it.optInt("used"), it.optInt("total")) }
        }
    }

    private suspend fun list(path: String): CardState {
        val entries = mutableListOf<CardEntry>()
        var from = 0
        while (true) {
            val reply = ask("fs.list") { put("path", path).put("from", from) }
            val data = reply?.data ?: return CardState.Failed(reply?.error ?: "offline")
            val items = data.optJSONArray("items") ?: return CardState.Failed("offline")
            for (i in 0 until items.length()) items.optJSONObject(i)?.let { entries += CardEntry(it.optString("n"), if (it.optBoolean("d")) null else it.optLong("s")) }
            from = data.optInt("next", 0)
            if (from == 0 || items.length() == 0 || entries.size >= MAX_ENTRIES) break
        }
        return CardState.Open(path, entries.filter { !it.name.startsWith(".") }.distinctBy { it.name }.sortedWith(compareBy({ it.size != null }, { it.name.lowercase() })))
    }

    /** Copies a file from the card. [output] is opened once the first piece is here, and closed. */
    fun fetch(path: String, output: () -> OutputStream?, onDone: () -> Unit = {}) = move(path.substringAfterLast('/'), upload = false) { progress ->
        var stream: OutputStream? = null
        try {
            var at = 0L
            while (true) {
                val reply = ask("fs.get") { put("path", path).put("off", at) }
                val data = reply?.data ?: throw Refused(reply?.error ?: "offline")
                val piece = Base64.decode(data.optString("data"), Base64.DEFAULT)
                val size = data.optLong("size")
                withContext(Dispatchers.IO) {
                    if (stream == null) stream = output() ?: throw IOException("cannot write")
                    stream?.write(piece)
                }
                at += piece.size
                progress(if (size == 0L) 1f else at.toFloat() / size)
                if (at >= size || piece.isEmpty()) break
            }
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { runCatching { stream?.close() } }
        }
        onDone()
    }

    /** Copies a file into the app's own folder on the card. */
    fun store(name: String, size: Long, input: () -> InputStream?) = move(name, upload = true) { progress ->
        val path = "$HOME/${cleanName(name)}"
        var at = 0L
        var complete = false
        try {
            withContext(Dispatchers.IO) { input() ?: throw IOException("cannot read") }.use { stream ->
                val buffer = ByteArray(PUT_BYTES)
                while (true) {
                    val n = withContext(Dispatchers.IO) { fill(stream, buffer) }
                    if (n == 0 && at > 0) break
                    val reply = ask("fs.put") { put("path", path).put("off", at).put("data", Base64.encodeToString(buffer, 0, n, Base64.NO_WRAP)) }
                    if (reply == null || reply.error != null) throw Refused(reply?.error ?: "offline")
                    at += n
                    progress(if (size <= 0) 0.5f else (at.toFloat() / size).coerceAtMost(1f))
                    if (n < buffer.size) break
                }
            }
            complete = true
        } finally {
            // Half a file is of no use, and it would be in the way of the next try.
            if (!complete && at > 0) withContext(NonCancellable) {
                ask("fs.del") { put("path", path) }
                if (_state.value is CardState.Open) open(HOME)
            }
        }
        _space.value = null
        open(HOME)
    }

    private fun fill(stream: InputStream, buffer: ByteArray): Int {
        var size = 0
        while (size < buffer.size) {
            val n = stream.read(buffer, size, buffer.size - size)
            if (n < 0) break
            size += n
        }
        return size
    }

    private class Refused(val code: String) : Exception()

    private fun move(name: String, upload: Boolean, work: suspend ((Float) -> Unit) -> Unit) {
        if (_transfer.value != null) return
        _problem.value = null
        _transfer.value = Transfer(name, upload, 0f)
        moving = scope.launch {
            try {
                work { done -> _transfer.value = Transfer(name, upload, done) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Refused) {
                _problem.value = e.code
            } catch (_: Exception) {  // Whatever another app's storage throws
                _problem.value = "phone"
            } finally {
                _transfer.value = null
            }
        }
    }

    fun cancel() {
        moving?.cancel()
    }

    fun delete(path: String) {
        scope.launch {
            val reply = ask("fs.del") { put("path", path) }
            _problem.value = if (reply == null) "offline" else reply.error
            _space.value = null
            (_state.value as? CardState.Open)?.let { open(it.path) }
        }
    }

    fun forgetProblem() {
        _problem.value = null
    }

    private suspend fun ask(type: String, build: org.json.JSONObject.() -> Unit = {}): DeviceMessage.Reply? = session.ask(Wire.message(type, build), CARD_WAIT_MS)

    companion object {
        const val HOME = "/EspUtils"
        private const val CARD_WAIT_MS = 6_000L
        private const val PUT_BYTES = 3_000
        private const val MAX_ENTRIES = 1_000

        /** Names that every card can hold. */
        fun cleanName(name: String): String = name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").replace("..", "_").trim().ifEmpty { "file" }.let { clean ->
            val extension = clean.substringAfterLast('.', "").take(8)
            if (clean.length <= 60) clean else clean.take(50) + if (extension.isEmpty()) "" else ".$extension"
        }
    }
}
