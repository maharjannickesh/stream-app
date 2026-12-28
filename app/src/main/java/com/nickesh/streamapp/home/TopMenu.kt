package com.nickesh.streamapp.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.remember
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nickesh.streamapp.ui.onDpad
import com.nickesh.streamapp.ui.theme.Tokens
import com.nickesh.streamapp.ui.tvFocusable

enum class MenuItem { HOME, SERVICES, LIVE_TV, SEARCH, AI, SETTINGS }

/** Height of the glass bar pinned to the top of the home screen. */
val MenuBarHeight = 132.dp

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
 * The floating menu: the section group centred, AI and Settings in the right corner.
 * [menuFocus] lands on the item last opened, until focus moves down out of the menu; then on Home.
 */
@Composable
fun TopMenu(
    menuFocus: FocusRequester,
    onMenu: (MenuItem) -> Unit,
    onFocused: () -> Unit,
    onDown: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Survives the menu leaving the screen, so Back from a section lands on the item that opened it.
    var opened by rememberSaveable { mutableStateOf(MenuItem.HOME) }
    fun open(item: MenuItem) {
        opened = item
        onMenu(item)
    }
    fun Modifier.landing(item: MenuItem) =
        if (item == opened) focusRequester(menuFocus) else this

    Box(
        modifier
            .fillMaxWidth()
            .height(200.dp)
            .background(
                Brush.verticalGradient(listOf(Tokens.Background.copy(alpha = 0.75f), Color.Transparent)),
            )
            .onFocusChanged { if (it.hasFocus) onFocused() }
            .onDpad { key ->
                when (key) {
                    Key.DirectionDown -> true.also {
                        opened = MenuItem.HOME
                        onDown()
                    }
                    Key.DirectionUp -> true
                    else -> false
                }
            },
    ) {
        // The glass bar itself: fill and a bottom hairline only, as it runs edge to edge.
        Box(
            Modifier
                .fillMaxWidth()
                .height(MenuBarHeight)
                .background(Tokens.GlassFill)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Tokens.GlassHighlight)))
                .drawBehind {
                    val line = 1.dp.toPx()
                    drawRect(Tokens.GlassBorder, Offset(0f, size.height - line), Size(size.width, line))
                },
        )
        Row(
            Modifier.align(Alignment.TopCenter).padding(top = Tokens.SafeV),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            MenuButton(
                "Home",
                current = true,
                // Focus must not escape off either end of the menu.
                modifier = Modifier.landing(MenuItem.HOME).onDpad { it == Key.DirectionLeft },
            ) { open(MenuItem.HOME) }
            MenuButton("Services", Modifier.landing(MenuItem.SERVICES)) { open(MenuItem.SERVICES) }
            MenuButton("Live TV", Modifier.landing(MenuItem.LIVE_TV)) { open(MenuItem.LIVE_TV) }
            MenuButton("Search", Modifier.landing(MenuItem.SEARCH), icon = SearchIcon) {
                open(MenuItem.SEARCH)
            }
        }
        Row(
            Modifier.align(Alignment.TopEnd).padding(top = Tokens.SafeV, end = Tokens.SafeH),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            MenuButton("AI", Modifier.landing(MenuItem.AI), icon = SparkleIcon) {
                open(MenuItem.AI)
            }
            MenuButton(
                null,
                icon = GearIcon,
                modifier = Modifier.landing(MenuItem.SETTINGS).onDpad { it == Key.DirectionRight },
            ) { open(MenuItem.SETTINGS) }
        }
    }
}

@Composable
private fun MenuButton(
    label: String?,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    current: Boolean = false,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(Tokens.MenuItemRadius)
    val content = if (current || focused) Tokens.Focus else Tokens.TextSecondary
    Row(
        modifier
            .height(60.dp)
            .onFocusChanged { focused = it.isFocused }
            .tvFocusable(shape, onClick)
            .then(
                if (current) {
                    Modifier
                        .background(Tokens.Accent.copy(alpha = 0.2f), shape)
                        .border(1.dp, Tokens.Accent.copy(alpha = 0.35f), shape)
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 22.dp),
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
                fontWeight = if (current) FontWeight.Bold else FontWeight.Medium,
            )
        }
    }
}
