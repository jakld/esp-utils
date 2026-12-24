package com.jakob.esputils.feature.nfc

import com.jakob.esputils.device.DeviceMessage
import com.jakob.esputils.device.DeviceSession
import com.jakob.esputils.device.DeviceState
import com.jakob.esputils.device.Wire
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject

enum class TagType(val wire: String) { TYPE2("type2"), TYPE4("type4"), CLASSIC("classic"), UNKNOWN("unknown") }

/** [size] in bytes for own content, 0 if this kind cannot hold any. */
data class NfcTag(val uid: String, val type: TagType, val size: Int, val writable: Boolean, val content: List<NfcContent>?)

sealed interface NfcState {
    data object Off : NfcState
    data class Scanning(val tag: NfcTag? = null) : NfcState

    /** Waits for a tag to write on. */
    data class Writing(val content: NfcContent) : NfcState
    data class Written(val content: NfcContent) : NfcState
    data class Failed(val code: String) : NfcState

    /** The device acts as a tag itself. */
    data class Showing(val content: NfcContent, val reads: Int = 0) : NfcState
}

/** The NFC reader. Of keys the device only knows the published ones for blank and open cards. Nothing but own content is written. */
class NfcController(private val session: DeviceSession, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow<NfcState>(NfcState.Off)
    val state: StateFlow<NfcState> = _state.asStateFlow()

    fun start() {
        scope.launch { session.state.collect { if (it !is DeviceState.Ready) _state.value = NfcState.Off } }
        scope.launch { session.events.collect { if (it is DeviceMessage.Module) onMessage(it.type, it.data) } }
    }

    private fun onMessage(type: String, data: JSONObject) {
        val now = _state.value
        when (type) {
            "nfc.tag" -> if (now is NfcState.Scanning) _state.value = NfcState.Scanning(
                NfcTag(
                    data.optString("uid"), TagType.entries.firstOrNull { it.wire == data.optString("type") } ?: TagType.UNKNOWN,
                    data.optInt("size"), data.optBoolean("writable"),
                    data.optString("ndef").takeIf { it.isNotEmpty() }?.hexToBytes()?.let(Ndef::read),
                ),
            )
            "nfc.written" -> if (now is NfcState.Writing) {
                _state.value = if (data.optBoolean("ok")) NfcState.Written(now.content) else NfcState.Failed(data.optString("code"))
            }
            "nfc.read" -> if (now is NfcState.Showing) _state.value = now.copy(reads = now.reads + 1)
            "nfc.idle" -> if (now is NfcState.Writing || now is NfcState.Showing || now is NfcState.Scanning) _state.value = NfcState.Off
        }
    }

    fun scan() = order(NfcState.Scanning(), Wire.message("nfc.scan"))
    fun write(content: NfcContent) = order(NfcState.Writing(content), Wire.message("nfc.write") { put("ndef", Ndef.write(content).toHex()) })
    fun show(content: NfcContent) = order(NfcState.Showing(content), Wire.message("nfc.emulate") { put("ndef", Ndef.write(content).toHex()) })

    private fun order(next: NfcState, message: JSONObject) {
        _state.value = next
        scope.launch {
            val reply = session.ask(message)
            if (reply?.error != null || reply == null) _state.value = NfcState.Failed(reply?.error ?: "offline")
        }
    }

    fun stop() {
        if (_state.value == NfcState.Off) return
        _state.value = NfcState.Off
        session.post(Wire.message("nfc.stop"))
    }
}
