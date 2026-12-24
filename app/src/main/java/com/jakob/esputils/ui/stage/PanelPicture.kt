package com.jakob.esputils.ui.stage

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.res.ResourcesCompat
import com.jakob.esputils.R

/** What the display of the T-Embed shows, in the look of firmware/src/screen.cpp. */
data class PanelPicture(
    val on: Boolean = false,
    val connected: Boolean = false,
    val status: String = "",
    val battery: Int? = null,
    val charging: Boolean = false,
    val title: String = "",
    val detail: String = "",
    val accent: Int = 0xFF2BE8C8.toInt(),
    val sending: Boolean = false,
    /** Bars 0..1, for everything that listens. */
    val bars: List<Float> = emptyList(),
    val warning: Boolean = false,
)

/** Draws a [PanelPicture] in twice the resolution of the real display. */
class PanelPainter(context: Context) {
    private val hero = ResourcesCompat.getFont(context, R.font.space_grotesk_bold) ?: Typeface.DEFAULT_BOLD
    private val small = ResourcesCompat.getFont(context, R.font.inter_medium) ?: Typeface.DEFAULT
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val shape = Paint(Paint.ANTI_ALIAS_FLAG)

    fun draw(picture: PanelPicture, into: Bitmap) {
        val canvas = Canvas(into)
        canvas.drawColor(if (picture.on) BACK else 0xFF000000.toInt())
        if (!picture.on) return
        canvas.scale(into.width / 320f, into.height / 170f)
        circle(canvas, 16f, 15f, 4f, if (picture.connected) picture.accent else FAINT)
        write(canvas, picture.status, 28f, 15f, 12f, DIM, small, Paint.Align.LEFT, 170f)
        picture.battery?.let { percent ->
            shape.color = DIM
            shape.style = Paint.Style.STROKE
            shape.strokeWidth = 1f
            canvas.drawRoundRect(RectF(284.5f, 9.5f, 307.5f, 20.5f), 3f, 3f, shape)
            shape.style = Paint.Style.FILL
            canvas.drawRect(308f, 13f, 310f, 17f, shape)
            shape.color = if (percent <= 15 && !picture.charging) 0xFFFF5C5C.toInt() else if (picture.charging) picture.accent else TEXT
            canvas.drawRoundRect(RectF(286.5f, 11.5f, 286.5f + maxOf(2f, 19f * percent / 100), 18.5f), 1.5f, 1.5f, shape)
            write(canvas, "$percent%", 277f, 15f, 12f, DIM, small, Paint.Align.RIGHT, 60f)
        }
        if (picture.bars.isNotEmpty()) return bars(canvas, picture)
        if (picture.sending) {
            shape.color = mix(BACK, picture.accent, 0.35f)
            canvas.drawRoundRect(RectF(8f, 60f, 312f, 136f), 18f, 18f, shape)
        }
        text.typeface = hero
        text.textSize = 42f
        val size = if (text.measureText(picture.title) <= 290f) 42f else 26f
        write(canvas, picture.title, 160f, 88f, size, TEXT, hero, Paint.Align.CENTER, 300f)
        write(canvas, picture.detail, 160f, 126f, 14f, picture.accent, small, Paint.Align.CENTER, 300f)
    }

    private fun bars(canvas: Canvas, picture: PanelPicture) {
        val tone = if (picture.warning) 0xFFFF4D5E.toInt() else picture.accent
        circle(canvas, 24f, 48f, 5f, tone)
        write(canvas, picture.title, 40f, 48f, 21f, TEXT, hero, Paint.Align.LEFT, 180f)
        write(canvas, picture.detail, 308f, 48f, 12f, DIM, small, Paint.Align.RIGHT, 120f)
        val width = 300f / picture.bars.size
        picture.bars.forEachIndexed { i, level ->
            shape.color = mix(mix(BACK, tone, 0.35f), tone, level)
            canvas.drawRect(10 + i * width, 160 - 86 * level, 10 + (i + 1) * width - if (width > 3) 1f else 0f, 162f, shape)
        }
    }

    private fun circle(canvas: Canvas, x: Float, y: Float, r: Float, color: Int) {
        shape.style = Paint.Style.FILL
        shape.color = color
        canvas.drawCircle(x, y, r, shape)
    }

    private fun write(canvas: Canvas, value: String, x: Float, y: Float, size: Float, color: Int, face: Typeface, align: Paint.Align, width: Float) {
        text.typeface = face
        text.textSize = size
        text.color = color
        text.textAlign = align
        val line = TextUtils.ellipsize(value, text, width, TextUtils.TruncateAt.END).toString()
        canvas.drawText(line, x, y - (text.ascent() + text.descent()) / 2, text)
    }

    private fun mix(a: Int, b: Int, t: Float): Int = androidx.core.graphics.ColorUtils.blendARGB(a, b, t.coerceIn(0f, 1f))

    companion object {
        const val WIDTH = 640
        const val HEIGHT = 340
        private const val BACK = 0xFF0A0D12.toInt()
        private const val TEXT = 0xFFF1F4F8.toInt()
        private const val DIM = 0xFF8A94A3.toInt()
        private const val FAINT = 0xFF2A323E.toInt()
    }
}
