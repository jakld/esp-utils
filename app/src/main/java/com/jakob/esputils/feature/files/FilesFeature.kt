package com.jakob.esputils.feature.files

import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.jakob.esputils.AppContainer
import com.jakob.esputils.R
import com.jakob.esputils.data.DocumentInfo
import com.jakob.esputils.data.documentInfo
import com.jakob.esputils.device.Device
import com.jakob.esputils.device.DeviceKind
import com.jakob.esputils.device.DeviceState
import com.jakob.esputils.feature.Feature
import com.jakob.esputils.ui.components.Card
import com.jakob.esputils.ui.components.Icons
import com.jakob.esputils.ui.components.ListRow
import com.jakob.esputils.ui.components.Meter
import com.jakob.esputils.ui.components.Problem
import com.jakob.esputils.ui.components.QuietButton
import com.jakob.esputils.ui.components.TopBar
import com.jakob.esputils.ui.stage.ActionDome
import com.jakob.esputils.ui.stage.DomeSpace
import com.jakob.esputils.ui.stage.StageState
import com.jakob.esputils.ui.theme.Ink
import com.jakob.esputils.ui.theme.LocalAccent
import com.jakob.esputils.ui.theme.Type
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object FilesFeature : Feature {
    override val route = "files"
    override val title = R.string.files_title
    override val icon get() = Icons.Folder
    override val capability = "sd"
    override val only = DeviceKind.T_EMBED

    @Composable
    override fun status(device: Device): String = stringResource(R.string.files_status)

    @Composable
    override fun Dome(app: AppContainer, stage: StageState, modifier: Modifier) {
        val card = app.device.card
        val state by card.state.collectAsStateWithLifecycle()
        val transfer by card.transfer.collectAsStateWithLifecycle()
        val resolver = LocalContext.current.contentResolver
        val scope = rememberCoroutineScope()
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            if (uri != null) scope.launch {
                val info = withContext(Dispatchers.IO) { documentInfo(resolver, uri) } ?: DocumentInfo("file", 0)
                card.store(info.name, info.size) { resolver.openInputStream(uri) }
            }
        }
        if (transfer != null) ActionDome(stage, Icons.Close, stringResource(R.string.cancel), modifier, running = true, onClick = card::cancel)
        else ActionDome(stage, Icons.Plus, stringResource(R.string.files_add), modifier, enabled = state is CardState.Open) { picker.launch(arrayOf("*/*")) }
    }

    override fun NavGraphBuilder.screens(nav: NavController, app: AppContainer) {
        composable("files") { FilesScreen(app) { nav.popBackStack() } }
    }
}

@Composable
private fun FilesScreen(app: AppContainer, onBack: () -> Unit) {
    val card = app.device.card
    val state by card.state.collectAsStateWithLifecycle()
    val space by card.space.collectAsStateWithLifecycle()
    val transfer by card.transfer.collectAsStateWithLifecycle()
    val problem by card.problem.collectAsStateWithLifecycle()
    val device by app.session.state.collectAsStateWithLifecycle()
    var chosen by remember { mutableStateOf<Pair<String, CardEntry>?>(null) }
    var path by rememberSaveable { mutableStateOf("/") }
    fun open(to: String) {
        path = to
        card.forgetProblem()
        card.open(to)
    }
    LaunchedEffect(device is DeviceState.Ready) { if (device is DeviceState.Ready) card.open(path) }
    LaunchedEffect(state) { (state as? CardState.Open)?.let { path = it.path } }
    val up = { open(path.substringBeforeLast('/').ifEmpty { "/" }) }
    BackHandler(enabled = path != "/") { up() }
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(
            if (path == "/") stringResource(R.string.files_title) else path.substringAfterLast('/'),
            { if (path == "/") onBack() else up() }, stringResource(R.string.back),
        )
        LazyColumn(contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 4.dp, bottom = DomeSpace)) {
            item {
                Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    transfer?.let { move ->
                        Card {
                            Text(stringResource(if (move.upload) R.string.files_storing else R.string.files_fetching, move.name), style = Type.item, color = LocalAccent.current)
                            Meter(move.done)
                        }
                    }
                    Problem(problem)
                    if (path == "/") space?.let {
                        Text(
                            stringResource(R.string.files_space, Formatter.formatShortFileSize(context, (it.total - it.used) * MB), Formatter.formatShortFileSize(context, it.total * MB)),
                            style = Type.small, color = Ink.muted,
                        )
                    }
                }
            }
            when (val now = state) {
                CardState.Loading -> item { Text(stringResource(if (device is DeviceState.Ready) R.string.files_loading else R.string.problem_offline), style = Type.body, color = Ink.muted) }
                is CardState.Failed -> item { Problem(now.code) }
                is CardState.Open -> {
                    if (now.entries.isEmpty()) item { Text(stringResource(R.string.files_empty), style = Type.body, color = Ink.muted) }
                    items(now.entries, key = { it.name }) { entry ->
                        val full = now.path.trimEnd('/') + "/" + entry.name
                        ListRow(
                            entry.name, { if (entry.size == null) open(full) else chosen = full to entry }, Modifier.animateItem(),
                            detail = entry.size?.let { Formatter.formatShortFileSize(context, it) }, icon = if (entry.size == null) Icons.Folder else Icons.File,
                        )
                    }
                }
            }
            item { Text(stringResource(R.string.files_note, FilesController.HOME), Modifier.padding(top = 16.dp), style = Type.small, color = Ink.faint) }
        }
    }
    chosen?.let { (full, entry) -> FileSheet(app, full, entry) { chosen = null } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FileSheet(app: AppContainer, path: String, entry: CardEntry, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val card = app.device.card
    var deleting by rememberSaveable { mutableStateOf(false) }
    val target = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri: Uri? ->
        if (uri != null) card.fetch(path, { context.contentResolver.openOutputStream(uri, "wt") })
        onDismiss()
    }
    ModalBottomSheet(onDismiss, containerColor = Ink.sheet, contentColor = Ink.text) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(entry.name, style = Type.title)
            Text(Formatter.formatShortFileSize(context, entry.size ?: 0), style = Type.small, color = Ink.muted)
            ListRow(stringResource(R.string.files_fetch), { target.launch(entry.name) }, icon = Icons.Import, detail = stringResource(R.string.files_fetch_detail), end = {})
            if (entry.name.endsWith(".wav", ignoreCase = true)) ListRow(stringResource(R.string.sound_play), {
                app.device.sound.play(path)
                onDismiss()
            }, icon = Icons.Play, end = {})
            if (!path.startsWith(FilesController.HOME + "/")) return@Column
            if (deleting) {
                Text(stringResource(R.string.remote_delete_confirm, entry.name), style = Type.body, color = Ink.muted)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    QuietButton(stringResource(R.string.cancel), { deleting = false }, Modifier.weight(1f))
                    QuietButton(stringResource(R.string.delete), {
                        card.delete(path)
                        onDismiss()
                    }, Modifier.weight(1f), color = Ink.danger)
                }
            } else {
                QuietButton(stringResource(R.string.delete), { deleting = true }, Modifier.fillMaxWidth(), Icons.Trash, Ink.danger)
            }
        }
    }
}

private const val MB = 1_000_000L
