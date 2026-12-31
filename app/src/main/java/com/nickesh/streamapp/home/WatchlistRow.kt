package com.nickesh.streamapp.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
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
import com.nickesh.streamapp.data.TitleSummary
import com.nickesh.streamapp.ui.Artwork
import com.nickesh.streamapp.ui.LocalCardMenu
import com.nickesh.streamapp.ui.LocalWatchlist
import com.nickesh.streamapp.ui.longPressOrigin
import com.nickesh.streamapp.ui.onDpad
import com.nickesh.streamapp.ui.theme.Tokens
import com.nickesh.streamapp.ui.tvFocusable
import com.nickesh.streamapp.ui.watchlistMenuItems

// Space around the cards so the focus glow is not cut off flat by the row's bounds.
private val GlowRoom = 16.dp

private val TitleSummary.rowKey: String get() = "$kind-$tmdbId"

/**
 * The saved titles, most recent first; OK opens one, and holding it offers to remove it. [rowFocus]
 * is attached to the card last focused, which is always in view. [active] says the row is where the
 * focus belongs.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun WatchlistRow(
    active: Boolean,
    rowFocus: FocusRequester,
    onOpen: (TitleSummary) -> Unit,
    onFocused: () -> Unit,
    onUp: () -> Unit,
    onDown: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val watchlist = LocalWatchlist.current
    val menu = LocalCardMenu.current
    val items = watchlist.saved
    val listState = rememberLazyListState()
    var focusedKey by rememberSaveable { mutableStateOf<String?>(null) }
    // Another card takes over if the focused one has gone.
    val entry = items.indexOfFirst { it.rowKey == focusedKey }.coerceAtLeast(0)
    val order = items.joinToString { it.rowKey }
    var shownOrder by rememberSaveable { mutableStateOf(order) }
    // What was just saved goes to the front, so the row goes back to its start to show it.
    LaunchedEffect(order) {
        if (order == shownOrder) return@LaunchedEffect
        shownOrder = order
        focusedKey = null
        listState.scrollToItem(0)
        withFrameNanos {}
        if (active) rowFocus.requestFocus()
    }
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
    Column(modifier) {
        Text(
            "My Watchlist",
            Modifier.height(48.dp - GlowRoom).padding(start = Tokens.SafeH),
            color = Tokens.Text,
            fontSize = 26.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.5.sp,
        )
        CompositionLocalProvider(LocalBringIntoViewSpec provides keepInSafeArea) {
            LazyRow(
                state = listState,
                contentPadding = PaddingValues(
                    start = Tokens.SafeH,
                    end = Tokens.SafeH,
                    top = GlowRoom,
                    bottom = 24.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                itemsIndexed(items, key = { _, t -> t.rowKey }) { i, title ->
                    val shape = RoundedCornerShape(Tokens.CardRadius)
                    Box(
                        Modifier
                            .size(Tokens.CardW, Tokens.CardH)
                            .then(if (i == entry) Modifier.focusRequester(rowFocus) else Modifier)
                            .onFocusChanged {
                                if (it.isFocused) {
                                    focusedKey = title.rowKey
                                    onFocused()
                                }
                            }
                            .onDpad { key ->
                                // Focus must not escape off either end of the row.
                                when (key) {
                                    Key.DirectionUp -> true.also { onUp() }
                                    Key.DirectionDown -> true.also { onDown() }
                                    Key.DirectionLeft -> i == 0
                                    Key.DirectionRight -> i == items.lastIndex
                                    else -> false
                                }
                            }
                            .tvFocusable(
                                shape,
                                onLongClick = {
                                    // The row's, which moves to another card as this one goes.
                                    longPressOrigin = rowFocus
                                    menu.show(title.title, watchlistMenuItems(title, watchlist))
                                },
                            ) { onOpen(title) },
                    ) {
                        Artwork(
                            title.posterUrl ?: title.backdropUrl,
                            Modifier.fillMaxSize().clip(shape),
                            label = title.title,
                        )
                    }
                }
            }
        }
    }
}
