package com.jakob.esputils.feature.spectrum

import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.jakob.esputils.AppContainer
import com.jakob.esputils.R
import com.jakob.esputils.device.Device
import com.jakob.esputils.device.DeviceState
import com.jakob.esputils.feature.Feature
import com.jakob.esputils.feature.radio.megahertz
import com.jakob.esputils.ui.components.Card
import com.jakob.esputils.ui.components.Chip
import com.jakob.esputils.ui.components.Icons
import com.jakob.esputils.ui.components.Levels
import com.jakob.esputils.ui.components.ListRow
import com.jakob.esputils.ui.components.Meter
import com.jakob.esputils.ui.components.TopBar
import com.jakob.esputils.ui.stage.ActionDome
import com.jakob.esputils.ui.stage.DomeSpace
import com.jakob.esputils.ui.stage.StageState
import com.jakob.esputils.ui.theme.Ink
import com.jakob.esputils.ui.theme.LocalAccent
import com.jakob.esputils.ui.theme.Type

object SpectrumFeature : Feature {
    override val route = "spectrum"
    override val title = R.string.spectrum_title
    override val icon get() = Icons.Bars
    override val capability = "wifi"

    @Composable
    override fun status(device: Device): String = stringResource(R.string.spectrum_status)

    @Composable
    override fun Dome(app: AppContainer, stage: StageState, modifier: Modifier) {
        val device = app.device
        val tab by device.spectrum.tab.collectAsStateWithLifecycle()
        val running = running(device, tab)
        val searching by device.spectrum.searching.collectAsStateWithLifecycle()
        if (tab == SpectrumTab.WIFI) {
            ActionDome(stage, Icons.Search, stringResource(if (searching) R.string.home_search else R.string.spectrum_search), modifier, running = searching, enabled = !searching, device.spectrum::searchWifi)
        } else {
            ActionDome(stage, if (running) Icons.Stop else Icons.Bars, stringResource(if (running) R.string.stop else R.string.start), modifier, running) {
                if (running) stop(device) else if (tab == SpectrumTab.AIR) device.spectrum.scan() else device.radio.scan(tab.from, tab.to)
            }
        }
    }

    override fun NavGraphBuilder.screens(nav: NavController, app: AppContainer) {
        composable("spectrum") { SpectrumScreen(app.device) { nav.popBackStack() } }
    }
}

@Composable
private fun running(device: Device, tab: SpectrumTab): Boolean {
    val channels by device.spectrum.channels.collectAsStateWithLifecycle()
    val band by device.radio.spectrum.collectAsStateWithLifecycle()
    return if (tab == SpectrumTab.AIR) channels != null else band != null
}

private fun stop(device: Device) {
    device.spectrum.stop()
    if (SpectrumTab.BAND_433.isIn(device.kind)) device.radio.stopScan()
}

@Composable
private fun SpectrumScreen(device: Device, onBack: () -> Unit) {
    val tab by device.spectrum.tab.collectAsStateWithLifecycle()
    val state by device.session.state.collectAsStateWithLifecycle()
    val notBuiltIn = stringResource(R.string.home_not_built_in, device.kind.shortName)
    DisposableEffect(device) { onDispose { stop(device) } }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(stringResource(R.string.spectrum_title), onBack, stringResource(R.string.back))
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SpectrumTab.entries.forEach { entry ->
                val name = when (entry) {
                    SpectrumTab.AIR -> R.string.spectrum_air
                    SpectrumTab.WIFI -> R.string.spectrum_wifi
                    SpectrumTab.BAND_433 -> R.string.spectrum_433
                    SpectrumTab.BAND_868 -> R.string.spectrum_868
                }
                val now = state
                val supported = entry.isIn(device.kind) && (now !is DeviceState.Ready || entry.capability in now.info.capabilities)
                Chip(
                    stringResource(name), tab == entry, {
                        if (tab != entry) stop(device)
                        device.spectrum.tab.value = entry
                    },
                    if (supported) Modifier else Modifier.semantics { stateDescription = notBuiltIn }, enabled = supported,
                )
            }
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(top = 16.dp, bottom = DomeSpace),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            when (tab) {
                SpectrumTab.AIR -> Air(device.spectrum)
                SpectrumTab.WIFI -> Networks(device.spectrum)
                else -> Band(device)
            }
        }
    }
}

/** A graph with what is written below it: left end, middle, right end. */
@Composable
private fun Graph(levels: List<Float>, from: String, middle: String, to: String) {
    Card {
        Levels(levels, stringResource(R.string.spectrum_title), Modifier.height(220.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf(from, middle, to).forEach { Text(it, style = Type.small, color = Ink.muted) }
        }
    }
}

@Composable
private fun Air(spectrum: SpectrumController) {
    val channels by spectrum.channels.collectAsStateWithLifecycle()
    val levels = channels
    Graph(levels ?: List(126) { 0f }, "2400", "2462", "2525 MHz")
    if (levels != null) {
        // Where Wi-Fi has its three separate channels.
        val best = listOf(1, 6, 11).minBy { channel -> (channel * 5 + 7 - 10..channel * 5 + 7 + 10).sumOf { levels.getOrElse(it) { 0f }.toDouble() } }
        Text(stringResource(R.string.spectrum_quiet, best), style = Type.item, color = LocalAccent.current)
    }
    Text(stringResource(R.string.spectrum_air_detail), style = Type.body, color = Ink.muted)
}

@Composable
private fun Band(device: Device) {
    val tab by device.spectrum.tab.collectAsStateWithLifecycle()
    val band by device.radio.spectrum.collectAsStateWithLifecycle()
    val from = band?.from ?: tab.from
    val to = band?.to ?: tab.to
    Graph(
        band?.dbm?.map { (it + 110) / 70f } ?: List(96) { 0f },
        megahertz(from), "", megahertz(to),
    )
    val loudest = band?.dbm?.withIndex()?.maxByOrNull { it.value }
    if (loudest != null) Text(
        stringResource(R.string.spectrum_loudest, megahertz((from + (to - from).toLong() * loudest.index / (band?.dbm.orEmpty().size - 1).coerceAtLeast(1)).toInt()), loudest.value),
        style = Type.item, color = LocalAccent.current,
    )
    Text(stringResource(R.string.spectrum_band_detail), style = Type.body, color = Ink.muted)
}

@Composable
private fun Networks(spectrum: SpectrumController) {
    val nets by spectrum.nets.collectAsStateWithLifecycle()
    val found = nets
    if (found.isNullOrEmpty()) {
        Text(stringResource(if (found == null) R.string.spectrum_wifi_detail else R.string.spectrum_wifi_none), style = Type.body, color = Ink.muted)
        return
    }
    // How many networks share each channel, louder ones count more.
    val busy = List(14) { i -> found.filter { it.channel == i + 1 }.sumOf { ((it.dbm + 100) / 60.0).coerceIn(0.05, 1.0) }.toFloat() }
    val most = busy.max().coerceAtLeast(0.01f)
    Card {
        Levels(busy.map { it / most }, stringResource(R.string.spectrum_wifi), Modifier.height(90.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf(R.string.spectrum_channel to 1, R.string.spectrum_channel to 14).forEach { (text, channel) -> Text(stringResource(text, channel), style = Type.small, color = Ink.muted) }
        }
    }
    found.forEach { net ->
        Column {
            ListRow(
                net.ssid.ifEmpty { stringResource(R.string.spectrum_hidden) }, {}, icon = Icons.Waves,
                detail = stringResource(R.string.spectrum_channel, net.channel) + ", " + net.security,
                end = { Text(stringResource(R.string.radio_dbm, net.dbm), style = Type.small, color = Ink.muted) },
            )
            Meter((net.dbm + 95) / 60f, Modifier.padding(start = 60.dp).height(4.dp))
            Spacer(Modifier.height(4.dp))
        }
    }
}
