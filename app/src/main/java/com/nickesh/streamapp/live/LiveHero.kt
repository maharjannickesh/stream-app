package com.nickesh.streamapp.live

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nickesh.streamapp.data.Channel
import com.nickesh.streamapp.data.LiveNaming
import com.nickesh.streamapp.data.NowPlaying
import com.nickesh.streamapp.home.SlideshowHeight
import com.nickesh.streamapp.ui.Artwork
import com.nickesh.streamapp.ui.PillButton
import com.nickesh.streamapp.ui.RingInset
import com.nickesh.streamapp.ui.glass
import com.nickesh.streamapp.ui.theme.Tokens

/**
 * The top two thirds: the channel last focused. With a [backdropUrl] for its programme the art fills
 * the space; without, the channel is led by its logo. [watchModifier] carries the focus requester and
 * key handler of "Watch Live", the only thing here that takes focus.
 */
@Composable
fun LiveHero(
    channel: Channel?,
    nowPlaying: NowPlaying?,
    backdropUrl: String?,
    onWatch: () -> Unit,
    modifier: Modifier = Modifier,
    watchModifier: Modifier = Modifier,
) {
    Box(
        modifier
            .fillMaxWidth()
            .height(SlideshowHeight)
            .background(Brush.horizontalGradient(0f to Tokens.Background, 1f to Tokens.Surface)),
    ) {
        val matched = channel != null && backdropUrl != null
        if (matched) {
            Artwork(backdropUrl, Modifier.fillMaxSize())
            // As on the slideshow: dark behind the text.
            Box(
                Modifier.fillMaxSize().background(
                    Brush.horizontalGradient(
                        0f to Tokens.Background.copy(alpha = 0.95f),
                        0.35f to Tokens.Background.copy(alpha = 0.7f),
                        0.7f to Color.Transparent,
                    ),
                ),
            )
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0.55f to Tokens.Background.copy(alpha = 0f), 0.93f to Tokens.Background),
            ),
        )
        if (channel != null && !matched) {
            val shape = RoundedCornerShape(Tokens.PanelRadius)
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 220.dp, end = Tokens.SafeH)
                    .size(520.dp, 310.dp)
                    .glass(shape)
                    .padding(40.dp),
            ) {
                ChannelLogo(channel, 120.sp, Modifier.fillMaxSize())
            }
        }
        Column(
            Modifier
                .height(660.dp)
                .padding(start = Tokens.SafeH)
                .width(900.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.Bottom),
        ) {
            Text(
                if (channel == null) {
                    "● LIVE"
                } else {
                    "● LIVE  ·  ${LiveNaming.flag(channel.region)} ${channel.region}"
                },
                color = Tokens.TextSecondary,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 3.sp,
            )
            Text(
                channel?.name ?: "Live TV",
                color = Tokens.Text,
                fontSize = 64.sp,
                lineHeight = 72.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (channel != null && nowPlaying != null) {
                Programme(nowPlaying, showNext = !matched)
            }
            if (channel == null) {
                Text("Pick a channel to watch.", color = Tokens.TextSecondary, fontSize = 24.sp)
            } else {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PillButton("▶  Watch Live", watchModifier, primary = true, onClick = onWatch)
                    FavoritePlaceholder()
                }
            }
        }
    }
}

/** What is on, how far into it, and with [showNext] what follows. */
@Composable
private fun Programme(nowPlaying: NowPlaying, showNext: Boolean) {
    Text(
        "Now: ${nowPlaying.title}",
        color = Tokens.Text,
        fontSize = 26.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
    ProgrammeProgress(nowPlaying, Modifier.width(420.dp))
    if (showNext && nowPlaying.next != null) {
        Text(
            "Next: ${nowPlaying.next}",
            color = Tokens.TextSecondary,
            fontSize = 22.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Drawn dimmed and never focusable, until favorites are wired. */
@Composable
private fun FavoritePlaceholder() {
    val shape = RoundedCornerShape(Tokens.ButtonRadius)
    Box(
        Modifier
            .padding(RingInset)
            .alpha(0.4f)
            .glass(shape)
            .padding(horizontal = 36.dp, vertical = 12.dp),
    ) {
        Text("☆  Favorite", color = Tokens.Text, fontSize = 26.sp, fontWeight = FontWeight.Bold)
    }
}
