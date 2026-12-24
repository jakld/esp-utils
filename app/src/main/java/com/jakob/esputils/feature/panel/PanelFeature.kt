package com.jakob.esputils.feature.panel

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.jakob.esputils.AppContainer
import com.jakob.esputils.R
import com.jakob.esputils.device.Device
import com.jakob.esputils.device.DeviceKind
import com.jakob.esputils.device.KnobMode
import com.jakob.esputils.feature.Feature
import com.jakob.esputils.feature.ir.iconFor
import com.jakob.esputils.feature.ir.labelFor
import com.jakob.esputils.ui.components.Chip
import com.jakob.esputils.ui.components.IconButton
import com.jakob.esputils.ui.components.Icons
import com.jakob.esputils.ui.components.LightSlider
import com.jakob.esputils.ui.components.ListRow
import com.jakob.esputils.ui.components.SectionTitle
import com.jakob.esputils.ui.components.TextInput
import com.jakob.esputils.ui.components.TopBar
import com.jakob.esputils.ui.stage.DomeSpace
import com.jakob.esputils.ui.theme.Ink
import com.jakob.esputils.ui.theme.LocalAccent
import com.jakob.esputils.ui.theme.Type
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

object PanelFeature : Feature {
    override val route = "panel"
    override val title = R.string.panel_title
    override val icon get() = Icons.Display
    override val capability = "screen"
    override val only = DeviceKind.T_EMBED

    @Composable
    override fun status(device: Device): String {
        val favourites by device.panel.favourites.collectAsStateWithLifecycle()
        val count = favourites.orEmpty().size
        return if (count == 0) stringResource(R.string.panel_status) else pluralStringResource(R.plurals.panel_status_favourites, count, count)
    }

    override fun NavGraphBuilder.screens(nav: NavController, app: AppContainer) {
        composable("panel") { PanelScreen(app) { nav.popBackStack() } }
    }
}

@Composable
private fun PanelScreen(app: AppContainer, onBack: () -> Unit) {
    val panel = app.device.panel
    val config by panel.config.collectAsStateWithLifecycle()
    val knob by panel.knob.collectAsStateWithLifecycle()
    val favourites by panel.favourites.collectAsStateWithLifecycle()
    val remotes by app.library.remotes.collectAsStateWithLifecycle()
    val keys by app.radioKeys.keys.collectAsStateWithLifecycle()
    var adding by rememberSaveable { mutableStateOf(false) }
    var text by rememberSaveable(config.text) { mutableStateOf(config.text) }
    LaunchedEffect(text) {
        if (text == config.text) return@LaunchedEffect
        delay(500)
        panel.setText(text)
    }
    val typed by rememberUpdatedState(text)
    DisposableEffect(panel) { onDispose { if (typed != panel.config.value.text) panel.setText(typed) } }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(stringResource(R.string.panel_title), onBack, stringResource(R.string.back))
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(top = 8.dp, bottom = DomeSpace),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            LightSlider((config.brightness - 1) / 15f, {
                val level = 1 + (it * 15).roundToInt()
                if (level != config.brightness) panel.setBrightness(level)
            }, stringResource(R.string.led_brightness), Icons.Sun)
            TextInput(text, { text = it }, stringResource(R.string.panel_text), icon = Icons.Text, max = PanelController.MAX_TEXT)

            SectionTitle(stringResource(R.string.panel_knob), Modifier.padding(top = 14.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KnobMode.entries.forEach { mode ->
                    val name = when (mode) {
                        KnobMode.VOLUME -> R.string.panel_knob_volume
                        KnobMode.SCROLL -> R.string.panel_knob_scroll
                        KnobMode.SLIDES -> R.string.panel_knob_slides
                    }
                    Chip(stringResource(name), knob == mode, { panel.setKnob(mode) })
                }
            }
            Text(stringResource(R.string.panel_knob_detail), style = Type.small, color = Ink.muted)

            SectionTitle(stringResource(R.string.panel_favourites), Modifier.padding(top = 14.dp))
            Text(stringResource(R.string.panel_favourites_detail), style = Type.small, color = Ink.muted)
            favourites.orEmpty().forEach { favourite ->
                val radio = keys?.firstOrNull { it.id == favourite.source }
                val remote = remotes?.firstOrNull { it.id == favourite.source }
                // A deleted signal disappears from the device as well.
                if (radio == null && remote?.buttons?.any { it.name == favourite.button } != true) return@forEach
                ListRow(
                    radio?.name ?: labelFor(favourite.button), {}, icon = if (radio != null) Icons.Antenna else iconFor(favourite.button) ?: Icons.Remote,
                    detail = remote?.name ?: stringResource(R.string.radio_title),
                    end = { IconButton(Icons.Close, stringResource(R.string.panel_favourite_remove), { panel.toggle(favourite) }, tint = Ink.muted) },
                )
            }
            ListRow(stringResource(R.string.panel_favourite_add), { adding = true }, icon = Icons.Plus, end = {})
        }
    }
    if (adding) Picker(app) { adding = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Picker(app: AppContainer, onDismiss: () -> Unit) {
    val panel = app.device.panel
    val favourites by panel.favourites.collectAsStateWithLifecycle()
    val remotes by app.library.remotes.collectAsStateWithLifecycle()
    val keys by app.radioKeys.keys.collectAsStateWithLifecycle()
    val sendable = keys.orEmpty().filter { it.signal.sendable }

    @Composable
    fun Row(favourite: Favourite, name: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
        val on = favourite in favourites.orEmpty()
        ListRow(name, { panel.toggle(favourite) }, icon = icon, end = {
            if (on) Icon(Icons.Check, stringResource(R.string.state_selected), Modifier.size(22.dp), LocalAccent.current)
        })
    }
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Ink.sheet, contentColor = Ink.text) {
        LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 24.dp)) {
            if (remotes.isNullOrEmpty() && sendable.isEmpty()) item { Text(stringResource(R.string.panel_nothing), style = Type.body, color = Ink.muted) }
            if (sendable.isNotEmpty()) item { SectionTitle(stringResource(R.string.radio_title), Modifier.padding(vertical = 8.dp)) }
            items(sendable, key = { it.id }) { Row(Favourite(it.id), it.name, Icons.Antenna) }
            remotes.orEmpty().forEach { remote ->
                item(key = remote.id) { SectionTitle(remote.name, Modifier.padding(top = 16.dp, bottom = 8.dp)) }
                items(remote.buttons, key = { remote.id + "/" + it.name }) { Row(Favourite(remote.id, it.name), labelFor(it.name), iconFor(it.name) ?: Icons.Remote) }
            }
        }
    }
}
