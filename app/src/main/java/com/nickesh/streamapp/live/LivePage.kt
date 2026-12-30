package com.nickesh.streamapp.live

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nickesh.streamapp.data.Channel
import com.nickesh.streamapp.ui.PillButton
import com.nickesh.streamapp.ui.RingInset
import com.nickesh.streamapp.ui.onDpad
import com.nickesh.streamapp.ui.ringedPill
import com.nickesh.streamapp.ui.theme.Tokens
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

// Space around the cards so the focus ring is not cut off flat by the grid's bounds.
private val GlowRoom = 16.dp
private val CardGap = 24.dp

private const val CHANNEL_COLUMNS = 5

/**
 * The key of a view model that holds channels: after an invalidation it is another one, which loads
 * again.
 */
internal fun freshKey(base: String, invalidations: Int): String = "$base@$invalidations"

/** What the pages under the Live TV landing share: where focus goes on each of their states. */
internal class PageFocus {
    val back = FocusRequester()
    val retry = FocusRequester()

    /** Set by the content, which alone knows how to scroll to where focus was. */
    var enter: () -> Unit = {}
}

/**
 * A page under the landing: a back pill and title over [content]. Focus goes into the content once
 * it is [ready], to Retry when [failed], and otherwise waits on the back pill.
 */
@Composable
internal fun LivePage(
    title: String,
    focus: PageFocus,
    ready: Boolean,
    failed: Boolean,
    onBack: () -> Unit,
    content: @Composable () -> Unit,
) {
    BackHandler(onBack = onBack)

    LaunchedEffect(ready, failed) {
        withFrameNanos {}
        when {
            ready -> focus.enter()
            failed -> focus.retry.requestFocus()
            else -> focus.back.requestFocus()
        }
    }

    Column(Modifier.fillMaxSize().background(Tokens.Background).padding(top = Tokens.SafeV)) {
        Row(
            Modifier.padding(start = Tokens.SafeH - RingInset),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .focusRequester(focus.back)
                    .onDpad { key ->
                        when (key) {
                            Key.DirectionDown -> true.also {
                                if (ready) focus.enter()
                                else if (failed) focus.retry.requestFocus()
                            }
                            // Nothing is above or beside it.
                            Key.DirectionUp, Key.DirectionLeft, Key.DirectionRight -> true
                            else -> false
                        }
                    }
                    .ringedPill(primary = false, onClick = onBack)
                    .height(48.dp - RingInset)
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "‹",
                    // Outfit draws this glyph low in its line box; lift it to the pill's centre.
                    Modifier.offset(y = (-4).dp),
                    color = Tokens.Text,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Text(title, color = Tokens.Text, fontSize = 32.sp, fontWeight = FontWeight.SemiBold)
        }
        content()
    }
}

@Composable
internal fun PageLoading() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = Tokens.Text)
    }
}

@Composable
internal fun PageMessage(text: String, action: @Composable () -> Unit = {}) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = Tokens.SafeH),
        verticalArrangement = Arrangement.spacedBy(40.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text, color = Tokens.Text, fontSize = 30.sp, textAlign = TextAlign.Center)
        action()
    }
}

/** The failure of a whole page. The copy is fixed: an exception's own could carry the password. */
@Composable
internal fun PageFailure(what: String, focus: PageFocus, onRetry: () -> Unit) {
    PageMessage("Couldn't load $what. Check your connection and try again.") {
        RetryButton(focus.retry, onUp = { focus.back.requestFocus() }) {
            // The button is about to go, and would take focus with it.
            focus.back.requestFocus()
            onRetry()
        }
    }
}

/** The only thing to focus where it stands: Up leaves it, the other directions stay. */
@Composable
private fun RetryButton(focusRequester: FocusRequester, onUp: () -> Unit, onRetry: () -> Unit) {
    PillButton(
        "Retry",
        Modifier
            .focusRequester(focusRequester)
            .onDpad { key ->
                if (key == Key.DirectionUp) onUp()
                key == Key.DirectionUp || key == Key.DirectionDown ||
                    key == Key.DirectionLeft || key == Key.DirectionRight
            },
        onClick = onRetry,
    )
}

/** A grid of channels. See [LiveGrid] for the rest. */
@Composable
internal fun ChannelGrid(
    channels: List<Channel>,
    focus: PageFocus,
    onPlay: (Channel) -> Unit,
    loading: Boolean = false,
    failed: Boolean = false,
    onNearEnd: () -> Unit = {},
    onRetry: () -> Unit = {},
    previewUrl: ((Channel) -> String)? = null,
) {
    LiveGrid(
        channels,
        key = { it.streamId },
        columns = CHANNEL_COLUMNS,
        focus = focus,
        loading = loading,
        failed = failed,
        onNearEnd = onNearEnd,
        onRetry = onRetry,
    ) { channel, modifier ->
        ChannelCard(
            channel,
            onFocus = {},
            onClick = { onPlay(channel) },
            modifier = modifier,
            previewUrl = previewUrl,
        )
    }
}

/**
 * A grid that keeps its focused item across visits and asks for more as focus nears the end. A
 * further page that is [loading] or has [failed] is shown under the last row.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun <T> LiveGrid(
    items: List<T>,
    key: (T) -> Any,
    columns: Int,
    focus: PageFocus,
    loading: Boolean = false,
    failed: Boolean = false,
    onNearEnd: () -> Unit = {},
    onRetry: () -> Unit = {},
    card: @Composable (T, Modifier) -> Unit,
) {
    val last = items.lastIndex
    var position by rememberSaveable { mutableIntStateOf(0) }
    val at = position.coerceIn(0, last)
    val gridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val cardFocus = remember { FocusRequester() }
    var move by remember { mutableStateOf<Job?>(null) }
    // The item that holds [cardFocus].
    var target by remember { mutableIntStateOf(at) }

    // Scrolls to an item if need be, and only then focuses it, as it may not have been composed.
    fun moveTo(item: Int, requester: FocusRequester) {
        move?.cancel()
        move = scope.launch {
            if (gridState.layoutInfo.visibleItemsInfo.none { it.index == item }) {
                gridState.scrollToItem(item)
            }
            withFrameNanos {}
            requester.requestFocus()
        }
    }

    fun goTo(index: Int) {
        target = index
        moveTo(index, cardFocus)
    }

    SideEffect { focus.enter = { goTo(at) } }
    // Asked for two rows ahead, so the next page is usually there before focus is.
    LaunchedEffect(at, items.size) {
        if (at >= items.size - 2 * columns) onNearEnd()
    }

    val margin = with(LocalDensity.current) { GlowRoom.toPx() }
    // Scrolls only as far as needed to keep the focused card and its ring in view.
    val keepRingInView = remember(margin) {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) =
                when {
                    offset < margin -> offset - margin
                    offset + size > containerSize - margin ->
                        offset + size - (containerSize - margin)
                    else -> 0f
                }
        }
    }

    CompositionLocalProvider(LocalBringIntoViewSpec provides keepRingInView) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            state = gridState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = Tokens.SafeH,
                end = Tokens.SafeH,
                top = GlowRoom,
                bottom = Tokens.SafeV,
            ),
            horizontalArrangement = Arrangement.spacedBy(CardGap),
            verticalArrangement = Arrangement.spacedBy(CardGap),
        ) {
            itemsIndexed(items, key = { _, item -> key(item) }) { i, item ->
                Box(contentAlignment = Alignment.Center) {
                    card(
                        item,
                        Modifier
                            .then(if (i == target) Modifier.focusRequester(cardFocus) else Modifier)
                            .onFocusChanged { if (it.isFocused) position = i }
                            .onDpad { pressed ->
                                val lastRow = i / columns == last / columns
                                when (pressed) {
                                    Key.DirectionUp ->
                                        (i < columns).also { if (it) focus.back.requestFocus() }
                                    Key.DirectionDown -> when {
                                        lastRow -> true.also {
                                            if (failed) moveTo(items.size, focus.retry)
                                        }
                                        // Nothing is straight below a short last row.
                                        i + columns > last -> true.also { goTo(last) }
                                        else -> false
                                    }
                                    // Focus must not wrap or escape off either side.
                                    Key.DirectionLeft -> i % columns == 0
                                    Key.DirectionRight -> i % columns == columns - 1 || i == last
                                    else -> false
                                }
                            },
                    )
                }
            }
            if (loading) {
                item(key = "loading", span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        "Loading…",
                        Modifier.fillMaxWidth(),
                        color = Tokens.TextSecondary,
                        fontSize = 24.sp,
                        textAlign = TextAlign.Center,
                    )
                }
            } else if (failed) {
                item(key = "retry", span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        RetryButton(focus.retry, onUp = { goTo(at) }) {
                            goTo(at)
                            onRetry()
                        }
                    }
                }
            }
        }
    }
}
