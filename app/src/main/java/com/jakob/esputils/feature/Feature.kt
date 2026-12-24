package com.jakob.esputils.feature

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import com.jakob.esputils.AppContainer
import com.jakob.esputils.device.Device
import com.jakob.esputils.device.DeviceKind
import com.jakob.esputils.feature.battery.BatteryFeature
import com.jakob.esputils.feature.files.FilesFeature
import com.jakob.esputils.feature.input.InputFeature
import com.jakob.esputils.feature.ir.IrFeature
import com.jakob.esputils.feature.led.LedFeature
import com.jakob.esputils.feature.nfc.NfcFeature
import com.jakob.esputils.feature.panel.PanelFeature
import com.jakob.esputils.feature.radio.RadioFeature
import com.jakob.esputils.feature.sound.SoundFeature
import com.jakob.esputils.feature.spectrum.SpectrumFeature
import com.jakob.esputils.ui.stage.IrDome
import com.jakob.esputils.ui.stage.Scene
import com.jakob.esputils.ui.stage.StageState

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

    /** A shorter name for small tiles. */
    val tile: Int get() = title

    /** What the firmware must list in `caps`; without it the feature is shown as unavailable. */
    val capability: String

    /** Set for a module that only this device has. The others show it as well, but cannot open it. */
    val only: DeviceKind? get() = null

    fun isIn(kind: DeviceKind): Boolean = only == null || only == kind

    /** Shown at the top of the start screen instead of as a tile. */
    val inHeadline: Boolean get() = false

    /** Where the device model is while this feature is open. */
    @Composable
    fun scene(device: Device): Scene = Scene.HIDDEN

    /** One line for the start screen. */
    @Composable
    fun status(device: Device): String

    /** Runs on after its screen is closed. The start screen then shows it, with a button for [turnOff]. */
    @Composable
    fun isActive(device: Device): Boolean = false
    fun turnOff(device: Device) = Unit

    /** What the half circle at the port does while this feature is open: its main action. */
    @Composable
    fun Dome(app: AppContainer, stage: StageState, modifier: Modifier) = IrDome(app, stage, modifier)

    fun NavGraphBuilder.screens(nav: NavController, app: AppContainer)
}

val features: List<Feature> = listOf(
    IrFeature, RadioFeature, NfcFeature, LedFeature, InputFeature, SpectrumFeature, SoundFeature, FilesFeature, PanelFeature, BatteryFeature,
)
