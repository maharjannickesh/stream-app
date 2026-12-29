package com.nickesh.streamapp.live

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nickesh.streamapp.home.MenuItem
import com.nickesh.streamapp.home.TopMenu
import com.nickesh.streamapp.ui.theme.Tokens

/** A stub for the Live TV section until its screens are built. */
@Composable
fun LiveScreen(active: MenuItem, onSelect: (MenuItem) -> Unit) {
    val menuFocus = remember { FocusRequester() }

    // Focus stays on the pill just pressed; there is nothing below to move to.
    LaunchedEffect(active) {
        withFrameNanos {}
        menuFocus.requestFocus()
    }

    Box(Modifier.fillMaxSize().background(Tokens.Background)) {
        Column(
            Modifier.align(Alignment.Center),
            verticalArrangement = Arrangement.spacedBy(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CircularProgressIndicator(color = Tokens.Text)
            Text("Live TV", color = Tokens.Text, fontSize = 64.sp, fontWeight = FontWeight.Bold)
        }
        TopMenu(
            active = active,
            menuFocus = menuFocus,
            onSelect = onSelect,
            onFocused = {},
            onDown = {},
        )
    }
}
