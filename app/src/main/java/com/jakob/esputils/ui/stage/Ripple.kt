package com.jakob.esputils.ui.stage

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import org.intellij.lang.annotations.Language

/** Bends the interface where a wave passes, like a lens running up from the port. Android 13 and newer. */
@Composable
fun Modifier.rippled(stage: StageState): Modifier {
    if (Build.VERSION.SDK_INT < 33) return this
    val shader = remember { RuntimeShader(RIPPLE_SHADER) }
    val density = LocalDensity.current
    val width = with(density) { 54.dp.toPx() }
    val push = with(density) { 11.dp.toPx() }
    return graphicsLayer { renderEffect = effect(shader, stage, size.width, size.height, width, push) }
}

@RequiresApi(33)
private fun effect(shader: RuntimeShader, stage: StageState, w: Float, h: Float, width: Float, push: Float): androidx.compose.ui.graphics.RenderEffect? {
    val waves = stage.visibleWaves()
    if (waves.isEmpty()) return null
    val radii = FloatArray(MAX_WAVES)
    val pushes = FloatArray(MAX_WAVES)
    waves.takeLast(MAX_WAVES).forEachIndexed { i, wave ->
        radii[i] = wave.progress * h * 1.15f
        pushes[i] = push * wave.strength * (1f - wave.progress) * minOf(1f, wave.progress * 6f)
    }
    shader.setFloatUniform("origin", w / 2, h)
    shader.setFloatUniform("radii", radii)
    shader.setFloatUniform("pushes", pushes)
    shader.setFloatUniform("width", width)
    return RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
}

private const val MAX_WAVES = 4

@Language("AGSL")
private const val RIPPLE_SHADER = """
uniform shader content;
uniform float2 origin;
uniform float radii[4];
uniform float pushes[4];
uniform float width;

half4 main(float2 p) {
    float2 d = p - origin;
    float r = max(length(d), 1.0);
    float shift = 0.0;
    for (int i = 0; i < 4; i++) {
        float x = (r - radii[i]) / width;
        shift += pushes[i] * 2.3 * x * exp(-x * x);
    }
    if (abs(shift) < 0.05) return content.eval(p);
    float2 offset = d / r * shift;
    half4 c = content.eval(p - offset);
    // A trace of dispersion, as in glass.
    c.r = content.eval(p - offset * 1.25).r;
    c.b = content.eval(p - offset * 0.75).b;
    return c;
}
"""
