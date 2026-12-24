package com.jakob.esputils.feature.sound

import com.jakob.esputils.device.DeviceMessage
import com.jakob.esputils.device.DeviceSession
import com.jakob.esputils.device.DeviceState
import com.jakob.esputils.device.Wire
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/** [db] below full scale, [bands] 0..1 from low to high. */
data class MicLevel(val db: Float, val bands: List<Float>)

enum class MicMode { OFF, LISTEN, RECORD }

/** Loudspeaker and microphone. The device itself shows on its display and ring when it listens. */
class SoundController(private val session: DeviceSession, private val scope: CoroutineScope) {
    private val _mic = MutableStateFlow(MicMode.OFF)
    val mic: StateFlow<MicMode> = _mic.asStateFlow()

    private val _level = MutableStateFlow<MicLevel?>(null)
    val level: StateFlow<MicLevel?> = _level.asStateFlow()

    private val _playing = MutableStateFlow(false)
    val playing: StateFlow<Boolean> = _playing.asStateFlow()

    /** 0..100 */
    val volume = MutableStateFlow(50)

    private val _recorded = MutableStateFlow<String?>(null)

    /** The last recording on the card. */
    val recorded: StateFlow<String?> = _recorded.asStateFlow()

    private val _failed = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val failed: SharedFlow<String> = _failed.asSharedFlow()

    /** What the device does, which may be behind [mic]: it still closes the file after a recording. */
    private val running = MutableStateFlow(false)
    private var starting: Job? = null

    fun start() {
        scope.launch {
            session.state.collect {
                if (it is DeviceState.Ready) return@collect
                starting?.cancel()
                running.value = false
                _mic.value = MicMode.OFF
                _level.value = null
                _playing.value = false
            }
        }
        scope.launch { session.events.collect { if (it is DeviceMessage.Module) onMessage(it.type, it.data) } }
    }

    private fun onMessage(type: String, data: JSONObject) {
        when (type) {
            "mic.level" -> data.optJSONArray("bands")?.let { bands ->
                if (_mic.value != MicMode.OFF) _level.value = MicLevel(data.optDouble("db", -90.0).toFloat(), List(bands.length()) { bands.optInt(it) / 255f })
            }
            "mic.idle" -> {
                running.value = false
                _mic.value = MicMode.OFF
                _level.value = null
                if (data.optBoolean("error")) _failed.tryEmit("write_failed") else data.optString("file").takeIf { it.isNotEmpty() }?.let { _recorded.value = it }
            }
            "sound.idle" -> {
                _playing.value = false
                if (data.optBoolean("error")) _failed.tryEmit("not_playable")
            }
        }
    }

    fun listen(record: Boolean) {
        starting?.cancel()
        starting = scope.launch {
            if (running.value) {
                off()
                withTimeoutOrNull(MIC_WAIT_MS) { running.first { !it } }
            }
            _mic.value = if (record) MicMode.RECORD else MicMode.LISTEN
            running.value = true
            val reply = session.ask(Wire.message("mic.listen") { put("rec", record) }, MIC_WAIT_MS)
            if (reply != null && reply.error == null) return@launch
            // Whatever went wrong: what the app shows as off has to be off.
            off()
            running.value = false
            _mic.value = MicMode.OFF
            _failed.tryEmit(reply?.error ?: "offline")
        }
    }

    /** Always tells the device, no matter what the app believes. */
    fun stopListening() {
        starting?.cancel()
        off()
        _mic.value = MicMode.OFF
        _level.value = null
    }

    private fun off() = session.post(Wire.message("mic.listen") { put("on", false) })

    fun find() = play(Wire.message("sound.find"))
    fun play(path: String) = play(Wire.message("sound.play") { put("path", path) })

    /** Pairs of Hz and ms, 0 Hz is a pause. */
    fun tones(tones: List<Pair<Int, Int>>) = play(Wire.message("sound.tone") { put("tones", JSONArray(tones.map { JSONArray(listOf(it.first, it.second)) })) })

    private fun play(message: JSONObject) {
        _playing.value = true
        order(message.put("vol", volume.value)) { _playing.value = false }
    }

    fun stop() = session.post(Wire.message("sound.stop"))

    private fun order(message: JSONObject, onRefused: () -> Unit) {
        scope.launch {
            val reply = session.ask(message)
            if (reply != null && reply.error == null) return@launch
            onRefused()
            _failed.tryEmit(reply?.error ?: "offline")
        }
    }

    private companion object {
        /** The card may have to be mounted first. */
        const val MIC_WAIT_MS = 6_000L
    }
}
