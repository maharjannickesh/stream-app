package com.nickesh.streamapp.ui

import androidx.compose.ui.graphics.toArgb
import com.nickesh.streamapp.ui.theme.Tokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LoadingIndicatorTest {

    private fun assertAt(dot: OrbitDot, x: Float, y: Float) {
        assertEquals(x, dot.x, 0.001f)
        assertEquals(y, dot.y, 0.001f)
    }

    @Test
    fun fourDotsByDefault() {
        assertEquals(4, orbitDots(0f, reduceMotion = false).size)
        assertEquals(4, orbitDots(0f, reduceMotion = true).size)
    }

    @Test
    fun dotsStartEvenlySpacedWithTheTrailBehindTheLeader() {
        val dots = orbitDots(0f, reduceMotion = false)
        assertAt(dots[0], 0f, -1f) // top
        assertAt(dots[1], -1f, 0f) // left: behind a clockwise leader
        assertAt(dots[2], 0f, 1f)
        assertAt(dots[3], 1f, 0f)
    }

    @Test
    fun dotsOrbitClockwiseAsTheFractionAdvances() {
        assertAt(orbitDots(0.25f, reduceMotion = false)[0], 1f, 0f)
        assertAt(orbitDots(0.5f, reduceMotion = false)[0], 0f, 1f)
        assertAt(orbitDots(0.75f, reduceMotion = false)[0], -1f, 0f)
    }

    @Test
    fun alphaFadesAlongTheTrail() {
        val alphas = orbitDots(0.3f, reduceMotion = false).map { it.alpha }
        assertEquals(1f, alphas.first(), 0.001f)
        assertEquals(0.32f, alphas.last(), 0.001f)
        assertTrue(alphas.zipWithNext().all { (a, b) -> a > b })
    }

    @Test
    fun reduceMotionIgnoresTheFractionAndShowsAnEvenMark() {
        val still = orbitDots(0f, reduceMotion = true)
        assertEquals(still, orbitDots(0.6f, reduceMotion = true))
        assertTrue(still.all { it.alpha == 1f })
        assertNotEquals(orbitDots(0f, reduceMotion = false), orbitDots(0.6f, reduceMotion = false))
    }

    @Test
    fun colorRampRunsFromTealToBlue() {
        for (reduceMotion in listOf(false, true)) {
            val colors = orbitDots(0f, reduceMotion).map { it.color.toArgb() }
            assertEquals(Tokens.Teal.toArgb(), colors.first())
            assertEquals(Tokens.Blue.toArgb(), colors.last())
            assertEquals(4, colors.distinct().size)
        }
    }
}
