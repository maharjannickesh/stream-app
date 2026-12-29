package com.nickesh.streamapp.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nickesh.streamapp.home.MenuItem
import com.nickesh.streamapp.home.TopMenu
import com.nickesh.streamapp.ui.theme.Tokens

/** Stands in for a menu section that is not built yet. */
@Composable
fun PlaceholderScreen(active: MenuItem, onSelect: (MenuItem) -> Unit, onSearch: () -> Unit) {
    val menuFocus = remember { FocusRequester() }
    val contentFocus = remember { FocusRequester() }
    val shape = RoundedCornerShape(Tokens.PanelRadius)

    // Focus stays on the pill just pressed, so the next section is one move away.
    LaunchedEffect(active) {
        withFrameNanos {}
        menuFocus.requestFocus()
    }

    Box(Modifier.fillMaxSize().background(Tokens.Background)) {
        Column(
            Modifier
                .align(Alignment.Center)
                .focusRequester(contentFocus)
                .onDpad { key ->
                    // Up is the only way out; the other directions stay put.
                    if (key == Key.DirectionUp) menuFocus.requestFocus()
                    key == Key.DirectionUp || key == Key.DirectionDown ||
                        key == Key.DirectionLeft || key == Key.DirectionRight
                }
                .tvFocusable(shape) {}
                // Opaque: the focus shadow would show through a translucent fill.
                .background(Tokens.Surface, shape)
                .padding(horizontal = 96.dp, vertical = 48.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(active.sectionName, color = Tokens.Text, fontSize = 64.sp, fontWeight = FontWeight.Bold)
            Text("Coming soon", color = Tokens.TextSecondary, fontSize = 30.sp)
        }
        TopMenu(
            active = active,
            menuFocus = menuFocus,
            onSelect = onSelect,
            onFocused = {},
            onDown = { contentFocus.requestFocus() },
            onSearch = onSearch,
        )
    }
}

private val MenuItem.sectionName: String
    get() = when (this) {
        MenuItem.HOME -> "Home"
        MenuItem.MOVIES -> "Movies"
        MenuItem.SERIES -> "Series"
        MenuItem.LIVE_TV -> "Live TV"
        MenuItem.AI -> "AI"
        MenuItem.SETTINGS -> "Settings"
    }
