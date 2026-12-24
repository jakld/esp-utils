package com.jakob.esputils.feature.spectrum

import com.jakob.esputils.device.DeviceKind
import com.jakob.esputils.device.DeviceMessage
import com.jakob.esputils.device.DeviceSession
import com.jakob.esputils.device.DeviceState
import com.jakob.esputils.device.Wire
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class WifiNet(val ssid: String, val channel: Int, val dbm: Int, val security: String)

/** [capability]: what the firmware must list in `caps`. [from] and [to] in Hz. */
enum class SpectrumTab(val capability: String, val from: Int = 0, val to: Int = 0) {
    AIR("nrf"), WIFI("wifi"), BAND_433("sub", 432_000_000, 436_000_000), BAND_868("sub", 866_000_000, 870_000_000);

    /** The AtomS3 only has the radio of its chip. The other bands need modules of the T-Embed. */
    fun isIn(kind: DeviceKind): Boolean = kind == DeviceKind.T_EMBED || this == WIFI
}

/** Who is on the air around 2.4 GHz: how busy each of 126 channels is, and the Wi-Fi networks. Only listens. */
class SpectrumController(private val session: DeviceSession, private val kind: DeviceKind, private val scope: CoroutineScope) {
    /** What the screen shows. */
    val tab = MutableStateFlow(SpectrumTab.entries.first { it.isIn(kind) })

    private val _channels = MutableStateFlow<List<Float>?>(null)

    /** 0..1 for 2400 MHz and up, one per MHz. Null while off. */
    val channels: StateFlow<List<Float>?> = _channels.asStateFlow()

    private val _nets = MutableStateFlow<List<WifiNet>?>(null)

    /** Strongest first, null before the first search. */
    val nets: StateFlow<List<WifiNet>?> = _nets.asStateFlow()

    private val _searching = MutableStateFlow(false)
    val searching: StateFlow<Boolean> = _searching.asStateFlow()

    fun start() {
        scope.launch { session.state.collect { if (it !is DeviceState.Ready) _channels.value = null } }
        scope.launch {
            session.events.collect { event ->
                if (event !is DeviceMessage.Module) return@collect
                if (event.type == "nrf.spectrum") event.data.optJSONArray("level")?.let { levels ->
                    _channels.value = List(levels.length()) { (levels.optInt(it) / 255f).coerceIn(0f, 1f) }
                }
                if (event.type == "nrf.idle") _channels.value = null
            }
        }
    }

    fun scan() = session.post(Wire.message("nrf.scan"))

    fun stop() {
        if (SpectrumTab.AIR.isIn(kind)) session.post(Wire.message("nrf.scan") { put("on", false) })
        _channels.value = null
    }

    fun searchWifi() {
        if (_searching.value) return
        _searching.value = true
        scope.launch {
            val found = session.ask(Wire.message("wifi.scan"), WIFI_WAIT_MS)?.data?.optJSONArray("nets")
            if (found != null) _nets.value = (0 until found.length()).mapNotNull { i ->
                found.optJSONObject(i)?.let { WifiNet(it.optString("ssid"), it.optInt("ch"), it.optInt("rssi"), it.optString("sec")) }
            }.sortedByDescending { it.dbm }
            _searching.value = false
        }
    }

    private companion object {
        const val WIFI_WAIT_MS = 15_000L
    }
}
