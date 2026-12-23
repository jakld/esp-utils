package com.jakob.esputils.feature.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TouchpadGesturesTest {
    private val log = mutableListOf<String>()
    private val pad = TouchpadGestures(object : TouchpadGestures.Output {
        override fun move(dx: Float, dy: Float, speed: Float) { log += "move ${dx.toInt()},${dy.toInt()}" }
        override fun scroll(dx: Float, dy: Float) { log += "scroll ${dx.toInt()},${dy.toInt()}" }
        override fun button(button: Int, down: Boolean) { log += "$button ${if (down) "down" else "up"}" }
    })

    private fun touch(time: Long, vararg at: Pair<Int, Int>) =
        pad.onTouch(time, at.mapIndexed { i, (x, y) -> TouchpadGestures.Finger(i.toLong(), x.toFloat(), y.toFloat()) })

    @Test
    fun `a tap is a click`() {
        touch(0, 10 to 10)
        touch(80)
        assertEquals(listOf("1 down"), log)
        pad.onTime(pad.deadline!!)
        assertEquals(listOf("1 down", "1 up"), log)
        assertNull(pad.deadline)
    }

    @Test
    fun `moving is not a click`() {
        touch(0, 10 to 10)
        touch(10, 20 to 10)
        touch(20, 25 to 12)
        touch(30)
        assertEquals(listOf("move 5,2"), log)
    }

    @Test
    fun `resting is not a click`() {
        touch(0, 10 to 10)
        touch(900)
        assertTrue(log.isEmpty())
    }

    @Test
    fun `two taps are a double click`() {
        touch(0, 10 to 10)
        touch(60)
        touch(150, 10 to 10)
        touch(210)
        assertEquals(listOf("1 down", "1 up", "1 down", "1 up"), log)
    }

    @Test
    fun `tap and hold drags without letting go in between`() {
        touch(0, 10 to 10)
        touch(60)
        touch(150, 10 to 10)
        touch(160, 20 to 10)
        touch(170, 30 to 10)
        touch(2000)
        assertEquals(listOf("1 down", "move 10,0", "1 up"), log)
        assertNull(pad.deadline)
    }

    @Test
    fun `two fingers scroll or right-click`() {
        touch(0, 10 to 10)
        touch(20, 10 to 10, 50 to 10)
        touch(60, 10 to 10)
        touch(80)
        assertEquals(listOf("2 down", "2 up"), log)
        log.clear()
        touch(1000, 10 to 10, 50 to 10)
        touch(1010, 10 to 20, 50 to 20)
        touch(1020, 10 to 30, 50 to 30)
        // The last finger to leave must not move the pointer.
        touch(1030, 10 to 30)
        touch(1040, 10 to 60)
        touch(1050)
        assertEquals(listOf("scroll 0,10"), log)
    }

    @Test
    fun `a second finger ends the drag of a tap`() {
        touch(0, 10 to 10)
        touch(60)
        touch(150, 10 to 10)
        touch(160, 10 to 10, 50 to 10)
        assertEquals(listOf("1 down", "1 up"), log)
        touch(200)
        assertEquals(listOf("1 down", "1 up", "2 down", "2 up"), log)
    }

    @Test
    fun `closing the screen lets go`() {
        touch(0, 10 to 10)
        touch(60)
        pad.cancel()
        assertEquals(listOf("1 down", "1 up"), log)
    }

    @Test
    fun `fractions add up`() {
        val steps = StepCounter()
        var sum = 0
        repeat(100) {
            steps.add(0.35f)
            sum += steps.take(127)
        }
        assertTrue(sum in 34..35)
        steps.reset()
        steps.add(-300f)
        assertEquals(listOf(-127, -127, -46), List(3) { steps.take(127) })
    }
}
