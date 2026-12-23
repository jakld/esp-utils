package com.jakob.esputils.feature.ir

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.jakob.esputils.AppContainer
import com.jakob.esputils.R
import com.jakob.esputils.ui.components.Chip
import com.jakob.esputils.ui.components.Icons
import com.jakob.esputils.ui.components.ListRow
import com.jakob.esputils.ui.components.TextInput
import com.jakob.esputils.ui.components.TopBar
import com.jakob.esputils.ui.stage.DomeSpace
import com.jakob.esputils.ui.theme.Ink
import com.jakob.esputils.ui.theme.Type

val databaseCategories = listOf(RemoteCategory.TV, RemoteCategory.AUDIO, RemoteCategory.PROJECTOR, RemoteCategory.LIGHT)

@Composable
fun RemoteCategoryChips(selected: RemoteCategory, options: List<RemoteCategory>, modifier: Modifier = Modifier, onSelect: (RemoteCategory) -> Unit) {
    val scroll = rememberScrollState()
    // The row is wider than most phones: keeps the selected chip in view.
    LaunchedEffect(selected, scroll.maxValue) {
        if (scroll.maxValue < Int.MAX_VALUE) scroll.animateScrollTo(scroll.maxValue * options.indexOf(selected).coerceAtLeast(0) / (options.size - 1).coerceAtLeast(1))
    }
    Row(modifier.horizontalScroll(scroll), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { Chip(stringResource(it.title()), it == selected, { onSelect(it) }, icon = it.icon()) }
    }
}

@Composable
fun DatabaseScreen(app: AppContainer, onBack: () -> Unit, onOpen: (DbRemote) -> Unit) {
    val index by produceState(emptyList<DbRemote>()) { value = app.database.index() }
    var category by rememberSaveable { mutableStateOf(RemoteCategory.TV) }
    var brand by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    BackHandler(brand != null) { brand = null }

    val words = query.lowercase().split(' ').filter { it.isNotBlank() }
    val matches = remember(index, category, brand, query) {
        index.filter { remote ->
            remote.category == category && (brand == null || remote.brand == brand) &&
                words.all { it in "${remote.brand} ${remote.model}".lowercase() }
        }
    }
    val brands = remember(matches) { matches.groupBy { it.brand }.toList() }
    val showModels = brand != null || (words.isNotEmpty() && (brands.size == 1 || matches.size <= 30))

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(brand ?: stringResource(R.string.ir_database), { if (brand != null) brand = null else onBack() }, stringResource(R.string.back))
        Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TextInput(query, { query = it }, stringResource(R.string.database_hint), icon = Icons.Search, imeAction = ImeAction.Search)
        }
        if (brand == null) RemoteCategoryChips(category, databaseCategories, Modifier.padding(start = 24.dp, bottom = 4.dp)) { category = it }
        LazyColumn(contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 4.dp, bottom = DomeSpace)) {
            if (index.isNotEmpty() && matches.isEmpty()) {
                item { Text(stringResource(R.string.database_empty), Modifier.padding(vertical = 24.dp), style = Type.body, color = Ink.muted) }
            }
            if (showModels) {
                items(matches, key = { "${it.file}/${it.model}" }) { remote ->
                    ListRow(
                        if (brand == null) "${remote.brand} ${remote.model}" else remote.model, { onOpen(remote) },
                        detail = pluralStringResource(R.plurals.ir_buttons, remote.buttons, remote.buttons),
                    )
                }
            } else {
                items(brands, key = { it.first }) { (name, remotes) ->
                    // No detour through a list with a single entry.
                    val only = remotes.singleOrNull()
                    ListRow(
                        name, { if (only != null) onOpen(only) else brand = name },
                        detail = only?.model ?: pluralStringResource(R.plurals.database_models, remotes.size, remotes.size),
                    )
                }
            }
        }
    }
}
