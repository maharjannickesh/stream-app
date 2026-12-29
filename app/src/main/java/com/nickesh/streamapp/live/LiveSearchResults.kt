package com.nickesh.streamapp.live

import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nickesh.streamapp.data.Channel
import com.nickesh.streamapp.data.DEFAULT_LIVE_REGIONS
import com.nickesh.streamapp.data.LiveNaming
import com.nickesh.streamapp.data.RegionNames
import com.nickesh.streamapp.data.Scope
import com.nickesh.streamapp.ui.PillButton
import com.nickesh.streamapp.ui.RingInset
import com.nickesh.streamapp.ui.onDpad
import com.nickesh.streamapp.ui.ringedPill
import com.nickesh.streamapp.ui.theme.Tokens
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

// The content starts below the nav, clear of the search bar.
private val ContentTop = 196.dp

private const val COLUMNS = 5
private val CardGap = 24.dp
private val GlowRoom = 16.dp

// Kept clear above the focused card, so that its region's heading shows.
private val HeadingRoom = 64.dp

private const val FAILED = "Couldn't search. Check your connection and try again."

/**
 * The hosted results of a channel search: the scope chips over the matches, grouped by region.
 * [fieldFocus] is where Up from the chips returns, [chipFocus] lands on the active chip, and
 * [onEnter] hands the caller a way back to the card last focused.
 */
@Composable
fun LiveSearchResults(
    state: LiveSearchState,
    onScope: (Scope) -> Unit,
    onPlay: (Channel) -> Unit,
    onRetry: () -> Unit,
    fieldFocus: FocusRequester,
    chipFocus: FocusRequester,
    onEnter: (() -> Unit) -> Unit,
    onInGrid: (Boolean) -> Unit,
) {
    val retryFocus = remember { FocusRequester() }
    // Set by the grid, which alone can scroll to a card.
    val enterGrid = remember { arrayOf<() -> Unit>({}) }
    val hasResults = state.channels.isNotEmpty()

    fun down() {
        if (state.failed) retryFocus.requestFocus() else if (hasResults) enterGrid[0]()
    }

    Column(Modifier.fillMaxSize().padding(top = ContentTop)) {
        Row(
            Modifier.padding(start = Tokens.SafeH - RingInset),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            listOf(Scope.REGIONS to "Your regions", Scope.ALL to "All countries")
                .forEach { (scope, label) ->
                    val selected = state.scope == scope
                    Box(
                        Modifier
                            .then(if (selected) Modifier.focusRequester(chipFocus) else Modifier)
                            .onFocusChanged { if (it.isFocused) onInGrid(false) }
                            .onDpad { key ->
                                when (key) {
                                    Key.DirectionUp -> true.also { fieldFocus.requestFocus() }
                                    Key.DirectionDown -> true.also { down() }
                                    Key.DirectionLeft -> scope == Scope.REGIONS
                                    Key.DirectionRight -> scope == Scope.ALL
                                    else -> false
                                }
                            }
                            .ringedPill(primary = selected, onClick = { onScope(scope) })
                            .height(48.dp - RingInset)
                            .padding(horizontal = 20.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            label,
                            color = if (selected) Tokens.AccentInk else Tokens.Text,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
        }
        when {
            state.failed -> PageMessage(FAILED) {
                PillButton(
                    "Retry",
                    Modifier
                        .focusRequester(retryFocus)
                        .onDpad { key ->
                            if (key == Key.DirectionUp) chipFocus.requestFocus()
                            key == Key.DirectionUp || key == Key.DirectionDown ||
                                key == Key.DirectionLeft || key == Key.DirectionRight
                        },
                    onClick = {
                        // The button is about to go, and would take focus with it.
                        chipFocus.requestFocus()
                        onRetry()
                    },
                )
            }
            hasResults -> Results(
                state.channels,
                onPlay = onPlay,
                chipFocus = chipFocus,
                onEnter = {
                    enterGrid[0] = it
                    onEnter(it)
                },
                onInGrid = { onInGrid(true) },
            )
            state.loading -> PageLoading()
            state.query.isBlank() -> PageMessage("Search channels")
            else -> PageMessage("No channels match")
        }
    }
}

/** The matches, each region under its own heading. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Results(
    channels: List<Channel>,
    onPlay: (Channel) -> Unit,
    chipFocus: FocusRequester,
    onEnter: (() -> Unit) -> Unit,
    onInGrid: () -> Unit,
) {
    // The default regions lead, then the rest by name.
    val groups = remember(channels) {
        channels.groupBy { it.region }.toList().sortedWith(
            compareBy<Pair<String, List<Channel>>> { (region, _) ->
                DEFAULT_LIVE_REGIONS.indexOf(region).takeIf { it >= 0 } ?: DEFAULT_LIVE_REGIONS.size
            }.thenBy { (region, _) -> RegionNames.of(region) },
        )
    }
    // Cards are counted across the groups. These are the rows they make, as indices.
    val rows = remember(groups) {
        var start = 0
        groups.flatMap { (_, found) ->
            (start until start + found.size).chunked(COLUMNS).also { start += found.size }
        }
    }
    val rowOf = remember(rows) {
        IntArray(channels.size).also { of -> rows.forEachIndexed { r, row -> row.forEach { of[it] = r } } }
    }
    // Where each card sits in the grid, which counts the headings too.
    val gridIndex = remember(groups) {
        var card = 0
        IntArray(channels.size).also { at ->
            groups.forEachIndexed { g, (_, found) ->
                repeat(found.size) {
                    at[card] = card + g + 1
                    card++
                }
            }
        }
    }

    var position by rememberSaveable { mutableIntStateOf(0) }
    val at = position.coerceIn(0, channels.lastIndex)
    val gridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val cardFocus = remember { FocusRequester() }
    var move by remember { mutableStateOf<Job?>(null) }
    // The card that holds [cardFocus].
    var target by remember { mutableIntStateOf(at) }

    // Other matches start from the top; the same ones, as after playing one, stay where they were.
    val signature = remember(channels) { channels.hashCode() }
    var shown by rememberSaveable { mutableIntStateOf(signature) }
    LaunchedEffect(signature) {
        if (signature == shown) return@LaunchedEffect
        shown = signature
        position = 0
        target = 0
        gridState.scrollToItem(0)
    }

    val headingRoom = with(LocalDensity.current) { HeadingRoom.roundToPx() }
    val margin = with(LocalDensity.current) { GlowRoom.toPx() }

    // Scrolls to a card if need be, and only then focuses it, as it may not have been composed.
    fun goTo(card: Int) {
        target = card
        move?.cancel()
        move = scope.launch {
            val item = gridIndex[card]
            if (gridState.layoutInfo.visibleItemsInfo.none { it.index == item }) {
                gridState.scrollToItem(item, -headingRoom)
            }
            withFrameNanos {}
            cardFocus.requestFocus()
        }
    }

    // The same column in the row above or below, or that row's last card if it is short.
    fun step(from: Int, by: Int) {
        val row = rows[rowOf[from]]
        val next = rows.getOrNull(rowOf[from] + by) ?: return
        goTo(next[minOf(from - row.first(), next.lastIndex)])
    }

    SideEffect { onEnter { goTo(at) } }

    val keepInView = remember(headingRoom, margin) {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) =
                when {
                    offset < headingRoom -> offset - headingRoom
                    offset + size > containerSize - margin ->
                        offset + size - (containerSize - margin)
                    else -> 0f
                }
        }
    }

    CompositionLocalProvider(LocalBringIntoViewSpec provides keepInView) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(COLUMNS),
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
            var start = 0
            groups.forEach { (region, found) ->
                val first = start
                start += found.size
                item(key = "region-$region", span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        "${LiveNaming.flag(region)}  ${RegionNames.of(region)}",
                        color = Tokens.Text,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                itemsIndexed(found, key = { _, ch -> ch.streamId }) { n, channel ->
                    val i = first + n
                    Box(contentAlignment = Alignment.Center) {
                        ChannelCard(
                            channel,
                            onFocus = {
                                position = i
                                onInGrid()
                            },
                            onClick = { onPlay(channel) },
                            modifier = Modifier
                                .then(if (i == target) Modifier.focusRequester(cardFocus) else Modifier)
                                .onDpad { key ->
                                    val row = rows[rowOf[i]]
                                    when (key) {
                                        Key.DirectionUp -> true.also {
                                            if (rowOf[i] == 0) chipFocus.requestFocus() else step(i, -1)
                                        }
                                        Key.DirectionDown -> true.also { step(i, 1) }
                                        // Focus must not wrap or escape off either side.
                                        Key.DirectionLeft -> i == row.first()
                                        Key.DirectionRight -> i == row.last()
                                        else -> false
                                    }
                                },
                        )
                    }
                }
            }
        }
    }
}
