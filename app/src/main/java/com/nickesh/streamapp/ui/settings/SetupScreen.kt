package com.nickesh.streamapp.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import com.nickesh.streamapp.ui.theme.Tokens
import okhttp3.OkHttpClient

/** First run: nothing else in the app works until these are filled in. */
@Composable
fun SetupScreen(http: OkHttpClient) {
    val config by Config.flow.collectAsStateWithLifecycle()
    val firstField = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        withFrameNanos {}
        firstField.requestFocus()
    }

    Box(Modifier.fillMaxSize().background(Tokens.Background)) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(start = Tokens.SafeH, end = 16.dp, top = Tokens.SafeV, bottom = Tokens.SafeV),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "Welcome — let's get you set up",
                color = Tokens.Text,
                fontSize = 46.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                "Stored encrypted on this device. Use the remote, or scan to type on your phone.",
                color = Tokens.TextSecondary,
                fontSize = 22.sp,
            )
            CredentialForm(
                saved = config,
                http = http,
                saveLabel = "Save & continue",
                showSubtitles = false,
                firstFocus = firstField,
                onSave = Config::update,
                modifier = Modifier.width(FormWidth),
            )
        }
        CompanionCard(
            "Type on your phone",
            "Scan with your phone's camera to open this same form, then paste or type.",
            Modifier.align(Alignment.TopEnd).padding(top = Tokens.SafeV + 92.dp, end = Tokens.SafeH),
        )
    }
}
