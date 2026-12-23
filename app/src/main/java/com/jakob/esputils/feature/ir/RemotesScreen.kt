package com.jakob.esputils.feature.ir

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jakob.esputils.AppContainer
import com.jakob.esputils.R
import com.jakob.esputils.ir.IrFile
import com.jakob.esputils.ui.components.Icons
import com.jakob.esputils.ui.components.ListRow
import com.jakob.esputils.ui.components.TopBar
import com.jakob.esputils.ui.stage.DomeSpace
import com.jakob.esputils.ui.theme.Ink
import com.jakob.esputils.ui.theme.Type
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MAX_IMPORT_BYTES = 2 * 1024 * 1024

@Composable
fun RemotesScreen(
    app: AppContainer,
    onBack: () -> Unit,
    onOpen: (Remote) -> Unit,
    onDatabase: () -> Unit,
    onSearch: () -> Unit,
    onLearn: () -> Unit,
    onImported: (Remote) -> Unit,
) {
    val remotes by app.library.remotes.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var importFailed by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch {
            val file = withContext(Dispatchers.IO) { runCatching { read(context.contentResolver, uri) }.getOrNull() }
            importFailed = file == null
            if (file != null) app.library.add(file.first, RemoteCategory.OTHER, file.second)?.let(onImported)
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(stringResource(R.string.ir_title), onBack, stringResource(R.string.back))
        val saved = remotes ?: return@Column
        LazyColumn(contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 12.dp, bottom = DomeSpace)) {
            items(saved, key = { it.id }) { remote ->
                ListRow(
                    remote.name, { onOpen(remote) }, Modifier.animateItem(), icon = remote.category.icon(),
                    detail = pluralStringResource(R.plurals.ir_buttons, remote.buttons.size, remote.buttons.size),
                )
            }
            item {
                Text(
                    stringResource(if (saved.isEmpty()) R.string.ir_first_remote else R.string.ir_add_remote),
                    Modifier.padding(top = if (saved.isEmpty()) 4.dp else 28.dp, bottom = 8.dp).semantics { heading() },
                    style = Type.title, color = Ink.text,
                )
            }
            item { ListRow(stringResource(R.string.ir_database), onDatabase, icon = Icons.Library, detail = stringResource(R.string.ir_database_detail)) }
            item { ListRow(stringResource(R.string.ir_search), onSearch, icon = Icons.Radar, detail = stringResource(R.string.ir_search_detail)) }
            item { ListRow(stringResource(R.string.ir_learn), onLearn, icon = Icons.Waves, detail = stringResource(R.string.ir_learn_detail)) }
            item {
                ListRow(stringResource(R.string.ir_import), { picker.launch(arrayOf("*/*")) }, icon = Icons.Import, detail = stringResource(R.string.ir_import_detail))
                if (importFailed) Text(
                    stringResource(R.string.ir_import_failed), Modifier.padding(start = 60.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    style = Type.small, color = Ink.danger,
                )
            }
        }
    }
}

/** File name and buttons, or null if there is nothing usable in it. */
private fun read(resolver: android.content.ContentResolver, uri: Uri): Pair<String, List<com.jakob.esputils.ir.IrButton>>? {
    val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    val text = resolver.openInputStream(uri)?.use { input ->
        val bytes = ByteArray(MAX_IMPORT_BYTES)
        var size = 0
        while (size < bytes.size) {
            val n = input.read(bytes, size, bytes.size - size)
            if (n < 0) break
            size += n
        }
        String(bytes, 0, size)
    } ?: return null
    val buttons = IrFile.parse(text).buttons
    return if (buttons.isEmpty()) null else (name ?: "Import").substringBeforeLast('.').replace('_', ' ') to buttons
}
