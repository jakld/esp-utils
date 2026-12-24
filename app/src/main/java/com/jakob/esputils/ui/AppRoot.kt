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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.jakob.esputils.AppContainer
import com.jakob.esputils.R
import com.jakob.esputils.device.DeviceState
import com.jakob.esputils.device.LinkState
import com.jakob.esputils.feature.features
import com.jakob.esputils.ui.about.AboutScreen
import com.jakob.esputils.ui.home.HomeScreen
import com.jakob.esputils.ui.stage.Backdrop
import com.jakob.esputils.ui.stage.DevicePresence
import com.jakob.esputils.ui.stage.DeviceStage
import com.jakob.esputils.ui.stage.DomeSpace
import com.jakob.esputils.ui.stage.LocalStage
import com.jakob.esputils.ui.stage.Scene
import com.jakob.esputils.ui.stage.SearchHint
import com.jakob.esputils.ui.stage.SignalDome
import com.jakob.esputils.ui.stage.Waves
import com.jakob.esputils.ui.stage.rememberStageState
import com.jakob.esputils.ui.stage.rippled
import com.jakob.esputils.ui.theme.EspUtilsTheme
import com.jakob.esputils.ui.theme.Ink
import com.jakob.esputils.ui.theme.LocalMotion
import kotlinx.coroutines.flow.merge

private const val HOME = "home"
private const val ABOUT = "about"

@Composable
fun AppRoot(app: AppContainer) {
    val device = app.device
    val led by device.led.config.collectAsStateWithLifecycle()
    EspUtilsTheme(Color(0xFF000000 or led.color.toLong())) {
        val stage = rememberStageState(LocalMotion.current)
        app.devices.values.forEach { key(it.kind) { DevicePresence(app, stage, it) } }

        val state by device.session.state.collectAsStateWithLifecycle()
        val switching by device.input.switching.collectAsStateWithLifecycle()
        val connected = state is DeviceState.Ready || switching != null
        val reason = (state as? DeviceState.Offline)?.reason.takeIf { !connected }
        val context = LocalContext.current
        LaunchedEffect(Unit) {
            merge(app.library.failures, app.snippets.failures, app.radioKeys.failures).collect {
                Toast.makeText(context, R.string.storage_failed, Toast.LENGTH_LONG).show()
            }
        }

        val nav = rememberNavController()
        val entry by nav.currentBackStackEntryAsState()
        val route = entry?.destination?.route ?: HOME
        val open = features.firstOrNull { route.substringBefore('/') == it.route }
        val scene = open?.scene(device) ?: if (route == ABOUT) Scene.HIDDEN else Scene.HOME
        LaunchedEffect(scene) { stage.scene = scene }
        // The start screen does this itself, but after a restart another one may be the first.
        LaunchedEffect(device.kind, route) { if (route != HOME) stage.page = device.kind.ordinal.toFloat() }

        Box(Modifier.fillMaxSize().background(Ink.background)) {
            Backdrop(stage)
            Box(Modifier.fillMaxSize().rippled(stage)) {
                DeviceStage(stage, askForPress = reason == LinkState.PRESS_BUTTON || reason == LinkState.HOLD_BUTTON)
                CompositionLocalProvider(LocalStage provides stage) {
                    NavHost(
                        nav, HOME, Modifier.fillMaxSize(),
                        // Screens grow out of the port and sink back into it.
                        enterTransition = { fadeIn(tween(260, 60)) + scaleIn(tween(340, easing = FastOutSlowInEasing), 0.94f, TransformOrigin(0.5f, 1f)) },
                        exitTransition = { fadeOut(tween(140)) },
                        popEnterTransition = { fadeIn(tween(260, 60)) },
                        popExitTransition = { fadeOut(tween(180)) + scaleOut(tween(240), 0.94f, TransformOrigin(0.5f, 1f)) },
                    ) {
                        composable(HOME) { if (app.loaded) HomeScreen(app, stage, { nav.navigate(ABOUT) }) { nav.navigate(it.route) } }
                        composable(ABOUT) { AboutScreen { nav.popBackStack() } }
                        features.forEach { feature -> with(feature) { screens(nav, app) } }
                    }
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
            if (connected && route != ABOUT) {
                val place = Modifier.align(Alignment.BottomCenter)
                key(device.kind) { if (open != null) open.Dome(app, stage, place) else SignalDome(app, stage, place) }
            }
        }
    }
}
