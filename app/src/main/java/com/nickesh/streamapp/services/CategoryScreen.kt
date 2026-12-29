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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.SharedFlow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nickesh.streamapp.data.CategoryHome
import com.nickesh.streamapp.data.PlayableTitle
import com.nickesh.streamapp.home.MenuItem
import com.nickesh.streamapp.home.NavHeight
import com.nickesh.streamapp.home.Slideshow
import com.nickesh.streamapp.home.TopMenu
import com.nickesh.streamapp.ui.LoadingIndicator
import com.nickesh.streamapp.ui.PillButton
import com.nickesh.streamapp.ui.onDpad
import com.nickesh.streamapp.ui.theme.Tokens
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

// Where a focused rail lands, below the nav. Clear of the search affordance that hangs under the
// active nav pill. The hero is not inset: it runs full-bleed behind the nav.
private val ContentTop = 196.dp

// The search affordance hangs in the gap between the nav pills and the content.
private val SearchBarTop = 130.dp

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
    refreshed: SharedFlow<Unit>,
    libraryGeneration: () -> Int,
) {
    val load by vm.state.collectAsStateWithLifecycle()
    val searchState by searchVm.state.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    var toast by remember { mutableStateOf<RefreshToast?>(null) }
    // Set once a key is pressed here, after which content arriving must not move focus.
    val userMoved = remember { booleanArrayOf(false) }
    // The row focus was on, as its key. Saved, so coming back from a title restores focus.
    var row by rememberSaveable { mutableIntStateOf(ON_NAV) }
    var searchActive by rememberSaveable { mutableStateOf(false) }
    // Which side of the search mode focus was on, so returning from a title lands back there.
    var inGrid by rememberSaveable { mutableStateOf(false) }
    // True from the moment search is collapsed until focus settles back on the browse view, so the
    // re-added browse layer does not grab focus off the magnifier (snap() reaches 0 at once).
    var returningFromSearch by remember { mutableStateOf(false) }
    val retryFocus = remember { FocusRequester() }
    val searchFocus = remember { FocusRequester() }
    val refreshFocus = remember { FocusRequester() }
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

    LaunchedEffect(vm) {
        // A newer outcome takes the toast over and gets its full time.
        vm.refreshResult.collectLatest {
            toast = refreshToast(it)
            delay(REFRESH_TOAST_MS)
            toast = null
        }
    }

    // Also on arrival: a run that ended while this screen was away had nobody to tell.
    LaunchedEffect(vm) {
        vm.refreshLibrary(libraryGeneration())
        refreshed.collect { vm.refreshLibrary(libraryGeneration()) }
    }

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
            .onGloballyPositioned { rootWidthPx = it.size.width }
            // Only watches; every key goes on to where it was headed.
            .onPreviewKeyEvent {
                if (it.type == KeyEventType.KeyDown) userMoved[0] = true
                false
            },
    ) {
        // The browse view, dimmed out while searching. Its focus is not grabbed then.
        if (showBrowse) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - searchProgress }) {
                when (val current = load) {
                    CategoryLoad.Loading -> {
                        // The loader has nothing to focus, so the nav takes it.
                        LaunchedEffect(Unit) {
                            if (browseFocusSuppressed) return@LaunchedEffect
                            withFrameNanos {}
                            menuFocus.requestFocus()
                        }
                        LoadingIndicator(Modifier.fillMaxSize(), reduceMotion = vm.motionReduced)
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
                        userMoved = { userMoved[0] },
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

        // The magnifier that grows into the bar, with refresh beside it, hung under the active pill in
        // all load states. Collapsed the pair sits under the pill; as search expands into the bar it
        // slides back to the screen centre, so the shift rides the same crossfade as the width.
        SearchCluster(
            searchActive = searchActive,
            searchProgress = searchProgress,
            modifier = Modifier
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
            refresh = { modifier ->
                RefreshButton(
                    size = CollapsedSize,
                    refreshing = refreshing,
                    reduceMotion = vm.motionReduced,
                    focusRequester = refreshFocus,
                    onDpad = { key ->
                        when (key) {
                            Key.DirectionUp -> true.also { menuFocus.requestFocus() }
                            Key.DirectionDown ->
                                true.also { if (load != CategoryLoad.Loading) enterContent[0]() }
                            Key.DirectionLeft -> true.also { searchFocus.requestFocus() }
                            Key.DirectionRight -> true
                            else -> false
                        }
                    },
                    onClick = vm::refresh,
                    modifier = modifier,
                )
            },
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
                onMagnifierRight = { refreshFocus.requestFocus() },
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

        toast?.let {
            RefreshToastView(it, Modifier.align(Alignment.BottomCenter).padding(bottom = Tokens.SafeV))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Content(
    vm: CategoryViewModel,
    home: CategoryHome,
    savedRow: Int,
    suppressFocus: Boolean,
    userMoved: () -> Boolean,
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
    // Rows go by key, not place: a rail arriving above another must not take over its focus.
    val keys = browseRowKeys(home)
    val latestKeys by rememberUpdatedState(keys)
    val requesters = remember { mutableMapOf<Int, FocusRequester>() }
    fun requester(key: Int) = requesters.getOrPut(key) { FocusRequester() }
    val scope = rememberCoroutineScope()
    var move by remember { mutableStateOf<Job?>(null) }
    var target by remember { mutableIntStateOf(ON_NAV) }
    val railInset = with(LocalDensity.current) { ContentTop.roundToPx() }

    suspend fun scrollTo(key: Int, animate: Boolean) {
        val index = rowIndex(key, latestKeys)
        // A negative offset leaves the nav's height clear above a rail; the hero goes right to the top.
        // Without a hero the content padding does that, as a list cannot scroll above its first item.
        val offset = if (latestKeys.firstOrNull() != HERO_ROW || index == 0) 0 else -railInset
        if (animate) {
            listState.animateScrollToItem(index, offset)
        } else {
            listState.scrollToItem(index, offset)
        }
    }

    // Brings a row into place and only then focuses it, as it may not have been composed.
    fun goTo(saved: Int) {
        val key = latestKeys.getOrNull(rowIndex(saved, latestKeys)) ?: return
        // A held key asks again before the move is done; restarting it would never finish.
        if (move?.isActive == true && target == key) return
        target = key
        move?.cancel()
        move = scope.launch {
            scrollTo(key, animate = !vm.motionReduced)
            withFrameNanos {}
            requester(key).requestFocus()
        }
    }

    fun up(from: Int) {
        val index = latestKeys.indexOf(from)
        if (index > 0) return goTo(latestKeys[index - 1])
        // A move still under way would take focus back off the affordance.
        move?.cancel()
        onLeaveTop()
    }

    fun down(from: Int) {
        latestKeys.getOrNull(latestKeys.indexOf(from) + 1)?.let(::goTo)
    }

    SideEffect { onEnter { goTo(latestKeys.firstOrNull() ?: ON_NAV) } }

    // Focus is placed once, as the content first shows: not on a refresh or an arriving rail.
    LaunchedEffect(Unit) {
        // Search owns focus while it is open (and during the collapse crossfade, when the browse
        // view re-enters composition); do not pull it off the search bar / magnifier.
        if (suppressFocus) return@LaunchedEffect
        val saved = savedRow
        withFrameNanos {}
        // Whoever has pressed a key while the page loaded stays where they went.
        if (userMoved()) return@LaunchedEffect
        if (saved == ON_NAV) menuFocus.requestFocus() else goTo(saved)
    }

    val rowsFocused = remember { booleanArrayOf(false) }
    // Read as the new content composes, before a removed poster can take focus with it.
    val hadFocus = remember(home) { rowsFocused[0] }
    val previousKeys = remember { arrayOf(keys) }
    LaunchedEffect(home) {
        val was = previousKeys[0].indexOf(savedRow)
        previousKeys[0] = keys
        if (suppressFocus || !hadFocus) return@LaunchedEffect
        withFrameNanos {}
        // A move under way places both the scroll and focus itself.
        if (move?.isActive == true) return@LaunchedEffect
        val moved = was >= 0 && was != keys.indexOf(savedRow)
        when (swapFocus(hadFocus, rowsFocused[0], moved)) {
            SwapFocus.REFOCUS -> goTo(savedRow)
            SwapFocus.SCROLL -> scrollTo(savedRow, animate = false)
            SwapFocus.KEEP -> Unit
        }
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

    Box(Modifier.fillMaxSize().onFocusChanged { rowsFocused[0] = it.hasFocus }) {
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
                            playFocus = requester(HERO_ROW),
                            onPlay = onPlay,
                            onMore = onOpenTitle,
                            onStep = vm::stepHero,
                            onFocused = { onRow(HERO_ROW) },
                            onUp = { up(HERO_ROW) },
                            onDown = { down(HERO_ROW) },
                        )
                    }
                }
                items(home.rails, key = { it.id }) { rail ->
                    PosterRail(
                        rail,
                        onOpen = onOpenTitle,
                        onSeeAll = { onSeeAll(rail.id, rail.name) },
                        entryFocus = requester(rail.id),
                        onFocused = { onRow(rail.id) },
                        onUp = { up(rail.id) },
                        onDown = { down(rail.id) },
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
