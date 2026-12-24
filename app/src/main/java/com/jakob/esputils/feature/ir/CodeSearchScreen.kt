package com.jakob.esputils.feature.ir

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jakob.esputils.AppContainer
import com.jakob.esputils.R
import com.jakob.esputils.device.DeviceMessage
import com.jakob.esputils.device.DeviceState
import com.jakob.esputils.ir.IrKey
import com.jakob.esputils.ui.components.Chip
import com.jakob.esputils.ui.components.Icons
import com.jakob.esputils.ui.components.ListRow
import com.jakob.esputils.ui.components.PrimaryButton
import com.jakob.esputils.ui.components.QuietButton
import com.jakob.esputils.ui.components.TextInput
import com.jakob.esputils.ui.components.TopBar
import com.jakob.esputils.ui.stage.DomeSpace
import com.jakob.esputils.ui.theme.Ink
import com.jakob.esputils.ui.theme.LocalAccent
import com.jakob.esputils.ui.theme.Type
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SearchState(
    val category: RemoteCategory = RemoteCategory.TV,
    val brand: String? = null,
    val key: IrKey = IrKey.POWER,
    val brands: List<String> = emptyList(),
    val candidates: List<Candidate>? = null,
    /** The signal the next press sends. */
    val index: Int = 0,
    /** Candidates to choose from once something reacted. */
    val hits: List<Candidate>? = null,
    val loading: Boolean = false,
)

/**
 * Walks through all codes for one function. Every press on the send button or on the device tries the next
 * one, so the user can keep their eyes on the TV.
 */
class CodeSearchViewModel(private val app: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(SearchState())
    val state = _state.asStateFlow()
    private val before = app.ir.selection.value
    private var running: Job? = null

    /** What this search selected last. */
    private var chosen: Selection? = null

    init {
        choose(RemoteCategory.TV)
    }

    fun choose(category: RemoteCategory) {
        setup { it.copy(category = category, brand = null, key = IrKey.POWER) }
        viewModelScope.launch {
            val brands = app.database.index().filter { it.category == category }.map { it.brand }.distinct()
            _state.update { if (it.category == category) it.copy(brands = brands) else it }
        }
    }

    fun choose(brand: String?) = setup { it.copy(brand = brand) }
    fun choose(key: IrKey) = setup { it.copy(key = key) }

    /** A search that is still being prepared would belong to the old choice. */
    private fun setup(change: (SearchState) -> SearchState) {
        running?.cancel()
        _state.update { change(it).copy(loading = false) }
    }

    fun start() {
        running?.cancel()
        running = viewModelScope.launch {
            val (category, brand, key) = _state.value
            _state.update { it.copy(loading = true) }
            val candidates = app.database.candidates(category, brand, key)
            _state.update { it.copy(candidates = candidates, index = 0, hits = null, loading = false) }
            offerOrNothing(0)
            app.session.events.collect(::onEvent)
        }
    }

    private fun onEvent(event: DeviceMessage) {
        val now = _state.value
        if (now.hits != null) return
        val current = now.candidates?.getOrNull(now.index)
        when (event) {
            // On the start already, so a quick second press gets the next code. The tag tells which one really went out.
            is DeviceMessage.SendStarted ->
                if (current != null && event.tag == Selection.tagOf(current.code)) offer(now.index + 1)
            is DeviceMessage.SendEnded -> if (current == null) select(null)
            else -> Unit
        }
    }

    private fun offer(index: Int) {
        _state.update { it.copy(index = index.coerceAtMost(it.candidates.orEmpty().size)) }
        _state.value.candidates?.getOrNull(index)?.let(::test)
    }

    /** Never leaves an older signal on the send button when there is no code to try. */
    private fun offerOrNothing(index: Int) {
        offer(index)
        if (index >= _state.value.candidates.orEmpty().size) select(null)
    }

    private fun select(selection: Selection?) {
        chosen = selection
        app.ir.select(selection)
    }

    fun back() = offer((_state.value.index - 1).coerceAtLeast(0))

    /** The device needs a moment to react, so the last few codes are all possible. */
    fun reacted() {
        val now = _state.value
        val hits = now.candidates.orEmpty().subList((now.index - 3).coerceAtLeast(0), now.index).reversed()
        _state.update { it.copy(hits = hits) }
        hits.firstOrNull()?.let(::test)
    }

    fun test(candidate: Candidate) = select(Selection(candidate.buttonName, candidate.remotes.first().brand, candidate.code))

    fun resume() {
        _state.update { it.copy(hits = null) }
        offerOrNothing(_state.value.index)
    }

    fun stop() {
        running?.cancel()
        _state.update { it.copy(candidates = null, hits = null, index = 0) }
        app.ir.select(before)
    }

    override fun onCleared() {
        // Something selected since then, such as a key of a found remote, stays.
        if (_state.value.candidates != null && app.ir.selection.value == chosen) app.ir.select(before)
    }
}

@Composable
fun CodeSearchScreen(app: AppContainer, onBack: () -> Unit, onOpen: (DbRemote) -> Unit) {
    val model = viewModel { CodeSearchViewModel(app) }
    val state by model.state.collectAsStateWithLifecycle()
    val device by app.session.state.collectAsStateWithLifecycle()
    val stage = when {
        state.candidates == null -> 0
        state.hits == null -> 1
        else -> 2
    }
    val goBack = {
        when (stage) {
            0 -> onBack()
            1 -> model.stop()
            else -> model.resume()
        }
    }
    androidx.activity.compose.BackHandler(stage > 0) { goBack() }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(stringResource(R.string.ir_search), { goBack() }, stringResource(R.string.back))
        AnimatedContent(stage, label = "search") { step ->
            when (step) {
                0 -> Setup(state, device is DeviceState.Ready, app.device.kind.shortName, model)
                1 -> Running(state, app.device.kind.shortName, model)
                else -> Hits(state, model, onOpen)
            }
        }
    }
}

@Composable
private fun Setup(state: SearchState, ready: Boolean, deviceName: String, model: CodeSearchViewModel) {
    var query by rememberSaveable(state.category) { mutableStateOf("") }
    Column(Modifier.fillMaxSize()) {
        RemoteCategoryChips(state.category, databaseCategories, Modifier.padding(start = 24.dp, top = 8.dp)) { model.choose(it) }
        Row(Modifier.padding(start = 24.dp, top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val keys = if (state.category == RemoteCategory.LIGHT) listOf(IrKey.POWER, IrKey.RED, IrKey.BLUE) else listOf(IrKey.POWER, IrKey.MUTE, IrKey.VOL_UP)
            keys.forEach { key -> Chip(labelFor(key.aliases.first()), state.key == key, { model.choose(key) }, icon = keyIcon(key)) }
        }
        TextInput(query, { query = it }, stringResource(R.string.search_brand_hint), Modifier.padding(horizontal = 24.dp, vertical = 12.dp), Icons.Search)
        val brands = state.brands.filter { query.trim().lowercase() in it.lowercase() }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 24.dp, vertical = 4.dp)) {
            if (query.isBlank()) item(key = "*") { BrandRow(stringResource(R.string.search_all_brands), state.brand == null) { model.choose(null as String?) } }
            items(brands, key = { it }) { BrandRow(it, state.brand == it) { model.choose(it) } }
        }
        Column(Modifier.padding(horizontal = 24.dp).padding(top = 12.dp, bottom = DomeSpace), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!ready) Text(stringResource(R.string.needs_device, deviceName), Modifier.fillMaxWidth(), style = Type.small, color = Ink.muted, textAlign = TextAlign.Center)
            PrimaryButton(
                stringResource(if (state.loading) R.string.search_loading else R.string.search_start), model::start,
                Modifier.fillMaxWidth(), enabled = ready && !state.loading,
            )
        }
    }
}

@Composable
private fun BrandRow(name: String, selected: Boolean, onClick: () -> Unit) {
    ListRow(name, onClick, end = { if (selected) Icon(Icons.Check, stringResource(R.string.state_selected), Modifier.size(22.dp), LocalAccent.current) })
}

@Composable
private fun Running(state: SearchState, deviceName: String, model: CodeSearchViewModel) {
    val total = state.candidates.orEmpty().size
    val done = state.index.coerceAtMost(total)
    val finished = done >= total
    Page {
        Box(Modifier.size(196.dp).align(Alignment.CenterHorizontally), Alignment.Center) {
            val accent = LocalAccent.current
            val progress by animateFloatAsState(if (total == 0) 0f else done / total.toFloat(), label = "progress")
            Canvas(Modifier.fillMaxSize()) {
                val stroke = Stroke(5.dp.toPx(), cap = StrokeCap.Round)
                val inset = Offset(4.dp.toPx(), 4.dp.toPx())
                val box = Size(size.width - 2 * inset.x, size.height - 2 * inset.y)
                drawArc(Ink.line, 0f, 360f, false, inset, box, style = stroke)
                drawArc(accent, -90f, 360f * progress, false, inset, box, style = stroke)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("$done", style = Type.hero, color = Ink.text)
                Text(pluralStringResource(R.plurals.search_of, total, total), style = Type.small, color = Ink.muted)
            }
        }
        Text(
            stringResource(if (total == 0) R.string.search_none else if (finished) R.string.search_finished else R.string.search_instructions, deviceName),
            Modifier.fillMaxWidth(), style = Type.body, color = Ink.muted, textAlign = TextAlign.Center,
        )
        if (done > 0) {
            PrimaryButton(stringResource(R.string.search_reacted), model::reacted, Modifier.fillMaxWidth(), Icons.Check)
            QuietButton(stringResource(R.string.search_previous), model::back, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun Hits(state: SearchState, model: CodeSearchViewModel, onOpen: (DbRemote) -> Unit) {
    var chosen by rememberSaveable { mutableIntStateOf(0) }
    val hits = state.hits.orEmpty()
    val candidate = hits.getOrNull(chosen) ?: return
    LazyColumn(contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 8.dp, bottom = DomeSpace)) {
        item {
            Text(stringResource(R.string.search_which), Modifier.semantics { heading() }, style = Type.title, color = Ink.text)
            Text(stringResource(R.string.search_which_detail), Modifier.padding(top = 6.dp, bottom = 14.dp), style = Type.body, color = Ink.muted)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                hits.forEachIndexed { i, hit ->
                    Chip(if (i == 0) stringResource(R.string.search_last) else "−$i", i == chosen, {
                        chosen = i
                        model.test(hit)
                    })
                }
            }
            Text(
                pluralStringResource(R.plurals.search_remotes, candidate.remotes.size, candidate.remotes.size),
                Modifier.padding(top = 24.dp, bottom = 4.dp).semantics { heading() }, style = Type.item, color = Ink.muted,
            )
        }
        items(candidate.remotes, key = { "${it.file}/${it.model}" }) { remote ->
            ListRow("${remote.brand} ${remote.model}", { onOpen(remote) }, detail = pluralStringResource(R.plurals.ir_buttons, remote.buttons, remote.buttons))
        }
    }
}

@Composable
private fun Page(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(top = 24.dp, bottom = DomeSpace),
        verticalArrangement = Arrangement.spacedBy(16.dp), content = content,
    )
}
