package com.jakob.esputils.ui.stage

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import org.intellij.lang.annotations.Language

/** Everything that changes about the drawn device, read while drawing so frames do not recompose. */
class DevicePose(
    val yaw: () -> Float,
    val pitch: () -> Float,
    val press: () -> Float,
    /** The LED's own colour. */
    val led: () -> Color,
    /** 0 dark .. 1 full brightness. */
    val glow: () -> Float,
    /** Light in the room: the device is dim until it is connected. */
    val light: () -> Float,
)

/** An AtomS3 Lite, 24 × 24 × 9.5 mm, USB-C towards the bottom of the screen. */
@Composable
fun DeviceModel(pose: DevicePose, modifier: Modifier = Modifier) {
    if (Build.VERSION.SDK_INT >= 33) {
        val shader = remember { RuntimeShader(DEVICE_SHADER) }
        val brush = remember(shader) { ShaderBrush(shader) }
        Canvas(modifier) { drawShaded(shader, brush, pose) }
    } else {
        Canvas(modifier) { drawFlat(pose) }
    }
}

@RequiresApi(33)
private fun DrawScope.drawShaded(shader: RuntimeShader, brush: ShaderBrush, pose: DevicePose) {
    val led = pose.led()
    shader.setFloatUniform("size", size.width, size.height)
    shader.setFloatUniform("angles", pose.yaw(), pose.pitch())
    shader.setFloatUniform("press", pose.press())
    shader.setFloatUniform("light", pose.light())
    val glow = pose.glow()
    shader.setFloatUniform("led", linear(led.red) * glow, linear(led.green) * glow, linear(led.blue) * glow)
    drawRect(brush)
}

private fun linear(channel: Float) = Math.pow(channel.toDouble(), 2.2).toFloat()

/** Signed distances in units of 12 mm: x and y -1..1, the top at z = 0.396. */
@Language("AGSL")
private const val DEVICE_SHADER = """
uniform float2 size;
uniform float2 angles;
uniform float press;
uniform float light;
uniform float3 led;

float box2(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}
float extrude(float d, float z, float h, float r) {
    float2 w = float2(d + r, abs(z) - h + r);
    return min(max(w.x, w.y), 0.0) + length(max(w, 0.0)) - r;
}
float button2(float2 p) { return box2(p - float2(0.0, 0.2), float2(0.46, 0.46), 0.10); }

// x: distance, y: material (0 case, 1 button, 2 metal, 3 dark, 4 cream connector)
float2 pick(float2 a, float2 b) { return a.x < b.x ? a : b; }

float2 scene(float3 p) {
    float body = extrude(box2(p.xy, float2(1.0), 0.32), p.z, 0.396, 0.07);
    // Seam between the two halves of the case.
    body += 0.012 * smoothstep(0.022, 0.0, abs(p.z + 0.03));
    float b2 = button2(p.xy);
    body = max(body, -max(abs(b2 - 0.022) - 0.020, 0.24 - p.z));
    // The bay for both connectors at the front.
    float bay = box2(p.xy - float2(0.0, -0.86), float2(0.375, 0.40), 0.03);
    body = max(body, -max(bay, -0.33 - p.z));
    // Reset button on the side.
    float side = box2(p.yz - float2(0.15, -0.02), float2(0.20, 0.16), 0.04);
    body = max(body, -max(abs(side - 0.012) - 0.010, 0.96 - p.x));
    float2 hit = float2(body, 0.0);

    float top = 0.425 - 0.07 * press;
    hit = pick(hit, float2(extrude(b2, p.z - (top - 0.15), 0.15, 0.035), 1.0));

    float shell2 = box2(p.xz - float2(0.0, 0.19), float2(0.345, 0.135), 0.125);
    float shell = max(shell2, abs(p.y + 0.74) - 0.27);
    shell = max(shell, -max(box2(p.xz - float2(0.0, 0.19), float2(0.305, 0.095), 0.09), p.y + 0.62));
    hit = pick(hit, float2(shell - 0.004, 2.0));
    float tongue = max(box2(p.xz - float2(0.0, 0.19), float2(0.23, 0.022), 0.01), abs(p.y + 0.78) - 0.16);
    hit = pick(hit, float2(tongue, 3.0));

    float port = max(box2(p.xz - float2(0.0, -0.13), float2(0.35, 0.15), 0.02), abs(p.y + 0.74) - 0.25);
    port = max(port, -max(box2(p.xz - float2(0.0, -0.12), float2(0.27, 0.10), 0.01), p.y + 0.70));
    return pick(hit, float2(port, 4.0));
}

float3 normalAt(float3 p) {
    float2 e = float2(0.0015, -0.0015);
    return normalize(e.xyy * scene(p + e.xyy).x + e.yyx * scene(p + e.yyx).x +
                     e.yxy * scene(p + e.yxy).x + e.xxx * scene(p + e.xxx).x);
}

float3 toModel(float3 v) {
    float c = cos(angles.y); float s = sin(angles.y);
    v = float3(v.x, c * v.y - s * v.z, s * v.y + c * v.z);
    c = cos(angles.x); s = sin(angles.x);
    return float3(c * v.x + s * v.y, -s * v.x + c * v.y, v.z);
}

half4 main(float2 fragCoord) {
    float2 uv = (2.0 * fragCoord - size) / min(size.x, size.y);
    uv.y = -uv.y;
    float3 ro = toModel(float3(0.0, 0.0, 7.0));
    float3 rd = toModel(normalize(float3(uv * 1.72, -7.0)));

    // The light of the LED in the air around the device.
    float3 ledPos = float3(0.0, 0.2, 0.40);
    float toLed = length(cross(rd, ledPos - ro));
    float halo = 0.30 * exp(-2.6 * toLed) * smoothstep(1.72, 0.7, length(uv * 1.72));
    float3 color = led * halo;
    float alpha = clamp(max(color.r, max(color.g, color.b)), 0.0, 1.0);

    // Only rays that cross the bounding box are marched.
    float3 inv = 1.0 / rd;
    float3 t0 = (-float3(1.03, 1.03, 0.45) - ro) * inv;
    float3 t1 = (float3(1.03, 1.03, 0.45) - ro) * inv;
    float3 tn = min(t0, t1); float3 tf = max(t0, t1);
    float tNear = max(tn.x, max(tn.y, tn.z));
    float tFar = min(tf.x, min(tf.y, tf.z));
    if (tNear < tFar) {
        float t = tNear;
        float material = -1.0;
        float closest = 1.0;
        for (int i = 0; i < 44; i++) {
            float2 h = scene(ro + rd * t);
            closest = min(closest, h.x);
            if (h.x < 0.0016) { material = h.y; break; }
            t += h.x * 0.92;
            if (t > tFar) break;
        }
        // Rays that just graze the edge fade out, which is all the antialiasing the outline needs.
        float cover = material >= 0.0 ? 1.0 : smoothstep(0.009, 0.0, closest);
        if (cover > 0.0) {
            float3 p = ro + rd * t;
            float3 n = normalAt(p);
            float3 key = toModel(normalize(float3(-0.55, 0.75, 0.75)));
            float3 fill = toModel(normalize(float3(0.8, -0.3, 0.6)));
            float3 h = normalize(key - rd);
            float ao = clamp(0.35 + 4.0 * scene(p + n * 0.05).x + 2.4 * scene(p + n * 0.16).x, 0.0, 1.0);
            float diffuse = max(dot(n, key), 0.0);
            float fresnel = pow(1.0 - max(dot(n, -rd), 0.0), 3.0);

            float3 albedo = float3(0.80, 0.81, 0.83);
            float gloss = 24.0; float shine = 0.16;
            if (material > 3.5) { albedo = float3(0.62, 0.60, 0.55); }
            else if (material > 2.5) { albedo = float3(0.03); }
            else if (material > 1.5) { albedo = float3(0.33, 0.34, 0.36); gloss = 60.0; shine = 0.9; }

            float3 lit = albedo * (0.05 + 0.62 * diffuse + 0.10 * max(dot(n, fill), 0.0)) * ao;
            lit += shine * pow(max(dot(n, h), 0.0), gloss) * ao;
            lit += float3(0.10, 0.11, 0.13) * fresnel;
            lit *= light;
            // The plastic takes on the colour of the light inside, instead of only getting brighter.
            if (material < 1.5) lit *= mix(float3(1.0), 0.35 + led, 0.75 * clamp(max(led.r, max(led.g, led.b)), 0.0, 1.0) * exp(-2.4 * length(p.xy - float2(0.0, 0.2))));

            // The LED sits below the button: a bright slit, and light that soaks through the white plastic.
            float2 q = p.xy - float2(0.0, 0.2);
            if (material < 1.5) {
                float r = length(q);
                float inside = smoothstep(0.02, -0.06, button2(p.xy));
                float soak = material > 0.5 ? 0.95 * exp(-3.6 * r) + 0.12 * inside : 0.42 * exp(-2.6 * r);
                float gap = smoothstep(0.045, 0.0, abs(button2(p.xy) - 0.022));
                lit += led * (soak * (0.4 + 0.6 * max(n.z, 0.0)) + 1.1 * gap * exp(-1.2 * r) * step(0.2, p.z));
            } else {
                lit += led * 0.10 * albedo;
            }
            lit += led * fresnel * 0.35;
            if (material > 0.5 && material < 1.5) {
                float slit = box2(q, float2(0.017, 0.085), 0.017);
                float core = smoothstep(0.012, -0.004, slit);
                float strength = max(led.r, max(led.g, led.b));
                lit = mix(lit, float3(0.10) * light, core * (1.0 - min(strength * 4.0, 1.0)));
                lit += core * (led * 3.0 + strength * 0.5) + led * 1.3 * exp(-14.0 * max(slit, 0.0));
            }
            color = mix(color, lit, cover);
            alpha = mix(alpha, 1.0, cover);
        }
    }
    color = 1.0 - exp(-1.5 * color);
    color = pow(color, float3(1.0 / 2.2));
    // One bit of noise hides banding in the halo.
    color += (fract(sin(dot(fragCoord, float2(12.9898, 78.233))) * 43758.5453) - 0.5) / 255.0;
    color = clamp(color, 0.0, 1.0);
    // Premultiplied: the halo only adds light.
    if (alpha < 0.999) alpha = max(alpha, max(color.r, max(color.g, color.b)));
    return half4(half3(color), half(clamp(alpha, 0.0, 1.0)));
}
"""

/** For Android 12 and older: the same device seen from above, without the shader. */
private fun DrawScope.drawFlat(pose: DevicePose) {
    val side = size.minDimension * 0.52f
    val light = pose.light()
    val glow = pose.glow()
    val led = pose.led()
    fun grey(v: Float) = (v * (0.25f + 0.75f * light)).let { Color(it, it, it * 1.02f.coerceAtMost(1f / maxOf(it, 0.01f))) }
    drawCircle(Brush.radialGradient(listOf(led.copy(alpha = 0.45f * glow), Color.Transparent), radius = size.minDimension / 2))
    rotate(Math.toDegrees(pose.yaw().toDouble()).toFloat() * -1f) {
        scale(1f, 0.92f + 0.08f * (1f - pose.pitch())) {
            val origin = Offset(center.x - side / 2, center.y - side / 2)
            drawRoundRect(grey(0.42f), origin + Offset(0f, side * 0.10f), Size(side, side), CornerRadius(side * 0.17f))
            drawRoundRect(Brush.linearGradient(listOf(grey(0.95f), grey(0.72f)), origin, origin + Offset(side, side)), origin, Size(side, side), CornerRadius(side * 0.17f))
            val usb = Size(side * 0.36f, side * 0.26f)
            drawRoundRect(Brush.verticalGradient(listOf(grey(0.35f), grey(0.62f))), Offset(center.x - usb.width / 2, origin.y + side - usb.height), usb, CornerRadius(side * 0.03f))
            val button = side * 0.46f * (1f - 0.03f * pose.press())
            val middle = Offset(center.x, center.y - side * 0.10f)
            val corner = middle - Offset(button / 2, button / 2)
            drawRoundRect(grey(0.38f), corner - Offset(side * 0.012f, side * 0.012f), Size(button + side * 0.024f, button + side * 0.024f), CornerRadius(side * 0.06f))
            drawRoundRect(grey(0.9f - 0.08f * pose.press()), corner, Size(button, button), CornerRadius(side * 0.05f))
            drawCircle(Brush.radialGradient(listOf(led.copy(alpha = 0.85f * glow), Color.Transparent), middle, side * 0.42f), side * 0.42f, middle)
            val slit = Size(side * 0.018f, side * 0.09f)
            drawRoundRect(if (glow > 0.02f) Color.White.copy(alpha = 0.6f + 0.4f * glow) else grey(0.3f), middle - Offset(slit.width / 2, slit.height / 2), slit, CornerRadius(slit.width))
        }
    }
}
