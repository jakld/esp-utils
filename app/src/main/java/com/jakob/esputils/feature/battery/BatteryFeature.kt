package com.jakob.esputils.feature.battery

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import com.jakob.esputils.device.PowerState
import com.jakob.esputils.feature.Feature
import com.jakob.esputils.ui.components.Card
import com.jakob.esputils.ui.components.Chip
import com.jakob.esputils.ui.components.Icons
import com.jakob.esputils.ui.components.Meter
import com.jakob.esputils.ui.components.QuietButton
import com.jakob.esputils.ui.components.SectionTitle
import com.jakob.esputils.ui.components.TopBar
import com.jakob.esputils.ui.stage.DomeSpace
import com.jakob.esputils.ui.theme.Ink
import com.jakob.esputils.ui.theme.Type
import kotlin.math.abs

object BatteryFeature : Feature {
    override val route = "battery"
    override val title = R.string.battery_title
    override val icon get() = Icons.Battery
    override val capability = "power"
    override val only = DeviceKind.T_EMBED
    override val inHeadline = true

    @Composable
    override fun status(device: Device): String {
        val state by device.battery.state.collectAsStateWithLifecycle()
        return state?.percent?.let { stringResource(R.string.home_battery, it) } ?: stringResource(R.string.battery_title)
    }

    override fun NavGraphBuilder.screens(nav: NavController, app: AppContainer) {
        composable("battery") { BatteryScreen(app) { nav.popBackStack() } }
    }
}

@Composable
private fun BatteryScreen(app: AppContainer, onBack: () -> Unit) {
    val battery = app.device.battery
    val state by battery.state.collectAsStateWithLifecycle()
    var leaving by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(stringResource(R.string.battery_title), onBack, stringResource(R.string.back))
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(top = 8.dp, bottom = DomeSpace),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            val now = state
            if (now == null) {
                Text(stringResource(R.string.needs_device, app.device.kind.shortName), style = Type.body, color = Ink.muted)
                return@Column
            }
            Card {
                Text(now.percent?.let { stringResource(R.string.battery_percent, it) } ?: "?", style = Type.hero, color = Ink.text)
                Meter((now.percent ?: 0) / 100f)
                Text(describe(now), style = Type.body, color = Ink.muted)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Value(R.string.battery_voltage, stringResource(R.string.battery_volt, now.millivolts / 1000f), Modifier.weight(1f))
                Value(if (now.milliamps >= 0) R.string.battery_in else R.string.battery_out, "${abs(now.milliamps)} mA", Modifier.weight(1f))
            }
            SectionTitle(stringResource(R.string.battery_sleep), Modifier.padding(top = 10.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0, 5, 15, 30, 60).forEach { minutes ->
                    Chip(if (minutes == 0) stringResource(R.string.battery_never) else pluralStringResource(R.plurals.battery_minutes, minutes, minutes), now.sleepMinutes == minutes, { battery.setSleep(minutes) })
                }
            }
            Text(stringResource(R.string.battery_sleep_detail), style = Type.small, color = Ink.muted)
            if (leaving) {
                Text(stringResource(R.string.battery_off_detail), style = Type.body, color = Ink.muted)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    QuietButton(stringResource(R.string.cancel), { leaving = false }, Modifier.weight(1f))
                    QuietButton(stringResource(R.string.battery_off), {
                        leaving = false
                        battery.turnOff()
                    }, Modifier.weight(1f), color = Ink.danger)
                }
            } else {
                QuietButton(stringResource(R.string.battery_off), { leaving = true }, Modifier.fillMaxWidth().padding(top = 6.dp), Icons.Power)
            }
        }
    }
}

@Composable
private fun describe(state: PowerState): String {
    val time = state.minutes?.takeIf { it > 0 }?.let { stringResource(R.string.battery_time, it / 60, it % 60) }
    return when {
        state.full -> stringResource(R.string.battery_full)
        state.charging -> if (time != null) stringResource(R.string.battery_charging_time, time) else stringResource(R.string.battery_charging)
        state.usb -> stringResource(R.string.battery_usb)
        time != null -> stringResource(R.string.battery_left, time)
        else -> stringResource(R.string.battery_running)
    }
}

@Composable
private fun Value(label: Int, value: String, modifier: Modifier) {
    Card(modifier) {
        Text(value, style = Type.title, color = Ink.text)
        Text(stringResource(label), style = Type.small, color = Ink.muted)
    }
}
