package com.jakob.esputils.device

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

sealed interface DeviceState {
    data object Disconnected : DeviceState
    data object NeedsPermission : DeviceState
    data object Connecting : DeviceState

    /** Something answers on USB, but not our firmware (or a newer one than this app knows). */
    data object WrongFirmware : DeviceState
    data class Ready(val info: DeviceInfo) : DeviceState
}

/** The conversation with a plugged-in device: handshake, requests with replies, events. */
class DeviceSession(private val transport: DeviceTransport, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow<DeviceState>(DeviceState.Disconnected)
    val state: StateFlow<DeviceState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<DeviceMessage>(extraBufferCapacity = 64)
    val events: SharedFlow<DeviceMessage> = _events.asSharedFlow()

    private val nextId = AtomicInteger(1)
    private val waiting = ConcurrentHashMap<Int, CompletableDeferred<DeviceMessage.Reply>>()

    fun start() {
        scope.launch { transport.lines.collect { line -> Wire.parse(line)?.let(::onMessage) } }
        scope.launch {
            transport.state.collectLatest { link ->
                when (link) {
                    LinkState.ABSENT -> disconnected(DeviceState.Disconnected)
                    LinkState.NEEDS_PERMISSION -> disconnected(DeviceState.NeedsPermission)
                    LinkState.OPENING -> disconnected(DeviceState.Connecting)
                    LinkState.OPEN -> handshake()
                    LinkState.FAILED -> {
                        disconnected(DeviceState.Connecting)
                        // Usually the chip is restarting. Opening again after a moment is enough.
                        // A loop, because a try that fails at once never shows up as a new state here.
                        while (true) {
                            delay(RETRY_MS)
                            transport.rescan(askForPermission = false)
                        }
                    }
                }
            }
        }
        transport.start()
    }

    /** Looks again and asks for USB access if needed. */
    fun rescan() {
        if (state.value == DeviceState.WrongFirmware) scope.launch { handshake() }
        else transport.rescan(askForPermission = true)
    }

    fun checkDevice() = transport.rescan(askForPermission = false)

    private fun disconnected(next: DeviceState) {
        _state.value = next
        waiting.values.forEach { it.cancel() }
        waiting.clear()
    }

    private suspend fun handshake() {
        _state.value = DeviceState.Connecting
        repeat(HANDSHAKE_TRIES) {
            transport.send(Wire.message("hello").toString())
            val answered = withTimeoutOrNull(HANDSHAKE_WAIT_MS) { state.collectUntilAnswered() }
            if (answered != null) return
        }
        _state.value = DeviceState.WrongFirmware
    }

    private suspend fun StateFlow<DeviceState>.collectUntilAnswered() {
        while (value == DeviceState.Connecting) delay(20)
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
    suspend fun request(message: JSONObject): Boolean = coroutineScope {
        if (state.value !is DeviceState.Ready) return@coroutineScope false
        val id = nextId.getAndIncrement()
        val reply = CompletableDeferred<DeviceMessage.Reply>()
        waiting[id] = reply
        try {
            transport.send(message.put("id", id).toString())
            withTimeoutOrNull(REPLY_WAIT_MS) { runCatching { reply.await() }.getOrNull() }?.let { it.error == null } ?: false
        } finally {
            waiting.remove(id)
        }
    }

    private companion object {
        const val HANDSHAKE_TRIES = 6
        const val HANDSHAKE_WAIT_MS = 700L
        const val REPLY_WAIT_MS = 1500L
        const val RETRY_MS = 1200L
    }
}
