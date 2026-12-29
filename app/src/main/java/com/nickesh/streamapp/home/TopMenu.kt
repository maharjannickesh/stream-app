package com.nickesh.streamapp.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nickesh.streamapp.ui.RingInset
import com.nickesh.streamapp.ui.onDpad
import com.nickesh.streamapp.ui.ringedPill
import com.nickesh.streamapp.ui.theme.Tokens

enum class MenuItem { HOME, MOVIES, SERIES, LIVE_TV, AI, SETTINGS }

/** The room the nav takes at the top of a section page, for laying out what goes under it. */
val NavHeight = 132.dp

private val ScrimHeight = 170.dp

private val SearchableSections = setOf(MenuItem.MOVIES, MenuItem.SERIES, MenuItem.LIVE_TV)

private fun icon(path: String): ImageVector =
    ImageVector.Builder(
        defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f,
    ).addPath(addPathNodes(path), fill = SolidColor(Color.White)).build()

private val SearchIcon = icon(
    "M15.5,14h-0.79l-0.28,-0.27C15.41,12.59 16,11.11 16,9.5 16,5.91 13.09,3 9.5,3S3,5.91 3,9.5 " +
        "5.91,16 9.5,16c1.61,0 3.09,-0.59 4.23,-1.57l0.27,0.28v0.79l5,4.99L20.49,19l-4.99,-5z" +
        "M9.5,14C7.01,14 5,11.99 5,9.5S7.01,5 9.5,5 14,7.01 14,9.5 11.99,14 9.5,14z",
)
private val SparkleIcon = icon(
    "M11,2L13.2,8.8L20,11L13.2,13.2L11,20L8.8,13.2L2,11L8.8,8.8ZM19,15L20,18L23,19L20,20L19,23" +
        "L18,20L15,19L18,18Z",
)
private val GearIcon = icon(
    "M19.14,12.94c0.04,-0.3 0.06,-0.61 0.06,-0.94c0,-0.32 -0.02,-0.64 -0.07,-0.94l2.03,-1.58" +
        "c0.18,-0.14 0.23,-0.41 0.12,-0.61l-1.92,-3.32c-0.12,-0.22 -0.37,-0.29 -0.59,-0.22" +
        "l-2.39,0.96c-0.5,-0.38 -1.03,-0.7 -1.62,-0.94L14.4,2.81c-0.04,-0.24 -0.24,-0.41 -0.48,-0.41" +
        "h-3.84c-0.24,0 -0.43,0.17 -0.47,0.41L9.25,5.35C8.66,5.59 8.12,5.92 7.63,6.29L5.24,5.33" +
        "c-0.22,-0.08 -0.47,0 -0.59,0.22L2.74,8.87C2.62,9.08 2.66,9.34 2.86,9.48l2.03,1.58" +
        "C4.84,11.36 4.8,11.69 4.8,12s0.02,0.64 0.07,0.94l-2.03,1.58c-0.18,0.14 -0.23,0.41 -0.12,0.61" +
        "l1.92,3.32c0.12,0.22 0.37,0.29 0.59,0.22l2.39,-0.96c0.5,0.38 1.03,0.7 1.62,0.94l0.36,2.54" +
        "c0.05,0.24 0.24,0.41 0.48,0.41h3.84c0.24,0 0.44,-0.17 0.47,-0.41l0.36,-2.54" +
        "c0.59,-0.24 1.13,-0.56 1.62,-0.94l2.39,0.96c0.22,0.08 0.47,0 0.59,-0.22l1.92,-3.32" +
        "c0.12,-0.22 0.07,-0.47 -0.12,-0.61L19.14,12.94zM12,15.6c-1.98,0 -3.6,-1.62 -3.6,-3.6" +
        "s1.62,-3.6 3.6,-3.6s3.6,1.62 3.6,3.6S13.98,15.6 12,15.6z",
)

/**
 * The nav shared by the section pages: the section pills centred, AI and Settings in the right
 * corner, and [active] filled in. [menuFocus] lands on the active pill. A section that can be
 * searched hangs a Search chip under its pill, between the pill and the page.
 */
@Composable
fun TopMenu(
    active: MenuItem,
    menuFocus: FocusRequester,
    onSelect: (MenuItem) -> Unit,
    onFocused: () -> Unit,
    onDown: () -> Unit,
    modifier: Modifier = Modifier,
    onSearch: () -> Unit = {},
) {
    val chipFocus = remember { FocusRequester() }
    fun Modifier.landing(item: MenuItem) =
        if (item == active) focusRequester(menuFocus) else this
    // The ring's gap is outside the pill, so it comes off the margins for the pills to sit on them.
    val top = Tokens.SafeV - RingInset
    // Not reduced by the ring's gap, so a focused pill's ring is clear of its neighbours.
    val spacing = 20.dp

    Box(
        modifier
            .fillMaxWidth()
            .height(ScrimHeight)
            // Only a soft shade, so the pills stay legible over a bright hero.
            .background(
                Brush.verticalGradient(listOf(Tokens.Background.copy(alpha = 0.6f), Color.Transparent)),
            )
            .onFocusChanged { if (it.hasFocus) onFocused() }
            // Not onDpad: this runs after the pills and the chip have had their say.
            .onKeyEvent {
                if (it.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (it.key) {
                    Key.DirectionDown -> true.also { onDown() }
                    Key.DirectionUp -> true
                    else -> false
                }
            },
    ) {
        Row(
            Modifier.align(Alignment.TopCenter).padding(top = top),
            horizontalArrangement = Arrangement.spacedBy(spacing),
        ) {
            MenuButton(
                "Home",
                current = active == MenuItem.HOME,
                // Focus must not escape off either end of the menu.
                modifier = Modifier.landing(MenuItem.HOME).onDpad { it == Key.DirectionLeft },
            ) { onSelect(MenuItem.HOME) }
            listOf(
                MenuItem.MOVIES to "Movies",
                MenuItem.SERIES to "Series",
                MenuItem.LIVE_TV to "Live TV",
            ).forEach { (item, label) ->
                val hasChip = item == active && item in SearchableSections
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    MenuButton(
                        label,
                        current = active == item,
                        modifier = Modifier.landing(item).onDpad { key ->
                            (hasChip && key == Key.DirectionDown).also { if (it) chipFocus.requestFocus() }
                        },
                    ) { onSelect(item) }
                    if (hasChip) {
                        SearchChip(
                            // First, so that what follows has the chip's real size.
                            Modifier.hangBelow().focusRequester(chipFocus).onDpad { key ->
                                if (key == Key.DirectionUp) menuFocus.requestFocus()
                                // Nothing is beside it. Down carries on into the page.
                                key == Key.DirectionUp || key == Key.DirectionLeft ||
                                    key == Key.DirectionRight
                            },
                            onSearch,
                        )
                    }
                }
            }
        }
        Row(
            Modifier.align(Alignment.TopEnd).padding(top = top, end = Tokens.SafeH - RingInset),
            horizontalArrangement = Arrangement.spacedBy(spacing),
        ) {
            MenuButton(
                "AI",
                current = active == MenuItem.AI,
                modifier = Modifier.landing(MenuItem.AI),
                icon = SparkleIcon,
            ) { onSelect(MenuItem.AI) }
            MenuButton(
                null,
                current = active == MenuItem.SETTINGS,
                icon = GearIcon,
                modifier = Modifier.landing(MenuItem.SETTINGS).onDpad { it == Key.DirectionRight },
            ) { onSelect(MenuItem.SETTINGS) }
        }
    }
}

/** Takes no room, and draws centred below its place, so the pill row does not move for it. */
private fun Modifier.hangBelow(): Modifier = layout { measurable, _ ->
    val placeable = measurable.measure(Constraints())
    layout(0, 0) { placeable.place(-placeable.width / 2, 0) }
}

@Composable
private fun SearchChip(modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier
            .ringedPill(primary = false, onClick = onClick)
            .height(48.dp)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            SearchIcon,
            contentDescription = null,
            Modifier.size(26.dp),
            colorFilter = ColorFilter.tint(Tokens.Text),
        )
        Spacer(Modifier.width(8.dp))
        Text("Search", color = Tokens.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun MenuButton(
    label: String?,
    current: Boolean,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    onClick: () -> Unit,
) {
    val content = if (current) Tokens.AccentInk else Tokens.Text
    Row(
        modifier
            .ringedPill(primary = current, onClick = onClick)
            .height(60.dp)
            .padding(horizontal = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Image(
                icon,
                contentDescription = label ?: "Settings",
                Modifier.size(30.dp),
                colorFilter = ColorFilter.tint(content),
            )
            if (label != null) Spacer(Modifier.width(10.dp))
        }
        if (label != null) {
            Text(
                label,
                color = content,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}
