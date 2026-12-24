package com.jakob.esputils.feature.nfc

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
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
import com.jakob.esputils.ui.stage.ActionDome
import com.jakob.esputils.ui.stage.StageState

object NfcFeature : Feature {
    override val route = "nfc"
    override val title = R.string.nfc_title
    override val icon get() = Icons.Tag
    override val capability = "nfc"
    override val only = DeviceKind.T_EMBED

    @Composable
    override fun status(device: Device): String = stringResource(if (isActive(device)) R.string.nfc_showing else R.string.nfc_status)

    @Composable
    override fun isActive(device: Device): Boolean {
        val state by device.nfc.state.collectAsStateWithLifecycle()
        return state is NfcState.Showing
    }

    override fun turnOff(device: Device) = device.nfc.stop()

    @Composable
    override fun Dome(app: AppContainer, stage: StageState, modifier: Modifier) {
        val nfc = app.device.nfc
        val state by nfc.state.collectAsStateWithLifecycle()
        val busy = state is NfcState.Scanning || state is NfcState.Writing || state is NfcState.Showing
        ActionDome(stage, if (busy) Icons.Stop else Icons.Tag, stringResource(if (busy) R.string.stop else R.string.nfc_scan), modifier, running = busy) {
            if (busy) nfc.stop() else nfc.scan()
        }
    }

    override fun NavGraphBuilder.screens(nav: NavController, app: AppContainer) {
        composable("nfc") { NfcScreen(app) { nav.popBackStack() } }
    }
}
