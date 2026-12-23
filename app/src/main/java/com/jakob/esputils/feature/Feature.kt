package com.jakob.esputils.feature

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import com.jakob.esputils.AppContainer
import com.jakob.esputils.feature.input.InputFeature
import com.jakob.esputils.feature.ir.IrFeature
import com.jakob.esputils.feature.led.LedFeature
import com.jakob.esputils.ui.stage.Scene

/**
 * One thing the device can do. To add another: implement this in its own package, add it to [features],
 * and have the firmware report the [capability].
 */
interface Feature {
    /** Also the start route. All other routes of the feature begin with it. */
    val route: String

    @get:StringRes
    val title: Int
    val icon: ImageVector

    /** What the firmware must list in `caps`; without it the feature is shown as unavailable. */
    val capability: String

    /** Where the device model is while this feature is open. */
    @Composable
    fun scene(app: AppContainer): Scene = Scene.HIDDEN

    /** One line for the start screen. */
    @Composable
    fun status(app: AppContainer): String

    /** Runs on after its screen is closed. The start screen then shows it, with a button for [turnOff]. */
    @Composable
    fun isActive(app: AppContainer): Boolean = false
    fun turnOff(app: AppContainer) = Unit

    fun NavGraphBuilder.screens(nav: NavController, app: AppContainer)
}

val features: List<Feature> = listOf(IrFeature, LedFeature, InputFeature)
