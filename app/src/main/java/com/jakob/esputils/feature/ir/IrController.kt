package com.jakob.esputils.feature.ir

import com.jakob.esputils.data.AppPreferences
import com.jakob.esputils.device.DeviceMessage
import com.jakob.esputils.device.DeviceSession
import com.jakob.esputils.device.DeviceState
import com.jakob.esputils.device.SendSource
import com.jakob.esputils.device.Wire
import com.jakob.esputils.ir.IrCode
import com.jakob.esputils.ir.toWave
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** What the send button and the button on the device will send. */
data class Selection(val button: String, val source: String, val code: IrCode, val remoteId: String? = null) {
    /** Recognises the signal in what the device reports. */
    val tag: Int get() = tagOf(code)

    companion object {
        fun tagOf(code: IrCode): Int = code.hashCode() and Int.MAX_VALUE
    }
}

/** Keeps the device armed with the current selection and sends it. */
class IrController(
    private val session: DeviceSession,
    private val library: RemoteLibrary,
    private val prefs: AppPreferences,
    private val scope: CoroutineScope,
) {
    private val _selection = MutableStateFlow<Selection?>(null)
    val selection: StateFlow<Selection?> = _selection.asStateFlow()

    private val _sending = MutableStateFlow<SendSource?>(null)

    /** Who is sending right now, as reported by the device. */
    val sending: StateFlow<SendSource?> = _sending.asStateFlow()

    private var keepAlive: Job? = null

    fun start() {
        scope.launch {
            library.remotes.filterNotNull().first()
            // Last choice comes back, so the button on the device works right after plugging in.
            val (remoteId, name) = prefs.selection() ?: return@launch
            val remote = library.find(remoteId) ?: return@launch
            val button = remote.buttons.firstOrNull { it.name == name } ?: return@launch
            _selection.compareAndSet(null, Selection(button.name, remote.name, button.code, remote.id))
        }
        scope.launch {
            combine(session.state, selection) { state, selection -> (state as? DeviceState.Ready)?.info to selection }
                .distinctUntilChanged()
                .collect { (info, selection) -> if (info != null) arm(selection) }
        }
        scope.launch {
            session.events.collect { event ->
                when (event) {
                    is DeviceMessage.SendStarted -> _sending.value = event.source
                    is DeviceMessage.SendEnded -> _sending.value = null
                    else -> Unit
                }
            }
        }
        scope.launch {
            // Unplugged, or started again: whatever it was sending is over.
            session.state.collect { _sending.value = null }
        }
        scope.launch {
            // What was deleted must not stay armed, what was renamed shows its new name.
            library.remotes.filterNotNull().collect { remotes ->
                val current = _selection.value ?: return@collect
                val id = current.remoteId ?: return@collect
                val remote = remotes.firstOrNull { it.id == id }
                val button = remote?.buttons?.firstOrNull { it.name == current.button }
                val updated = button?.let { Selection(it.name, remote.name, it.code, id) }
                if (updated != current) select(updated)
            }
        }
    }

    private fun arm(selection: Selection?) {
        session.post(if (selection == null) Wire.message("ir.disarm") else Wire.message("ir.arm") { put("sig", wave(selection)).put("name", selection.button).put("from", Wire.label(selection.source)) })
    }

    private fun wave(selection: Selection) = Wire.wave(selection.code.toWave(), selection.tag)

    /** The new selection reaches the device through the collector in [start]. */
    fun select(selection: Selection?) {
        _selection.value = selection
        val id = selection?.remoteId ?: return
        scope.launch { prefs.saveSelection(id, selection.button) }
    }

    /** Sends [selection] and repeats until [release]. */
    fun press(selection: Selection? = _selection.value) {
        if (selection == null) return
        if (selection != _selection.value) select(selection)
        // Carries the signal itself, so it does not matter whether the device is armed yet.
        session.post(Wire.message("ir.hold") { put("sig", wave(selection)) })
        keepAlive?.cancel()
        keepAlive = scope.launch {
            repeat(KEEP_ALIVES) {
                delay(KEEP_ALIVE_MS)
                session.post(Wire.message("ir.keep"))
            }
        }
    }

    fun release() {
        keepAlive?.cancel()
        keepAlive = null
        session.post(Wire.message("ir.release"))
    }

    /** One short press, for accessibility services. */
    fun tap(selection: Selection? = _selection.value) {
        press(selection)
        release()
    }

    /** Waits for one signal from a receiver on [pin], or from the built-in one. Null if none came or the device refused. */
    suspend fun learn(pin: Int?, timeoutMs: Int): List<Int>? = coroutineScope {
        // Listen first, the answer may come right after the request.
        val event = async(start = CoroutineStart.UNDISPATCHED) {
            merge(
                session.events.filter { it is DeviceMessage.Learned || it is DeviceMessage.LearnTimeout },
                session.state.filter { it !is DeviceState.Ready }.map { DeviceMessage.LearnTimeout },
            ).first()
        }
        if (!session.request(Wire.message("ir.learn") {
                if (pin != null) put("pin", pin)
                put("timeout", timeoutMs)
            })) {
            event.cancel()
            return@coroutineScope null
        }
        // The device ends on its own; the extra time is for a lost connection.
        (withTimeoutOrNull(timeoutMs + 2_000L) { event.await() } as? DeviceMessage.Learned)?.timings
            .also { event.cancel() }
    }

    fun stopLearning() = session.post(Wire.message("ir.learn") { put("on", false) })

    private companion object {
        const val KEEP_ALIVE_MS = 200L

        /** The device sends for 15 seconds at most. */
        const val KEEP_ALIVES = 80
    }
}
