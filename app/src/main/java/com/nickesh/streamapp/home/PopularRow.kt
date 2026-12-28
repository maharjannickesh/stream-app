package com.nickesh.streamapp.home

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nickesh.streamapp.data.PlayableTitle
import com.nickesh.streamapp.ui.Artwork
import com.nickesh.streamapp.ui.onDpad
import com.nickesh.streamapp.ui.theme.Tokens
import com.nickesh.streamapp.ui.tvFocusable

// Space around the cards so the focus glow is not cut off flat by the row's bounds.
private val GlowRoom = 16.dp

/** The "Most Popular" landscape cards. [thumbFocus] is attached to the card at [state]'s thumb. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PopularRow(
    titles: List<PlayableTitle>,
    state: HomeState,
    thumbFocus: FocusRequester,
    onFocused: (Int) -> Unit,
    onOpen: (PlayableTitle) -> Unit,
    onUp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = state.thumb)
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
    // New titles can leave the focused poster outside what the row is showing.
    LaunchedEffect(titles) {
        if (state.zone != Zone.ROW) return@LaunchedEffect
        withFrameNanos {}
        val layout = listState.layoutInfo
        val safeEnd = layout.viewportEndOffset - layout.afterContentPadding
        val inView = layout.visibleItemsInfo.any {
            it.index == state.thumb && it.offset >= 0 && it.offset + it.size <= safeEnd
        }
        if (!inView) listState.animateScrollToItem(state.thumb)
        // The focused title may have left the row, taking focus with it.
        withFrameNanos {}
        thumbFocus.requestFocus()
    }
    Column(modifier) {
        Text(
            "Most Popular",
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
                itemsIndexed(titles, key = { _, t -> "${t.summary.kind}-${t.summary.tmdbId}" }) { i, title ->
                    Box(
                        Modifier
                            .size(Tokens.CardW, Tokens.CardH)
                            .then(if (i == state.thumb) Modifier.focusRequester(thumbFocus) else Modifier)
                            .onFocusChanged { if (it.isFocused) onFocused(i) }
                            .onDpad { key ->
                                when (key) {
                                    Key.DirectionUp -> true.also { onUp() }
                                    Key.DirectionDown -> true
                                    // Focus must not escape off either end of the row.
                                    Key.DirectionLeft -> i == 0
                                    Key.DirectionRight -> i == titles.lastIndex
                                    else -> false
                                }
                            }
                            .tvFocusable(RoundedCornerShape(Tokens.CardRadius)) { onOpen(title) },
                    ) {
                        Artwork(
                            title.summary.backdropUrl ?: title.summary.posterUrl,
                            Modifier.fillMaxSize().clip(RoundedCornerShape(Tokens.CardRadius)),
                        )
                        // Backdrops carry no title text, so each card names itself.
                        Box(
                            Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth()
                                .height(80.dp)
                                .clip(RoundedCornerShape(bottomStart = Tokens.CardRadius, bottomEnd = Tokens.CardRadius))
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color.Transparent, Tokens.Background.copy(alpha = 0.9f)),
                                    ),
                                ),
                            contentAlignment = Alignment.BottomStart,
                        ) {
                            Text(
                                title.summary.title,
                                Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                color = Tokens.Text,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (i == state.thumb) {
                            DwellRing(state, Modifier.align(Alignment.TopEnd).padding(12.dp))
                        }
                    }
                }
            }
        }
    }
}

/** Fills over the dwell, redrawn every frame; absent outside it. */
@Composable
private fun DwellRing(state: HomeState, modifier: Modifier = Modifier) {
    val since = state.thumbFocusedAtMs
    if (since == null || state.zone != Zone.ROW || state.panelOpen) return
    var now by remember(since) { mutableLongStateOf(since) }
    LaunchedEffect(since) {
        while (true) withFrameMillis { now = SystemClock.elapsedRealtime() }
    }
    Canvas(modifier.size(48.dp)) {
        val stroke = 5.dp.toPx()
        val arcTopLeft = Offset(stroke, stroke)
        val arcSize = Size(size.width - 2 * stroke, size.height - 2 * stroke)
        drawCircle(Tokens.Background.copy(alpha = 0.75f))
        drawArc(
            Tokens.Text.copy(alpha = 0.25f), 0f, 360f, false, arcTopLeft, arcSize,
            style = Stroke(stroke),
        )
        drawArc(
            Tokens.Accent, -90f, 360f * state.dwellProgress(now), false, arcTopLeft, arcSize,
            style = Stroke(stroke, cap = StrokeCap.Round),
        )
    }
}
