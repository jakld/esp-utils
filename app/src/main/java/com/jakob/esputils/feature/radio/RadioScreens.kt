package com.jakob.esputils.feature.radio

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jakob.esputils.AppContainer
import com.jakob.esputils.R
import com.jakob.esputils.device.DeviceState
import com.jakob.esputils.feature.panel.Favourite
import com.jakob.esputils.ui.components.Card
import com.jakob.esputils.ui.components.Chip
import com.jakob.esputils.ui.components.IconButton
import com.jakob.esputils.ui.components.Icons
import com.jakob.esputils.ui.components.ListRow
import com.jakob.esputils.ui.components.Meter
import com.jakob.esputils.ui.components.PrimaryButton
import com.jakob.esputils.ui.components.Problem
import com.jakob.esputils.ui.components.QuietButton
import com.jakob.esputils.ui.components.SectionTitle
import com.jakob.esputils.ui.components.TextInput
import com.jakob.esputils.ui.components.TopBar
import com.jakob.esputils.ui.stage.DomeSpace
import com.jakob.esputils.ui.theme.Ink
import com.jakob.esputils.ui.theme.LocalAccent
import com.jakob.esputils.ui.theme.Type
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 433.92 MHz */
@Composable
fun megahertz(hz: Int): String = stringResource(R.string.radio_mhz, hz / 1e6f)

@Composable
fun RadioScreen(app: AppContainer, onBack: () -> Unit, onRecord: () -> Unit) {
    val radio = app.device.radio
    val keys by app.radioKeys.keys.collectAsStateWithLifecycle()
    val selection by radio.selection.collectAsStateWithLifecycle()
    val power by radio.power.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<RadioKey?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var importNote by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(radio) { radio.refused.collect { problem = it } }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch {
            val file = withContext(Dispatchers.IO) { com.jakob.esputils.data.readDocument(context.contentResolver, uri, MAX_IMPORT_BYTES) }
            when (val result = file?.let { withContext(Dispatchers.Default) { SubFile.parse(it.second) } }) {
                is SubFile.Result.Signal -> {
                    importNote = null
                    app.radioKeys.add(file.first, result.signal)?.let(radio::select)
                }
                SubFile.Result.Rolling -> importNote = R.string.radio_rolling_detail
                SubFile.Result.Unusable, null -> importNote = R.string.radio_import_failed
            }
        }
    }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(stringResource(R.string.radio_title), onBack, stringResource(R.string.back))
        val saved = keys ?: return@Column
        LazyColumn(contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 8.dp, bottom = DomeSpace)) {
            if (problem != null) item { Problem(problem, Modifier.padding(bottom = 8.dp)) }
            items(saved, key = { it.id }) { key ->
                ListRow(
                    key.name,
                    {
                        problem = null
                        if (key.signal.sendable) radio.tap(key) else problem = "band"
                    },
                    Modifier.animateItem(), icon = Icons.Antenna, detail = megahertz(key.signal.hz) + if (key.signal.sendable) "" else ", " + stringResource(R.string.radio_receive_only),
                    end = {
                        if (selection?.id == key.id) Icon(Icons.Check, stringResource(R.string.state_selected), Modifier.size(22.dp), LocalAccent.current)
                        IconButton(Icons.More, stringResource(R.string.remote_menu), { editing = key }, tint = Ink.muted)
                    },
                )
            }
            item { SectionTitle(stringResource(if (saved.isEmpty()) R.string.radio_first else R.string.ir_add_remote), Modifier.padding(top = if (saved.isEmpty()) 4.dp else 24.dp, bottom = 8.dp)) }
            item { ListRow(stringResource(R.string.radio_record), onRecord, icon = Icons.Waves, detail = stringResource(R.string.radio_record_detail)) }
            item {
                ListRow(stringResource(R.string.ir_import), { picker.launch(arrayOf("*/*")) }, icon = Icons.Import, detail = stringResource(R.string.radio_import_detail))
                importNote?.let { Text(stringResource(it), Modifier.padding(start = 60.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = Type.small, color = Ink.danger) }
            }
            item {
                SectionTitle(stringResource(R.string.radio_power), Modifier.padding(top = 24.dp, bottom = 8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(R.string.radio_power_low, R.string.radio_power_mid, R.string.radio_power_high).forEachIndexed { i, name ->
                        Chip(stringResource(name), power == i, { radio.setPower(i) })
                    }
                }
                Text(stringResource(R.string.radio_limits), Modifier.padding(top = 12.dp), style = Type.small, color = Ink.faint)
            }
        }
    }
    editing?.let { KeySheet(app, it) { editing = null } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun KeySheet(app: AppContainer, key: RadioKey, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf(key.name) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    val favourites by app.device.panel.favourites.collectAsStateWithLifecycle()
    val favourite = Favourite(key.id)
    ModalBottomSheet(onDismiss, containerColor = Ink.sheet, contentColor = Ink.text) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TextInput(name, { name = it }, stringResource(R.string.radio_name), icon = Icons.Edit)
            if (name.trim() != key.name && name.isNotBlank()) PrimaryButton(stringResource(R.string.save), {
                scope.launch {
                    app.radioKeys.rename(key.id, name)
                    onDismiss()
                }
            }, Modifier.fillMaxWidth())
            if (key.signal.sendable) {
                val on = favourite in favourites.orEmpty()
                ListRow(
                    stringResource(if (on) R.string.panel_favourite_remove else R.string.panel_favourite_add), { app.device.panel.toggle(favourite) },
                    icon = Icons.Star, detail = stringResource(R.string.panel_favourites_detail), end = {},
                )
            }
            if (deleting) {
                Text(stringResource(R.string.remote_delete_confirm, key.name), style = Type.body, color = Ink.muted)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    QuietButton(stringResource(R.string.cancel), { deleting = false }, Modifier.weight(1f))
                    QuietButton(stringResource(R.string.delete), {
                        scope.launch {
                            app.radioKeys.delete(key.id)
                            onDismiss()
                        }
                    }, Modifier.weight(1f), color = Ink.danger)
                }
            } else {
                QuietButton(stringResource(R.string.delete), { deleting = true }, Modifier.fillMaxWidth(), Icons.Trash, Ink.danger)
            }
        }
    }
}

private val bands = listOf(433_920_000, 434_420_000, 868_350_000, 315_000_000)

@Composable
fun RecordScreen(app: AppContainer, onBack: () -> Unit) {
    val radio = app.device.radio
    val state by radio.recording.collectAsStateWithLifecycle()
    val device by app.session.state.collectAsStateWithLifecycle()
    var hz by rememberSaveable { mutableIntStateOf(bands.first()) }
    DisposableEffect(radio) { onDispose { radio.stopListening() } }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(stringResource(R.string.radio_record), onBack, stringResource(R.string.back))
        AnimatedContent(state, contentKey = { it is Recording.Done || it is Recording.Rolling }, label = "record") { now ->
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(top = 8.dp, bottom = DomeSpace),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                when (now) {
                    is Recording.Done -> Recorded(app, now.signal, { radio.listen(hz) }, onBack)
                    Recording.Rolling -> {
                        SectionTitle(stringResource(R.string.radio_rolling))
                        Text(stringResource(R.string.radio_rolling_detail), style = Type.body, color = Ink.muted)
                        QuietButton(stringResource(R.string.learn_again), { radio.listen(hz) }, Modifier.fillMaxWidth())
                    }
                    else -> {
                        SectionTitle(stringResource(R.string.radio_record_title))
                        Text(stringResource(R.string.radio_record_how), style = Type.body, color = Ink.muted)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            bands.forEach { band ->
                                Chip(megahertz(band), hz == band, {
                                    hz = band
                                    if (now is Recording.Listening || now is Recording.Once) radio.listen(band)
                                })
                            }
                        }
                        if (now is Recording.Listening || now is Recording.Once) Hearing(radio, now)
                        else {
                            if (now == Recording.Nothing) Text(stringResource(R.string.radio_nothing), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = Type.body, color = Ink.danger)
                            PrimaryButton(stringResource(R.string.learn_start), { radio.listen(hz) }, Modifier.fillMaxWidth(), Icons.Waves, enabled = device is DeviceState.Ready)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Hearing(radio: RadioController, state: Recording) {
    val level by radio.level.collectAsStateWithLifecycle()
    Card {
        Text(
            stringResource(if (state is Recording.Once) R.string.radio_again else R.string.radio_listening),
            Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = Type.item, color = LocalAccent.current,
        )
        if (state is Recording.Once) Pulses(state.signal)
        Meter(((level ?: -110) + 110) / 70f)
        Text(stringResource(R.string.radio_dbm, level ?: -110), style = Type.small, color = Ink.muted)
    }
    QuietButton(stringResource(R.string.cancel), radio::stopListening, Modifier.fillMaxWidth())
}

@Composable
private fun Recorded(app: AppContainer, signal: RadioSignal, onAgain: () -> Unit, onSaved: () -> Unit) {
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    SectionTitle(stringResource(R.string.radio_recorded))
    Card {
        Text(megahertz(signal.hz), style = Type.item, color = LocalAccent.current)
        Pulses(signal)
        Text(stringResource(R.string.learn_raw, signal.raw.size / 2), style = Type.small, color = Ink.muted)
    }
    if (!signal.sendable) Text(stringResource(R.string.problem_band), style = Type.body, color = Ink.muted)
    TextInput(name, { name = it }, stringResource(R.string.radio_name), icon = Icons.Edit)
    PrimaryButton(stringResource(R.string.save), {
        if (!saving) {
            saving = true
            scope.launch {
                val saved = app.radioKeys.add(name, signal)
                saving = false
                if (saved == null) return@launch
                if (signal.sendable) app.device.radio.select(saved)
                onSaved()
            }
        }
    }, Modifier.fillMaxWidth(), enabled = name.isNotBlank())
    QuietButton(stringResource(R.string.learn_again), onAgain, Modifier.fillMaxWidth())
}

/** The code itself: high is on, low is off. */
@Composable
private fun Pulses(signal: RadioSignal) {
    val accent = LocalAccent.current
    Canvas(Modifier.fillMaxWidth().height(44.dp)) {
        val raw = signal.raw.dropLast(1).take(120)
        val total = raw.sum().toFloat().coerceAtLeast(1f)
        val stroke = 1.5.dp.toPx()
        var x = 0f
        raw.forEachIndexed { i, us ->
            val next = x + us / total * size.width
            val y = if (i % 2 == 0) stroke else size.height - stroke
            drawLine(accent, Offset(x, y), Offset(next, y), stroke)
            drawLine(accent.copy(alpha = 0.6f), Offset(next, stroke), Offset(next, size.height - stroke), stroke)
            x = next
        }
    }
}

private const val MAX_IMPORT_BYTES = 1024 * 1024
