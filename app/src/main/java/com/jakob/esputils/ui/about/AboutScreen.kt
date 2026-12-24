package com.jakob.esputils.ui.about

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.jakob.esputils.BuildConfig
import com.jakob.esputils.R
import com.jakob.esputils.ui.components.ListRow
import com.jakob.esputils.ui.components.SectionTitle
import com.jakob.esputils.ui.components.TopBar
import com.jakob.esputils.ui.stage.DomeSpace
import com.jakob.esputils.ui.theme.Ink
import com.jakob.esputils.ui.theme.Type
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Something this app contains. [text] is a file in assets/licenses. */
private class Part(val name: String, @param:StringRes val what: Int, val license: String, val text: String?)

private val parts = listOf(
    Part("EspUtils", R.string.about_app, "GPL-3.0", "GPL-3.0.txt"),
    Part("Filament", R.string.about_filament, "Apache 2.0", "Apache-2.0.txt"),
    Part("AndroidX, Jetpack Compose, Kotlin", R.string.about_android, "Apache 2.0", "Apache-2.0.txt"),
    Part("Space Grotesk", R.string.about_font, "OFL 1.1", "SpaceGrotesk-OFL.txt"),
    Part("Inter", R.string.about_font, "OFL 1.1", "Inter-OFL.txt"),
    Part("Flipper-IRDB", R.string.about_codes, "CC0", null),
)

@Composable
fun AboutScreen(onBack: () -> Unit) {
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(open != null) { open = null }
    val part = parts.firstOrNull { it.name == open }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(part?.name ?: stringResource(R.string.about_title), { if (part != null) open = null else onBack() }, stringResource(R.string.back))
        if (part?.text != null) LicenseText(part.text) else LazyColumn(contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = DomeSpace)) {
            item {
                Text(stringResource(R.string.about_version, BuildConfig.VERSION_NAME), style = Type.body, color = Ink.muted)
                Text(stringResource(R.string.about_offline), Modifier.padding(top = 4.dp), style = Type.body, color = Ink.muted)
                SectionTitle(stringResource(R.string.about_parts), Modifier.padding(top = 28.dp, bottom = 8.dp))
            }
            items(parts, key = { it.name }) {
                val detail = stringResource(it.what) + ", " + it.license
                if (it.text != null) ListRow(it.name, { open = it.name }, detail = detail) else ListRow(it.name, {}, detail = detail, end = {})
            }
        }
    }
}

@Composable
private fun LicenseText(file: String) {
    val context = LocalContext.current
    val paragraphs by produceState(emptyList<String>(), file) {
        value = withContext(Dispatchers.IO) { context.assets.open("licenses/$file").bufferedReader().readText().split(Regex("\n\\s*\n")) }
    }
    LazyColumn(contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = DomeSpace)) {
        // The files are wrapped for a terminal, the phone breaks lines itself.
        items(paragraphs) { Text(it.trim().replace(Regex("\\s*\n\\s*"), " "), Modifier.padding(bottom = 12.dp), style = Type.small, color = Ink.muted) }
    }
}
