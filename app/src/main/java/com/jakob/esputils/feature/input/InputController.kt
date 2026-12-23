package com.jakob.esputils.feature.input

import com.jakob.esputils.data.AppPreferences
import com.jakob.esputils.device.DeviceMessage
import com.jakob.esputils.device.DeviceSession
import com.jakob.esputils.device.DeviceState
import com.jakob.esputils.device.HidState
import com.jakob.esputils.device.Wire
import com.jakob.esputils.hid.Key
import com.jakob.esputils.hid.KeyboardLayout
import com.jakob.esputils.hid.Stroke
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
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

object MouseButton {
    const val LEFT = 1
    const val RIGHT = 2
    const val MIDDLE = 4
}

enum class InputTab { TOUCHPAD, KEYBOARD, PRESENTATION, MEDIA, TEXT }

/** A modifier key on the screen: down for the next key only, or until it is tapped again. */
enum class Latch { ONCE, LOCKED }

/** Keyboard and mouse on the computer the device is plugged into. Lives on the main thread. */
class InputController(private val session: DeviceSession, private val prefs: AppPreferences, private val scope: CoroutineScope) {
    private val _hid = MutableStateFlow(HidState())
    val hid: StateFlow<HidState> = _hid.asStateFlow()

    private val _switching = MutableStateFlow<Boolean?>(null)

    /** What the device is being switched to. It restarts for that and is gone for a moment. */
    val switching: StateFlow<Boolean?> = _switching.asStateFlow()

    private val _switchFailed = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val switchFailed: SharedFlow<Unit> = _switchFailed.asSharedFlow()

    val tab = MutableStateFlow(InputTab.TOUCHPAD)

    private val _layout = MutableStateFlow(KeyboardLayout.US)
    val layout: StateFlow<KeyboardLayout> = _layout.asStateFlow()

    private val _latches = MutableStateFlow<Map<Int, Latch>>(emptyMap())
    val latches: StateFlow<Map<Int, Latch>> = _latches.asStateFlow()

    private val _typing = MutableStateFlow(false)

    /** The device still has text to type. */
    val typing: StateFlow<Boolean> = _typing.asStateFlow()

    private val _cursorMoved = MutableSharedFlow<Unit>(extraBufferCapacity = 8)

    /** What was typed before is no longer in front of the cursor, or never arrived. It must not be corrected any more. */
    val cursorMoved: SharedFlow<Unit> = _cursorMoved.asSharedFlow()

    private var switchJob: Job? = null
    private val pressed = linkedSetOf<Stroke>()
    private val buttonsBySource = mutableMapOf<Any, Int>()
    private var keepAlive: Job? = null

    private val moveX = StepCounter()
    private val moveY = StepCounter()
    private val wheel = StepCounter(SCROLL_STEP_DP)
    private val pan = StepCounter(SCROLL_STEP_DP)
    private val motion = Channel<Unit>(Channel.CONFLATED)

    private val text = ArrayDeque<Stroke>()
    private val textAdded = Channel<Unit>(Channel.CONFLATED)

    /** Counts up when waiting text is dropped, so a part that is being sent does not come back. */
    private var textRun = 0
    private var textOnItsWay = false

    fun start() {
        scope.launch { _layout.value = prefs.layout() }
        scope.launch {
            session.state.collect { state ->
                if (state is DeviceState.Ready) _hid.value = state.info.hid
                else {
                    if (_switching.value == null) _hid.value = HidState()
                    forget()
                }
            }
        }
        scope.launch {
            session.events.collect { event ->
                when (event) {
                    is DeviceMessage.Hid -> {
                        _hid.value = event.state
                        if (!event.state.on || !event.state.host) forget()
                    }
                    // While a part waits for its answer, this is still about the one before.
                    DeviceMessage.Typed -> if (text.isEmpty() && !textOnItsWay) _typing.value = false
                    else -> Unit
                }
            }
        }
        scope.launch {
            // Conflated: moves as often as the connection can carry, and never lags behind the finger.
            for (unused in motion) {
                sendMotion()
                delay(MOTION_INTERVAL_MS)
            }
        }
        scope.launch { for (unused in textAdded) sendText() }
    }

    fun setLayout(layout: KeyboardLayout) {
        _layout.value = layout
        _cursorMoved.tryEmit(Unit)  // How many characters are there was counted with the other layout.
        scope.launch { prefs.saveLayout(layout) }
    }

    // Mode

    fun setMode(on: Boolean) {
        if (_switching.value != null || session.state.value !is DeviceState.Ready) return
        releaseAll()
        _switching.value = on
        switchJob = scope.launch {
            val refused = session.ask(Wire.message("hid.mode") { put("on", on) })?.error != null
            val done = !refused && withTimeoutOrNull(SWITCH_WAIT_MS) {
                session.state.first { it is DeviceState.Ready && it.info.hid.on == on }
            } != null
            _switching.value = null
            _hid.value = (session.state.value as? DeviceState.Ready)?.info?.hid ?: HidState()
            if (!done) _switchFailed.tryEmit(Unit)
        }
    }

    /** The app is no longer visible: nothing stays down, and nobody waits for a device that is not searched for. */
    fun pause() {
        releaseAll()
        switchJob?.cancel()
        _switching.value = null
        _hid.value = (session.state.value as? DeviceState.Ready)?.info?.hid ?: HidState()
    }

    // Keys

    fun press(key: Int, modifiers: Int = 0) {
        _cursorMoved.tryEmit(Unit)
        if (_typing.value) {
            // Enter must not overtake the text before it, so it waits in the same line.
            type(listOf(Stroke(key, _latches.value.keys.fold(modifiers) { all, one -> all or one })))
            if (_latches.value.containsValue(Latch.ONCE)) {
                endOnce()
                sendKeys()
            }
            return
        }
        if (pressed.add(Stroke(key, modifiers))) sendKeys()
    }

    fun release(key: Int, modifiers: Int = 0) {
        if (!pressed.remove(Stroke(key, modifiers))) return
        if (pressed.isEmpty()) endOnce()
        sendKeys()
    }

    fun tap(key: Int, modifiers: Int = 0) {
        press(key, modifiers)
        release(key, modifiers)
    }

    /** Down for the next key, or let go. Tapping twice is a press of the modifier itself, e.g. for the start menu. */
    fun toggle(modifier: Int) = latch(modifier, if (modifier in _latches.value) null else Latch.ONCE)

    fun lock(modifier: Int) = latch(modifier, Latch.LOCKED)

    private fun latch(modifier: Int, latch: Latch?) {
        _latches.value = if (latch == null) _latches.value - modifier else _latches.value + (modifier to latch)
        sendKeys()
    }

    private fun endOnce() {
        _latches.value = _latches.value.filterValues { it == Latch.LOCKED }
    }

    private fun sendKeys() {
        val modifiers = (pressed.map { it.modifiers } + _latches.value.keys).fold(0) { all, one -> all or one }
        post("hid.keys") { put("mod", modifiers).put("keys", JSONArray(pressed.map { it.key }.distinct().takeLast(MAX_KEYS))) }
        updateKeepAlive()
    }

    fun media(usage: Int) = post("hid.media") { put("use", usage) }

    // Mouse

    fun move(dx: Float, dy: Float) {
        moveX.add(dx)
        moveY.add(dy)
        motion.trySend(Unit)
    }

    /** In the direction of the fingers: the page follows them. */
    fun scroll(dx: Float, dy: Float) {
        wheel.add(dy)
        pan.add(-dx)
        motion.trySend(Unit)
    }

    /** Several places on the screen can hold the same button, each is its own [source]. */
    fun button(source: Any, button: Int, down: Boolean) {
        val before = buttons()
        val bits = (buttonsBySource[source] ?: 0).let { if (down) it or button else it and button.inv() }
        if (bits == 0) buttonsBySource -= source else buttonsBySource[source] = bits
        val now = buttons()
        if (now == before) return
        if (down) _cursorMoved.tryEmit(Unit)
        sendMotion(before)  // What was moved before the click belongs before it.
        post("hid.mouse") { put("b", now) }
        updateKeepAlive()
        if (now == 0 && _latches.value.containsValue(Latch.ONCE)) {
            endOnce()
            sendKeys()
        }
    }

    private fun buttons() = buttonsBySource.values.fold(0) { all, one -> all or one }

    private fun sendMotion(held: Int = buttons()) {
        val x = moveX.take(MAX_MOVE)
        val y = moveY.take(MAX_MOVE)
        val w = wheel.take(MAX_SCROLL)
        val h = pan.take(MAX_SCROLL)
        if (x == 0 && y == 0 && w == 0 && h == 0) return
        post("hid.mouse") { put("b", held).put("x", x).put("y", y).put("w", w).put("h", h) }
        if (moveX.pending || moveY.pending || wheel.pending || pan.pending) motion.trySend(Unit)
    }

    // Text

    /** Types one after the other, in the order of the calls. */
    fun type(strokes: List<Stroke>) {
        if (strokes.isEmpty() || !_hid.value.on) return
        text += strokes
        _typing.value = true
        textAdded.trySend(Unit)
    }

    fun stopTyping() {
        releaseAll()
    }

    private suspend fun sendText() {
        while (text.isNotEmpty()) {
            val part = List(minOf(text.size, MAX_STROKES)) { text.removeFirst() }
            val run = textRun
            val keys = JSONArray(part.flatMap { listOf(it.modifiers, it.key) })
            while (true) {
                textOnItsWay = true
                val reply = session.ask(Wire.message("hid.type") { put("keys", keys) })
                textOnItsWay = false
                if (run != textRun) break
                if (reply?.error == "busy") {
                    delay(BUSY_WAIT_MS)
                    if (run != textRun) break
                    continue
                }
                // Without an answer it may or may not have arrived. Typing it twice would be worse than stopping.
                if (reply == null || reply.error != null) dropText()
                break
            }
        }
    }

    // Letting go

    /** Nothing stays down on the computer. */
    fun releaseAll() {
        forget()
        post("hid.release")
    }

    private fun forget() {
        pressed.clear()
        buttonsBySource.clear()
        _latches.value = emptyMap()
        dropText()
        listOf(moveX, moveY, wheel, pan).forEach { it.reset() }
        updateKeepAlive()
    }

    private fun dropText() {
        if (_typing.value) _cursorMoved.tryEmit(Unit)
        textRun++
        text.clear()
        _typing.value = false
    }

    /** The device lets go of everything by itself when it hears nothing for a second. */
    private fun updateKeepAlive() {
        val needed = pressed.isNotEmpty() || _latches.value.isNotEmpty() || buttonsBySource.isNotEmpty()
        if (!needed) {
            keepAlive?.cancel()
            keepAlive = null
        } else if (keepAlive == null) {
            keepAlive = scope.launch {
                while (true) {
                    delay(KEEP_ALIVE_MS)
                    post("hid.keep")
                }
            }
        }
    }

    private fun post(type: String, build: org.json.JSONObject.() -> Unit = {}) {
        if (_hid.value.on && _switching.value == null) session.post(Wire.message(type, build))
    }

    private companion object {
        const val SWITCH_WAIT_MS = 20_000L
        const val KEEP_ALIVE_MS = 250L
        const val MOTION_INTERVAL_MS = 12L
        const val BUSY_WAIT_MS = 120L
        const val MAX_MOVE = 2000
        const val MAX_SCROLL = 127
        const val MAX_KEYS = 6
        const val MAX_STROKES = 150
        const val SCROLL_STEP_DP = 22f
    }
}

/** Keys of a presentation remote, understood by all common programs. */
object SlideKey {
    const val NEXT = Key.PAGE_DOWN
    const val BACK = Key.PAGE_UP
    const val START = Key.F5
    const val BLACK = Key.B
    const val END = Key.ESC
}
