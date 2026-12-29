package com.nickesh.streamapp.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Design tokens from docs/design/2026-12-28-home-screen-brief.md. */
object Tokens {
    val Background = Color(0xFF0A0C11)
    val Surface = Color(0xFF12151C)
    val Text = Color(0xFFF2F4F8)
    val TextSecondary = Color(0xFF9AA3B2)
    val Accent = Color(0xFFE8ECF2) // frosted white
    val AccentInk = Color(0xFF0A0C11) // text/icons on Accent
    val Focus = Color(0xFFFFFFFF)
    val Success = Color(0xFF8FD89F)
    val Danger = Color(0xFFE5737B)

    // Gradient ends, for the Live TV hero floor and the loading indicator only.
    val Teal = Color(0xFF39D6B0)
    val Blue = Color(0xFF4F8BF0)

    // Faux glass: translucent fills only, never blur (weak TV GPU).
    val GlassFill = Color(0xFF141A24).copy(alpha = 0.55f)
    val GlassFillStrong = Color(0xFF141A24).copy(alpha = 0.72f)
    val GlassBorder = Color.White.copy(alpha = 0.14f)
    val GlassHighlight = Color.White.copy(alpha = 0.06f)

    val ButtonRadius = 28.dp
    val CardRadius = 14.dp
    val PanelRadius = 24.dp

    const val HeroFraction = 2f / 3f
    val CardW = 170.dp
    val CardH = 255.dp

    val SafeH = 96.dp
    val SafeV = 54.dp

    const val FocusScale = 1.08f
    val FocusBorder = 4.dp
    const val FocusMs = 150
    const val PanelMs = 350
}
