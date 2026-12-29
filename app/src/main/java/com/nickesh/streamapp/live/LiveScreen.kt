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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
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
import com.nickesh.streamapp.services.SearchBar
import com.nickesh.streamapp.ui.PillButton
import com.nickesh.streamapp.ui.onDpad
import com.nickesh.streamapp.ui.theme.Tokens
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

// As on the Movies and Series pages: where a focused rail lands, and where the magnifier hangs.
private val ContentTop = 196.dp
private val SearchBarTop = 130.dp

/** Where focus is, when it is not on a row of the list. */
private const val ON_NAV = -1

private const val LOAD_FAILED = "Couldn't load Live TV. Check your connection and try again."

@OptIn(ExperimentalFoundationApi::class)
internal val NoAutoScroll = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = 0f
}

/**
 * The Live TV landing: the focused channel up top, over a rail per kind of content and the countries,
 * with inline channel search.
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
) {
    val load by vm.state.collectAsStateWithLifecycle()
    val searchState by searchVm.state.collectAsStateWithLifecycle()
    // Saved, so coming back from the player restores focus.
    var row by rememberSaveable { mutableIntStateOf(ON_NAV) }
    var searchActive by rememberSaveable { mutableStateOf(false) }
    // Which side of the search mode focus was on, so returning from the player lands back there.
    var inGrid by rememberSaveable { mutableStateOf(false) }
    // True from the moment search is collapsed until focus settles back on the browse view, so the
    // re-added browse layer does not grab focus off the magnifier.
    var returningFromSearch by remember { mutableStateOf(false) }
    val menuFocus = remember { FocusRequester() }
    val searchFocus = remember { FocusRequester() }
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
            .onGloballyPositioned { rootWidthPx = it.size.width },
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
                        CircularProgressIndicator(Modifier.align(Alignment.Center), color = Tokens.Text)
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
                )
            }
        }

        // The magnifier that grows into the bar. Collapsed it sits under the active pill; as it
        // expands it slides back to the screen centre.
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
                // The scope chips are what is straight below the bar.
                onDown = { chipFocus.requestFocus() },
                onMagnifierDown = { enterContent[0]() },
                placeholder = "Search channels",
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
    }
}

/** Row 0 is the hero; then a row per section, then the countries. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Content(
    vm: LiveViewModel,
    home: LiveHome,
    savedRow: Int,
    suppressFocus: Boolean,
    listState: LazyListState,
    menuFocus: FocusRequester,
    onRow: (Int) -> Unit,
    onEnter: (() -> Unit) -> Unit,
    onLeaveTop: () -> Unit,
    onPlay: (Channel) -> Unit,
    onOpenCountries: () -> Unit,
    onOpenCountry: (String) -> Unit,
    onOpenSection: (String) -> Unit,
) {
    val focused by vm.focused.collectAsStateWithLifecycle()
    val nowPlaying by vm.nowPlaying.collectAsStateWithLifecycle()
    val heroBackdrop by vm.heroBackdrop.collectAsStateWithLifecycle()
    val countryRows = if (home.countries.isEmpty()) 0 else 1
    val rows = 1 + home.sections.size + countryRows
    val focus = remember(rows) { List(rows) { FocusRequester() } }
    val scope = rememberCoroutineScope()
    var move by remember { mutableStateOf<Job?>(null) }
    var target by remember { mutableIntStateOf(0) }
    val railInset = with(LocalDensity.current) { ContentTop.roundToPx() }

    // The hero has nothing to focus until a channel has been shown in it.
    fun heroEmpty() = vm.focused.value == null

    // Brings a row into place and only then focuses it, as it may not have been composed.
    fun goTo(wanted: Int) {
        val row = if (wanted == 0 && heroEmpty()) 1 else wanted
        // A held key asks again before the move is done; restarting it would never finish.
        if (move?.isActive == true && target == row) return
        target = row
        move?.cancel()
        // The first rail fits under the hero, so the list stays at the top and the two show together.
        val item = if (row <= 1) 0 else row
        val offset = if (row <= 1) 0 else -railInset
        move = scope.launch {
            if (vm.motionReduced) {
                listState.scrollToItem(item, offset)
            } else {
                listState.animateScrollToItem(item, offset)
            }
            withFrameNanos {}
            focus[row].requestFocus()
        }
    }

    fun up(from: Int) {
        if (from > 1 || (from == 1 && !heroEmpty())) return goTo(from - 1)
        // A move still under way would take focus back off the affordance.
        move?.cancel()
        onLeaveTop()
    }

    fun down(from: Int) {
        if (from < rows - 1) goTo(from + 1)
    }

    SideEffect { onEnter { goTo(0) } }
    LaunchedEffect(home) {
        // Search owns focus while it is open, and during the collapse.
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
                contentPadding = PaddingValues(bottom = Tokens.SafeV),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item(key = "hero") {
                    val channel = focused
                    LiveHero(
                        channel,
                        nowPlaying,
                        heroBackdrop,
                        onWatch = { channel?.let(onPlay) },
                        modifier = Modifier.onFocusChanged { if (it.hasFocus) onRow(0) },
                        watchModifier = Modifier.focusRequester(focus[0]).onDpad { key ->
                            when (key) {
                                Key.DirectionUp -> true.also { up(0) }
                                Key.DirectionDown -> true.also { down(0) }
                                // Nothing is beside it.
                                Key.DirectionLeft, Key.DirectionRight -> true
                                else -> false
                            }
                        },
                    )
                }
                itemsIndexed(home.sections, key = { _, s -> "section-${s.type}" }) { i, section ->
                    val at = 1 + i
                    ChannelRail(
                        section.type,
                        section.channels,
                        onFocusChannel = vm::onFocus,
                        onClickChannel = onPlay,
                        onSeeAll = { onOpenSection(section.type) },
                        entryFocus = focus[at],
                        onFocused = { onRow(at) },
                        onUp = { up(at) },
                        onDown = { down(at) },
                        // Only the focused channel's guide is loaded.
                        nowPlayingFor = { ch -> nowPlaying.takeIf { ch.streamId == focused?.streamId } },
                    )
                }
                if (countryRows > 0) {
                    item(key = "countries") {
                        val at = rows - 1
                        CountryRail(
                            home.countries,
                            onOpen = { onOpenCountry(it.code) },
                            onSeeAll = onOpenCountries,
                            entryFocus = focus[at],
                            onFocused = { onRow(at) },
                            onUp = { up(at) },
                            onDown = { down(at) },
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
