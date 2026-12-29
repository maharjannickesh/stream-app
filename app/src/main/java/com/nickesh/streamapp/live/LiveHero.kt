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
import androidx.compose.ui.geometry.Offset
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
import com.nickesh.streamapp.ui.glass
import com.nickesh.streamapp.ui.theme.Tokens

/** What the hero is drawn over. */
internal sealed interface HeroFloor {
    data class Image(val url: String) : HeroFloor
    data object Gradient : HeroFloor
}

/** The programme's artwork if there is any for the channel shown, and otherwise the gradient. */
internal fun heroFloor(channel: Channel?, backdropUrl: String?): HeroFloor =
    if (channel != null && !backdropUrl.isNullOrBlank()) {
        HeroFloor.Image(backdropUrl)
    } else {
        HeroFloor.Gradient
    }

// Faint enough that the text over it stays crisp.
private const val FLOOR_ALPHA = 0.38f

// From the top-right corner to the bottom-left one.
private val GradientFloor = Brush.linearGradient(
    colors = listOf(
        Tokens.Teal.copy(alpha = FLOOR_ALPHA),
        Tokens.Blue.copy(alpha = FLOOR_ALPHA),
    ),
    start = Offset(Float.POSITIVE_INFINITY, 0f),
    end = Offset(0f, Float.POSITIVE_INFINITY),
)

/**
 * The top two thirds: the channel last focused. With a [backdropUrl] for its programme the art fills
 * the space; without, the channel is led by its logo over a teal to blue gradient. [watchModifier] carries the focus requester and
 * key handler of "Watch Live", [favoriteModifier] the key handler of "Favorite" beside it.
 */
@Composable
fun LiveHero(
    channel: Channel?,
    nowPlaying: NowPlaying?,
    backdropUrl: String?,
    onWatch: () -> Unit,
    favorite: Boolean,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier,
    watchModifier: Modifier = Modifier,
    favoriteModifier: Modifier = Modifier,
) {
    Box(
        modifier
            .fillMaxWidth()
            .height(SlideshowHeight)
            .background(Tokens.Background),
    ) {
        val floor = heroFloor(channel, backdropUrl)
        val matched = floor is HeroFloor.Image
        if (floor !is HeroFloor.Image) {
            Box(Modifier.fillMaxSize().background(GradientFloor))
        } else {
            Artwork(floor.url, Modifier.fillMaxSize())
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
                    PillButton(
                        if (favorite) "★  Favorite" else "☆  Favorite",
                        favoriteModifier,
                        onClick = onToggleFavorite,
                    )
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
