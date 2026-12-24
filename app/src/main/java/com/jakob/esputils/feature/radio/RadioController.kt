package com.jakob.esputils.feature.radio

import com.jakob.esputils.data.AppPreferences
import com.jakob.esputils.device.DeviceMessage
import com.jakob.esputils.device.DeviceSession
import com.jakob.esputils.device.DeviceState
import com.jakob.esputils.device.SendSource
import com.jakob.esputils.device.Wire
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Recording a remote. It is pressed twice: only a code that comes the same way again can be sent later. */
sealed interface Recording {
    data object Off : Recording
    data class Listening(val hz: Int) : Recording

    /** Heard once. The same button again, please. */
    data class Once(val hz: Int, val signal: RadioSignal) : Recording
    data class Done(val signal: RadioSignal) : Recording

    /** Different every time, like car keys and most garage doors. Cannot be copied, and should not be. */
    data object Rolling : Recording
    data object Nothing : Recording
}

/** Levels across a band, in dBm. */
data class RadioSpectrum(val from: Int, val to: Int, val dbm: List<Int>)

/** Radio remotes below 1 GHz. */
class RadioController(
    private val session: DeviceSession,
    private val library: RadioLibrary,
    private val prefs: AppPreferences,
    private val scope: CoroutineScope,
) {
    private val _selection = MutableStateFlow<RadioKey?>(null)
    val selection: StateFlow<RadioKey?> = _selection.asStateFlow()

    private val _sending = MutableStateFlow<SendSource?>(null)
    val sending: StateFlow<SendSource?> = _sending.asStateFlow()

    private val _recording = MutableStateFlow<Recording>(Recording.Off)
    val recording: StateFlow<Recording> = _recording.asStateFlow()

    private val _level = MutableStateFlow<Int?>(null)

    /** What the receiver hears right now, in dBm. */
    val level: StateFlow<Int?> = _level.asStateFlow()

    private val _spectrum = MutableStateFlow<RadioSpectrum?>(null)
    val spectrum: StateFlow<RadioSpectrum?> = _spectrum.asStateFlow()

    /** 0 lowest .. 2 highest transmission power. */
    private val _power = MutableStateFlow(1)
    val power: StateFlow<Int> = _power.asStateFlow()

    private val _refused = MutableSharedFlow<String>(extraBufferCapacity = 1)

    /** Codes of signals the device would not send. */
    val refused: SharedFlow<String> = _refused.asSharedFlow()

    private var keepAlive: Job? = null
    private var listenJob: Job? = null

    fun start() {
        scope.launch {
            val id = prefs.radioSelection()
            _selection.compareAndSet(null, library.keys.filterNotNull().first().firstOrNull { it.id == id })
        }
        scope.launch {
            // What was deleted or renamed must not stay selected the old way.
            library.keys.filterNotNull().collect { keys ->
                val current = _selection.value ?: return@collect
                if (current.id.isNotEmpty()) _selection.value = keys.firstOrNull { it.id == current.id }
            }
        }
        scope.launch {
            session.state.collect { state ->
                _sending.value = null
                if (state is DeviceState.Ready) _power.value = state.info.radioPower
                else {
                    keepAlive?.cancel()
                    endListening()
                    _spectrum.value = null
                }
            }
        }
        scope.launch { session.events.collect { if (it is DeviceMessage.Module) onMessage(it.type, it.data) } }
    }

    private fun onMessage(type: String, data: JSONObject) {
        when (type) {
            "sub.sent" -> _sending.value = when {
                data.optString("phase") != "start" -> null
                data.optString("src") == "button" -> SendSource.BUTTON
                else -> SendSource.APP
            }
            // Comes after the last measurement, also if the device ended on its own.
            "sub.idle" -> _spectrum.value = null
            "sub.level" -> _level.value = data.optInt("rssi")
            "sub.signal" -> onSignal(data)
            "sub.spectrum" -> data.optJSONArray("rssi")?.let { levels ->
                _spectrum.value = RadioSpectrum(data.optInt("from"), data.optInt("to"), List(levels.length()) { levels.optInt(it, -120) })
            }
        }
    }

    // Sending

    fun select(key: RadioKey?) {
        _selection.value = key
        if (key != null && key.id.isNotEmpty()) scope.launch { prefs.saveRadioSelection(key.id) }
    }

    /** Sends and repeats until [release]. */
    fun press(key: RadioKey? = _selection.value) {
        if (key == null) return
        if (key != _selection.value) select(key)
        keepAlive?.cancel()
        keepAlive = scope.launch {
            val reply = session.ask(Wire.message("sub.hold") { put("sig", key.signal.toJson().put("tag", key.signal.tag)) })
            reply?.error?.let { _refused.tryEmit(it) }
            if (reply?.error == null) repeat(KEEP_ALIVES) {
                delay(KEEP_ALIVE_MS)
                session.post(Wire.message("sub.keep"))
            }
        }
    }

    fun release() {
        keepAlive?.cancel()
        keepAlive = null
        session.post(Wire.message("sub.release"))
    }

    fun tap(key: RadioKey? = _selection.value) {
        if (key == null) return
        if (key != _selection.value) select(key)
        scope.launch {
            session.ask(Wire.message("sub.send") { put("sig", key.signal.toJson().put("tag", key.signal.tag)) })?.error?.let { _refused.tryEmit(it) }
        }
    }

    fun setPower(level: Int) {
        _power.value = level
        session.post(Wire.message("sub.set") { put("power", level) })
    }

    // Listening

    fun listen(hz: Int) {
        listenJob?.cancel()
        _recording.value = Recording.Listening(hz)
        listenJob = scope.launch {
            if (!session.request(Wire.message("sub.listen") { put("hz", hz).put("timeout", LISTEN_MS) })) return@launch finish(Recording.Nothing)
            delay(LISTEN_MS.toLong())
            finish(Recording.Nothing)
        }
    }

    private fun onSignal(data: JSONObject) {
        val now = _recording.value
        if (now !is Recording.Listening && now !is Recording.Once) return
        if (data.optBoolean("rolling")) return finish(Recording.Rolling)
        val signal = runCatching { RadioSignal.of(data) }.getOrNull() ?: return
        if (now is Recording.Listening) _recording.value = Recording.Once(now.hz, signal)
        else if (now is Recording.Once) when {
            now.signal.matches(signal) -> finish(Recording.Done(now.signal))
            // Another length is another remote, or half a frame. The same length with other bits changes with every press.
            now.signal.raw.size == signal.raw.size && signal.raw.size >= ROLLING_ENTRIES -> finish(Recording.Rolling)
            else -> _recording.value = Recording.Once(now.hz, signal)
        }
    }

    private fun finish(result: Recording) {
        _recording.value = result
        _level.value = null
        session.post(Wire.message("sub.listen") { put("on", false) })
        listenJob?.cancel()
        listenJob = null
    }

    /** Nobody is looking or the device is gone. What was recorded is still there to be saved. */
    fun endListening() {
        if (_recording.value is Recording.Listening || _recording.value is Recording.Once) finish(Recording.Off)
    }

    fun stopListening() {
        if (_recording.value != Recording.Off) finish(Recording.Off)
    }

    // Spectrum

    fun scan(from: Int, to: Int) {
        _spectrum.value = null
        session.post(Wire.message("sub.scan") { put("from", from).put("to", to) })
    }

    fun stopScan() {
        session.post(Wire.message("sub.scan") { put("on", false) })
        _spectrum.value = null
    }

    private companion object {
        const val KEEP_ALIVE_MS = 200L

        /** The device sends for four seconds at most. */
        const val KEEP_ALIVES = 25
        const val LISTEN_MS = 45_000
        const val ROLLING_ENTRIES = 100
    }
}
