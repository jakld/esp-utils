package com.jakob.esputils.feature.input

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jakob.esputils.AppContainer
import com.jakob.esputils.R
import com.jakob.esputils.device.DeviceState
import com.jakob.esputils.hid.Media
import com.jakob.esputils.ui.components.Icons
import com.jakob.esputils.ui.components.TopBar
import com.jakob.esputils.ui.components.pressable
import com.jakob.esputils.ui.stage.DomeSpace
import com.jakob.esputils.ui.theme.Ink
import com.jakob.esputils.ui.theme.LocalAccent
import com.jakob.esputils.ui.theme.Type

@Composable
fun InputScreen(app: AppContainer, onBack: () -> Unit) {
    val input = app.input
    val hid by input.hid.collectAsStateWithLifecycle()
    val switching by input.switching.collectAsStateWithLifecycle()
    val on = hid.on && switching == null
    DisposableEffect(input) { onDispose { input.releaseAll() } }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(stringResource(if (on) R.string.input_title_on else R.string.input_title), onBack, stringResource(R.string.back)) {
            if (on) TurnOff { input.setMode(false) }
        }
        AnimatedContent(on, transitionSpec = { fadeIn(tween(320, 120)) togetherWith fadeOut(tween(140)) }, label = "mode") { active ->
            if (active) ActiveInput(app) else Explanation(app, switching)
        }
    }
}

@Composable
fun TurnOff(onClick: () -> Unit) {
    Row(
        Modifier.pressable(onClick).background(Ink.raised, CircleShape).height(48.dp).padding(start = 14.dp, end = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Power, null, Modifier.size(20.dp), LocalAccent.current)
        Text(stringResource(R.string.input_turn_off), style = Type.small, color = Ink.text, maxLines = 1)
    }
}

/** What the mode does and where the device has to be, below the model. */
@Composable
private fun Explanation(app: AppContainer, switching: Boolean?) {
    val device by app.session.state.collectAsStateWithLifecycle()
    val atPhone by app.usb.atPhone.collectAsStateWithLifecycle()
    val (title, detail) = when {
        switching != null -> R.string.input_switching to R.string.input_switching_detail
        device !is DeviceState.Ready -> R.string.input_offline to R.string.needs_device
        atPhone == app.device.kind -> R.string.input_at_phone to R.string.input_at_phone_detail
        else -> R.string.input_ready to R.string.input_ready_detail
    }
    Box(Modifier.fillMaxSize().padding(bottom = DomeSpace), contentAlignment = Alignment.BottomCenter) {
        Column(
            Modifier.fillMaxHeight(0.42f).widthIn(max = 420.dp).verticalScroll(rememberScrollState()).padding(horizontal = 32.dp)
                .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(stringResource(title), Modifier.semantics { heading() }, style = Type.title, color = Ink.text, textAlign = TextAlign.Center)
            Text(stringResource(detail, app.device.kind.shortName), Modifier.padding(top = 8.dp), style = Type.body, color = Ink.muted, textAlign = TextAlign.Center)
            if ((device as? DeviceState.Ready)?.verified == false) Text(
                stringResource(R.string.input_unverified, app.device.kind.shortName), Modifier.padding(top = 12.dp),
                style = Type.small, color = Ink.text, textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun ActiveInput(app: AppContainer) {
    val input = app.input
    val tab by input.tab.collectAsStateWithLifecycle()
    val hid by input.hid.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        TabBar(tab) {
            input.releaseAll()
            input.tab.value = it
        }
        val notice = when {
            !hid.host -> R.string.input_no_host
            hid.capsLock && (tab == InputTab.KEYBOARD || tab == InputTab.TEXT) -> R.string.input_caps
            else -> null
        }
        AnimatedVisibility(notice != null) {
            Text(
                stringResource(notice ?: R.string.input_no_host, app.device.kind.shortName),
                Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 10.dp).background(Ink.raised, RoundedCornerShape(16.dp))
                    .padding(horizontal = 16.dp, vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
                style = Type.small, color = Ink.text,
            )
        }
        AnimatedContent(tab, Modifier.weight(1f), transitionSpec = { fadeIn(tween(220, 60)) togetherWith fadeOut(tween(100)) }, label = "tab") { current ->
            when (current) {
                InputTab.TOUCHPAD -> Touchpad(input, Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = DomeSpace - 14.dp))
                InputTab.KEYBOARD -> KeyboardTab(input)
                InputTab.PRESENTATION -> PresentationTab(input)
                InputTab.MEDIA -> MediaTab(input)
                InputTab.TEXT -> SnippetTab(app)
            }
        }
    }
}

private fun InputTab.look(): Pair<ImageVector, Int> = when (this) {
    InputTab.TOUCHPAD -> Icons.Mouse to R.string.tab_touchpad
    InputTab.KEYBOARD -> Icons.Keyboard to R.string.tab_keyboard
    InputTab.PRESENTATION -> Icons.Slides to R.string.tab_presentation
    InputTab.MEDIA -> Icons.Note to R.string.tab_media
    InputTab.TEXT -> Icons.Text to R.string.tab_text
}

/** Icons only, the open one also shows its name. */
@Composable
private fun TabBar(selected: InputTab, onSelect: (InputTab) -> Unit) {
    val accent = LocalAccent.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 4.dp).background(Ink.surface, CircleShape).border(1.dp, Ink.line, CircleShape).padding(4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        InputTab.entries.forEach { tab ->
            val open = tab == selected
            val (icon, name) = tab.look()
            val label = stringResource(name)
            val fill by animateColorAsState(if (open) accent.copy(alpha = 0.18f) else Color.Transparent, label = "tab")
            Row(
                Modifier
                    .pressable({ onSelect(tab) }, role = Role.Tab, scale = 0.92f)
                    .clip(CircleShape).background(fill).height(48.dp).widthIn(min = 48.dp)
                    .semantics {
                        this.selected = open
                        contentDescription = label
                    }
                    .animateContentSize(tween(220)).padding(horizontal = 13.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(icon, null, Modifier.size(22.dp), if (open) accent else Ink.muted)
                if (open) Text(label, style = Type.small, color = accent, maxLines = 1)
            }
        }
    }
}

@Composable
private fun PresentationTab(input: InputController) {
    Column(
        Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = DomeSpace),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Found without looking: forward is most of the screen.
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val shape = RoundedCornerShape(28.dp)
            SlideButton(input, SlideKey.BACK, Icons.Left, R.string.slides_back, Modifier.weight(1f).fillMaxHeight(), shape)
            SlideButton(input, SlideKey.NEXT, Icons.Right, R.string.slides_next, Modifier.weight(2.2f).fillMaxHeight(), shape)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val shape = RoundedCornerShape(20.dp)
            SlideButton(input, SlideKey.START, Icons.Slides, R.string.slides_start, Modifier.weight(1f).height(76.dp), shape, small = true)
            SlideButton(input, SlideKey.BLACK, Icons.Dark, R.string.slides_black, Modifier.weight(1f).height(76.dp), shape, small = true)
            SlideButton(input, SlideKey.END, Icons.Close, R.string.slides_end, Modifier.weight(1f).height(76.dp), shape, small = true)
        }
    }
}

@Composable
private fun SlideButton(input: InputController, key: Int, icon: ImageVector, label: Int, modifier: Modifier, shape: RoundedCornerShape, small: Boolean = false) {
    HoldKey(
        stringResource(label), { input.press(key) }, { input.release(key) }, modifier, icon, shape = shape,
        iconSize = if (small) 24.dp else 44.dp, showText = true,
    )
}

@Composable
private fun MediaTab(input: InputController) {
    @Composable
    fun key(usage: Int, icon: ImageVector, label: Int, modifier: Modifier, size: Int = 32) =
        HoldKey(stringResource(label), { input.media(usage) }, {}, modifier, icon, shape = RoundedCornerShape(28.dp), iconSize = size.dp)
    Column(
        Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = DomeSpace),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.weight(1.4f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            key(Media.VOLUME_DOWN, Icons.VolumeDown, R.string.key_vol_down, Modifier.weight(1f).fillMaxHeight(), 40)
            key(Media.VOLUME_UP, Icons.VolumeUp, R.string.key_vol_up, Modifier.weight(1f).fillMaxHeight(), 40)
        }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            key(Media.PREVIOUS, Icons.Previous, R.string.key_previous, Modifier.weight(1f).fillMaxHeight())
            key(Media.MUTE, Icons.Mute, R.string.key_mute, Modifier.weight(1f).fillMaxHeight())
            key(Media.NEXT, Icons.Next, R.string.key_next, Modifier.weight(1f).fillMaxHeight())
        }
    }
}
