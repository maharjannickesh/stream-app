package com.nickesh.streamapp.services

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
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nickesh.streamapp.data.PlayableTitle
import com.nickesh.streamapp.home.MenuItem
import com.nickesh.streamapp.home.TopMenu
import com.nickesh.streamapp.ui.PillButton
import com.nickesh.streamapp.ui.RingInset
import com.nickesh.streamapp.ui.SkeletonBlock
import com.nickesh.streamapp.ui.onDpad
import com.nickesh.streamapp.ui.ringedPill
import com.nickesh.streamapp.ui.theme.Tokens
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

// Clear of the Search chip that hangs under the active nav pill, which ends at 189.
private val ContentTop = 196.dp

// Nine cards and their gaps are what fits between the gutters.
private const val COLUMNS = 9
private val CardGap = 24.dp

// Space around the cards so the focus glow is not cut off flat by the grid's bounds.
private val GlowRoom = 16.dp

/** Every title of one genre, as a poster grid that fills as focus works down it. */
@Composable
fun GenreGridScreen(
    name: String,
    vm: GenreViewModel,
    active: MenuItem,
    menuFocus: FocusRequester,
    onSelect: (MenuItem) -> Unit,
    onSearch: () -> Unit,
    onOpenTitle: (PlayableTitle) -> Unit,
    onBack: () -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val backFocus = remember { FocusRequester() }
    val retryFocus = remember { FocusRequester() }
    // Set by the grid, which alone knows how to scroll to a poster.
    val enterGrid = remember { arrayOf<() -> Unit>({}) }
    // Saved, so coming back from a title restores focus.
    var position by rememberSaveable { mutableIntStateOf(0) }
    var onNav by remember { mutableStateOf(false) }
    val hasTitles = state.titles.isNotEmpty()
    val failedEmpty = state.failed && !hasTitles

    BackHandler(onBack = onBack)

    // Waits on the back pill while there is nothing else, without pulling focus off the nav.
    LaunchedEffect(hasTitles, failedEmpty) {
        withFrameNanos {}
        when {
            onNav -> {}
            hasTitles -> enterGrid[0]()
            failedEmpty -> retryFocus.requestFocus()
            else -> backFocus.requestFocus()
        }
    }

    Box(Modifier.fillMaxSize().background(Tokens.Background)) {
        Column(Modifier.fillMaxSize().padding(top = ContentTop)) {
            Header(
                name,
                backFocus,
                onUp = { menuFocus.requestFocus() },
                onDown = {
                    if (hasTitles) enterGrid[0]() else if (failedEmpty) retryFocus.requestFocus()
                },
                onFocused = { onNav = false },
                onBack = onBack,
            )
            when {
                hasTitles -> Grid(
                    state,
                    position = position,
                    onPosition = {
                        position = it
                        onNav = false
                    },
                    onEnter = { enterGrid[0] = it },
                    backFocus = backFocus,
                    retryFocus = retryFocus,
                    onLoadMore = vm::loadMore,
                    onRetry = vm::retry,
                    onOpenTitle = onOpenTitle,
                )
                state.failed -> Message("Couldn't load $name. Check your connection and try again.") {
                    RetryButton(
                        retryFocus,
                        onUp = { backFocus.requestFocus() },
                        onFocused = { onNav = false },
                    ) {
                        // The button is about to go, and would take focus with it.
                        backFocus.requestFocus()
                        vm.retry()
                    }
                }
                state.atEnd -> Message("Nothing to watch in $name yet.")
                else -> Skeleton()
            }
        }
        TopMenu(
            active = active,
            menuFocus = menuFocus,
            onSelect = onSelect,
            onFocused = { onNav = true },
            onDown = { backFocus.requestFocus() },
            onSearch = onSearch,
        )
    }
}

@Composable
private fun Header(
    name: String,
    backFocus: FocusRequester,
    onUp: () -> Unit,
    onDown: () -> Unit,
    onFocused: () -> Unit,
    onBack: () -> Unit,
) {
    Row(
        Modifier.padding(start = Tokens.SafeH - RingInset),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .focusRequester(backFocus)
                .onFocusChanged { if (it.isFocused) onFocused() }
                .onDpad { key ->
                    when (key) {
                        Key.DirectionUp -> true.also { onUp() }
                        Key.DirectionDown -> true.also { onDown() }
                        // Nothing is beside it.
                        Key.DirectionLeft, Key.DirectionRight -> true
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
        Text(name, color = Tokens.Text, fontSize = 32.sp, fontWeight = FontWeight.SemiBold)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Grid(
    state: GridState,
    position: Int,
    onPosition: (Int) -> Unit,
    onEnter: (() -> Unit) -> Unit,
    backFocus: FocusRequester,
    retryFocus: FocusRequester,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
    onOpenTitle: (PlayableTitle) -> Unit,
) {
    val titles = state.titles
    val last = titles.lastIndex
    val at = position.coerceIn(0, last)
    val gridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val cardFocus = remember { FocusRequester() }
    var move by remember { mutableStateOf<Job?>(null) }
    // The poster that holds [cardFocus].
    var target by remember { mutableIntStateOf(at) }

    // Scrolls to an item if need be, and only then focuses it, as it may not have been composed.
    fun focus(item: Int, requester: FocusRequester) {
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
        focus(index, cardFocus)
    }

    SideEffect { onEnter { goTo(at) } }
    // Asked for two rows ahead, so the next page is usually there before focus is.
    LaunchedEffect(at, titles.size) {
        if (at >= titles.size - 2 * COLUMNS) onLoadMore()
    }

    val margin = with(LocalDensity.current) { GlowRoom.toPx() }
    // Scrolls only as far as needed to keep the focused poster and its glow in view.
    val keepGlowInView = remember(margin) {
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

    CompositionLocalProvider(LocalBringIntoViewSpec provides keepGlowInView) {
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
            itemsIndexed(
                titles,
                key = { _, t -> "${t.summary.kind}-${t.summary.tmdbId}" },
            ) { i, title ->
                PosterCard(
                    title,
                    focusRequester = if (i == target) cardFocus else null,
                    onClick = { onOpenTitle(title) },
                    onDpad = { key ->
                        val lastRow = i / COLUMNS == last / COLUMNS
                        when (key) {
                            Key.DirectionUp ->
                                (i < COLUMNS).also { if (it) backFocus.requestFocus() }
                            Key.DirectionDown -> when {
                                lastRow -> true.also {
                                    if (state.failed) focus(titles.size, retryFocus)
                                }
                                // Nothing is straight below a short last row.
                                i + COLUMNS > last -> true.also { goTo(last) }
                                else -> false
                            }
                            // Focus must not wrap or escape off either side.
                            Key.DirectionLeft -> i % COLUMNS == 0
                            Key.DirectionRight -> i % COLUMNS == COLUMNS - 1 || i == last
                            else -> false
                        }
                    },
                    modifier = Modifier.onFocusChanged { if (it.isFocused) onPosition(i) },
                )
            }
            if (state.loading) {
                item(key = "loading", span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        "Loading…",
                        Modifier.fillMaxWidth(),
                        color = Tokens.TextSecondary,
                        fontSize = 24.sp,
                        textAlign = TextAlign.Center,
                    )
                }
            } else if (state.failed) {
                item(key = "retry", span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        RetryButton(retryFocus, onUp = { goTo(at) }) {
                            goTo(at)
                            onRetry()
                        }
                    }
                }
            }
        }
    }
}

/** The only thing to focus where it stands: Up leaves it, the other directions stay. */
@Composable
private fun RetryButton(
    focusRequester: FocusRequester,
    onUp: () -> Unit,
    onFocused: () -> Unit = {},
    onRetry: () -> Unit,
) {
    PillButton(
        "Retry",
        Modifier
            .focusRequester(focusRequester)
            .onFocusChanged { if (it.isFocused) onFocused() }
            .onDpad { key ->
                if (key == Key.DirectionUp) onUp()
                key == Key.DirectionUp || key == Key.DirectionDown ||
                    key == Key.DirectionLeft || key == Key.DirectionRight
            },
        onClick = onRetry,
    )
}

@Composable
private fun Message(text: String, action: @Composable () -> Unit = {}) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = Tokens.SafeH),
        verticalArrangement = Arrangement.spacedBy(40.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text, color = Tokens.Text, fontSize = 30.sp, textAlign = TextAlign.Center)
        action()
    }
}

@Composable
private fun Skeleton() {
    Column(
        Modifier.padding(horizontal = Tokens.SafeH, vertical = GlowRoom),
        verticalArrangement = Arrangement.spacedBy(CardGap),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(CardGap)) {
            repeat(COLUMNS) { SkeletonBlock(Modifier.size(Tokens.CardW, Tokens.CardH)) }
        }
        Text("Loading…", color = Tokens.TextSecondary, fontSize = 24.sp)
    }
}
