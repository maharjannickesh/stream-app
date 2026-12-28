package com.nickesh.streamapp.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.nickesh.streamapp.ui.theme.Tokens

val RingInset = 9.dp

/**
 * A pill whose fill is inset from the focus ring. Focusing darkens that gap, so the ring stands
 * clear of the fill even on the near-white [primary] one. Size and padding modifiers that follow
 * apply to the fill, which the ring surrounds by [RingInset]. A [selected] glass pill is tinted.
 */
fun Modifier.ringedPill(primary: Boolean, selected: Boolean = false, onClick: () -> Unit): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    val outer = RoundedCornerShape(Tokens.ButtonRadius + RingInset)
    val pill = RoundedCornerShape(Tokens.ButtonRadius)
    this
        // Drawn over its neighbours, which would otherwise paint over the scaled ring and glow.
        .zIndex(if (focused) 1f else 0f)
        .onFocusChanged { focused = it.isFocused }
        .tvFocusable(outer, shadow = false, onClick = onClick)
        .drawBehind { if (focused) evenGlow((Tokens.ButtonRadius + RingInset).toPx()) }
        .background(if (focused) Tokens.Background else Color.Transparent, outer)
        .padding(RingInset)
        .then(
            when {
                primary -> Modifier.background(Tokens.Accent, pill)
                selected -> Modifier.activeTint(pill)
                else -> Modifier.glass(pill)
            },
        )
}

private val GlowWidth = 10.dp
private const val GLOW_STEPS = 5

/** Rings fading outwards, the same on every side, unlike an elevation shadow. */
private fun DrawScope.evenGlow(radius: Float) {
    val step = GlowWidth.toPx() / GLOW_STEPS
    repeat(GLOW_STEPS) { i ->
        val out = step * (i + 0.5f)
        drawRoundRect(
            Tokens.Focus.copy(alpha = 0.22f * (GLOW_STEPS - i) / GLOW_STEPS),
            topLeft = Offset(-out, -out),
            size = Size(size.width + 2 * out, size.height + 2 * out),
            cornerRadius = CornerRadius(minOf(radius, size.height / 2) + out),
            style = Stroke(step),
        )
    }
}

@Composable
fun PillButton(
    label: String,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .ringedPill(primary, onClick = onClick)
            .padding(horizontal = 36.dp, vertical = 12.dp),
    ) {
        Text(
            label,
            color = if (primary) Tokens.AccentInk else Tokens.Text,
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}
