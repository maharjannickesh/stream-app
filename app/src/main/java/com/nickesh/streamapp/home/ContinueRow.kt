package com.nickesh.streamapp.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nickesh.streamapp.data.Kind
import com.nickesh.streamapp.data.ResumeItem
import com.nickesh.streamapp.data.ResumeKind
import com.nickesh.streamapp.data.TitleSummary
import com.nickesh.streamapp.ui.Artwork
import com.nickesh.streamapp.ui.CardMenuItem
import com.nickesh.streamapp.ui.LocalCardMenu
import com.nickesh.streamapp.ui.LocalWatchlist
import com.nickesh.streamapp.ui.longPressOrigin
import com.nickesh.streamapp.ui.onDpad
import com.nickesh.streamapp.ui.theme.Tokens
import com.nickesh.streamapp.ui.tvFocusable
import com.nickesh.streamapp.ui.watchlistMenuItems

// 16:9; the Tokens card size is the portrait poster.
private val ContinueCardW = 300.dp
private val ContinueCardH = 169.dp

// Space around the cards so the focus glow is not cut off flat by the row's bounds.
private val GlowRoom = 16.dp

/** What the watchlist keeps of a part-watched title; the rest is not saved with it. */
private fun ResumeItem.summary() = TitleSummary(
    tmdbId = tmdbId,
    kind = when (kind) {
        ResumeKind.MOVIE -> Kind.MOVIE
        ResumeKind.EPISODE -> Kind.SERIES
    },
    title = title,
    year = null,
    overview = null,
    rating = null,
    genres = emptyList(),
    posterUrl = posterUrl,
    backdropUrl = backdropUrl,
)

/**
 * Part-watched titles; OK resumes, and holding it opens the card's menu. [rowFocus] is attached to the card last focused, which is always
 * in view. [active] says the row is where the focus belongs.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ContinueRow(
    items: List<ResumeItem>,
    active: Boolean,
    rowFocus: FocusRequester,
    onResume: (ResumeItem) -> Unit,
    onFocused: () -> Unit,
    onUp: () -> Unit,
    onDown: () -> Unit,
    onRemove: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val watchlist = LocalWatchlist.current
    val menu = LocalCardMenu.current
    val listState = rememberLazyListState()
    var focusedKey by rememberSaveable { mutableStateOf<String?>(null) }
    // Another card takes over if the focused one has gone.
    val entry = items.indexOfFirst { it.key == focusedKey }.coerceAtLeast(0)
    val order = items.joinToString { it.key }
    var shownOrder by rememberSaveable { mutableStateOf(order) }
    // What was just watched moves to the front, so the row goes back to its start to show it.
    LaunchedEffect(order) {
        if (order == shownOrder) return@LaunchedEffect
        shownOrder = order
        focusedKey = null
        listState.scrollToItem(0)
        withFrameNanos {}
        if (active) rowFocus.requestFocus()
    }
    val edge = with(LocalDensity.current) { Tokens.SafeH.toPx() }
    // Scrolls only as far as needed to keep the focused card inside the safe area.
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
            "Continue Watching",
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
                    bottom = 8.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                itemsIndexed(items, key = { _, item -> item.key }) { i, item ->
                    Column(Modifier.width(ContinueCardW)) {
                        ContinueCard(
                            item,
                            Modifier
                                .then(if (i == entry) Modifier.focusRequester(rowFocus) else Modifier)
                                .onFocusChanged {
                                    if (it.isFocused) {
                                        focusedKey = item.key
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
                                },
                            onLongClick = {
                                // The row's, which moves to another card if this one is removed.
                                longPressOrigin = rowFocus
                                val remove = CardMenuItem("Remove from Continue Watching") {
                                    onRemove(item.key)
                                }
                                val items = watchlistMenuItems(item.summary(), watchlist)
                                menu.show(item.title, listOf(remove) + items)
                            },
                            onClick = { onResume(item) },
                        )
                        Text(
                            item.title,
                            Modifier.padding(top = 14.dp),
                            color = Tokens.Text,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        item.subLabel?.let {
                            Text(
                                it,
                                color = Tokens.TextSecondary,
                                fontSize = 18.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** A queued title has not been started, so has no progress to show. */
internal fun showsProgressBar(progress: Float) = progress > 0f

@Composable
private fun ContinueCard(
    item: ResumeItem,
    modifier: Modifier,
    onLongClick: () -> Unit,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(Tokens.CardRadius)
    Box(
        modifier
            .size(ContinueCardW, ContinueCardH)
            .tvFocusable(shape, onLongClick = onLongClick, onClick = onClick),
    ) {
        Artwork(
            item.backdropUrl ?: item.posterUrl,
            Modifier.fillMaxSize().clip(shape),
            label = item.title,
        )
        if (showsProgressBar(item.progress)) {
            // Inset, so the focus ring does not cover it.
            val bar = RoundedCornerShape(3.dp)
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(bar)
                    .background(Color.Black.copy(alpha = 0.6f)),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(item.progress)
                        .fillMaxHeight()
                        .background(Tokens.Accent, bar),
                )
            }
        }
    }
}
