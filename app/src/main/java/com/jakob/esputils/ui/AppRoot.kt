package com.jakob.esputils.ui

import android.widget.Toast
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.jakob.esputils.AppContainer
import com.jakob.esputils.device.DeviceMessage
import com.jakob.esputils.device.DeviceState
import com.jakob.esputils.device.LinkState
import com.jakob.esputils.device.SendSource
import com.jakob.esputils.feature.features
import com.jakob.esputils.feature.input.InputDome
import com.jakob.esputils.feature.input.InputFeature
import com.jakob.esputils.ui.home.HomeScreen
import com.jakob.esputils.ui.stage.Backdrop
import com.jakob.esputils.ui.stage.DeviceStage
import com.jakob.esputils.ui.stage.DomeSpace
import com.jakob.esputils.ui.stage.SearchHint
import com.jakob.esputils.ui.stage.Scene
import com.jakob.esputils.ui.stage.SendDome
import com.jakob.esputils.ui.stage.Waves
import com.jakob.esputils.ui.stage.rememberStageState
import com.jakob.esputils.R
import com.jakob.esputils.ui.stage.rippled
import com.jakob.esputils.ui.theme.EspUtilsTheme
import com.jakob.esputils.ui.theme.Ink
import com.jakob.esputils.ui.theme.LocalMotion
import kotlinx.coroutines.delay

private const val HOME = "home"
private const val WAVE_INTERVAL_MS = 330L

@Composable
fun AppRoot(app: AppContainer) {
    val led by app.led.config.collectAsStateWithLifecycle()
    EspUtilsTheme(Color(0xFF000000 or led.color.toLong())) {
        val motion = LocalMotion.current
        val haptics = LocalHapticFeedback.current
        val stage = rememberStageState(motion)
        val device by app.session.state.collectAsStateWithLifecycle()
        val selection by app.ir.selection.collectAsStateWithLifecycle()
        val sending by app.ir.sending.collectAsStateWithLifecycle()
        var buttonDown by remember { mutableStateOf(false) }
        val atPhone by app.usb.atPhone.collectAsStateWithLifecycle()
        val switching by app.input.switching.collectAsStateWithLifecycle()
        val ready = device is DeviceState.Ready
        // The device restarts to change its role. That is expected and no reason to put the lights out.
        val connected = ready || switching != null
        val reason = (device as? DeviceState.Offline)?.reason.takeIf { !connected }

        LaunchedEffect(connected, atPhone) {
            stage.show(connected, atPhone, motion) { haptics.performHapticFeedback(HapticFeedbackType.Confirm) }
        }
        LaunchedEffect(Unit) {
            app.session.events.collect { event ->
                if (event is DeviceMessage.Button) {
                    buttonDown = event.down
                    if (event.down) haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                }
                // Very short signals would be over before the effect below notices them.
                if (event is DeviceMessage.SendStarted && motion) stage.wave()
            }
        }
        LaunchedEffect(ready) { if (!ready) buttonDown = false }
        val context = LocalContext.current
        LaunchedEffect(Unit) {
            app.library.failures.collect { Toast.makeText(context, R.string.storage_failed, Toast.LENGTH_LONG).show() }
        }
        LaunchedEffect(Unit) {
            app.snippets.failures.collect { Toast.makeText(context, R.string.storage_failed, Toast.LENGTH_LONG).show() }
        }
        LaunchedEffect(Unit) {
            app.input.switchFailed.collect { Toast.makeText(context, R.string.input_failed, Toast.LENGTH_LONG).show() }
        }
        LaunchedEffect(sending != null) {
            if (sending == null || !motion) return@LaunchedEffect
            while (true) {
                delay(WAVE_INTERVAL_MS)
                stage.wave(0.7f)
            }
        }

        val nav = rememberNavController()
        val entry by nav.currentBackStackEntryAsState()
        val route = entry?.destination?.route ?: HOME
        val open = features.firstOrNull { route.startsWith(it.route) }
        val scene = open?.scene(app) ?: Scene.HOME
        LaunchedEffect(scene) { stage.scene = scene }

        Box(Modifier.fillMaxSize().background(Ink.background)) {
            Backdrop(stage)
            Box(Modifier.fillMaxSize().rippled(stage)) {
                DeviceStage(stage, led, sending != null, buttonDown, askForPress = reason == LinkState.PRESS_BUTTON || reason == LinkState.HOLD_BUTTON)
                NavHost(
                    nav, HOME, Modifier.fillMaxSize(),
                    // Screens grow out of the port and sink back into it.
                    enterTransition = { fadeIn(tween(260, 60)) + scaleIn(tween(340, easing = FastOutSlowInEasing), 0.94f, TransformOrigin(0.5f, 1f)) },
                    exitTransition = { fadeOut(tween(140)) },
                    popEnterTransition = { fadeIn(tween(260, 60)) },
                    popExitTransition = { fadeOut(tween(180)) + scaleOut(tween(240), 0.94f, TransformOrigin(0.5f, 1f)) },
                ) {
                    composable(HOME) { HomeScreen(app, device) { nav.navigate(it.route) } }
                    features.forEach { feature -> with(feature) { screens(nav, app) } }
                }
            }
            // Lists fade out before they reach the send button.
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(DomeSpace)
                    .graphicsLayer { alpha = if (scene == Scene.HOME) 0f else 1f }
                    .background(Brush.verticalGradient(0f to Color.Transparent, 0.55f to Ink.background.copy(alpha = 0.92f), 1f to Ink.background)),
            )
            Waves(stage)
            SearchHint(stage, searching = reason == LinkState.SEARCHING || reason == LinkState.CONNECTING || reason == LinkState.PAIRING)
            if (open == InputFeature && connected) {
                InputDome(app, stage, Modifier.align(Alignment.BottomCenter))
            } else if (connected) {
                SendDome(
                    stage, selection, active = sending == SendSource.BUTTON || buttonDown,
                    onPress = { app.ir.press() }, onRelease = app.ir::release, onTap = { app.ir.tap() },
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
    }
}
