package com.jakob.esputils.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jakob.esputils.ui.theme.Ink
import com.jakob.esputils.ui.theme.LocalAccent
import com.jakob.esputils.ui.theme.Type

val CardShape = RoundedCornerShape(24.dp)

/** Pressing shrinks a little instead of showing a ripple. */
@Composable
fun Modifier.pressable(
    onClick: () -> Unit,
    enabled: Boolean = true,
    role: Role = Role.Button,
    label: String? = null,
    scale: Float = 0.965f,
): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) scale else 1f, spring(dampingRatio = 0.55f, stiffness = 900f), label = "press")
    return this
        .graphicsLayer {
            scaleX = s
            scaleY = s
        }
        .clickable(source, indication = null, enabled = enabled, role = role, onClickLabel = label, onClick = onClick)
}

@Composable
fun IconButton(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = Ink.text, filled: Boolean = false) {
    Box(
        modifier
            .size(48.dp)
            .pressable(onClick, scale = 0.88f)
            .clip(CircleShape)
            .background(if (filled) Ink.raised else Color.Transparent)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, Modifier.size(24.dp), tint) }
}

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true) {
    val fill by animateColorAsState(if (enabled) LocalAccent.current else Ink.raised, label = "fill")
    ButtonFrame(onClick, modifier.background(fill, CircleShape), enabled) {
        val color = if (enabled) Ink.background else Ink.faint
        if (icon != null) Icon(icon, null, Modifier.size(20.dp), color)
        Text(text, style = Type.item, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun QuietButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, color: Color = Ink.text) {
    ButtonFrame(onClick, modifier.background(Ink.raised, CircleShape), true) {
        if (icon != null) Icon(icon, null, Modifier.size(20.dp), color)
        Text(text, style = Type.item, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ButtonFrame(onClick: () -> Unit, modifier: Modifier, enabled: Boolean, content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.pressable(onClick, enabled).then(modifier).heightIn(min = 52.dp).padding(horizontal = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true) {
    val accent = LocalAccent.current
    val fill by animateColorAsState(if (selected) accent.copy(alpha = 0.16f) else Ink.surface, label = "chip")
    val line by animateColorAsState(if (selected) accent else Ink.line, label = "chipLine")
    val color = if (selected) accent else Ink.muted
    Row(
        modifier
            .alpha(if (enabled) 1f else 0.45f)
            .pressable(onClick, enabled, Role.Tab)
            .semantics { this.selected = selected }
            .clip(CircleShape)
            .background(fill)
            .border(BorderStroke(1.dp, line), CircleShape)
            .heightIn(min = 48.dp)
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(18.dp), color)
        Text(text, style = Type.small, color = color, maxLines = 1)
    }
}

/** A list row: what it is, a detail, and something at the end. */
@Composable
fun ListRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
    icon: ImageVector? = null,
    end: @Composable () -> Unit = { Icon(Icons.Right, null, Modifier.size(20.dp), Ink.faint) },
) {
    Row(
        modifier.fillMaxWidth().pressable(onClick).heightIn(min = 60.dp).padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) IconTile(icon)
        Column(Modifier.weight(1f)) {
            Text(title, style = Type.item, color = Ink.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail != null) Text(detail, style = Type.small, color = Ink.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        end()
    }
}

@Composable
fun IconTile(icon: ImageVector, size: Dp = 44.dp, tint: Color = LocalAccent.current) {
    Box(Modifier.size(size).background(tint.copy(alpha = 0.12f), RoundedCornerShape(size * 0.32f)), Alignment.Center) {
        Icon(icon, null, Modifier.size(size * 0.5f), tint)
    }
}

/** Back button, title and up to a few actions. */
@Composable
fun TopBar(title: String, onBack: () -> Unit, backLabel: String, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(start = 8.dp, end = 12.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(Icons.Back, backLabel, onBack)
        Text(
            title, Modifier.weight(1f).padding(horizontal = 8.dp).semantics { heading() },
            style = Type.title, color = Ink.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        actions()
    }
}

@Composable
fun TextInput(
    value: String,
    onValueChange: (String) -> Unit,
    hint: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    onDone: () -> Unit = {},
    imeAction: ImeAction = ImeAction.Done,
    max: Int = 40,
    /** For addresses and passwords, which are not sentences. */
    literal: Boolean = false,
) {
    val focus = LocalFocusManager.current
    BasicTextField(
        value, { onValueChange(it.replace("\n", "").take(max)) }, modifier.fillMaxWidth().semantics { contentDescription = hint },
        textStyle = Type.body.copy(color = Ink.text),
        singleLine = true,
        cursorBrush = SolidColor(LocalAccent.current),
        keyboardOptions = if (literal) KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = imeAction)
        else KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = imeAction),
        keyboardActions = KeyboardActions {
            focus.clearFocus()
            onDone()
        },
        decorationBox = { field ->
            Row(
                Modifier.background(Ink.surface, CircleShape).border(1.dp, Ink.line, CircleShape).heightIn(min = 52.dp).padding(horizontal = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (icon != null) Icon(icon, null, Modifier.size(20.dp), Ink.faint)
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) Text(hint, style = Type.body, color = Ink.faint, maxLines = 1)
                    field()
                }
            }
        },
    )
}

/** For longer texts, line breaks included. */
@Composable
fun TextArea(value: String, onValueChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier) {
    BasicTextField(
        value, onValueChange, modifier.fillMaxWidth().semantics { contentDescription = hint },
        textStyle = Type.body.copy(color = Ink.text),
        cursorBrush = SolidColor(LocalAccent.current),
        minLines = 3, maxLines = 8,
        decorationBox = { field ->
            Box(Modifier.background(Ink.surface, CardShape).border(1.dp, Ink.line, CardShape).padding(18.dp)) {
                if (value.isEmpty()) Text(hint, style = Type.body, color = Ink.faint)
                field()
            }
        },
    )
}
