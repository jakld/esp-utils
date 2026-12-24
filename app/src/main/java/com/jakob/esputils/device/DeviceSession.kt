package com.jakob.esputils.device

import com.jakob.esputils.feature.nfc.toHex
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
import kotlinx.coroutines.flow.combine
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

    /**
     * It does not prove to be the device this phone knows, so nothing is sent to it. [key] is the one it has instead,
     * null if it has none.
     */
    data class Unverified(val key: String?) : DeviceState

    /** [verified] is false for firmware 2.0, which has no key yet. */
    data class Ready(val info: DeviceInfo, val verified: Boolean) : DeviceState
}

/** The conversation with a connected device: handshake, proof of its identity, requests with replies, events. */
class DeviceSession(private val transport: DeviceTransport, private val keys: DeviceKeys, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow<DeviceState>(DeviceState.Offline(LinkState.SEARCHING))
    val state: StateFlow<DeviceState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<DeviceMessage>(extraBufferCapacity = 64)
    val events: SharedFlow<DeviceMessage> = _events.asSharedFlow()

    private val nextId = AtomicInteger(1)
    private val waiting = ConcurrentHashMap<Int, CompletableDeferred<DeviceMessage.Reply>>()

    /** The last thing the device told about itself. */
    private val greeting = MutableStateFlow<DeviceInfo?>(null)

    /** The connection that is ready. What is sent goes there or nowhere, never to whoever is connected next. */
    @Volatile
    private var accepted = 0

    /** Arrived during the handshake. */
    private val early = mutableListOf<DeviceMessage>()

    fun start() {
        scope.launch { transport.lines.collect { line -> Wire.parse(line)?.let(::onMessage) } }
        scope.launch {
            combine(transport.state, transport.connection, ::Pair).collectLatest { (link, connection) ->
                if (link == LinkState.OPEN) handshake(connection) else disconnected(link)
            }
        }
    }

    fun retry() = if (state.value == DeviceState.WrongFirmware || state.value is DeviceState.Unverified) transport.reconnect() else transport.retry()

    /** The user says that this device is new and theirs. */
    fun trust() {
        val key = (state.value as? DeviceState.Unverified)?.key ?: return
        val info = greeting.value ?: return
        scope.launch { keys.remember(key) }
        ready(info, verified = true)
    }

    private fun disconnected(reason: LinkState) {
        _state.value = DeviceState.Offline(reason)
        greeting.value = null
        early.clear()
        waiting.values.forEach { it.cancel() }
        waiting.clear()
    }

    private suspend fun handshake(connection: Int) {
        disconnected(LinkState.CONNECTING)
        // The first tries may come before the link is encrypted. The device ignores them.
        repeat(HANDSHAKE_TRIES) {
            transport.send(Wire.message("hello").toString(), connection)
            if (withTimeoutOrNull(HANDSHAKE_WAIT_MS) { greeting.first { it != null } } != null) return identify(connection)
        }
        transport.reconnect()
    }

    /** Until this is through, the device gets nothing but a greeting and a random number. */
    private suspend fun identify(connection: Int) {
        val info = greeting.value ?: return
        if (info.protocol != Wire.PROTOCOL) {
            _state.value = DeviceState.WrongFirmware
            return
        }
        val known = keys.known()
        if (DeviceIdentity.CAPABILITY !in info.capabilities) {
            // Fine for old firmware. But a device that had a key does not lose the ability to use it.
            accepted = connection
            if (known?.isEmpty() == true) ready(info, verified = false) else _state.value = DeviceState.Unverified(null)
            return
        }
        val nonce = DeviceIdentity.nonce()
        val reply = exchange(Wire.message("auth") { put("nonce", nonce.toHex()) }, connection, PROOF_WAIT_MS) ?: return transport.reconnect()
        val key = reply.data?.let { DeviceIdentity.verify(it, nonce) }
        accepted = connection
        when {
            key == null || known == null -> _state.value = DeviceState.Unverified(key)
            key in known -> ready(greeting.value ?: info, verified = true)
            known.isEmpty() -> {
                keys.remember(key)
                ready(greeting.value ?: info, verified = true)
            }
            else -> _state.value = DeviceState.Unverified(key)
        }
    }

    private fun ready(info: DeviceInfo, verified: Boolean) {
        _state.value = DeviceState.Ready(info, verified)
        early.forEach(_events::tryEmit)
        early.clear()
    }

    private fun onMessage(message: DeviceMessage) {
        when (message) {
            is DeviceMessage.Info -> {
                greeting.value = message.info
                (state.value as? DeviceState.Ready)?.let { _state.value = it.copy(info = message.info) }
            }
            is DeviceMessage.Reply -> waiting.remove(message.id)?.complete(message)
            else -> if (state.value is DeviceState.Ready) _events.tryEmit(message) else if (early.size < MAX_EARLY) early += message
        }
    }

    /** Without waiting for the reply. For things that are repeated or must be quick. */
    fun post(message: JSONObject) {
        if (state.value is DeviceState.Ready) transport.send(message.toString(), accepted)
    }

    /** True once the device confirmed. */
    suspend fun request(message: JSONObject): Boolean = ask(message)?.let { it.error == null } ?: false

    /** The answer of the device, or null if there was none. */
    suspend fun ask(message: JSONObject, waitMs: Long = REPLY_WAIT_MS): DeviceMessage.Reply? =
        if (state.value is DeviceState.Ready) exchange(message, accepted, waitMs) else null

    private suspend fun exchange(message: JSONObject, connection: Int, waitMs: Long): DeviceMessage.Reply? = coroutineScope {
        val id = nextId.getAndIncrement()
        val reply = CompletableDeferred<DeviceMessage.Reply>()
        waiting[id] = reply
        try {
            transport.send(message.put("id", id).toString(), connection)
            withTimeoutOrNull(waitMs) { runCatching { reply.await() }.getOrNull() }
        } finally {
            waiting.remove(id)
        }
    }

    companion object {
        private const val HANDSHAKE_TRIES = 20
        private const val HANDSHAKE_WAIT_MS = 300L

        /** The device makes its key when it is asked for the first time. */
        private const val PROOF_WAIT_MS = 4_000L
        private const val MAX_EARLY = 64
        const val REPLY_WAIT_MS = 1500L
    }
}
