package com.nickesh.streamapp.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nickesh.streamapp.companion.CompanionCard
import com.nickesh.streamapp.config.Config
import com.nickesh.streamapp.home.MenuItem
import com.nickesh.streamapp.home.NavHeight
import com.nickesh.streamapp.home.TopMenu
import com.nickesh.streamapp.ui.theme.Tokens
import okhttp3.OkHttpClient

/** The width of the form; the room to its right is for the phone-pairing card. */
internal val FormWidth = 1254.dp

@Composable
fun SettingsScreen(http: OkHttpClient, onSelect: (MenuItem) -> Unit) {
    val config by Config.flow.collectAsStateWithLifecycle()
    val menuFocus = remember { FocusRequester() }
    val firstField = remember { FocusRequester() }

    // As on the other pages, focus starts on the page's own pill.
    LaunchedEffect(Unit) {
        withFrameNanos {}
        menuFocus.requestFocus()
    }

    Box(Modifier.fillMaxSize().background(Tokens.Background)) {
        Column(
            Modifier
                .padding(top = NavHeight)
                .verticalScroll(rememberScrollState())
                // Inside the scroll, so a focused row's ring is not clipped.
                .padding(start = Tokens.SafeH, end = 16.dp, top = 6.dp, bottom = Tokens.SafeV),
        ) {
            Text("Settings", color = Tokens.Text, fontSize = 46.sp, fontWeight = FontWeight.SemiBold)
            CredentialForm(
                saved = config,
                http = http,
                saveLabel = "Save",
                showSubtitles = true,
                firstFocus = firstField,
                onSave = Config::update,
                modifier = Modifier.width(FormWidth),
                onUp = { menuFocus.requestFocus() },
            )
        }
        CompanionCard(
            "Edit on your phone",
            "Scan to open this form in your phone's browser — the easy way to paste a long key.",
            Modifier.align(Alignment.TopEnd).padding(top = NavHeight + 18.dp, end = Tokens.SafeH),
        )
        TopMenu(
            active = MenuItem.SETTINGS,
            menuFocus = menuFocus,
            onSelect = onSelect,
            onFocused = {},
            onDown = { firstField.requestFocus() },
        )
    }
}
