package com.jakob.esputils.ui.home

import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jakob.esputils.AppContainer
import com.jakob.esputils.R
import com.jakob.esputils.device.DeviceState
import com.jakob.esputils.device.LinkState
import com.jakob.esputils.device.bluetoothPermissions
import com.jakob.esputils.feature.Feature
import com.jakob.esputils.feature.features
import com.jakob.esputils.ui.components.CardShape
import com.jakob.esputils.ui.components.IconButton
import com.jakob.esputils.ui.components.IconTile
import com.jakob.esputils.ui.components.Icons
import com.jakob.esputils.ui.components.QuietButton
import com.jakob.esputils.ui.components.pressable
import com.jakob.esputils.ui.theme.Ink
import com.jakob.esputils.ui.theme.LocalAccent
import com.jakob.esputils.ui.theme.Type
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(app: AppContainer, state: DeviceState, onOpen: (Feature) -> Unit) {
    val atPhone by app.usb.atPhone.collectAsStateWithLifecycle()
    val switching by app.input.switching.collectAsStateWithLifecycle()
    // Plugged in here, but silent on the radio: most likely it still runs the firmware for USB.
    var silent by remember { mutableStateOf(false) }
    LaunchedEffect(atPhone, state) {
        silent = false
        if (atPhone && state == DeviceState.Offline(LinkState.SEARCHING)) {
            delay(SILENT_AFTER_MS)
            silent = true
        }
    }
    Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 24.dp)) {
        Spacer(Modifier.height(16.dp))
        AnimatedContent(
            Headline(state, silent, switching != null),
            contentKey = { it.key },
            transitionSpec = { (fadeIn(tween(320, 90)) + slideInVertically(tween(420, 60)) { it / 4 }) togetherWith fadeOut(tween(140)) },
            label = "headline",
        ) { current ->
            Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
                val ready = (current.state as? DeviceState.Ready)?.takeIf { !current.switching }
                val (title, detail) = current.texts()
                Text(stringResource(title), Modifier.semantics { heading() }, style = Type.hero, color = Ink.text)
                Text(
                    if (ready != null) stringResource(detail, ready.info.firmware) else stringResource(detail),
                    Modifier.padding(top = 6.dp), style = Type.body, color = Ink.muted,
                )
                if (!current.switching) HelpButton(app, current.state)
            }
        }
        Spacer(Modifier.height(18.dp))
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            features.chunked(2).forEach { row ->
                Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { feature -> FeatureCard(app, feature, state, row.size == 1, { onOpen(feature) }, Modifier.weight(1f).fillMaxHeight()) }
                }
            }
        }
    }
}

private data class Headline(val state: DeviceState, val silent: Boolean, val switching: Boolean) {
    /** Another firmware version is no reason to animate the text. */
    val key: Any get() = if (switching) "switching" else if (state is DeviceState.Ready) "ready" else this

    fun texts(): Pair<Int, Int> = if (switching) R.string.input_switching to R.string.input_switching_detail else when (state) {
        is DeviceState.Ready -> R.string.home_ready to R.string.home_ready_detail
        DeviceState.WrongFirmware -> R.string.home_firmware to R.string.home_firmware_detail
        is DeviceState.Offline -> when (state.reason) {
            LinkState.BLUETOOTH_OFF -> R.string.home_bluetooth to R.string.home_bluetooth_detail
            LinkState.NEEDS_PERMISSION -> R.string.home_permission to R.string.home_permission_detail
            LinkState.LOCATION_OFF -> R.string.home_location to R.string.home_location_detail
            LinkState.SEARCHING -> if (silent) R.string.home_firmware to R.string.home_silent_detail else R.string.home_search to R.string.home_search_detail
            LinkState.PRESS_BUTTON -> R.string.home_press to R.string.home_press_detail
            LinkState.HOLD_BUTTON -> R.string.home_hold to R.string.home_hold_detail
            LinkState.PAIRING -> R.string.home_pairing to R.string.home_pairing_detail
            LinkState.PAIRING_FAILED -> R.string.home_pairing_failed to R.string.home_pairing_failed_detail
            LinkState.FORGOTTEN -> R.string.home_forgotten to R.string.home_forgotten_detail
            LinkState.CONNECTING, LinkState.OPEN -> R.string.home_connecting to R.string.home_connecting_detail
        }
    }
}

/** The one thing that helps right now, if there is one. */
@Composable
private fun HelpButton(app: AppContainer, state: DeviceState) {
    val context = LocalContext.current
    fun open(intent: Intent) {
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, R.string.home_no_settings, Toast.LENGTH_LONG).show()
        }
    }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
        app.session.retry()
        // Android stops asking after two refusals. Then only its settings help.
        val asksAgain = (context as? Activity)?.let { activity -> bluetoothPermissions.any(activity::shouldShowRequestPermissionRationale) } ?: false
        if (answers.isNotEmpty() && answers.values.none { it } && !asksAgain) {
            open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
        }
    }
    val (label, action) = when (state) {
        DeviceState.WrongFirmware -> R.string.home_retry to app.session::retry
        is DeviceState.Offline -> when (state.reason) {
            LinkState.NEEDS_PERMISSION -> R.string.home_allow to { permissions.launch(bluetoothPermissions) }
            LinkState.BLUETOOTH_OFF -> R.string.home_turn_on to { open(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) }
            LinkState.LOCATION_OFF -> R.string.home_settings to { open(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
            LinkState.FORGOTTEN -> R.string.home_settings to { open(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
            LinkState.PAIRING_FAILED -> R.string.home_retry to app.session::retry
            else -> return
        }
        is DeviceState.Ready -> return
    }
    QuietButton(stringResource(label), action, Modifier.padding(top = 12.dp))
}

@Composable
private fun FeatureCard(app: AppContainer, feature: Feature, state: DeviceState, wide: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val supported = state !is DeviceState.Ready || feature.capability in state.info.capabilities
    val active = feature.isActive(app)
    val accent = LocalAccent.current
    val line by animateColorAsState(if (active) accent else Ink.line, label = "line")
    val glow by animateColorAsState(if (active) lerp(Ink.raised, accent, 0.28f) else Ink.raised, label = "glow")
    val frame = modifier
        .pressable(onClick, enabled = supported)
        .clip(CardShape)
        .background(Brush.verticalGradient(listOf(glow, Ink.surface)))
        .border(1.dp, line, CardShape)

    @Composable
    fun Texts() {
        Text(stringResource(feature.title), style = Type.title, color = if (supported) Ink.text else Ink.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            if (supported) feature.status(app) else stringResource(R.string.home_unsupported),
            style = Type.small, color = Ink.muted, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }
    if (wide) {
        Row(frame.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            IconTile(feature.icon)
            Column(Modifier.weight(1f)) { Texts() }
            if (active) IconButton(Icons.Power, stringResource(R.string.input_turn_off), { feature.turnOff(app) }, tint = accent, filled = true)
        }
    } else {
        Column(frame.padding(16.dp)) {
            IconTile(feature.icon)
            Spacer(Modifier.height(12.dp))
            Texts()
        }
    }
}

private const val SILENT_AFTER_MS = 9_000L
