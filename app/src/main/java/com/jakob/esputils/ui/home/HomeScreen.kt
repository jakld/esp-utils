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
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jakob.esputils.AppContainer
import com.jakob.esputils.R
import com.jakob.esputils.device.Device
import com.jakob.esputils.device.DeviceKind
import com.jakob.esputils.device.DeviceState
import com.jakob.esputils.device.LinkState
import com.jakob.esputils.device.bluetoothPermissions
import com.jakob.esputils.feature.Feature
import com.jakob.esputils.feature.featuresOf
import com.jakob.esputils.ui.components.CardShape
import com.jakob.esputils.ui.components.IconButton
import com.jakob.esputils.ui.components.IconTile
import com.jakob.esputils.ui.components.Icons
import com.jakob.esputils.ui.components.QuietButton
import com.jakob.esputils.ui.components.pressable
import com.jakob.esputils.ui.stage.StageState
import com.jakob.esputils.ui.theme.Ink
import com.jakob.esputils.ui.theme.LocalAccent
import com.jakob.esputils.ui.theme.Type
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/** One page per device. The models behind it follow the finger. */
@Composable
fun HomeScreen(app: AppContainer, stage: StageState, onAbout: () -> Unit, onOpen: (Feature) -> Unit) {
    val devices = remember { app.devices.values.toList() }
    val pager = rememberPagerState(devices.indexOf(app.device)) { devices.size }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(pager) { snapshotFlow { pager.currentPage + pager.currentPageOffsetFraction }.collect { stage.page = it } }
    LaunchedEffect(pager) {
        snapshotFlow { pager.currentPage }.drop(1).collect {
            app.show(devices[it].kind)
            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        }
    }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            DeviceNames(devices, pager.currentPage, Modifier.weight(1f)) { page -> scope.launch { pager.animateScrollToPage(page) } }
            IconButton(Icons.Info, stringResource(R.string.about_title), onAbout, tint = Ink.faint)
        }
        HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1) { page -> DevicePage(app, devices[page], onOpen) }
    }
}

/** Says that there is more than one device, and which one this is. */
@Composable
private fun DeviceNames(devices: List<Device>, current: Int, modifier: Modifier, onSelect: (Int) -> Unit) {
    val label = stringResource(R.string.home_devices)
    Row(
        modifier.padding(start = 12.dp).semantics { contentDescription = label }.selectableGroup(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        devices.forEachIndexed { i, device ->
            val open = i == current
            val color by animateColorAsState(if (open) LocalAccent.current else Ink.faint, label = "name")
            val dot by animateDpAsState(if (open) 18.dp else 6.dp, label = "dot")
            Row(
                Modifier.pressable({ onSelect(i) }, role = Role.Tab).semantics { selected = open }.heightIn(min = 48.dp).padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(dot, 6.dp).background(color, CircleShape))
                Text(device.kind.title, style = Type.small, color = if (open) Ink.text else Ink.faint, maxLines = 1)
            }
        }
    }
}

@Composable
private fun DevicePage(app: AppContainer, device: Device, onOpen: (Feature) -> Unit) {
    val state by device.session.state.collectAsStateWithLifecycle()
    val atPhone by app.usb.atPhone.collectAsStateWithLifecycle()
    val switching by device.input.switching.collectAsStateWithLifecycle()
    // Plugged in here, but silent on the radio: most likely it still runs the firmware for USB.
    var silent by remember { mutableStateOf(false) }
    LaunchedEffect(atPhone, state) {
        silent = false
        if (atPhone == device.kind && state == DeviceState.Offline(LinkState.SEARCHING)) {
            delay(SILENT_AFTER_MS)
            silent = true
        }
    }
    val features = remember(device) { featuresOf(device.kind) }
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            AnimatedContent(
                Headline(device.kind, state, silent, switching != null),
                Modifier.weight(1f),
                contentKey = { it.key },
                transitionSpec = { (fadeIn(tween(320, 90)) + slideInVertically(tween(420, 60)) { it / 4 }) togetherWith fadeOut(tween(140)) },
                label = "headline",
            ) { current ->
                Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
                    val ready = (current.state as? DeviceState.Ready)?.takeIf { !current.switching }
                    val (title, detail) = current.texts()
                    val name = device.kind.shortName
                    Text(stringResource(title, name), Modifier.semantics { heading() }, style = Type.hero, color = Ink.text)
                    Text(
                        if (ready != null) stringResource(detail, device.kind.title, ready.info.firmware) else stringResource(detail, name),
                        Modifier.padding(top = 6.dp), style = Type.body, color = Ink.muted,
                    )
                    if (!current.switching) HelpButton(device, current.state)
                }
            }
            if (state is DeviceState.Ready) features.filter { it.inHeadline }.forEach { BatteryChip(device) { onOpen(it) } }
        }
        Spacer(Modifier.height(16.dp))
        val tiles = features.filter { !it.inHeadline }
        if (tiles.size <= 4) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            tiles.chunked(2).forEach { row ->
                Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { feature -> FeatureCard(device, feature, state, row.size == 1, { onOpen(feature) }, Modifier.weight(1f).fillMaxHeight()) }
                }
            }
        } else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            tiles.chunked(3).forEach { row ->
                Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { feature -> FeatureTile(device, feature, state, { onOpen(feature) }, Modifier.weight(1f).fillMaxHeight()) }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun BatteryChip(device: Device, onClick: () -> Unit) {
    val battery by device.battery.state.collectAsStateWithLifecycle()
    val percent = battery?.percent ?: return
    val label = stringResource(R.string.home_battery, percent)
    Row(
        Modifier.pressable(onClick).background(Ink.raised, CircleShape).heightIn(min = 48.dp).padding(horizontal = 14.dp)
            .semantics(mergeDescendants = true) { contentDescription = label },
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Battery, null, Modifier.size(20.dp), if (percent <= 15 && battery?.charging != true) Ink.danger else LocalAccent.current)
        Text(stringResource(R.string.battery_percent, percent), Modifier.clearAndSetSemantics {}, style = Type.small, color = Ink.text)
    }
}

private data class Headline(val kind: DeviceKind, val state: DeviceState, val silent: Boolean, val switching: Boolean) {
    /** Another firmware version is no reason to animate the text. */
    val key: Any get() = if (switching) "switching" else if (state is DeviceState.Ready) "ready" else this

    private val knob get() = kind == DeviceKind.T_EMBED

    fun texts(): Pair<Int, Int> = if (switching) R.string.input_switching to R.string.input_switching_detail else when (state) {
        is DeviceState.Ready -> R.string.home_ready to R.string.home_ready_detail
        DeviceState.WrongFirmware -> R.string.home_firmware to R.string.home_firmware_detail
        is DeviceState.Unverified -> R.string.home_stranger to if (state.key != null) R.string.home_stranger_detail else R.string.home_no_proof_detail
        is DeviceState.Offline -> when (state.reason) {
            LinkState.BLUETOOTH_OFF -> R.string.home_bluetooth to R.string.home_bluetooth_detail
            LinkState.NEEDS_PERMISSION -> R.string.home_permission to R.string.home_permission_detail
            LinkState.LOCATION_OFF -> R.string.home_location to R.string.home_location_detail
            LinkState.SEARCHING -> if (silent) R.string.home_firmware to R.string.home_silent_detail
            else R.string.home_search to if (knob) R.string.home_search_detail_battery else R.string.home_search_detail
            LinkState.PRESS_BUTTON -> (if (knob) R.string.home_press_knob else R.string.home_press) to R.string.home_press_detail
            LinkState.HOLD_BUTTON -> R.string.home_hold to if (knob) R.string.home_hold_detail_menu else R.string.home_hold_detail
            LinkState.PAIRING -> R.string.home_pairing to R.string.home_pairing_detail
            LinkState.PAIRING_FAILED -> R.string.home_pairing_failed to R.string.home_pairing_failed_detail
            LinkState.FORGOTTEN -> R.string.home_forgotten to R.string.home_forgotten_detail
            LinkState.CONNECTING, LinkState.OPEN -> R.string.home_connecting to R.string.home_connecting_detail
        }
    }
}

/** The one thing that helps right now, if there is one. */
@Composable
private fun HelpButton(device: Device, state: DeviceState) {
    val context = LocalContext.current
    fun open(intent: Intent) {
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, R.string.home_no_settings, Toast.LENGTH_LONG).show()
        }
    }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
        device.session.retry()
        // Android stops asking after two refusals. Then only its settings help.
        val asksAgain = (context as? Activity)?.let { activity -> bluetoothPermissions.any(activity::shouldShowRequestPermissionRationale) } ?: false
        if (answers.isNotEmpty() && answers.values.none { it } && !asksAgain) {
            open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
        }
    }
    val (label, action) = when (state) {
        DeviceState.WrongFirmware -> R.string.home_retry to device.session::retry
        is DeviceState.Unverified -> R.string.home_retry to device.session::retry
        is DeviceState.Offline -> when (state.reason) {
            LinkState.NEEDS_PERMISSION -> R.string.home_allow to { permissions.launch(bluetoothPermissions) }
            LinkState.BLUETOOTH_OFF -> R.string.home_turn_on to { open(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) }
            LinkState.LOCATION_OFF -> R.string.home_settings to { open(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
            LinkState.FORGOTTEN -> R.string.home_settings to { open(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
            LinkState.PAIRING_FAILED -> R.string.home_retry to device.session::retry
            else -> return
        }
        is DeviceState.Ready -> return
    }
    Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(8.dp)) {
        if (state is DeviceState.Unverified && state.key != null) QuietButton(stringResource(R.string.home_trust), device.session::trust)
        QuietButton(stringResource(label), action)
    }
}

@Composable
private fun FeatureCard(device: Device, feature: Feature, state: DeviceState, wide: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val supported = state !is DeviceState.Ready || feature.capability in state.info.capabilities
    val active = feature.isActive(device)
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
            if (supported) feature.status(device) else stringResource(R.string.home_unsupported),
            style = Type.small, color = Ink.muted, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }
    if (wide) {
        Row(frame.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            IconTile(feature.icon)
            Column(Modifier.weight(1f)) { Texts() }
            if (active) IconButton(Icons.Power, stringResource(R.string.input_turn_off), { feature.turnOff(device) }, tint = accent, filled = true)
        }
    } else {
        Column(frame.padding(16.dp)) {
            IconTile(feature.icon)
            Spacer(Modifier.height(12.dp))
            Texts()
        }
    }
}

/** The small version for a device with many modules. */
@Composable
private fun FeatureTile(device: Device, feature: Feature, state: DeviceState, onClick: () -> Unit, modifier: Modifier) {
    val supported = state !is DeviceState.Ready || feature.capability in state.info.capabilities
    val active = feature.isActive(device)
    val accent = LocalAccent.current
    val line by animateColorAsState(if (active) accent else Ink.line, label = "line")
    val glow by animateColorAsState(if (active) lerp(Ink.raised, accent, 0.28f) else Ink.raised, label = "glow")
    val status = if (supported) feature.status(device) else stringResource(R.string.home_unsupported)
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier.pressable(onClick, enabled = supported).clip(shape).background(Brush.verticalGradient(listOf(glow, Ink.surface))).border(1.dp, line, shape)
            .semantics(mergeDescendants = true) { stateDescription = status }.padding(horizontal = 12.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Icon(feature.icon, null, Modifier.size(24.dp), if (supported) accent else Ink.faint)
            // Goes over the edge of the tile's padding, so it is large enough to hit and the tile keeps its size.
            if (active) Box(Modifier.height(24.dp).wrapContentHeight(unbounded = true)) {
                IconButton(Icons.Power, stringResource(R.string.input_turn_off), { feature.turnOff(device) }, tint = accent, filled = true)
            }
        }
        Text(stringResource(feature.tile), style = Type.small, color = if (supported) Ink.text else Ink.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private const val SILENT_AFTER_MS = 9_000L
