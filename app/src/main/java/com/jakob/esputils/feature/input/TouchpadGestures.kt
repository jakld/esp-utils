package com.jakob.esputils.feature.input

import kotlin.math.abs
import kotlin.math.hypot

/**
 * Turns fingers into mouse actions: one finger moves, a tap clicks, tap and hold drags, two fingers scroll or
 * right-click, three middle-click. Positions are in dp, times in ms.
 *
 * A tap presses the button at once and lets go a moment later. If the finger comes back before that, the button
 * simply stays down, so dragging never looks like a double click to the computer.
 */
class TouchpadGestures(private val out: Output) {
    interface Output {
        fun move(dx: Float, dy: Float, speed: Float)
        fun scroll(dx: Float, dy: Float)
        fun button(button: Int, down: Boolean)
    }

    class Finger(val id: Long, val x: Float, val y: Float)

    /** When [onTime] has to be called, if nothing happens before. */
    var deadline: Long? = null
        private set

    private var fingers = emptyMap<Long, Finger>()
    private var startedAt = 0L
    private var lastAt = 0L
    private var most = 0
    private var moved = false
    private var travelX = 0f
    private var travelY = 0f
    private var dragging = false

    /** All fingers that are down right now. */
    fun onTouch(time: Long, now: List<Finger>) {
        onTime(time)
        if (fingers.isEmpty() && now.isNotEmpty()) begin(time)
        if (now.size > most) {
            most = now.size
            if (most > 1 && dragging) {
                dragging = false
                out.button(MouseButton.LEFT, false)
            }
        }
        val same = now.size == fingers.size && now.all { it.id in fingers }
        if (same && now.isNotEmpty()) {
            val dx = now.map { it.x - fingers.getValue(it.id).x }.average().toFloat()
            val dy = now.map { it.y - fingers.getValue(it.id).y }.average().toFloat()
            travelX += dx
            travelY += dy
            if (moved) {
                // After scrolling, the finger that is lifted last must not move the pointer.
                if (now.size == 1 && most == 1) out.move(dx, dy, hypot(dx, dy) / (time - lastAt).coerceAtLeast(1))
                else if (now.size == 2 && most == 2) out.scroll(dx, dy)
            } else if (hypot(travelX, travelY) > SLOP) {
                moved = true
            }
        }
        val ended = fingers.isNotEmpty() && now.isEmpty()
        fingers = now.associateBy { it.id }
        lastAt = time
        if (ended) end(time)
    }

    fun onTime(time: Long) {
        if (time >= (deadline ?: return)) {
            deadline = null
            out.button(MouseButton.LEFT, false)
        }
    }

    /** Lets go of everything, e.g. when the screen closes. */
    fun cancel() {
        if (dragging || deadline != null) out.button(MouseButton.LEFT, false)
        deadline = null
        dragging = false
        fingers = emptyMap()
    }

    private fun begin(time: Long) {
        dragging = deadline != null  // The button is still down from the tap before.
        deadline = null
        startedAt = time
        most = 0
        moved = false
        travelX = 0f
        travelY = 0f
    }

    private fun end(time: Long) {
        val tap = !moved && time - startedAt < TAP_MS
        if (dragging) {
            dragging = false
            out.button(MouseButton.LEFT, false)
            if (tap) click(MouseButton.LEFT)
        } else if (tap) {
            when (most) {
                1 -> {
                    out.button(MouseButton.LEFT, true)
                    deadline = time + TAP_AGAIN_MS
                }
                2 -> click(MouseButton.RIGHT)
                3 -> click(MouseButton.MIDDLE)
            }
        }
    }

    private fun click(button: Int) {
        out.button(button, true)
        out.button(button, false)
    }

    private companion object {
        const val SLOP = 4f
        const val TAP_MS = 220L
        const val TAP_AGAIN_MS = 170L
    }
}

/** Collects fractions until there is a whole step to send. */
class StepCounter(private val size: Float = 1f) {
    private var rest = 0f

    fun add(value: Float) {
        rest += value
    }

    fun take(limit: Int): Int {
        val steps = (rest / size).toInt().coerceIn(-limit, limit)
        rest -= steps * size
        return steps
    }

    val pending: Boolean get() = abs(rest) >= size

    fun reset() {
        rest = 0f
    }
}
