package com.jakob.esputils.ui.components

import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import com.jakob.esputils.R
import com.jakob.esputils.ui.theme.Ink
import com.jakob.esputils.ui.theme.LocalAccent
import com.jakob.esputils.ui.theme.Type

/** A quiet surface that keeps things together. */
@Composable
fun Card(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(CardShape).background(Ink.surface).border(1.dp, Ink.line, CardShape).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp), content = content,
    )
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.semantics { heading() }, style = Type.title, color = Ink.text)
}

@Composable
fun Problem(code: String?, modifier: Modifier = Modifier) {
    if (code != null) Text(androidx.compose.ui.res.stringResource(problemText(code)), modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = Type.body, color = Ink.danger)
}

/** What the short codes of the device mean for the user. */
@StringRes
fun problemText(code: String): Int = when (code) {
    "offline" -> R.string.problem_offline
    "busy" -> R.string.problem_busy
    "no_card" -> R.string.problem_card
    "no_chip" -> R.string.problem_chip
    "band" -> R.string.problem_band
    "full", "storage" -> R.string.problem_full
    "exists" -> R.string.problem_exists
    "read_only" -> R.string.problem_read_only
    "lost" -> R.string.problem_lost
    "too_long" -> R.string.problem_too_long
    "write_failed", "not_written" -> R.string.problem_write
    "not_ndef", "wrong_type" -> R.string.problem_ndef
    "not_empty" -> R.string.problem_not_empty
    "protected" -> R.string.problem_protected
    "not_playable" -> R.string.problem_play
    "phone" -> R.string.problem_phone
    else -> R.string.problem_other
}

/** Levels 0..1 side by side. */
@Composable
fun Levels(levels: List<Float>, label: String, modifier: Modifier = Modifier, tint: Color = LocalAccent.current) {
    Canvas(modifier.fillMaxWidth().semantics { contentDescription = label }) {
        if (levels.isEmpty()) return@Canvas
        val step = size.width / levels.size
        val gap = if (step > 4.dp.toPx()) 2.dp.toPx() else if (step > 2.dp.toPx()) 0.75.dp.toPx() else 0f
        levels.forEachIndexed { i, level ->
            val h = (size.height * level.coerceIn(0f, 1f)).coerceAtLeast(2.dp.toPx())
            drawRoundRect(lerp(Ink.line, tint, (0.25f + level).coerceAtMost(1f)), Offset(i * step + gap / 2, size.height - h), Size(step - gap, h), CornerRadius(1.5.dp.toPx()))
        }
    }
}

/** One level from left to right. */
@Composable
fun Meter(level: Float, modifier: Modifier = Modifier) {
    val accent = LocalAccent.current
    val shown by animateFloatAsState(level.coerceIn(0f, 1f), tween(120), label = "level")
    Canvas(modifier.fillMaxWidth().height(12.dp)) {
        drawRoundRect(Ink.raised, cornerRadius = CornerRadius(size.height / 2))
        drawRoundRect(accent, size = Size(maxOf(size.height, size.width * shown), size.height), cornerRadius = CornerRadius(size.height / 2))
    }
}

@Composable
fun LightSlider(
    value: Float, onChange: (Float) -> Unit, label: String, icon: ImageVector,
    brush: Brush = Brush.horizontalGradient(listOf(Ink.raised, LocalAccent.current)),
) {
    val change by rememberUpdatedState(onChange)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Icon(icon, null, Modifier.size(20.dp), Ink.muted)
        Canvas(
            Modifier
                .weight(1f)
                .height(44.dp)
                .semantics {
                    contentDescription = label
                    progressBarRangeInfo = ProgressBarRangeInfo(value, 0f..1f)
                    setProgress {
                        change(it.coerceIn(0f, 1f))
                        true
                    }
                }
                .pointerInput(Unit) {
                    val inset = 14.dp.toPx()
                    fun at(x: Float) = ((x - inset) / (size.width - 2 * inset)).coerceIn(0f, 1f)
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        change(at(down.position.x))
                        drag(down.id) {
                            it.consume()
                            change(at(it.position.x))
                        }
                    }
                },
        ) {
            val h = 14.dp.toPx()
            val inset = 14.dp.toPx()
            drawRoundRect(brush, Offset(0f, center.y - h / 2), Size(size.width, h), CornerRadius(h / 2))
            val x = inset + value * (size.width - 2 * inset)
            drawCircle(Ink.background, 16.dp.toPx(), Offset(x, center.y))
            drawCircle(Color.White, 13.dp.toPx(), Offset(x, center.y))
        }
    }
}
