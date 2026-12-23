package com.jakob.esputils.device

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

sealed interface DeviceState {
    /** Not connected, for the [reason] given. */
    data class Offline(val reason: LinkState) : DeviceState

    /** The device speaks another version of the protocol than this app. */
    data object WrongFirmware : DeviceState
    data class Ready(val info: DeviceInfo) : DeviceState
}

/** The conversation with a connected device: handshake, requests with replies, events. */
class DeviceSession(private val transport: DeviceTransport, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow<DeviceState>(DeviceState.Offline(LinkState.SEARCHING))
    val state: StateFlow<DeviceState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<DeviceMessage>(extraBufferCapacity = 64)
    val events: SharedFlow<DeviceMessage> = _events.asSharedFlow()

    private val nextId = AtomicInteger(1)
    private val waiting = ConcurrentHashMap<Int, CompletableDeferred<DeviceMessage.Reply>>()

    fun start() {
        scope.launch { transport.lines.collect { line -> Wire.parse(line)?.let(::onMessage) } }
        scope.launch {
            transport.state.collectLatest { link ->
                if (link == LinkState.OPEN) handshake() else disconnected(link)
            }
        }
        transport.start()
    }

    fun setVisible(visible: Boolean) = transport.setVisible(visible)

    fun retry() = if (state.value == DeviceState.WrongFirmware) transport.reconnect() else transport.retry()

    private fun disconnected(reason: LinkState) {
        _state.value = DeviceState.Offline(reason)
        waiting.values.forEach { it.cancel() }
        waiting.clear()
    }

    private suspend fun handshake() {
        disconnected(LinkState.CONNECTING)
        // The first tries may come before the link is encrypted. The device ignores them.
        repeat(HANDSHAKE_TRIES) {
            transport.send(Wire.message("hello").toString())
            val answered = withTimeoutOrNull(HANDSHAKE_WAIT_MS) { state.first { it !is DeviceState.Offline } }
            if (answered != null) return
        }
        transport.reconnect()
    }

    private fun onMessage(message: DeviceMessage) {
        when (message) {
            is DeviceMessage.Info ->
                _state.value = if (message.info.protocol == Wire.PROTOCOL) DeviceState.Ready(message.info) else DeviceState.WrongFirmware
            is DeviceMessage.Reply -> waiting.remove(message.id)?.complete(message)
            else -> _events.tryEmit(message)
        }
    }

    /** Without waiting for the reply. For things that are repeated or must be quick. */
    fun post(message: JSONObject) {
        if (state.value is DeviceState.Ready) transport.send(message.toString())
    }

    /** True once the device confirmed. */
    suspend fun request(message: JSONObject): Boolean = ask(message)?.let { it.error == null } ?: false

    /** The answer of the device, or null if there was none. */
    suspend fun ask(message: JSONObject): DeviceMessage.Reply? = coroutineScope {
        if (state.value !is DeviceState.Ready) return@coroutineScope null
        val id = nextId.getAndIncrement()
        val reply = CompletableDeferred<DeviceMessage.Reply>()
        waiting[id] = reply
        try {
            transport.send(message.put("id", id).toString())
            withTimeoutOrNull(REPLY_WAIT_MS) { runCatching { reply.await() }.getOrNull() }
        } finally {
            waiting.remove(id)
        }
    }

    private companion object {
        const val HANDSHAKE_TRIES = 20
        const val HANDSHAKE_WAIT_MS = 300L
        const val REPLY_WAIT_MS = 1500L
    }
}
