package com.nickesh.streamapp.companion

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import com.nickesh.streamapp.config.Config
import com.nickesh.streamapp.ui.glass
import com.nickesh.streamapp.ui.theme.Tokens
import java.io.IOException

private const val QR_SIZE = 300

private class Pairing(val address: String, val url: String)

/**
 * The QR panel. The server runs exactly as long as this is on a visible screen, with a new port and
 * token each time.
 */
@Composable
internal fun CompanionCard(title: String, blurb: String, modifier: Modifier = Modifier) {
    var pairing by remember { mutableStateOf<Pairing?>(null) }
    var received by remember { mutableStateOf(false) }

    LifecycleStartEffect(Unit) {
        val token = newToken()
        val server = CompanionServer(token, Config::current) {
            Config.update(it)
            received = true
        }
        pairing = lanAddress()?.let { host ->
            try {
                val port = server.open()
                Pairing("$host:$port", companionUrl(host, port, token))
            } catch (_: IOException) {
                null
            }
        }
        onStopOrDispose {
            server.stop()
            pairing = null
        }
    }

    Column(
        modifier.width(430.dp).glass(RoundedCornerShape(Tokens.PanelRadius)).padding(30.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, color = Tokens.Text, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        val current = pairing
        if (current == null) {
            Note("Connect the TV to your network to set it up from a phone.")
            return@Column
        }
        Note(blurb)
        val code = remember(current.url) { qrBitmap(current.url, QR_SIZE) }
        Image(
            code,
            contentDescription = "QR code for the phone form",
            modifier = Modifier.size(QR_SIZE.dp).clip(RoundedCornerShape(Tokens.CardRadius)),
            filterQuality = FilterQuality.None,
        )
        Text(current.address, color = Tokens.Text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        Text(
            "1 · Same Wi-Fi as this TV\n2 · Scan → form opens on your phone\n3 · Fill it in → saves here",
            color = Tokens.TextSecondary,
            fontSize = 18.sp,
            lineHeight = 28.sp,
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(9.dp).background(if (received) Tokens.Success else Tokens.TextSecondary, CircleShape))
            Text(
                if (received) "Received ✓" else "Waiting for your phone…",
                color = if (received) Tokens.Success else Tokens.TextSecondary,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun Note(text: String) {
    Text(text, color = Tokens.TextSecondary, fontSize = 18.sp, lineHeight = 26.sp, textAlign = TextAlign.Center)
}
