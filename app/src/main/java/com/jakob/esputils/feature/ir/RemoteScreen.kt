package com.jakob.esputils.feature.ir

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jakob.esputils.AppContainer
import com.jakob.esputils.R
import com.jakob.esputils.ir.IrButton
import com.jakob.esputils.ui.components.IconButton
import com.jakob.esputils.ui.components.Icons
import com.jakob.esputils.ui.components.ListRow
import com.jakob.esputils.ui.components.PrimaryButton
import com.jakob.esputils.ui.components.QuietButton
import com.jakob.esputils.ui.components.TextInput
import com.jakob.esputils.ui.components.TopBar
import com.jakob.esputils.ui.stage.DomeSpace
import com.jakob.esputils.ui.theme.Ink
import com.jakob.esputils.ui.theme.Type
import kotlinx.coroutines.launch

@Composable
fun SavedRemoteScreen(app: AppContainer, id: String, onBack: () -> Unit) {
    val remotes by app.library.remotes.collectAsStateWithLifecycle()
    val stored = remotes?.firstOrNull { it.id == id }
    // Once deleted, the last version stays visible while the screen moves away.
    var shown by remember { mutableStateOf(stored) }
    LaunchedEffect(stored, remotes == null) { if (stored != null) shown = stored else if (remotes != null) onBack() }
    val remote = stored ?: shown ?: return
    var menu by rememberSaveable { mutableStateOf(false) }
    RemoteLayout(app, remote, saved = true, onBack) { IconButton(Icons.More, stringResource(R.string.remote_menu), { menu = true }) }
    if (menu && stored != null) RemoteMenu(app, remote) { menu = false }
}

/** A remote from the database: everything works, but it is only kept when saved. */
@Composable
fun PreviewScreen(app: AppContainer, category: RemoteCategory, file: String, model: String, onBack: () -> Unit, onSaved: (Remote) -> Unit) {
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    val remote by produceState<Remote?>(null, file, model) {
        val entry = app.database.index().firstOrNull { it.category == category && it.file == file && it.model == model } ?: return@produceState
        value = Remote("preview", "${entry.brand} ${entry.model}".take(RemoteLibrary.MAX_NAME), category, RemoteLibrary.unique(app.database.buttons(entry)))
    }
    RemoteLayout(app, remote ?: return, saved = false, onBack) {
        PrimaryButton(stringResource(R.string.save), {
            if (!saving) {
                saving = true
                scope.launch {
                    val saved = remote?.let { app.library.add(it.name, it.category, it.buttons) }
                    saving = false
                    if (saved != null) {
                        // What was tried here stays selected, now as part of the saved remote.
                        val current = app.ir.selection.value
                        val button = saved.buttons.filter { it.code == current?.code }.let { same -> same.firstOrNull { it.name == current?.button } ?: same.firstOrNull() }
                        if (button != null) app.ir.select(Selection(button.name, saved.name, button.code, saved.id))
                        onSaved(saved)
                    }
                }
            }
        })
    }
}

@Composable
private fun RemoteLayout(app: AppContainer, remote: Remote, saved: Boolean, onBack: () -> Unit, action: @Composable () -> Unit) {
    val selection by app.ir.selection.collectAsStateWithLifecycle()
    fun selectionFor(button: IrButton) = Selection(button.name, remote.name, button.code, remote.id.takeIf { saved })
    val actions = KeypadActions(
        selected = selection?.takeIf { if (saved) it.remoteId == remote.id else it.remoteId == null && it.source == remote.name }?.button,
        press = { app.ir.press(selectionFor(it)) },
        release = app.ir::release,
        tap = { app.ir.tap(selectionFor(it)) },
    )
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(remote.name, onBack, stringResource(R.string.back)) { action() }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(16.dp))
            Keypad(remote, actions)
            Spacer(Modifier.height(DomeSpace + 16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RemoteMenu(app: AppContainer, remote: Remote, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var name by rememberSaveable { mutableStateOf(remote.name) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf(false) }
    ModalBottomSheet(onDismiss, containerColor = Ink.sheet, contentColor = Ink.text) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (editing) {
                Text(stringResource(R.string.remote_edit_buttons), style = Type.title)
                remote.buttons.forEach { button ->
                    ListRow(labelFor(button.name), {}, end = {
                        IconButton(Icons.Trash, stringResource(R.string.remote_delete_button, button.name), {
                            scope.launch { app.library.update(remote.id) { it.copy(buttons = it.buttons - button) } }
                        }, tint = Ink.muted)
                    })
                }
                return@Column
            }
            TextInput(name, { name = it }, stringResource(R.string.remote_name), icon = Icons.Edit)
            if (name.trim() != remote.name && name.isNotBlank()) {
                PrimaryButton(stringResource(R.string.save), {
                    scope.launch {
                        app.library.update(remote.id) { it.copy(name = name) }
                        onDismiss()
                    }
                }, Modifier.fillMaxWidth())
            }
            RemoteCategoryChips(remote.category, RemoteCategory.entries) { category -> scope.launch { app.library.update(remote.id) { it.copy(category = category) } } }
            ListRow(stringResource(R.string.remote_edit_buttons), { editing = true }, icon = Icons.Edit)
            ListRow(stringResource(R.string.remote_share), {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TITLE, "${remote.name}.ir").putExtra(Intent.EXTRA_TEXT, app.library.text(remote))
                context.startActivity(Intent.createChooser(send, null))
            }, icon = Icons.Share, detail = stringResource(R.string.remote_share_detail))
            if (deleting) {
                Text(stringResource(R.string.remote_delete_confirm, remote.name), style = Type.body, color = Ink.muted)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    QuietButton(stringResource(R.string.cancel), { deleting = false }, Modifier.weight(1f))
                    QuietButton(stringResource(R.string.delete), {
                        // The screen closes itself when the remote is gone.
                        scope.launch { app.library.delete(remote.id) }
                    }, Modifier.weight(1f), color = Ink.danger)
                }
            } else {
                QuietButton(stringResource(R.string.remote_delete), { deleting = true }, Modifier.fillMaxWidth(), Icons.Trash, Ink.danger)
            }
        }
    }
}
