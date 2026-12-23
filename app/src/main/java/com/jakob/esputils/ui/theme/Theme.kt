package com.jakob.esputils.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.jakob.esputils.R

/** A dark room. The only colour in it is the light of the device. */
object Ink {
    val background = Color(0xFF07080A)
    val sheet = Color(0xFF101216)
    val surface = Color(0xFF14161B)
    val raised = Color(0xFF1C1F26)
    val line = Color(0xFF262A32)
    val text = Color(0xFFF3F4F6)
    val muted = Color(0xFFA3A8B3)
    val faint = Color(0xFF7C828E)
    val danger = Color(0xFFFF8A7A)
}

/** The LED colour, lightened where needed so that text and lines in it stay readable on [Ink.background]. */
val LocalAccent = compositionLocalOf { Color(0xFF2BE8C8) }

/** Off when the user turned animations off in the system. */
val LocalMotion = staticCompositionLocalOf { true }

fun readableAccent(led: Color): Color {
    var color = led
    var step = 0
    // 0.2 luminance is a contrast of about 5:1 on the background.
    while (color.luminance() < 0.2f && step < 20) color = lerp(led, Color.White, ++step / 20f)
    return color
}

private val grotesk = FontFamily(Font(R.font.space_grotesk_bold, FontWeight.Bold))
private val inter = FontFamily(Font(R.font.inter_medium, FontWeight.Medium), Font(R.font.inter_semibold, FontWeight.SemiBold))

object Type {
    val hero = TextStyle(fontFamily = grotesk, fontWeight = FontWeight.Bold, fontSize = 34.sp, lineHeight = 38.sp, letterSpacing = (-0.8).sp)
    val title = TextStyle(fontFamily = grotesk, fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = (-0.3).sp)
    val item = TextStyle(fontFamily = inter, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp)
    val body = TextStyle(fontFamily = inter, fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 21.sp)
    val small = TextStyle(fontFamily = inter, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp)
}

@Composable
fun EspUtilsTheme(led: Color, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val motion = android.provider.Settings.Global.getFloat(
        context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f,
    ) != 0f
    val accent by animateColorAsState(readableAccent(led), tween(250), label = "accent")
    MaterialTheme(
        colorScheme = darkColorScheme(
            background = Ink.background, surface = Ink.surface, onSurface = Ink.text, onBackground = Ink.text,
            primary = accent, onPrimary = Ink.background, surfaceContainerLow = Ink.sheet,
        ),
    ) {
        CompositionLocalProvider(
            LocalAccent provides accent,
            LocalMotion provides motion,
            LocalTextSelectionColors provides TextSelectionColors(accent, accent.copy(alpha = 0.3f)),
            content = content,
        )
    }
}
