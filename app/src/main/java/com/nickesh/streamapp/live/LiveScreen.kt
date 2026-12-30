package com.nickesh.streamapp.live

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
import androidx.compose.runtime.key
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nickesh.streamapp.data.Channel
import com.nickesh.streamapp.home.MenuItem
import com.nickesh.streamapp.home.NavHeight
import com.nickesh.streamapp.home.TopMenu
import com.nickesh.streamapp.services.CollapsedSize
import com.nickesh.streamapp.services.REFRESH_TOAST_MS
import com.nickesh.streamapp.services.RefreshButton
import com.nickesh.streamapp.services.RefreshToast
import com.nickesh.streamapp.services.RefreshToastView
import com.nickesh.streamapp.services.SearchBar
import com.nickesh.streamapp.services.SearchCluster
import com.nickesh.streamapp.services.SwapFocus
import com.nickesh.streamapp.services.refreshToast
import com.nickesh.streamapp.services.swapFocus
import com.nickesh.streamapp.ui.LoadingIndicator
import com.nickesh.streamapp.ui.PillButton
import com.nickesh.streamapp.ui.onDpad
import com.nickesh.streamapp.ui.theme.Tokens
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

// As on the Movies and Series pages: where a focused rail lands, and where the magnifier hangs.
private val ContentTop = 196.dp
private val SearchBarTop = 130.dp

/** Where focus is, when it is not on a row of the list. */
private const val ON_NAV = ""

// Rows are known by key, not position: the saved rails come and go above the sections.
private const val HERO_ROW = "hero"
private const val FAVORITES_ROW = "favorites"
private const val RECENTS_ROW = "recents"
private const val COUNTRIES_ROW = "countries"

private const val LOAD_FAILED = "Couldn't load Live TV. Check your connection and try again."

@OptIn(ExperimentalFoundationApi::class)
internal val NoAutoScroll = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = 0f
}

/**
 * The Live TV landing: the focused channel up top, over the favorites and recently watched, a rail per
 * kind of content and the countries, with inline channel search.
 */
@Composable
fun LiveScreen(
    vm: LiveViewModel,
    searchVm: LiveSearchViewModel,
    active: MenuItem,
    onSelect: (MenuItem) -> Unit,
    onPlay: (Channel) -> Unit,
    onOpenCountries: () -> Unit,
    onOpenCountry: (String) -> Unit,
    onOpenSection: (String) -> Unit,
    previewUrl: ((Channel) -> String)? = null,
) {
    val load by vm.state.collectAsStateWithLifecycle()
    val searchState by searchVm.state.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    var toast by remember { mutableStateOf<RefreshToast?>(null) }
    // Set once a key is pressed here, after which content arriving must not move focus.
    val userMoved = remember { booleanArrayOf(false) }
    // Saved, so coming back from the player restores focus.
    var row by rememberSaveable { mutableStateOf(ON_NAV) }
    var searchActive by rememberSaveable { mutableStateOf(false) }
    // Which side of the search mode focus was on, so returning from the player lands back there.
    var inGrid by rememberSaveable { mutableStateOf(false) }
    // True from the moment search is collapsed until focus settles back on the browse view, so the
    // re-added browse layer does not grab focus off the magnifier.
    var returningFromSearch by remember { mutableStateOf(false) }
    val menuFocus = remember { FocusRequester() }
    val searchFocus = remember { FocusRequester() }
    val refreshFocus = remember { FocusRequester() }
    val fieldFocus = remember { FocusRequester() }
    val retryFocus = remember { FocusRequester() }
    val chipFocus = remember { FocusRequester() }
    // Set by the browse content and the results grid, each of which alone can scroll itself.
    val enterContent = remember { arrayOf<() -> Unit>({}) }
    val enterResults = remember { arrayOf<() -> Unit>({}) }
    // Hoisted so the browse list keeps its scroll when its layer leaves composition during a search.
    val listState = rememberLazyListState()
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

    fun closeSearch() {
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

    // Back closes search first, before the section's Back (which goes Home).
    BackHandler(enabled = searchActive) { closeSearch() }

    LaunchedEffect(searchVm) {
        searchVm.notices.collect {
            // Closing also drops the field, and with it the words still typed there.
            keyboard?.hide()
            closeSearch()
        }
    }

    // Opening search focuses the field, or the card that was played from.
    LaunchedEffect(searchActive) {
        if (searchActive) {
            withFrameNanos {}
            if (inGrid && searchState.channels.isNotEmpty()) {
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
    // Only the visible layer is composed, so an alpha-0 layer cannot catch a 2-D focus search.
    val showBrowse = searchProgress < 1f
    val showResults = searchProgress > 0f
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
        if (showBrowse) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - searchProgress }) {
                when (val current = load) {
                    LiveLoad.Loading -> {
                        // There is nothing to focus yet, so the nav takes it.
                        LaunchedEffect(Unit) {
                            if (browseFocusSuppressed) return@LaunchedEffect
                            withFrameNanos {}
                            menuFocus.requestFocus()
                        }
                        SideEffect { enterContent[0] = {} }
                        LoadingIndicator(Modifier.fillMaxSize(), reduceMotion = vm.motionReduced)
                    }
                    LiveLoad.Failed -> {
                        LaunchedEffect(Unit) {
                            if (browseFocusSuppressed) return@LaunchedEffect
                            row = ON_NAV
                            withFrameNanos {}
                            menuFocus.requestFocus()
                        }
                        SideEffect {
                            enterContent[0] = {
                                returningFromSearch = false
                                retryFocus.requestFocus()
                            }
                        }
                        Failure(
                            retryFocus,
                            onUp = { searchFocus.requestFocus() },
                            onRetry = vm::retry,
                        )
                    }
                    is LiveLoad.Ready -> Content(
                        vm,
                        current.home,
                        savedRow = row,
                        suppressFocus = browseFocusSuppressed,
                        userMoved = { userMoved[0] },
                        listState = listState,
                        menuFocus = menuFocus,
                        // Focus has reached the browse view, so a later restore is wanted again.
                        onRow = {
                            row = it
                            returningFromSearch = false
                        },
                        onEnter = { enterContent[0] = it },
                        onLeaveTop = { searchFocus.requestFocus() },
                        onPlay = onPlay,
                        onOpenCountries = onOpenCountries,
                        onOpenCountry = onOpenCountry,
                        onOpenSection = onOpenSection,
                        previewUrl = previewUrl,
                    )
                }
            }
        }

        if (showResults) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = searchProgress }) {
                LiveSearchResults(
                    state = searchState,
                    onScope = searchVm::setScope,
                    onPlay = onPlay,
                    onRetry = searchVm::retry,
                    fieldFocus = fieldFocus,
                    chipFocus = chipFocus,
                    onEnter = { enterResults[0] = it },
                    onInGrid = { inGrid = it },
                    previewUrl = previewUrl,
                )
            }
        }

        // The magnifier that grows into the bar, with refresh beside it. Collapsed the pair sits under
        // the active pill; as search expands into the bar it slides back to the screen centre.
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
                                true.also { if (load != LiveLoad.Loading) enterContent[0]() }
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
                // The scope chips are what is straight below the bar.
                onDown = { chipFocus.requestFocus() },
                onMagnifierDown = { enterContent[0]() },
                placeholder = "Search channels",
                onMagnifierRight = { refreshFocus.requestFocus() },
            )
        }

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

/** The hero; then favorites and recents if there are any, a row per section, and the countries. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Content(
    vm: LiveViewModel,
    home: LiveHome,
    savedRow: String,
    suppressFocus: Boolean,
    userMoved: () -> Boolean,
    listState: LazyListState,
    menuFocus: FocusRequester,
    onRow: (String) -> Unit,
    onEnter: (() -> Unit) -> Unit,
    onLeaveTop: () -> Unit,
    onPlay: (Channel) -> Unit,
    onOpenCountries: () -> Unit,
    onOpenCountry: (String) -> Unit,
    onOpenSection: (String) -> Unit,
    previewUrl: ((Channel) -> String)?,
) {
    val focused by vm.focused.collectAsStateWithLifecycle()
    val nowPlaying by vm.nowPlaying.collectAsStateWithLifecycle()
    val heroBackdrop by vm.heroBackdrop.collectAsStateWithLifecycle()
    val heroFavorite by vm.heroFavorite.collectAsStateWithLifecycle()
    val savedFavorites by vm.favorites.collectAsStateWithLifecycle()
    val savedRecents by vm.recents.collectAsStateWithLifecycle()
    val favorites = remember(savedFavorites) { savedFavorites.map { it.toChannel() } }
    val recents = remember(savedRecents) { savedRecents.map { it.toChannel() } }
    val rows = buildList {
        add(HERO_ROW)
        if (favorites.isNotEmpty()) add(FAVORITES_ROW)
        if (recents.isNotEmpty()) add(RECENTS_ROW)
        home.sections.forEach { add(sectionRow(it.type)) }
        if (home.countries.isNotEmpty()) add(COUNTRIES_ROW)
    }
    // Read when a key is pressed, which may be after the rows have changed.
    val currentRows by rememberUpdatedState(rows)
    val requesters = remember { mutableMapOf<String, FocusRequester>() }
    fun focusOf(row: String) = requesters.getOrPut(row) { FocusRequester() }
    val scope = rememberCoroutineScope()
    var move by remember { mutableStateOf<Job?>(null) }
    var target by remember { mutableStateOf(ON_NAV) }
    val railInset = with(LocalDensity.current) { ContentTop.roundToPx() }

    // The hero has nothing to focus until a channel has been shown in it.
    fun heroEmpty() = vm.focused.value == null

    suspend fun scrollTo(row: String, animate: Boolean) {
        val at = currentRows.indexOf(row)
        // The first rail fits under the hero, so the list stays at the top and the two show together.
        val item = if (at <= 1) 0 else at
        val offset = if (at <= 1) 0 else -railInset
        if (animate) {
            listState.animateScrollToItem(item, offset)
        } else {
            listState.scrollToItem(item, offset)
        }
    }

    // Brings a row into place and only then focuses it, as it may not have been composed.
    fun goTo(wanted: String) {
        // A row that has gone since it was saved counts as the top.
        val known = wanted.takeIf { it in currentRows } ?: HERO_ROW
        val row = if (known == HERO_ROW && heroEmpty()) currentRows.getOrElse(1) { HERO_ROW } else known
        // A held key asks again before the move is done; restarting it would never finish.
        if (move?.isActive == true && target == row) return
        target = row
        move?.cancel()
        move = scope.launch {
            scrollTo(row, animate = !vm.motionReduced)
            withFrameNanos {}
            focusOf(row).requestFocus()
        }
    }

    fun up(from: String) {
        val at = currentRows.indexOf(from)
        if (at > 1 || (at == 1 && !heroEmpty())) return goTo(currentRows[at - 1])
        // A move still under way would take focus back off the affordance.
        move?.cancel()
        onLeaveTop()
    }

    fun down(from: String) {
        currentRows.getOrNull(currentRows.indexOf(from) + 1)?.let(::goTo)
    }

    SideEffect { onEnter { goTo(HERO_ROW) } }
    // Focus is placed once, as the content first shows: not on a refresh.
    LaunchedEffect(Unit) {
        // Search owns focus while it is open, and during the collapse.
        if (suppressFocus) return@LaunchedEffect
        val saved = savedRow
        withFrameNanos {}
        // Whoever has pressed a key while the page loaded stays where they went.
        if (userMoved()) return@LaunchedEffect
        if (saved == ON_NAV) menuFocus.requestFocus() else goTo(saved)
    }

    val rowsFocused = remember { booleanArrayOf(false) }
    // Read as the new content composes, before a removed card can take focus with it.
    val hadFocus = remember(home) { rowsFocused[0] }
    // The rows as they were last drawn, which the saved rails may have changed since the last swap.
    val drawnRows = remember { arrayOf(rows) }
    val rowsBefore = remember(home) { drawnRows[0] }
    SideEffect { drawnRows[0] = rows }
    LaunchedEffect(home) {
        val was = rowsBefore.indexOf(savedRow)
        if (suppressFocus || !hadFocus) return@LaunchedEffect
        withFrameNanos {}
        // A move under way places both the scroll and focus itself.
        if (move?.isActive == true) return@LaunchedEffect
        val moved = was >= 0 && was != rows.indexOf(savedRow)
        when (swapFocus(hadFocus, rowsFocused[0], moved)) {
            SwapFocus.REFOCUS -> goTo(savedRow)
            SwapFocus.SCROLL -> scrollTo(savedRow, animate = false)
            SwapFocus.KEEP -> Unit
        }
    }

    // A rail of saved channels: all of them, as there is no See all.
    @Composable
    fun SavedRail(row: String, title: String, channels: List<Channel>) {
        ChannelRail(
            title,
            channels,
            onFocusChannel = vm::onFocus,
            onClickChannel = onPlay,
            entryFocus = focusOf(row),
            onFocused = { onRow(row) },
            onUp = { up(row) },
            onDown = { down(row) },
            limit = channels.size,
            nowPlayingFor = { ch -> nowPlaying.takeIf { ch.streamId == focused?.streamId } },
            previewUrl = previewUrl,
        )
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
                contentPadding = PaddingValues(bottom = Tokens.SafeV),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item(key = HERO_ROW) {
                    val channel = focused
                    LiveHero(
                        channel,
                        nowPlaying,
                        heroBackdrop,
                        onWatch = { channel?.let(onPlay) },
                        favorite = heroFavorite,
                        onToggleFavorite = { channel?.let(vm::onToggleFavorite) },
                        modifier = Modifier.onFocusChanged { if (it.hasFocus) onRow(HERO_ROW) },
                        watchModifier = Modifier.focusRequester(focusOf(HERO_ROW)).onDpad { key ->
                            when (key) {
                                Key.DirectionUp -> true.also { up(HERO_ROW) }
                                Key.DirectionDown -> true.also { down(HERO_ROW) }
                                // Nothing is to its left.
                                Key.DirectionLeft -> true
                                else -> false
                            }
                        },
                        favoriteModifier = Modifier.onDpad { key ->
                            when (key) {
                                Key.DirectionUp -> true.also { up(HERO_ROW) }
                                Key.DirectionDown -> true.also { down(HERO_ROW) }
                                // Nothing is to its right.
                                Key.DirectionRight -> true
                                else -> false
                            }
                        },
                    )
                }
                if (favorites.isNotEmpty()) {
                    item(key = FAVORITES_ROW) { SavedRail(FAVORITES_ROW, "Favorites", favorites) }
                }
                if (recents.isNotEmpty()) {
                    item(key = RECENTS_ROW) {
                        // Starts afresh when something newer is first, so focus lands on what was just
                        // watched and not on whatever has taken its old place.
                        key(recents.first().streamId) {
                            SavedRail(RECENTS_ROW, "Recently watched", recents)
                        }
                    }
                }
                items(home.sections, key = { sectionRow(it.type) }) { section ->
                    val row = sectionRow(section.type)
                    ChannelRail(
                        section.type,
                        section.channels,
                        onFocusChannel = vm::onFocus,
                        onClickChannel = onPlay,
                        onSeeAll = { onOpenSection(section.type) },
                        entryFocus = focusOf(row),
                        onFocused = { onRow(row) },
                        onUp = { up(row) },
                        onDown = { down(row) },
                        // Only the focused channel's guide is loaded.
                        nowPlayingFor = { ch -> nowPlaying.takeIf { ch.streamId == focused?.streamId } },
                        previewUrl = previewUrl,
                    )
                }
                if (home.countries.isNotEmpty()) {
                    item(key = COUNTRIES_ROW) {
                        CountryRail(
                            home.countries,
                            onOpen = { onOpenCountry(it.code) },
                            onSeeAll = onOpenCountries,
                            entryFocus = focusOf(COUNTRIES_ROW),
                            onFocused = { onRow(COUNTRIES_ROW) },
                            onUp = { up(COUNTRIES_ROW) },
                            onDown = { down(COUNTRIES_ROW) },
                        )
                    }
                }
            }
        }
        // Hides the row above behind the nav. Clear by ContentTop, where a focused rail's ring begins.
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

private fun sectionRow(type: String) = "section-$type"

@Composable
private fun Failure(
    retryFocus: FocusRequester,
    onUp: () -> Unit,
    onRetry: () -> Unit,
) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = Tokens.SafeH),
        verticalArrangement = Arrangement.spacedBy(40.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(LOAD_FAILED, color = Tokens.Text, fontSize = 30.sp, textAlign = TextAlign.Center)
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
