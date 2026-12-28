package com.nickesh.streamapp.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.nickesh.streamapp.ui.theme.Tokens

/**
 * Faux frosted glass: translucent fill, faint top highlight and hairline border.
 * Deliberately no blur, which the Chromecast GPU cannot afford, and no drop shadow, which shows
 * through the translucent fill as a dark inner edge.
 */
fun Modifier.glass(shape: Shape, strong: Boolean = false): Modifier =
    clip(shape)
        .background(if (strong) Tokens.GlassFillStrong else Tokens.GlassFill)
        .background(Brush.verticalGradient(0f to Tokens.GlassHighlight, 0.5f to Color.Transparent))
        .border(1.dp, Tokens.GlassBorder, shape)

/** Accent tint and hairline marking the selected or active pill, so it reads apart from plain glass. */
fun Modifier.activeTint(shape: Shape): Modifier =
    background(Tokens.Accent.copy(alpha = 0.2f), shape)
        .border(1.dp, Tokens.Accent.copy(alpha = 0.35f), shape)
