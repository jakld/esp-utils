package com.jakob.esputils.ui.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.jakob.esputils.AppContainer
import com.jakob.esputils.R
import com.jakob.esputils.device.DeviceState
import com.jakob.esputils.feature.Feature
import com.jakob.esputils.feature.features
import com.jakob.esputils.ui.components.CardShape
import com.jakob.esputils.ui.components.IconTile
import com.jakob.esputils.ui.components.QuietButton
import com.jakob.esputils.ui.components.pressable
import com.jakob.esputils.ui.theme.Ink
import com.jakob.esputils.ui.theme.Type

@Composable
fun HomeScreen(app: AppContainer, state: DeviceState, onOpen: (Feature) -> Unit) {
    Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 24.dp)) {
        Spacer(Modifier.height(20.dp))
        AnimatedContent(
            state, contentKey = { it::class },
            transitionSpec = { (fadeIn(tween(320, 90)) + slideInVertically(tween(420, 60)) { it / 4 }) togetherWith fadeOut(tween(140)) },
            label = "headline",
        ) { current ->
            Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
                val (title, detail) = when (current) {
                    DeviceState.Disconnected -> stringResource(R.string.home_plug_in) to stringResource(R.string.home_plug_in_detail)
                    DeviceState.Connecting -> stringResource(R.string.home_connecting) to stringResource(R.string.home_connecting_detail)
                    DeviceState.NeedsPermission -> stringResource(R.string.home_permission) to stringResource(R.string.home_permission_detail)
                    DeviceState.WrongFirmware -> stringResource(R.string.home_firmware) to stringResource(R.string.home_firmware_detail)
                    is DeviceState.Ready -> stringResource(R.string.home_ready) to stringResource(R.string.home_ready_detail, current.info.firmware)
                }
                Text(title, Modifier.semantics { heading() }, style = Type.hero, color = Ink.text)
                Text(detail, Modifier.padding(top = 6.dp), style = Type.body, color = Ink.muted)
                if (current == DeviceState.NeedsPermission || current == DeviceState.WrongFirmware) {
                    QuietButton(
                        stringResource(if (current == DeviceState.NeedsPermission) R.string.home_allow else R.string.home_retry),
                        app.session::rescan, Modifier.padding(top = 12.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            features.forEach { feature -> FeatureCard(app, feature, state, { onOpen(feature) }, Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun FeatureCard(app: AppContainer, feature: Feature, state: DeviceState, onClick: () -> Unit, modifier: Modifier) {
    val supported = state !is DeviceState.Ready || feature.capability in state.info.capabilities
    Column(
        modifier
            .pressable(onClick, enabled = supported)
            .clip(CardShape)
            .background(Brush.verticalGradient(listOf(Ink.raised, Ink.surface)))
            .border(1.dp, Ink.line, CardShape)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        IconTile(feature.icon)
        Spacer(Modifier.height(20.dp))
        Text(stringResource(feature.title), style = Type.title, color = if (supported) Ink.text else Ink.faint)
        Text(
            if (supported) feature.status(app) else stringResource(R.string.home_unsupported),
            style = Type.small, color = Ink.muted, minLines = 2, maxLines = 2,
        )
    }
}
