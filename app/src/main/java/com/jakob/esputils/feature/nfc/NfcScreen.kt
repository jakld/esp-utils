package com.jakob.esputils.feature.nfc

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jakob.esputils.AppContainer
import com.jakob.esputils.R
import com.jakob.esputils.device.DeviceState
import com.jakob.esputils.ui.components.Card
import com.jakob.esputils.ui.components.Chip
import com.jakob.esputils.ui.components.Icons
import com.jakob.esputils.ui.components.PrimaryButton
import com.jakob.esputils.ui.components.Problem
import com.jakob.esputils.ui.components.QuietButton
import com.jakob.esputils.ui.components.SectionTitle
import com.jakob.esputils.ui.components.TextArea
import com.jakob.esputils.ui.components.TextInput
import com.jakob.esputils.ui.components.TopBar
import com.jakob.esputils.ui.stage.DomeSpace
import com.jakob.esputils.ui.theme.Ink
import com.jakob.esputils.ui.theme.LocalAccent
import com.jakob.esputils.ui.theme.Type
import kotlinx.coroutines.launch

private enum class Kind(val title: Int) { LINK(R.string.nfc_link), TEXT(R.string.nfc_text), WIFI(R.string.nfc_wifi) }

@Composable
fun NfcScreen(app: AppContainer, onBack: () -> Unit) {
    val nfc = app.device.nfc
    val state by nfc.state.collectAsStateWithLifecycle()
    val device by app.session.state.collectAsStateWithLifecycle()
    // Showing a link goes on without this screen, reading does not.
    DisposableEffect(nfc) { onDispose { if (nfc.state.value !is NfcState.Showing) nfc.stop() } }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(stringResource(R.string.nfc_title), onBack, stringResource(R.string.back))
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(top = 8.dp, bottom = DomeSpace),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Status(state)
            Writer(nfc, device is DeviceState.Ready)
        }
    }
}

@Composable
private fun Status(state: NfcState) {
    @Composable
    fun Line(title: Int, detail: Int) {
        Text(stringResource(title), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = Type.item, color = LocalAccent.current)
        Text(stringResource(detail), style = Type.body, color = Ink.muted)
    }
    Card {
        when (state) {
            NfcState.Off -> Text(stringResource(R.string.nfc_intro), style = Type.body, color = Ink.muted)
            is NfcState.Scanning -> if (state.tag == null) Line(R.string.nfc_waiting, R.string.nfc_waiting_detail) else TagView(state.tag)
            is NfcState.Writing -> Line(R.string.nfc_write_now, R.string.nfc_waiting_detail)
            is NfcState.Written -> Line(R.string.nfc_written, R.string.nfc_written_detail)
            is NfcState.Failed -> Problem(state.code)
            is NfcState.Showing -> {
                Line(R.string.nfc_showing, R.string.nfc_showing_detail)
                if (state.reads > 0) Text(pluralStringResource(R.plurals.nfc_reads, state.reads, state.reads), style = Type.small, color = Ink.muted)
            }
        }
    }
}

@Composable
private fun TagView(tag: NfcTag) {
    val type = stringResource(
        when (tag.type) {
            TagType.TYPE2 -> R.string.nfc_type2
            TagType.TYPE4 -> R.string.nfc_type4
            TagType.CLASSIC -> R.string.nfc_classic
            TagType.UNKNOWN -> R.string.nfc_unknown
        },
    )
    Text(type, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = Type.title, color = LocalAccent.current)
    Text(stringResource(R.string.nfc_uid, tag.uid.chunked(2).joinToString(" ")), style = Type.small, color = Ink.muted)
    if (tag.size > 0) Text(stringResource(if (tag.writable) R.string.nfc_size else R.string.nfc_size_locked, tag.size), style = Type.small, color = Ink.muted)
    if (tag.type == TagType.CLASSIC) Text(stringResource(if (tag.size > 0) R.string.nfc_classic_open else R.string.nfc_classic_detail), style = Type.small, color = Ink.muted)
    val content = tag.content.orEmpty()
    if (content.isEmpty() && tag.size > 0) Text(stringResource(R.string.nfc_empty), style = Type.body, color = Ink.text)
    content.forEach { ContentView(it) }
}

@Composable
private fun ContentView(content: NfcContent) {
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val (label, text) = when (content) {
        is NfcContent.Link -> R.string.nfc_link to content.url
        is NfcContent.Text -> R.string.nfc_text to content.text
        is NfcContent.Wifi -> R.string.nfc_wifi to if (content.password.isEmpty()) content.ssid else "${content.ssid}\n${content.password}"
        is NfcContent.Other -> R.string.nfc_other to content.type
    }
    Text(stringResource(label), style = Type.small, color = Ink.muted)
    Text(text, style = Type.item, color = Ink.text)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val copy = if (content is NfcContent.Wifi) content.password.ifEmpty { content.ssid } else text
        QuietButton(stringResource(R.string.copy), { scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("NFC", copy))) } })
        // Only what a browser opens. Whatever else a stranger's tag asks for stays text.
        if (content is NfcContent.Link && (content.url.startsWith("https://") || content.url.startsWith("http://"))) QuietButton(stringResource(R.string.open), {
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, content.url.toUri()).addCategory(Intent.CATEGORY_BROWSABLE))
            } catch (_: ActivityNotFoundException) {
                // No browser: the text can still be copied.
            }
        })
    }
}

@Composable
private fun Writer(nfc: NfcController, ready: Boolean) {
    var kind by rememberSaveable { mutableStateOf(Kind.LINK) }
    var link by rememberSaveable { mutableStateOf("https://") }
    var text by rememberSaveable { mutableStateOf("") }
    var ssid by rememberSaveable { mutableStateOf("") }
    // Not kept by the system when the app is closed in the background.
    var password by androidx.compose.runtime.remember { mutableStateOf("") }
    SectionTitle(stringResource(R.string.nfc_make), Modifier.padding(top = 10.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Kind.entries.forEach { Chip(stringResource(it.title), kind == it, { kind = it }) } }
    val content = when (kind) {
        Kind.LINK -> {
            TextInput(link, { link = it.trim() }, stringResource(R.string.nfc_link), icon = Icons.Link, max = 200, literal = true)
            NfcContent.Link(link).takeIf { link.substringAfter(':', "").trim('/').isNotEmpty() }
        }
        Kind.TEXT -> {
            TextArea(text, { text = it.take(400) }, stringResource(R.string.nfc_text))
            NfcContent.Text(text, LocalConfiguration.current.locales[0].language.take(2)).takeIf { text.isNotBlank() }
        }
        Kind.WIFI -> {
            TextInput(ssid, { ssid = it }, stringResource(R.string.nfc_ssid), icon = Icons.Waves, max = 32, literal = true)
            TextInput(password, { password = it }, stringResource(R.string.nfc_password), max = 63, literal = true)
            NfcContent.Wifi(ssid, password).takeIf { ssid.isNotBlank() && (password.isEmpty() || password.length >= 8) }
        }
    }
    if (kind == Kind.WIFI) Text(stringResource(R.string.nfc_wifi_detail), style = Type.small, color = Ink.faint)
    PrimaryButton(stringResource(R.string.nfc_write), { content?.let(nfc::write) }, Modifier.fillMaxWidth(), Icons.Edit, enabled = ready && content != null)
    QuietButton(
        stringResource(R.string.nfc_show), { if (ready) content?.let(nfc::show) }, Modifier.fillMaxWidth(), Icons.Tag,
        color = if (ready && content != null) Ink.text else Ink.faint,
    )
    Text(stringResource(R.string.nfc_overwrites), style = Type.small, color = Ink.faint)
}
