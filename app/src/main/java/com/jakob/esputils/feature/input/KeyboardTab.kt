package com.jakob.esputils.feature.input

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jakob.esputils.R
import com.jakob.esputils.hid.Key
import com.jakob.esputils.hid.KeyboardLayout
import com.jakob.esputils.hid.LiveText
import com.jakob.esputils.hid.Mod
import com.jakob.esputils.ui.components.CardShape
import com.jakob.esputils.ui.components.Chip
import com.jakob.esputils.ui.components.Icons
import com.jakob.esputils.ui.stage.DomeSpace
import com.jakob.esputils.ui.theme.Ink
import com.jakob.esputils.ui.theme.LocalAccent
import com.jakob.esputils.ui.theme.Type

/** An invisible character before the text. When it disappears, backspace was pressed in an empty field. */
private const val ANCHOR = "\u200B"
private val emptyField = TextFieldValue(ANCHOR, TextRange(1))

/** The phone's own keyboard, typed along on the computer, and the keys it does not have. */
@Composable
fun KeyboardTab(input: InputController) {
    val layout by input.layout.collectAsStateWithLifecycle()
    val latches by input.latches.collectAsStateWithLifecycle()
    var field by remember { mutableStateOf(emptyField) }
    var skipped by remember { mutableStateOf("") }
    var more by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    LaunchedEffect(input) { input.cursorMoved.collect { field = emptyField } }

    // After any other key the cursor on the computer is somewhere else, so the text here is history.
    fun press(key: Int) {
        field = emptyField
        input.press(key)
    }

    fun onChange(new: TextFieldValue) {
        val before = field.text.replace(ANCHOR, "")
        val after = new.text.replace(ANCHOR, "")
        val anchored = new.text.startsWith(ANCHOR)
        if (latches.isNotEmpty() && after.length == before.length + 1) {
            // Strg and a letter is a shortcut, not text.
            val stroke = layout.type(after.substring(before.commonPrefixWith(after).length).take(1)).strokes.singleOrNull()
            if (stroke != null) {
                field = emptyField
                input.tap(stroke.key, stroke.modifiers)
                return
            }
        }
        if (!anchored && before.isEmpty() && after.isEmpty()) {
            field = emptyField
            input.tap(Key.BACKSPACE)
            return
        }
        if (after != before) {
            val typed = LiveText.change(before, after, layout)
            input.type(typed.strokes)
            skipped = typed.skipped.distinct().joinToString(" ")
        }
        field = when {
            after.endsWith('\n') -> emptyField
            anchored -> new.copy(selection = TextRange(new.selection.start.coerceAtLeast(1), new.selection.end.coerceAtLeast(1)))
            else -> TextFieldValue(ANCHOR + after, TextRange(after.length + 1))
        }
    }

    // Above the phone's keyboard, or above the half circle when that is closed.
    val bottom = max(WindowInsets.ime.asPaddingValues().calculateBottomPadding() + 8.dp, DomeSpace)
    Column(
        Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = bottom),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val hint = stringResource(R.string.keyboard_hint)
        Box(Modifier.weight(1f).fillMaxWidth().background(Ink.surface, CardShape).border(1.dp, Ink.line, CardShape)) {
            BasicTextField(
                field, ::onChange, Modifier.fillMaxSize().focusRequester(focus).semantics { contentDescription = hint }.padding(18.dp).padding(bottom = 48.dp),
                textStyle = Type.title.copy(color = Ink.text), cursorBrush = SolidColor(LocalAccent.current),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None),
                decorationBox = { text ->
                    if (field.text == ANCHOR) Text(hint, style = Type.body, color = Ink.faint)
                    text()
                },
            )
            Row(
                Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                Chip("DE", layout == KeyboardLayout.GERMAN, { input.setLayout(KeyboardLayout.GERMAN) })
                Chip("US", layout == KeyboardLayout.US, { input.setLayout(KeyboardLayout.US) })
                Text(
                    if (skipped.isEmpty()) stringResource(R.string.keyboard_layout) else stringResource(R.string.keyboard_skipped, skipped),
                    Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, style = Type.small, color = if (skipped.isEmpty()) Ink.faint else Ink.danger, maxLines = 2,
                )
            }
        }
        AnimatedVisibility(more) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (row in 0..1) KeyRow {
                    for (n in row * 6 + 1..row * 6 + 6) TextKey("F$n", Key.function(n), ::press, input)
                }
                KeyRow {
                    TextKey(stringResource(R.string.key_insert), Key.INSERT, ::press, input)
                    TextKey(stringResource(R.string.key_home_position), Key.HOME, ::press, input)
                    TextKey(stringResource(R.string.key_end_position), Key.END, ::press, input)
                    TextKey(stringResource(R.string.key_page_up), Key.PAGE_UP, ::press, input)
                    TextKey(stringResource(R.string.key_page_down), Key.PAGE_DOWN, ::press, input)
                }
            }
        }
        KeyRow {
            TextKey("Esc", Key.ESC, ::press, input)
            TextKey("Tab", Key.TAB, ::press, input)
            for ((modifier, name) in listOf(Mod.CTRL to R.string.key_ctrl, Mod.ALT to R.string.key_alt, Mod.WIN to R.string.key_win)) {
                LatchKey(stringResource(name), latches[modifier], { input.toggle(modifier) }, { input.lock(modifier) }, Modifier.weight(1f))
            }
            TextKey(stringResource(R.string.key_delete), Key.DELETE, ::press, input)
        }
        KeyRow {
            IconKey(Icons.Left, R.string.key_left, Key.LEFT, ::press, input)
            IconKey(Icons.Up, R.string.key_up, Key.UP, ::press, input)
            IconKey(Icons.Down, R.string.key_down, Key.DOWN, ::press, input)
            IconKey(Icons.Right, R.string.key_right, Key.RIGHT, ::press, input)
            IconKey(Icons.Backspace, R.string.key_backspace, Key.BACKSPACE, ::press, input)
            LatchKey(stringResource(R.string.key_more), if (more) Latch.ONCE else null, { more = !more }, { more = !more }, Modifier.weight(1f), state = stringResource(if (more) R.string.key_more_open else R.string.key_more_closed))
        }
    }
}

@Composable
private fun KeyRow(content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), content = content)

@Composable
private fun androidx.compose.foundation.layout.RowScope.TextKey(name: String, key: Int, press: (Int) -> Unit, input: InputController) =
    HoldKey(name, { press(key) }, { input.release(key) }, Modifier.weight(1f))

@Composable
private fun androidx.compose.foundation.layout.RowScope.IconKey(
    icon: androidx.compose.ui.graphics.vector.ImageVector, name: Int, key: Int, press: (Int) -> Unit, input: InputController,
) = HoldKey(stringResource(name), { press(key) }, { input.release(key) }, Modifier.weight(1f), icon)
