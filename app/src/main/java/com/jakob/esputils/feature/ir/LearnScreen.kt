package com.jakob.esputils.feature.ir

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jakob.esputils.AppContainer
import com.jakob.esputils.R
import com.jakob.esputils.device.DeviceKind
import com.jakob.esputils.device.DeviceState
import com.jakob.esputils.ir.IrButton
import com.jakob.esputils.ir.IrCode
import com.jakob.esputils.ir.IrDecoder
import com.jakob.esputils.ir.toWave
import com.jakob.esputils.ui.components.Chip
import com.jakob.esputils.ui.components.Icons
import com.jakob.esputils.ui.components.PrimaryButton
import com.jakob.esputils.ui.components.QuietButton
import com.jakob.esputils.ui.components.TextInput
import com.jakob.esputils.ui.components.TopBar
import com.jakob.esputils.ui.stage.DomeSpace
import com.jakob.esputils.ui.theme.Ink
import com.jakob.esputils.ui.theme.LocalAccent
import com.jakob.esputils.ui.theme.LocalMotion
import com.jakob.esputils.ui.theme.Type
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface LearnState {
    data class Idle(val nothingHeard: Boolean = false) : LearnState
    data object Listening : LearnState
    data class Heard(val code: IrCode) : LearnState
}

class LearnViewModel(private val app: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow<LearnState>(LearnState.Idle())
    val state = _state.asStateFlow()
    private var job: Job? = null

    fun listen(pin: Int?, testName: String, source: String) {
        job?.cancel()
        _state.value = LearnState.Listening
        job = viewModelScope.launch {
            val code = app.ir.learn(pin, TIMEOUT_MS)?.let(IrDecoder::fromRecording)
            if (code == null) {
                _state.value = LearnState.Idle(nothingHeard = true)
            } else {
                // Selected at once, so it can be tried with the send button before it is saved.
                app.ir.select(Selection(testName, source, code))
                _state.value = LearnState.Heard(code)
            }
        }
    }

    fun cancel() {
        job?.cancel()
        app.ir.stopLearning()
        _state.value = LearnState.Idle()
    }

    override fun onCleared() {
        if (_state.value == LearnState.Listening) app.ir.stopLearning()
    }

    private companion object {
        const val TIMEOUT_MS = 20_000
    }
}

@Composable
fun LearnScreen(app: AppContainer, onBack: () -> Unit, onSaved: (Remote) -> Unit) {
    val model = viewModel { LearnViewModel(app) }
    val state by model.state.collectAsStateWithLifecycle()
    val device by app.session.state.collectAsStateWithLifecycle()
    var pin by rememberSaveable { mutableIntStateOf(1) }
    val testName = stringResource(R.string.learn_new_signal)
    val testSource = stringResource(R.string.ir_learn)
    // The T-Embed has its own receiver and knows where.
    val listen = { model.listen(pin.takeIf { app.device.kind == DeviceKind.ATOM_S3 }, testName, testSource) }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(stringResource(R.string.ir_learn), onBack, stringResource(R.string.back))
        AnimatedContent(state, contentKey = { it::class }, label = "learn") { current ->
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(top = 12.dp, bottom = DomeSpace),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                when (current) {
                    is LearnState.Idle -> Intro(app.device.kind, current, pin, { pin = it }, device is DeviceState.Ready, listen)
                    LearnState.Listening -> Listening(model::cancel)
                    is LearnState.Heard -> Heard(app, current.code, listen, onSaved)
                }
            }
        }
    }
}

@Composable
private fun Intro(kind: DeviceKind, state: LearnState.Idle, pin: Int, onPin: (Int) -> Unit, ready: Boolean, onListen: () -> Unit) {
    Text(stringResource(R.string.learn_headline), style = Type.title, color = Ink.text)
    if (kind == DeviceKind.ATOM_S3) {
        Text(stringResource(R.string.learn_needs_receiver), style = Type.body, color = Ink.muted)
        Text(stringResource(R.string.learn_pin), style = Type.item, color = Ink.text)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip(stringResource(R.string.learn_pin_white), pin == 1, { onPin(1) })
            Chip(stringResource(R.string.learn_pin_yellow), pin == 2, { onPin(2) })
        }
    } else {
        Text(stringResource(R.string.learn_built_in), style = Type.body, color = Ink.muted)
    }
    if (state.nothingHeard) {
        Text(stringResource(R.string.learn_nothing), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = Type.body, color = Ink.danger)
    }
    if (!ready) Text(stringResource(R.string.needs_device, kind.shortName), style = Type.small, color = Ink.muted)
    PrimaryButton(stringResource(R.string.learn_start), onListen, Modifier.fillMaxWidth(), Icons.Waves, enabled = ready)
}

@Composable
private fun Listening(onCancel: () -> Unit) {
    val accent = LocalAccent.current
    val motion = LocalMotion.current
    var time by remember { mutableFloatStateOf(0f) }
    if (motion) LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        while (true) withFrameNanos { time = (it - start) / 1e9f }
    }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        // The opposite of sending: rings closing in on the receiver.
        Canvas(Modifier.size(240.dp)) {
            repeat(4) { i ->
                val phase = 1f - (time * 0.45f + i / 4f) % 1f
                drawCircle(accent.copy(alpha = 0.7f * (1f - phase)), size.minDimension / 2 * phase, style = Stroke((1f + 2f * (1f - phase)).dp.toPx()))
            }
            drawCircle(accent, 7.dp.toPx())
        }
        Text(stringResource(R.string.learn_listening), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = Type.title, color = Ink.text)
        Text(stringResource(R.string.learn_listening_detail), style = Type.body, color = Ink.muted)
        QuietButton(stringResource(R.string.cancel), onCancel)
    }
}

@Composable
private fun Heard(app: AppContainer, code: IrCode, onAgain: () -> Unit, onSaved: (Remote) -> Unit) {
    val scope = rememberCoroutineScope()
    val remotes by app.library.remotes.collectAsStateWithLifecycle()
    var button by rememberSaveable { mutableStateOf("") }
    var target by rememberSaveable { mutableStateOf<String?>(null) }
    var newName by rememberSaveable { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    Text(
        when (code) {
            is IrCode.Parsed -> code.protocol.label
            is IrCode.Raw -> stringResource(R.string.learn_raw, code.timings.size / 2 + 1)
        },
        Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = Type.title, color = LocalAccent.current,
    )
    Waveform(code)
    Text(stringResource(R.string.learn_try), style = Type.body, color = Ink.muted)
    TextInput(button, { button = it }, stringResource(R.string.learn_button_name), icon = Icons.Edit)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Chip(stringResource(R.string.learn_new_remote), target == null, { target = null }, icon = Icons.Plus)
        remotes.orEmpty().forEach { remote -> Chip(remote.name, target == remote.id, { target = remote.id }) }
    }
    if (target == null) TextInput(newName, { newName = it }, stringResource(R.string.remote_name), icon = Icons.Remote)
    val complete = button.isNotBlank() && (target != null || newName.isNotBlank())
    PrimaryButton(stringResource(R.string.save), {
        if (!saving) {
            saving = true
            scope.launch {
                val learned = IrButton(button.trim(), code)
                val saved = target?.let { id -> app.library.update(id) { it.copy(buttons = it.buttons + learned) } }
                    ?: if (target == null) app.library.add(newName, RemoteCategory.OTHER, listOf(learned)) else null
                saving = false
                if (saved == null) return@launch
                val added = saved.buttons.last()
                app.ir.select(Selection(added.name, saved.name, added.code, saved.id))
                onSaved(saved)
            }
        }
    }, Modifier.fillMaxWidth(), enabled = complete)
    QuietButton(stringResource(R.string.learn_again), onAgain, Modifier.fillMaxWidth())
}

/** The signal itself: high is light, low is dark. */
@Composable
private fun Waveform(code: IrCode) {
    val accent = LocalAccent.current
    val timings = remember(code) { code.toWave().frames.first().once.dropLast(1) }
    Canvas(Modifier.fillMaxWidth().height(72.dp)) {
        val total = timings.sum().toFloat()
        var x = 0f
        val top = 6.dp.toPx()
        val bottom = size.height - 6.dp.toPx()
        val stroke = 1.5.dp.toPx()
        timings.forEachIndexed { i, us ->
            val next = x + us / total * size.width
            val y = if (i % 2 == 0) top else bottom
            drawLine(accent, Offset(x, y), Offset(next, y), stroke)
            drawLine(accent.copy(alpha = 0.6f), Offset(next, top), Offset(next, bottom), stroke)
            x = next
        }
    }
}
