package com.jakob.esputils.ui.stage

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jakob.esputils.AppContainer
import com.jakob.esputils.R
import com.jakob.esputils.device.SendSource
import com.jakob.esputils.feature.ir.iconFor
import com.jakob.esputils.feature.ir.labelFor
import com.jakob.esputils.ui.components.Icons
import com.jakob.esputils.ui.theme.Ink
import com.jakob.esputils.ui.theme.LocalAccent

/** For the start screen: infrared, or radio if there is nothing else. */
@Composable
fun SignalDome(app: AppContainer, stage: StageState, modifier: Modifier) {
    val infrared by app.ir.selection.collectAsStateWithLifecycle()
    val radio by app.device.radio.selection.collectAsStateWithLifecycle()
    if (infrared == null && radio != null) RadioDome(app, stage, modifier) else IrDome(app, stage, modifier)
}

/** Sends the infrared signal chosen last. */
@Composable
fun IrDome(app: AppContainer, stage: StageState, modifier: Modifier) {
    val ir = app.ir
    val selection by ir.selection.collectAsStateWithLifecycle()
    val sending by ir.sending.collectAsStateWithLifecycle()
    SendDome(
        stage, selection?.let { DomeSignal(iconFor(it.button) ?: Icons.Waves, labelFor(it.button), it.source) },
        active = sending == SendSource.BUTTON || stage.model.held,
        onPress = { ir.press() }, onRelease = ir::release, onTap = { ir.tap() }, modifier,
    )
}

/** Sends the radio signal chosen last. */
@Composable
fun RadioDome(app: AppContainer, stage: StageState, modifier: Modifier) {
    val radio = app.device.radio
    val selection by radio.selection.collectAsStateWithLifecycle()
    val sending by radio.sending.collectAsStateWithLifecycle()
    SendDome(
        stage, selection?.let { DomeSignal(Icons.Antenna, it.name, stringResource(R.string.radio_title)) },
        active = sending == SendSource.BUTTON,
        onPress = { radio.press() }, onRelease = radio::release, onTap = { radio.tap() }, modifier,
    )
}

/** One thing to start or stop. */
@Composable
fun ActionDome(stage: StageState, icon: ImageVector, title: String, modifier: Modifier = Modifier, running: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val source = remember { MutableInteractionSource() }
    val down by source.collectIsPressedAsState()
    val fill by animateFloatAsState(if (down) 1f else if (running) 0.45f else 0f, tween(if (down) 60 else 320), label = "fill")
    val scale by animateFloatAsState(if (down) 0.95f else 1f, spring(0.45f, 700f), label = "scale")
    val ready by animateFloatAsState(if (enabled) 1f else 0f, tween(300), label = "ready")
    DomeFrame(stage, ready, fill, modifier, scale, running) {
        Box(
            Modifier.domeArea().clickable(source, indication = null, enabled = enabled, role = Role.Button) {
                haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                onClick()
            },
            contentAlignment = Alignment.TopCenter,
        ) { DomeLabel(icon, title, null, fill, tint = if (enabled) LocalAccent.current else Ink.faint) }
    }
}
