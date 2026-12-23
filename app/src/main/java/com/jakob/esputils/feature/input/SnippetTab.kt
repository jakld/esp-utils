package com.jakob.esputils.feature.input

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jakob.esputils.AppContainer
import com.jakob.esputils.R
import com.jakob.esputils.ui.components.IconButton
import com.jakob.esputils.ui.components.Icons
import com.jakob.esputils.ui.components.ListRow
import com.jakob.esputils.ui.components.PrimaryButton
import com.jakob.esputils.ui.components.QuietButton
import com.jakob.esputils.ui.components.TextArea
import com.jakob.esputils.ui.components.TextInput
import com.jakob.esputils.ui.stage.DomeSpace
import com.jakob.esputils.ui.theme.Ink
import com.jakob.esputils.ui.theme.Type
import kotlinx.coroutines.launch

/** Saved texts. A tap types one on the computer. */
@Composable
fun SnippetTab(app: AppContainer) {
    val input = app.input
    val snippets by app.snippets.snippets.collectAsStateWithLifecycle()
    val layout by input.layout.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<Snippet?>(null) }
    var skipped by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { if (app.snippets.snippets.value == null) app.snippets.load() }

    val all = snippets ?: return
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 24.dp, end = 12.dp, top = 12.dp, bottom = DomeSpace)) {
        if (skipped.isNotEmpty()) item {
            Text(
                stringResource(R.string.keyboard_skipped, skipped), Modifier.padding(bottom = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                style = Type.small, color = Ink.danger,
            )
        }
        items(all, key = { it.id }) { snippet ->
            val oneLine = snippet.text.replace('\n', ' ')
            ListRow(
                snippet.name.ifEmpty { oneLine },
                onClick = {
                    val typed = layout.type(snippet.text)
                    skipped = typed.skipped.distinct().joinToString(" ")
                    input.type(typed.strokes)
                },
                Modifier.animateItem(), detail = oneLine.takeIf { snippet.name.isNotEmpty() }, icon = Icons.Text,
                end = { IconButton(Icons.Edit, stringResource(R.string.text_edit), { editing = snippet }, tint = Ink.muted) },
            )
        }
        item { ListRow(stringResource(R.string.text_new), { editing = Snippet("", "", "") }, icon = Icons.Plus, end = {}) }
        item { Text(stringResource(R.string.text_note, layout.shortName), Modifier.padding(top = 12.dp, end = 12.dp), style = Type.small, color = Ink.faint) }
    }
    editing?.let { SnippetSheet(app.snippets, it) { editing = null } }
}

private val com.jakob.esputils.hid.KeyboardLayout.shortName: String
    get() = if (this == com.jakob.esputils.hid.KeyboardLayout.GERMAN) "DE" else "US"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SnippetSheet(store: SnippetStore, snippet: Snippet, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf(snippet.name) }
    var text by rememberSaveable { mutableStateOf(snippet.text) }
    ModalBottomSheet(
        onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Ink.sheet, contentColor = Ink.text,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // Only the fields scroll, so "Save" stays above the phone's keyboard.
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(if (snippet.id.isEmpty()) R.string.text_new else R.string.text_edit), style = Type.title)
                TextInput(name, { name = it }, stringResource(R.string.text_name))
                TextArea(text, { text = it.take(SnippetStore.MAX_TEXT) }, stringResource(R.string.text_content))
                Text(stringResource(R.string.text_storage), style = Type.small, color = Ink.faint)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (snippet.id.isNotEmpty()) QuietButton(stringResource(R.string.delete), {
                    scope.launch {
                        store.delete(snippet.id)
                        onDismiss()
                    }
                }, Modifier.weight(1f), color = Ink.danger)
                PrimaryButton(stringResource(R.string.save), {
                    scope.launch {
                        store.save(snippet.id.ifEmpty { null }, name, text)
                        onDismiss()
                    }
                }, Modifier.weight(1f), enabled = text.isNotEmpty())
            }
        }
    }
}
