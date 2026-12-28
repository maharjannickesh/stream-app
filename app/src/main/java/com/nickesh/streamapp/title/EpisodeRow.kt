package com.nickesh.streamapp.title

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nickesh.streamapp.ui.Artwork
import com.nickesh.streamapp.ui.NO_DESCRIPTION
import com.nickesh.streamapp.ui.onDpad
import com.nickesh.streamapp.ui.theme.Tokens
import com.nickesh.streamapp.ui.tvFocusable

private val StillW = 320.dp
private val StillH = 180.dp

/** Keeps a row from scrolling until the focused item would leave the safe area. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SafeAreaScrolling(content: @Composable () -> Unit) {
    val edge = with(LocalDensity.current) { Tokens.SafeH.toPx() }
    val spec = remember(edge) {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) =
                when {
                    offset < edge -> offset - edge
                    offset + size > containerSize - edge -> offset + size - (containerSize - edge)
                    else -> 0f
                }
        }
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}

/** Focus must not escape off either end of a row. */
internal fun Modifier.rowEnds(index: Int, last: Int): Modifier = onDpad { key ->
    (key == Key.DirectionLeft && index == 0) || (key == Key.DirectionRight && index == last)
}

/** One season's stills, with the focused episode's summary beneath. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun EpisodeRow(
    episodes: List<EpisodeItem>,
    focusedNumber: Int?,
    onFocused: (Int) -> Unit,
    onPlay: (EpisodeItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val first = remember { FocusRequester() }
    val shown = episodes.firstOrNull { it.provider.number == focusedNumber } ?: episodes.firstOrNull()
    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SafeAreaScrolling {
            LazyRow(
                state = rememberLazyListState(),
                modifier = Modifier.focusRestorer(first),
                contentPadding = PaddingValues(horizontal = Tokens.SafeH, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                itemsIndexed(episodes, key = { _, e -> e.provider.id }) { i, episode ->
                    val shape = RoundedCornerShape(Tokens.CardRadius)
                    Column(Modifier.width(StillW), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Artwork(
                            episode.meta?.stillUrl,
                            Modifier
                                .size(StillW, StillH)
                                .then(if (i == 0) Modifier.focusRequester(first) else Modifier)
                                .onFocusChanged { if (it.isFocused) onFocused(episode.provider.number) }
                                .rowEnds(i, episodes.lastIndex)
                                .tvFocusable(shape) { onPlay(episode) }
                                .clip(shape),
                            label = "E${episode.provider.number}",
                        )
                        Text(
                            "E${episode.provider.number} · ${episode.name}",
                            Modifier.padding(top = 4.dp),
                            color = Tokens.Text,
                            fontSize = 22.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            TitleLogic.runtimeText(episode.meta?.runtimeMin).orEmpty(),
                            color = Tokens.TextSecondary,
                            fontSize = 20.sp,
                        )
                    }
                }
            }
        }
        if (shown != null) {
            val heading = listOfNotNull(
                "E${shown.provider.number}",
                shown.name,
                TitleLogic.runtimeText(shown.meta?.runtimeMin),
            ).joinToString(" · ")
            Column(Modifier.padding(horizontal = Tokens.SafeH).width(1400.dp)) {
                Text(
                    heading,
                    color = Tokens.Text,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    shown.meta?.overview ?: NO_DESCRIPTION,
                    color = Tokens.TextSecondary,
                    fontSize = 24.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private val EpisodeItem.name: String
    get() = meta?.name?.takeIf { it.isNotBlank() } ?: provider.title
