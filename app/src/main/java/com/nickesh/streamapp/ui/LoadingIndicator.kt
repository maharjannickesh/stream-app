package com.nickesh.streamapp.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nickesh.streamapp.ui.theme.Tokens
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** One dot of the loader; [x] and [y] are in orbit radii from the centre, y pointing down. */
data class OrbitDot(val x: Float, val y: Float, val color: Color, val alpha: Float)

private const val TAIL_ALPHA = 0.32f
private const val ORBIT_MS = 1250

/**
 * The loader's dots at [fraction] (0 until 1) of a clockwise turn, leader first, tinted Teal to Blue.
 * Moving, they fade into a trail; with [reduceMotion] they are an even, still mark.
 */
fun orbitDots(fraction: Float, reduceMotion: Boolean, count: Int = 4): List<OrbitDot> =
    List(count) { i ->
        val along = i / maxOf(1, count - 1).toFloat()
        val turn = (if (reduceMotion) 0f else fraction) - i / count.toFloat()
        val angle = turn * 2 * PI.toFloat()
        OrbitDot(
            x = sin(angle),
            y = -cos(angle),
            color = lerp(Tokens.Teal, Tokens.Blue, along),
            alpha = if (reduceMotion) 1f else 1f - (1f - TAIL_ALPHA) * along,
        )
    }

/** Four dots orbiting a centre, with an optional [caption] below; still under [reduceMotion]. */
@Composable
fun LoadingIndicator(
    modifier: Modifier = Modifier,
    reduceMotion: Boolean,
    caption: String? = "Loading your library…",
) {
    val fraction = if (reduceMotion) remember { mutableFloatStateOf(0f) } else orbitFraction()
    Column(
        modifier.background(Tokens.Background),
        verticalArrangement = Arrangement.spacedBy(22.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Canvas(Modifier.size(92.dp)) {
            val dotRadius = 7.dp.toPx()
            val orbit = size.minDimension / 2 - dotRadius
            // The fraction is read here, so each frame only redraws.
            orbitDots(fraction.value, reduceMotion).forEach {
                drawCircle(
                    color = it.color,
                    radius = dotRadius,
                    center = center + Offset(it.x, it.y) * orbit,
                    alpha = it.alpha,
                )
            }
        }
        if (caption != null) {
            Text(caption, color = Tokens.TextSecondary, fontSize = 24.sp)
        }
    }
}

@Composable
private fun orbitFraction(): State<Float> =
    rememberInfiniteTransition(label = "orbit").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(ORBIT_MS, easing = LinearEasing)),
        label = "orbitFraction",
    )
