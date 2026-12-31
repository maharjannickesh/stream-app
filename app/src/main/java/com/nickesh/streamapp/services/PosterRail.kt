package com.nickesh.streamapp.services

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nickesh.streamapp.data.GenreRail
import com.nickesh.streamapp.data.PlayableTitle
import com.nickesh.streamapp.ui.Artwork
import com.nickesh.streamapp.ui.LocalCardMenu
import com.nickesh.streamapp.ui.LocalWatchlist
import com.nickesh.streamapp.ui.RingInset
import com.nickesh.streamapp.ui.onDpad
import com.nickesh.streamapp.ui.ringedPill
import com.nickesh.streamapp.ui.theme.Tokens
import com.nickesh.streamapp.ui.tvFocusable
import com.nickesh.streamapp.ui.watchlistMenuItems
import java.util.Locale

// Space around the cards so the focus glow is not cut off flat by the row's bounds.
private val GlowRoom = 16.dp

/**
 * A portrait poster; the title stands in while there is no artwork. Holding OK offers to add it to
 * the watchlist or take it off.
 */
@Composable
fun PosterCard(
    title: PlayableTitle,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit,
    onDpad: (Key) -> Boolean = { false },
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(Tokens.CardRadius)
    val watchlist = LocalWatchlist.current
    val menu = LocalCardMenu.current
    Box(
        modifier
            .size(Tokens.CardW, Tokens.CardH)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onDpad(onDpad)
            .tvFocusable(
                shape,
                onLongClick = {
                    menu.show(title.summary.title, watchlistMenuItems(title.summary, watchlist))
                },
                onClick = onClick,
            ),
    ) {
        Artwork(
            title.summary.posterUrl ?: title.summary.backdropUrl,
            Modifier.fillMaxSize().clip(shape),
            label = title.summary.title,
        )
        val rating = title.summary.rating
        if (rating != null && rating > 0) {
            Text(
                String.format(Locale.US, "★ %.1f", rating),
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(8.dp)
                    .background(Tokens.Background.copy(alpha = 0.75f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                color = Tokens.Text,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

/**
 * One genre: its name, "See all", and a row of posters. [entryFocus] lands on the poster last
 * focused. Up from a poster goes to "See all"; [onUp] and [onDown] leave the rail.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PosterRail(
    rail: GenreRail,
    onOpen: (PlayableTitle) -> Unit,
    onSeeAll: () -> Unit,
    modifier: Modifier = Modifier,
    entryFocus: FocusRequester = remember { FocusRequester() },
    onFocused: () -> Unit = {},
    onUp: () -> Unit = {},
    onDown: () -> Unit = {},
) {
    var last by rememberSaveable { mutableIntStateOf(0) }
    val seeAllFocus = remember { FocusRequester() }
    val entry = last.coerceIn(0, maxOf(0, rail.titles.lastIndex))
    val edge = with(LocalDensity.current) { Tokens.SafeH.toPx() }
    // Scrolls only as far as needed to keep the focused poster inside the safe area.
    val keepInSafeArea = remember(edge) {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) =
                when {
                    offset < edge -> offset - edge
                    offset + size > containerSize - edge -> offset + size - (containerSize - edge)
                    else -> 0f
                }
        }
    }
    Column(modifier.onFocusChanged { if (it.hasFocus) onFocused() }) {
        Row(
            Modifier.padding(start = Tokens.SafeH),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                rail.name,
                color = Tokens.Text,
                fontSize = 26.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.5.sp,
            )
            Box(
                Modifier
                    .focusRequester(seeAllFocus)
                    .onDpad { key ->
                        when (key) {
                            Key.DirectionUp -> true.also { onUp() }
                            Key.DirectionDown -> true.also { entryFocus.requestFocus() }
                            // Nothing is beside it.
                            Key.DirectionLeft, Key.DirectionRight -> true
                            else -> false
                        }
                    }
                    .ringedPill(primary = false, onClick = onSeeAll)
                    .height(48.dp - RingInset)
                    .padding(horizontal = 18.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("See all →", color = Tokens.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            }
        }
        CompositionLocalProvider(LocalBringIntoViewSpec provides keepInSafeArea) {
            LazyRow(
                contentPadding = PaddingValues(
                    start = Tokens.SafeH,
                    end = Tokens.SafeH,
                    top = GlowRoom,
                    bottom = 24.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                itemsIndexed(
                    rail.titles,
                    key = { _, t -> "${t.summary.kind}-${t.summary.tmdbId}" },
                ) { i, title ->
                    PosterCard(
                        title,
                        focusRequester = if (i == entry) entryFocus else null,
                        onClick = { onOpen(title) },
                        onDpad = { key ->
                            when (key) {
                                Key.DirectionUp -> true.also { seeAllFocus.requestFocus() }
                                Key.DirectionDown -> true.also { onDown() }
                                // Focus must not escape off either end of the row.
                                Key.DirectionLeft -> i == 0
                                Key.DirectionRight -> i == rail.titles.lastIndex
                                else -> false
                            }
                        },
                        modifier = Modifier.onFocusChanged { if (it.isFocused) last = i },
                    )
                }
            }
        }
    }
}
