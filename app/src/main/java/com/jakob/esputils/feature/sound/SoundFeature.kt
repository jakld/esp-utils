package com.jakob.esputils.feature.sound

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.jakob.esputils.AppContainer
import com.jakob.esputils.R
import com.jakob.esputils.device.Device
import com.jakob.esputils.device.DeviceKind
import com.jakob.esputils.feature.Feature
import com.jakob.esputils.ui.components.Card
import com.jakob.esputils.ui.components.Icons
import com.jakob.esputils.ui.components.Levels
import com.jakob.esputils.ui.components.LightSlider
import com.jakob.esputils.ui.components.ListRow
import com.jakob.esputils.ui.components.Problem
import com.jakob.esputils.ui.components.QuietButton
import com.jakob.esputils.ui.components.SectionTitle
import com.jakob.esputils.ui.components.TopBar
import com.jakob.esputils.ui.stage.ActionDome
import com.jakob.esputils.ui.stage.DomeSpace
import com.jakob.esputils.ui.stage.StageState
import com.jakob.esputils.ui.theme.Ink
import com.jakob.esputils.ui.theme.LocalAccent
import com.jakob.esputils.ui.theme.Type
import kotlin.math.roundToInt

object SoundFeature : Feature {
    override val route = "sound"
    override val title = R.string.sound_title
    override val icon get() = Icons.VolumeUp
    override val capability = "mic"
    override val only = DeviceKind.T_EMBED

    @Composable
    override fun status(device: Device): String = stringResource(if (isActive(device)) R.string.sound_recording else R.string.sound_status)

    /** A recording goes on until it is stopped, and the start screen must say so. */
    @Composable
    override fun isActive(device: Device): Boolean {
        val mic by device.sound.mic.collectAsStateWithLifecycle()
        return mic != MicMode.OFF
    }

    override fun turnOff(device: Device) = device.sound.stopListening()

    @Composable
    override fun Dome(app: AppContainer, stage: StageState, modifier: Modifier) {
        val sound = app.device.sound
        val mic by sound.mic.collectAsStateWithLifecycle()
        val playing by sound.playing.collectAsStateWithLifecycle()
        when {
            mic != MicMode.OFF -> ActionDome(stage, Icons.Stop, stringResource(R.string.stop), modifier, running = true, onClick = sound::stopListening)
            playing -> ActionDome(stage, Icons.Stop, stringResource(R.string.stop), modifier, running = true, onClick = sound::stop)
            else -> ActionDome(stage, Icons.Mic, stringResource(R.string.sound_listen), modifier) { sound.listen(record = false) }
        }
    }

    override fun NavGraphBuilder.screens(nav: NavController, app: AppContainer) {
        composable("sound") { SoundScreen(app.device.sound) { nav.popBackStack() } }
    }
}

@Composable
private fun SoundScreen(sound: SoundController, onBack: () -> Unit) {
    val mic by sound.mic.collectAsStateWithLifecycle()
    val level by sound.level.collectAsStateWithLifecycle()
    val volume by sound.volume.collectAsStateWithLifecycle()
    val recorded by sound.recorded.collectAsStateWithLifecycle()
    var problem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(sound) { sound.failed.collect { problem = it } }
    DisposableEffect(sound) { onDispose { if (sound.mic.value == MicMode.LISTEN) sound.stopListening() } }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(stringResource(R.string.sound_title), onBack, stringResource(R.string.back))
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(top = 8.dp, bottom = DomeSpace),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Problem(problem)
            SectionTitle(stringResource(R.string.sound_mic))
            Card {
                Levels(level?.bands ?: List(24) { 0f }, stringResource(R.string.sound_mic), Modifier.height(130.dp), if (mic == MicMode.RECORD) Ink.danger else LocalAccent.current)
                Text(
                    when {
                        mic == MicMode.OFF -> stringResource(R.string.sound_mic_detail)
                        else -> stringResource(R.string.sound_db, level?.db?.roundToInt() ?: -90)
                    },
                    style = Type.small, color = Ink.muted,
                )
            }
            if (mic != MicMode.RECORD) QuietButton(stringResource(R.string.sound_record), {
                problem = null
                sound.listen(record = true)
            }, Modifier.fillMaxWidth(), Icons.Mic)
            else Text(stringResource(R.string.sound_recording_detail), style = Type.body, color = Ink.danger)
            recorded?.let { path ->
                ListRow(path.substringAfterLast('/'), { sound.play(path) }, icon = Icons.Play, detail = stringResource(R.string.sound_recorded), end = {})
            }
            SectionTitle(stringResource(R.string.sound_speaker), Modifier.padding(top = 10.dp))
            LightSlider(volume / 100f, { sound.volume.value = (it * 100).roundToInt() }, stringResource(R.string.sound_volume), Icons.VolumeDown)
            ListRow(stringResource(R.string.sound_find), {
                problem = null
                sound.find()
            }, icon = Icons.Radar, detail = stringResource(R.string.sound_find_detail), end = {})
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuietButton("440 Hz", { sound.tones(listOf(440 to 800)) }, Modifier.weight(1f))
                QuietButton("1 kHz", { sound.tones(listOf(1000 to 800)) }, Modifier.weight(1f))
                QuietButton(stringResource(R.string.sound_scale), { sound.tones(SCALE) }, Modifier.weight(1f))
            }
            Text(stringResource(R.string.sound_files), style = Type.small, color = Ink.faint)
        }
    }
}

private val SCALE = listOf(523, 587, 659, 698, 784, 880, 988, 1047).map { it to 160 }
