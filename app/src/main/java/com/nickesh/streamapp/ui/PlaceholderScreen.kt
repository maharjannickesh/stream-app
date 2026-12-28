package com.nickesh.streamapp.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nickesh.streamapp.home.MenuItem
import com.nickesh.streamapp.ui.theme.Tokens

/** Stands in for a menu section that is not built yet. */
@Composable
fun PlaceholderScreen(item: MenuItem) {
    Column(
        Modifier.fillMaxSize().background(Tokens.Background),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(item.sectionName, color = Tokens.Text, fontSize = 64.sp, fontWeight = FontWeight.Bold)
        Text("Coming soon", color = Tokens.TextSecondary, fontSize = 30.sp)
    }
}

private val MenuItem.sectionName: String
    get() = when (this) {
        MenuItem.HOME -> "Home"
        MenuItem.SERVICES -> "Services"
        MenuItem.LIVE_TV -> "Live TV"
        MenuItem.SEARCH -> "Search"
        MenuItem.AI -> "AI"
        MenuItem.SETTINGS -> "Settings"
    }
