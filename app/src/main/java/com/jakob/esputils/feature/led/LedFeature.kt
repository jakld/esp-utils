package com.jakob.esputils.feature.led

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.jakob.esputils.AppContainer
import com.jakob.esputils.R
import com.jakob.esputils.device.Device
import com.jakob.esputils.device.LedMode
import com.jakob.esputils.feature.Feature
import com.jakob.esputils.ui.components.Icons
import com.jakob.esputils.ui.stage.Scene

object LedFeature : Feature {
    override val route = "led"
    override val title = R.string.led_title
    override val icon get() = Icons.Led
    override val capability = "led"

    @Composable
    override fun scene(device: Device) = Scene.LED

    @Composable
    override fun status(device: Device): String {
        val config by device.led.config.collectAsStateWithLifecycle()
        return stringResource(config.mode.title())
    }

    override fun NavGraphBuilder.screens(nav: NavController, app: AppContainer) {
        composable("led") { LedScreen(app.led, app.device.kind, onBack = { nav.popBackStack() }) }
    }
}

fun LedMode.title(): Int = when (this) {
    LedMode.ON -> R.string.led_mode_on
    LedMode.DIP -> R.string.led_mode_dip
    LedMode.FLASH -> R.string.led_mode_flash
}
