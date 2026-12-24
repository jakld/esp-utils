package com.jakob.esputils.feature.input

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
import com.jakob.esputils.feature.Feature
import com.jakob.esputils.ui.components.Icons
import com.jakob.esputils.ui.stage.StageState
import com.jakob.esputils.ui.stage.Scene

object InputFeature : Feature {
    override val route = "input"
    override val title = R.string.input_title
    override val tile = R.string.input_short
    override val icon get() = Icons.Keyboard
    override val capability = "hid"

    @Composable
    override fun scene(device: Device): Scene {
        val hid by device.input.hid.collectAsStateWithLifecycle()
        val switching by device.input.switching.collectAsStateWithLifecycle()
        return if (hid.on && switching == null) Scene.HIDDEN else Scene.LED
    }

    @Composable
    override fun status(device: Device): String =
        stringResource(if (isActive(device)) R.string.input_status_on else R.string.input_status_off)

    @Composable
    override fun isActive(device: Device): Boolean {
        val hid by device.input.hid.collectAsStateWithLifecycle()
        return hid.on
    }

    override fun turnOff(device: Device) = device.input.setMode(false)

    @Composable
    override fun Dome(app: AppContainer, stage: StageState, modifier: Modifier) = InputDome(app, stage, modifier)

    override fun NavGraphBuilder.screens(nav: NavController, app: AppContainer) {
        composable("input") { InputScreen(app, onBack = { nav.popBackStack() }) }
    }
}
