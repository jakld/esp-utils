package com.jakob.esputils.ui.stage

import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/** Turning the model with a finger: it follows, runs on a little, and comes back when the screen is left. */
class Turn {
    // A quaternion, turned around the axes of the screen.
    private var x = 0f
    private var y = 0f
    private var z = 0f
    private var w = 1f
    private var speedX = 0f
    private var speedY = 0f
    private var dragging = false

    fun start() {
        dragging = true
        speedX = 0f
        speedY = 0f
    }

    /** [dx] and [dy] in radians, [seconds] since the last call. */
    fun drag(dx: Float, dy: Float, seconds: Float) {
        rotate(dy, dx)
        if (seconds <= 0f) return
        speedX += (dx / seconds - speedX) * 0.4f
        speedY += (dy / seconds - speedY) * 0.4f
    }

    fun end() {
        dragging = false
    }

    fun advance(seconds: Float, held: Boolean) {
        if (dragging && held) return
        dragging = false
        if (held) {
            if (speedX * speedX + speedY * speedY < 1e-4f) return
            rotate(speedY * seconds, speedX * seconds)
            val slower = exp(-2.6f * seconds)
            speedX *= slower
            speedY *= slower
            return
        }
        speedX = 0f
        speedY = 0f
        if (w > 0.99999f) return
        // The short way back
        if (w < 0) {
            x = -x; y = -y; z = -z; w = -w
        }
        val angle = 2 * acos(w.coerceIn(-1f, 1f))
        val length = sqrt(x * x + y * y + z * z).coerceAtLeast(1e-6f)
        val left = (angle * exp(-7f * seconds)).let { if (it < 0.004f) 0f else it }
        val s = sin(left / 2) / length
        x *= s; y *= s; z *= s
        w = cos(left / 2)
    }

    private fun rotate(aroundX: Float, aroundY: Float) {
        val angle = sqrt(aroundX * aroundX + aroundY * aroundY)
        if (angle < 1e-6f) return
        val s = sin(angle.coerceAtMost(PI.toFloat()) / 2) / angle
        val ax = aroundX * s
        val ay = aroundY * s
        val aw = cos(angle.coerceAtMost(PI.toFloat()) / 2)
        val nx = aw * x + ax * w + ay * z
        val ny = aw * y + ay * w - ax * z
        val nz = aw * z + ax * y - ay * x
        val nw = aw * w - ax * x - ay * y
        val n = sqrt(nx * nx + ny * ny + nz * nz + nw * nw)
        x = nx / n; y = ny / n; z = nz / n; w = nw / n
    }

    /** Column by column, as OpenGL wants it. */
    fun matrix(out: FloatArray) {
        out.fill(0f)
        out[0] = 1 - 2 * (y * y + z * z); out[1] = 2 * (x * y + z * w); out[2] = 2 * (x * z - y * w)
        out[4] = 2 * (x * y - z * w); out[5] = 1 - 2 * (x * x + z * z); out[6] = 2 * (y * z + x * w)
        out[8] = 2 * (x * z + y * w); out[9] = 2 * (y * z - x * w); out[10] = 1 - 2 * (x * x + y * y)
        out[15] = 1f
    }
}
