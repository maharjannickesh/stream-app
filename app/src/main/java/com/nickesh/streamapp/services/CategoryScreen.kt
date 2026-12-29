package com.nickesh.streamapp.services

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nickesh.streamapp.data.CategoryHome
import com.nickesh.streamapp.data.PlayableTitle
import com.nickesh.streamapp.home.MenuItem
import com.nickesh.streamapp.home.NavHeight
import com.nickesh.streamapp.home.Slideshow
import com.nickesh.streamapp.home.TopMenu
import com.nickesh.streamapp.ui.PillButton
import com.nickesh.streamapp.ui.SkeletonBlock
import com.nickesh.streamapp.ui.onDpad
import com.nickesh.streamapp.ui.theme.Tokens
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

// Where a focused rail lands, below the nav. Clear of the search affordance that hangs under the
// active nav pill. The hero is not inset: it runs full-bleed behind the nav.
private val ContentTop = 196.dp

// The search affordance hangs in the gap between the nav pills and the content.
private val SearchBarTop = 130.dp

/** Where focus is, when it is not on a row of the list. */
private const val ON_NAV = -1

@OptIn(ExperimentalFoundationApi::class)
private val NoAutoScroll = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = 0f
}

/** The Movies or Series page: a slideshow of that kind over one rail per genre, with inline search. */
@Composable
fun CategoryScreen(
    vm: CategoryViewModel,
    searchVm: SearchViewModel,
    active: MenuItem,
    menuFocus: FocusRequester,
    onSelect: (MenuItem) -> Unit,
    onOpenTitle: (PlayableTitle) -> Unit,
    onPlay: (PlayableTitle) -> Unit,
    onSeeAll: (genreId: Int, name: String) -> Unit,
) {
    val load by vm.state.collectAsStateWithLifecycle()
    val searchState by searchVm.state.collectAsStateWithLifecycle()
    // Saved, so coming back from a title restores focus.
    var row by rememberSaveable { mutableIntStateOf(ON_NAV) }
    var searchActive by rememberSaveable { mutableStateOf(false) }
    // Which side of the search mode focus was on, so returning from a title lands back there.
    var inGrid by rememberSaveable { mutableStateOf(false) }
    // True from the moment search is collapsed until focus settles back on the browse view, so the
    // re-added browse layer does not grab focus off the magnifier (snap() reaches 0 at once).
    var returningFromSearch by remember { mutableStateOf(false) }
    val retryFocus = remember { FocusRequester() }
    val searchFocus = remember { FocusRequester() }
    val fieldFocus = remember { FocusRequester() }
    // Set by the browse content and the results grid, each of which alone can scroll to its first row.
    val enterContent = remember { arrayOf<() -> Unit>({}) }
    val enterResults = remember { arrayOf<() -> Unit>({}) }
    // Hoisted so the browse list keeps its scroll when its layer leaves composition during a search.
    val browseListState = rememberLazyListState()
    // The active nav pill's window-x centre and the screen width, so the collapsed magnifier can hang
    // under that pill; null until the nav has been laid out.
    var pillCenterPx by remember { mutableStateOf<Float?>(null) }
    var rootWidthPx by remember { mutableIntStateOf(0) }
    val keyboard = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()

    // Back closes search first, before the section's Back (which goes Home).
    BackHandler(enabled = searchActive) {
        searchActive = false
        inGrid = false
        returningFromSearch = true
        // Fresh next time it is opened.
        searchVm.onQuery("")
        scope.launch {
            withFrameNanos {}
            searchFocus.requestFocus()
        }
    }

    // Opening search focuses the field (or the grid, if that is where focus was); it is not stolen
    // on first draw, as the effect only acts while search is active.
    LaunchedEffect(searchActive) {
        if (searchActive) {
            withFrameNanos {}
            if (inGrid && searchState.results.isNotEmpty()) {
                enterResults[0]()
            } else {
                fieldFocus.requestFocus()
                keyboard?.show()
            }
        }
    }

    // Browse fades out as the results fade in; the width of the bar grows at the same time.
    val searchProgress by animateFloatAsState(
        targetValue = if (searchActive) 1f else 0f,
        animationSpec = if (vm.motionReduced) snap() else tween(250),
        label = "searchCrossfade",
    )
    // Only the visible layer is composed, so an alpha-0 layer cannot catch a 2-D focus search:
    // a grid edge can never land focus on a hidden browse poster, nor a rail on a hidden field.
    // Both sit composed only mid-crossfade. Focus is moved explicitly on every toggle regardless.
    val showBrowse = searchProgress < 1f
    val showResults = searchProgress > 0f
    // While a crossfade is under way — and across a reduced-motion collapse, where searchProgress
    // snaps to 0 at once but focus has yet to reach the magnifier — the browse view must not grab
    // focus from the search bar.
    val browseFocusSuppressed = searchActive || searchProgress > 0f || returningFromSearch

    Box(
        Modifier
            .fillMaxSize()
            .background(Tokens.Background)
            .onGloballyPositioned { rootWidthPx = it.size.width },
    ) {
        // The browse view, dimmed out while searching. Its focus is not grabbed then.
        if (showBrowse) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - searchProgress }) {
                when (val current = load) {
                    CategoryLoad.Loading -> {
                        // The skeleton has nothing to focus, so the nav takes it.
                        LaunchedEffect(Unit) {
                            if (browseFocusSuppressed) return@LaunchedEffect
                            withFrameNanos {}
                            menuFocus.requestFocus()
                        }
                        Box(Modifier.fillMaxSize().padding(top = ContentTop)) { Skeleton() }
                    }
                    is CategoryLoad.Failed -> {
                        LaunchedEffect(Unit) {
                            if (browseFocusSuppressed) return@LaunchedEffect
                            row = ON_NAV
                            withFrameNanos {}
                            menuFocus.requestFocus()
                        }
                        // Entering the Retry button is a browse landing; let a later focus path run.
                        SideEffect {
                            enterContent[0] = {
                                returningFromSearch = false
                                retryFocus.requestFocus()
                            }
                        }
                        Box(Modifier.fillMaxSize().padding(top = ContentTop)) {
                            Failure(current.message, retryFocus, onUp = { menuFocus.requestFocus() }, vm::retry)
                        }
                    }
                    is CategoryLoad.Ready -> Content(
                        vm,
                        current.home,
                        savedRow = row,
                        suppressFocus = browseFocusSuppressed,
                        listState = browseListState,
                        // Focus has reached the browse view, so a later restore is wanted again.
                        onRow = {
                            row = it
                            returningFromSearch = false
                        },
                        onEnter = { enterContent[0] = it },
                        menuFocus = menuFocus,
                        // Above the top browse row sits the search affordance, not the nav.
                        onLeaveTop = { searchFocus.requestFocus() },
                        onOpenTitle = onOpenTitle,
                        onPlay = onPlay,
                        onSeeAll = onSeeAll,
                    )
                }
            }
        }

        // The results of the active search, faded in over the browse view.
        if (showResults) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = searchProgress }) {
                SearchResults(
                    state = searchState,
                    fieldFocus = fieldFocus,
                    onEnter = { enterResults[0] = it },
                    onInGrid = { inGrid = true },
                    onLoadMore = searchVm::loadMore,
                    onRetry = searchVm::retry,
                    onOpenTitle = onOpenTitle,
                )
            }
        }

        // The magnifier that grows into the bar, hung under the active pill in all load states.
        // Collapsed it sits under the pill; as it expands into the bar it slides back to the screen
        // centre, so the shift rides the same crossfade as the width.
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .offset {
                    val center = pillCenterPx
                    val shift = if (center != null && rootWidthPx > 0) {
                        (center - rootWidthPx / 2f) * (1f - searchProgress)
                    } else {
                        0f
                    }
                    IntOffset(shift.roundToInt(), 0)
                }
                .padding(top = SearchBarTop),
        ) {
            SearchBar(
                searchActive = searchActive,
                query = searchState.query,
                reduceMotion = vm.motionReduced,
                searchFocus = searchFocus,
                fieldFocus = fieldFocus,
                onExpand = { searchActive = true },
                onQuery = searchVm::onQuery,
                onClear = {
                    searchVm.onQuery("")
                    fieldFocus.requestFocus()
                },
                onFieldFocused = { inGrid = false },
                onUp = { menuFocus.requestFocus() },
                onDown = { enterResults[0]() },
                onMagnifierDown = { if (load != CategoryLoad.Loading) enterContent[0]() },
            )
        }

        // One nav for every state, so whatever it has focused stays put when the content arrives.
        TopMenu(
            active = active,
            menuFocus = menuFocus,
            onSelect = onSelect,
            onFocused = {
                row = ON_NAV
                returningFromSearch = false
            },
            onDown = { if (searchActive) fieldFocus.requestFocus() else searchFocus.requestFocus() },
            onActivePillCenter = { pillCenterPx = it },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Content(
    vm: CategoryViewModel,
    home: CategoryHome,
    savedRow: Int,
    suppressFocus: Boolean,
    listState: LazyListState,
    onRow: (Int) -> Unit,
    onEnter: (() -> Unit) -> Unit,
    menuFocus: FocusRequester,
    onLeaveTop: () -> Unit,
    onOpenTitle: (PlayableTitle) -> Unit,
    onPlay: (PlayableTitle) -> Unit,
    onSeeAll: (genreId: Int, name: String) -> Unit,
) {
    val heroIndex by vm.heroIndex.collectAsStateWithLifecycle()
    val details by vm.details.collectAsStateWithLifecycle()
    val hasHero = home.hero.isNotEmpty()
    // With no trending titles the rails move up, rather than sit under an empty slideshow.
    val heroRows = if (hasHero) 1 else 0
    val rows = heroRows + home.rails.size
    val focus = remember(rows) { List(rows) { FocusRequester() } }
    val scope = rememberCoroutineScope()
    var move by remember { mutableStateOf<Job?>(null) }
    var target by remember { mutableIntStateOf(0) }
    val railInset = with(LocalDensity.current) { ContentTop.roundToPx() }

    // Brings a row into place and only then focuses it, as it may not have been composed.
    fun goTo(row: Int) {
        // A held key asks again before the move is done; restarting it would never finish.
        if (move?.isActive == true && target == row) return
        target = row
        move?.cancel()
        // A negative offset leaves the nav's height clear above a rail; the hero goes right to the top.
        // Without a hero the content padding does that, as a list cannot scroll above its first item.
        val offset = if (!hasHero || row == 0) 0 else -railInset
        move = scope.launch {
            if (vm.motionReduced) {
                listState.scrollToItem(row, offset)
            } else {
                listState.animateScrollToItem(row, offset)
            }
            withFrameNanos {}
            focus[row].requestFocus()
        }
    }

    fun up(from: Int) {
        if (from > 0) return goTo(from - 1)
        // A move still under way would take focus back off the affordance.
        move?.cancel()
        onLeaveTop()
    }

    fun down(from: Int) {
        if (from < rows - 1) goTo(from + 1)
    }

    SideEffect { onEnter { goTo(0) } }
    LaunchedEffect(home) {
        // Search owns focus while it is open (and during the collapse crossfade, when the browse
        // view re-enters composition); do not pull it off the search bar / magnifier.
        if (suppressFocus) return@LaunchedEffect
        val saved = savedRow
        withFrameNanos {}
        if (saved == ON_NAV) menuFocus.requestFocus() else goTo(saved.coerceAtMost(rows - 1))
    }

    // Off at the top, so the hero shows behind the nav; on once rows have scrolled up under it.
    val scrolled by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0 }
    }
    val maskAlpha by animateFloatAsState(
        targetValue = if (scrolled) 1f else 0f,
        animationSpec = if (vm.motionReduced) snap() else tween(150),
        label = "navMask",
    )

    Box(Modifier.fillMaxSize()) {
        // Scrolling is all done by goTo, a row at a time.
        CompositionLocalProvider(LocalBringIntoViewSpec provides NoAutoScroll) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    top = if (hasHero) 0.dp else ContentTop,
                    bottom = Tokens.SafeV,
                ),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (hasHero) {
                    item(key = "hero") {
                        Slideshow(
                            slides = home.hero,
                            index = heroIndex,
                            details = details,
                            reduceMotion = vm.motionReduced,
                            playFocus = focus[0],
                            onPlay = onPlay,
                            onMore = onOpenTitle,
                            onStep = vm::stepHero,
                            onFocused = { onRow(0) },
                            onUp = { up(0) },
                            onDown = { down(0) },
                        )
                    }
                }
                itemsIndexed(home.rails, key = { _, rail -> rail.id }) { i, rail ->
                    val at = heroRows + i
                    PosterRail(
                        rail,
                        onOpen = onOpenTitle,
                        onSeeAll = { onSeeAll(rail.id, rail.name) },
                        entryFocus = focus[at],
                        onFocused = { onRow(at) },
                        onUp = { up(at) },
                        onDown = { down(at) },
                    )
                }
            }
        }
        // Hides the row above behind the nav. Clear by ContentTop, where a focused rail's glow begins.
        Box(
            Modifier
                .fillMaxWidth()
                .height(ContentTop)
                .graphicsLayer { alpha = maskAlpha }
                .background(
                    Brush.verticalGradient(
                        0f to Tokens.Background,
                        NavHeight / ContentTop to Tokens.Background,
                        1f to Color.Transparent,
                    ),
                ),
        )
    }
}

@Composable
private fun Skeleton() {
    Column(
        Modifier.fillMaxSize().padding(horizontal = Tokens.SafeH, vertical = Tokens.SafeV),
        verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.Bottom),
    ) {
        SkeletonBlock(Modifier.size(520.dp, 80.dp))
        SkeletonBlock(Modifier.size(760.dp, 72.dp))
        Text("Loading…", color = Tokens.TextSecondary, fontSize = 24.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            repeat(8) { SkeletonBlock(Modifier.size(Tokens.CardW, Tokens.CardH)) }
        }
    }
}

@Composable
private fun Failure(
    message: String,
    retryFocus: FocusRequester,
    onUp: () -> Unit,
    onRetry: () -> Unit,
) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = Tokens.SafeH),
        verticalArrangement = Arrangement.spacedBy(40.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(message, color = Tokens.Text, fontSize = 30.sp, textAlign = TextAlign.Center)
        PillButton(
            "Retry",
            Modifier
                .focusRequester(retryFocus)
                .onDpad { key ->
                    // Nothing else is on the page to move to.
                    if (key == Key.DirectionUp) onUp()
                    key == Key.DirectionUp || key == Key.DirectionDown ||
                        key == Key.DirectionLeft || key == Key.DirectionRight
                },
            onClick = onRetry,
        )
    }
}
