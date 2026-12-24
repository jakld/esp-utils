package com.jakob.esputils.feature.radio

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.jakob.esputils.AppContainer
import com.jakob.esputils.R
import com.jakob.esputils.device.Device
import com.jakob.esputils.device.DeviceKind
import com.jakob.esputils.feature.Feature
import com.jakob.esputils.ui.components.Icons
import com.jakob.esputils.ui.stage.RadioDome
import com.jakob.esputils.ui.stage.StageState

object RadioFeature : Feature {
    override val route = "radio"
    override val title = R.string.radio_title
    override val icon get() = Icons.Antenna
    override val capability = "sub"
    override val only = DeviceKind.T_EMBED

    @Composable
    override fun status(device: Device): String {
        val keys by device.radioKeys.keys.collectAsStateWithLifecycle()
        val count = keys.orEmpty().size
        return if (count == 0) stringResource(R.string.radio_status_empty) else pluralStringResource(R.plurals.radio_status_keys, count, count)
    }

    @Composable
    override fun Dome(app: AppContainer, stage: StageState, modifier: Modifier) = RadioDome(app, stage, modifier)

    override fun NavGraphBuilder.screens(nav: NavController, app: AppContainer) {
        composable("radio") { RadioScreen(app, { nav.popBackStack() }, onRecord = { nav.navigate("radio/record") }) }
        composable("radio/record") { RecordScreen(app) { nav.popBackStack() } }
    }
}
