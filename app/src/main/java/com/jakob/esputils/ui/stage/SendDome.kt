package com.jakob.esputils.ui.stage

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.jakob.esputils.R
import com.jakob.esputils.ui.components.Icons
import com.jakob.esputils.ui.theme.Ink
import com.jakob.esputils.ui.theme.LocalAccent
import com.jakob.esputils.ui.theme.LocalMotion
import com.jakob.esputils.ui.theme.Type
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

val DomeRadius = 112.dp

/** Space screens keep free at the bottom. */
val DomeSpace = 138.dp

private val DomeShape = GenericShape { size, _ ->
    addArc(Rect(0f, 0f, size.width, size.height * 2), 180f, 180f)
    close()
}

/** What the send button sends. */
data class DomeSignal(val icon: ImageVector, val title: String, val source: String)

/**
 * The send button: a half circle around the phone's USB-C port, where the device is plugged in.
 * Pressing sends, holding repeats. The button on the device looks the same from here ([active]).
 */
@Composable
fun SendDome(
    stage: StageState,
    signal: DomeSignal?,
    active: Boolean,
    onPress: () -> Unit,
    onRelease: () -> Unit,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    var touched by remember { mutableStateOf(false) }
    val down = touched || active
    val fill by animateFloatAsState(if (down) 1f else 0f, tween(if (down) 60 else 320), label = "fill")
    val scale by animateFloatAsState(if (down) 0.95f else 1f, spring(0.45f, 700f), label = "scale")
    val ready by animateFloatAsState(if (signal != null) 1f else 0f, tween(300), label = "ready")
    val press by rememberUpdatedState(onPress)
    val release by rememberUpdatedState(onRelease)
    val label = signal?.let { stringResource(R.string.dome_send, it.title, it.source) } ?: stringResource(R.string.dome_empty)

    DomeFrame(stage, ready, fill, modifier, scale, running = down) {
        Box(
            Modifier
                .domeArea()
                .semantics(mergeDescendants = true) {
                    role = Role.Button
                    contentDescription = label
                    if (signal == null) disabled()
                    onClick {
                        onTap()
                        true
                    }
                }
                .pointerInput(signal != null) {
                    if (signal == null) return@pointerInput
                    awaitEachGesture {
                        awaitFirstDown().consume()
                        touched = true
                        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                        // The same device lets go that was pressed, even if another one is in the middle by then.
                        val letGo = release
                        press()
                        try {
                            waitForUpOrCancellation()
                        } finally {
                            touched = false
                            letGo()
                        }
                    }
                },
            contentAlignment = Alignment.TopCenter,
        ) {
            AnimatedContent(
                signal,
                transitionSpec = {
                    (fadeIn(tween(200)) + slideInVertically { it / 3 }) togetherWith (fadeOut(tween(120)) + slideOutVertically { -it / 3 })
                },
                contentKey = { it?.title to it?.source },
                contentAlignment = Alignment.Center,
                label = "signal",
            ) { current ->
                if (current == null) DomeLabel(Icons.Waves, null, stringResource(R.string.dome_empty), fill, tint = Ink.faint)
                else DomeLabel(current.icon, current.title, current.source, fill)
            }
        }
    }
}

/** The part of the half circle that can be touched and written on. */
fun Modifier.domeArea(): Modifier = size((DomeRadius - 10.dp) * 2, DomeRadius - 10.dp).clip(DomeShape)

/** What the half circle does right now. */
@Composable
fun DomeLabel(icon: ImageVector, title: String?, detail: String?, fill: Float, modifier: Modifier = Modifier, tint: Color = LocalAccent.current) {
    // The half circle cannot grow with the text, so very large font settings stop here. TalkBack reads all of it.
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.2f))) {
        Column(
            modifier.padding(top = 18.dp).widthIn(max = 138.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(icon, null, Modifier.size(24.dp), lerp(tint, Ink.text, fill))
            if (title != null) Text(title, style = Type.item, color = Ink.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail != null) Text(
                detail, Modifier.widthIn(max = 124.dp), style = Type.small, color = lerp(Ink.muted, Ink.text, fill), textAlign = TextAlign.Center,
                maxLines = if (title == null) 2 else 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * The glass half circle around the port that every feature uses for its main action.
 * [ready] 0..1: usable, [fill] 0..1: pressed, [progress] 0..1: a ring that closes while it is held.
 */
@Composable
fun DomeFrame(
    stage: StageState,
    ready: Float,
    fill: Float,
    modifier: Modifier = Modifier,
    scale: Float = 1f,
    running: Boolean = false,
    progress: () -> Float = { 0f },
    content: @Composable BoxScope.() -> Unit,
) {
    val accent = LocalAccent.current
    val motion = LocalMotion.current
    Box(
        modifier
            .size(DomeRadius * 2, DomeRadius)
            .graphicsLayer {
                val shown = stage.linked.value
                alpha = shown.coerceIn(0f, 1f)
                translationY = size.height * 0.5f * (1f - shown)
                scaleX = scale
                scaleY = scale
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f)
            },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.width / 2
            val port = Offset(r, size.height)
            fun arc(radius: Float) = Offset(port.x - radius, port.y - radius) to Size(radius * 2, radius * 2)
            // Glass body with light from the port.
            drawCircle(
                Brush.radialGradient(
                    0f to lerp(Ink.raised, accent, 0.30f * ready + 0.55f * fill), 1f to lerp(Ink.surface, accent, 0.05f + 0.45f * fill),
                    center = port, radius = r,
                ),
                r - 10.dp.toPx(), port,
            )
            val breath = if (motion && ready > 0f && !running) 0.5f + 0.5f * sin(stage.time * 2f * PI.toFloat() / 3.2f) else 1f
            val (edgeAt, edgeSize) = arc(r - 10.dp.toPx())
            drawArc(accent.copy(alpha = 0.25f + ready * (0.35f + 0.35f * breath)), 180f, 180f, false, edgeAt, edgeSize, style = Stroke(1.75.dp.toPx()))
            val held = progress()
            if (held > 0f) {
                // Closes from both ends at the bottom towards the top.
                val sweep = 90f * held
                val ring = Stroke(5.dp.toPx(), cap = StrokeCap.Round)
                drawArc(accent, 180f, sweep, false, edgeAt, edgeSize, style = ring)
                drawArc(accent, 360f - sweep, sweep, false, edgeAt, edgeSize, style = ring)
            }
            // Fine ticks outside, lit from the middle outwards while sending.
            val ticks = 41
            for (i in 0 until ticks) {
                val angle = PI.toFloat() * (1f + i / (ticks - 1f))
                val fromTop = kotlin.math.abs(i - ticks / 2) / (ticks / 2f)
                val glow = if (running) 0.5f + 0.5f * sin(stage.time * 14f - fromTop * 7f) else 0f
                val direction = Offset(cos(angle), sin(angle))
                drawLine(
                    accent.copy(alpha = (0.16f + 0.14f * ready * breath + 0.6f * glow * fill) * (1f - 0.4f * fromTop)),
                    port + direction * (r - 6.dp.toPx()), port + direction * (r - (1.5f + if (i % 5 == 0) 0f else 2f).dp.toPx()),
                    1.5.dp.toPx(), StrokeCap.Round,
                )
            }
        }
        content()
    }
}
