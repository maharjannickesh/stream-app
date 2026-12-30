package com.nickesh.streamapp.live

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.nickesh.streamapp.LocalPreviewsPaused
import com.nickesh.streamapp.data.Channel
import com.nickesh.streamapp.data.LiveNaming
import com.nickesh.streamapp.data.NowPlaying
import com.nickesh.streamapp.ui.glass
import com.nickesh.streamapp.ui.theme.Tokens
import com.nickesh.streamapp.ui.tvFocusable
import kotlinx.coroutines.delay

val ChannelCardWidth = 300.dp
val ChannelCardHeight = 170.dp

/** A channel's logo, or its first letter while there is none to show. */
@Composable
internal fun ChannelLogo(channel: Channel, letterSize: TextUnit, modifier: Modifier = Modifier) {
    var loaded by remember(channel.logoUrl) { mutableStateOf(false) }
    Box(modifier, contentAlignment = Alignment.Center) {
        // Removed once the logo is up, as a transparent logo would show it through.
        if (!loaded) {
            val letter = channel.name.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?"
            Text(letter, color = Tokens.TextSecondary, fontSize = letterSize, fontWeight = FontWeight.Bold)
        }
        if (!channel.logoUrl.isNullOrBlank()) {
            AsyncImage(
                model = channel.logoUrl,
                contentDescription = null,
                modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.Fit,
                onSuccess = { loaded = true },
                onError = { loaded = false },
            )
        }
    }
}

/** How far through [nowPlaying] the clock is. */
@Composable
internal fun ProgrammeProgress(nowPlaying: NowPlaying, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(2.dp)
    Box(modifier.height(4.dp).background(Tokens.Text.copy(alpha = 0.2f), shape)) {
        Box(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(nowPlaying.progress(System.currentTimeMillis()))
                .background(Tokens.Success, shape),
        )
    }
}

/**
 * One channel tile. [modifier] carries focus requesters and key handlers. Given [nowPlaying], the
 * programme and how far into it takes the place of "LIVE". Given [previewUrl], the channel plays
 * muted in place of its logo once the card has held focus for a while.
 */
@Composable
fun ChannelCard(
    channel: Channel,
    nowPlaying: NowPlaying? = null,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    previewUrl: ((Channel) -> String)? = null,
) {
    val shape = RoundedCornerShape(Tokens.CardRadius)
    var focused by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf(false) }
    // Filled in by the preview while there is one.
    val stopPreview = remember { arrayOf<() -> Unit>({}) }
    val previewsPaused = LocalPreviewsPaused.current
    LaunchedEffect(focused) {
        preview = false
        if (shouldPreview(focused, previewUrl != null)) {
            delay(PREVIEW_DWELL_MS)
            preview = true
        }
    }
    Column(
        modifier
            .size(ChannelCardWidth, ChannelCardHeight)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocus()
            }
            .tvFocusable(shape, shadow = false) {
                // Before the full player prepares: the provider may allow only one connection.
                stopPreview[0]()
                onClick()
            }
            .glass(shape)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                nowPlaying?.let { "Now: ${it.title}" } ?: "● LIVE",
                Modifier.weight(1f).padding(end = 8.dp),
                color = Tokens.Success,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                LiveNaming.flag(channel.region),
                Modifier
                    .background(Tokens.Background.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp),
                color = Tokens.Text,
                fontSize = 18.sp,
            )
        }
        if (nowPlaying != null) ProgrammeProgress(nowPlaying, Modifier.fillMaxWidth())
        Box(Modifier.weight(1f).fillMaxWidth().clip(shape)) {
            ChannelLogo(channel, 44.sp, Modifier.fillMaxSize())
            // Checked against focus too, so the player goes in the same pass that focus does.
            // The URL is only asked for here, by the one card that is playing.
            if (preview && focused && !previewsPaused && previewUrl != null) {
                ChannelPreview(previewUrl(channel), stopPreview, Modifier.fillMaxSize())
            }
        }
        Text(
            channel.name,
            Modifier.fillMaxWidth(),
            color = Tokens.Text,
            fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
