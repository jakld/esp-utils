package com.jakob.esputils.feature.panel

import com.jakob.esputils.data.ListStore
import com.jakob.esputils.device.DeviceSession
import com.jakob.esputils.device.DeviceState
import com.jakob.esputils.device.KnobMode
import com.jakob.esputils.device.PanelConfig
import com.jakob.esputils.device.Wire
import com.jakob.esputils.feature.ir.RemoteLibrary
import com.jakob.esputils.feature.radio.RadioLibrary
import com.jakob.esputils.ir.toWave
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.TimeZone

/** Points at a saved signal: a button of a remote, or a radio key when [button] is empty. */
data class Favourite(val source: String, val button: String = "") {
    val isRadio get() = button.isEmpty()
}

/**
 * The display and what the knob does. The favourites are stored on the device too, so it sends them without a phone:
 * turn to choose, press to send.
 */
class PanelController(
    private val session: DeviceSession,
    private val remotes: RemoteLibrary,
    private val radio: RadioLibrary,
    file: File,
    private val scope: CoroutineScope,
    io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val store = ListStore(file, { JSONObject().put("source", it.source).put("button", it.button) }, { Favourite(it.getString("source"), it.optString("button")) }, io)
    val favourites = store.items

    private val _config = MutableStateFlow(PanelConfig())
    val config: StateFlow<PanelConfig> = _config.asStateFlow()

    private val _knob = MutableStateFlow(KnobMode.VOLUME)
    val knob: StateFlow<KnobMode> = _knob.asStateFlow()

    /** A favourite with everything the device needs to send it. */
    private data class Entry(val name: String, val from: String, val signal: JSONObject, val radio: Boolean)

    /** The revision the device has right now. Null without a connection, [UNKNOWN] while it changes. */
    private var onDevice: Long? = null

    fun start() {
        scope.launch { store.load() }
        scope.launch {
            session.state.collect { state ->
                if (state !is DeviceState.Ready) return@collect
                _config.value = state.info.panel
                _knob.value = state.info.knob
                if ("screen" in state.info.capabilities) greet()
            }
        }
        scope.launch {
            val entries = combine(favourites.filterNotNull(), remotes.remotes.filterNotNull(), radio.keys.filterNotNull()) { list, _, _ -> list.mapNotNull(::resolve).take(MAX_FAVOURITES) }
            combine(entries.distinctUntilChanged { a, b -> revision(a) == revision(b) }, session.state) { list, state -> list to (state as? DeviceState.Ready)?.info }
                .collectLatest { (list, info) ->
                    if (info == null || "fav" !in info.capabilities) {
                        onDevice = null
                        return@collectLatest
                    }
                    if ((onDevice ?: info.favourites.also { onDevice = it }) == revision(list)) return@collectLatest
                    delay(SYNC_DELAY_MS)
                    push(list)
                }
        }
    }

    /** The display has no clock of its own and follows the language of the phone. */
    private suspend fun greet() {
        val now = System.currentTimeMillis()
        session.request(Wire.message("screen.set") {
            put("lang", if (Locale.getDefault().language == "de") "de" else "en").put("time", (now + TimeZone.getDefault().getOffset(now)) / 1000)
        })
    }

    private fun resolve(favourite: Favourite): Entry? = if (favourite.isRadio) {
        radio.keys.value?.firstOrNull { it.id == favourite.source }?.takeIf { it.signal.sendable }?.let { Entry(Wire.label(it.name), "", it.signal.toJson(), true) }
    } else {
        remotes.find(favourite.source)?.let { remote ->
            remote.buttons.firstOrNull { it.name == favourite.button }?.let { Entry(Wire.label(it.name), Wire.label(remote.name), Wire.wave(it.code.toWave()), false) }
        }
    }

    /** The same list has the same number after a restart as well, so it is built from text. An enum has another hash every time. */
    private fun revision(entries: List<Entry>): Long =
        if (entries.isEmpty()) 0 else entries.joinToString("\n") { it.name + it.from + it.signal }.hashCode().toLong() and 0x7FFFFFFF or 1

    private suspend fun push(entries: List<Entry>) {
        onDevice = UNKNOWN
        if (!session.request(Wire.message("fav.clear"))) return
        // One the device does not like, such as a changing code, is left out.
        for (entry in entries) session.request(Wire.message("fav.add") { put("name", entry.name).put("from", entry.from).put(if (entry.radio) "sub" else "ir", entry.signal) })
        if (session.request(Wire.message("fav.save") { put("rev", revision(entries)) })) onDevice = revision(entries)
    }

    fun toggle(favourite: Favourite) {
        scope.launch { store.change { all -> if (favourite in all) all - favourite else (all + favourite).takeLast(MAX_FAVOURITES) } }
    }

    fun setBrightness(level: Int) {
        _config.value = _config.value.copy(brightness = level)
        session.post(Wire.message("screen.set") { put("bri", level) })
    }

    fun setText(text: String) {
        _config.value = _config.value.copy(text = text)
        session.post(Wire.message("screen.set") { put("text", text) })
    }

    fun setKnob(mode: KnobMode) {
        _knob.value = mode
        session.post(Wire.message("knob.set") { put("mode", mode.wire) })
    }

    companion object {
        const val MAX_FAVOURITES = 24
        const val MAX_TEXT = 40
        private const val UNKNOWN = -1L
        private const val SYNC_DELAY_MS = 600L
    }
}
