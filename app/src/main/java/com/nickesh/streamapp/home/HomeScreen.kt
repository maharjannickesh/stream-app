package com.nickesh.streamapp.home

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nickesh.streamapp.data.HomeContent
import com.nickesh.streamapp.data.HomeLoad
import com.nickesh.streamapp.data.PlayableTitle
import com.nickesh.streamapp.data.ResumeItem
import com.nickesh.streamapp.data.TitleSummary
import com.nickesh.streamapp.ui.LocalCardMenu
import com.nickesh.streamapp.ui.LocalWatchlist
import com.nickesh.streamapp.ui.LoadingIndicator
import com.nickesh.streamapp.ui.PillButton
import com.nickesh.streamapp.ui.onDpad
import com.nickesh.streamapp.ui.theme.Tokens
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.SharedFlow

// At rest the posters end at 1013 (1023 focused), inside the bottom safe area, and the row's
// label starts well under the slideshow's buttons.
private val RowTop = 710.dp
// With the panel open the row sits just under the pinned nav, and the panel under the row.
private val RowTopOpen = NavHeight + 12.dp
private val PanelTop = 476.dp
// Fixed, so Most Popular does not move when the cards have no second line.
private val ContinueHeight = 296.dp
// Heading, a poster and room for its glow.
private val WatchlistHeight = 328.dp
private val ScreenHeight = 1080.dp

@Composable
fun HomeScreen(
    vm: HomeViewModel,
    onOpenTitle: (PlayableTitle) -> Unit,
    onPlay: (PlayableTitle) -> Unit,
    onResume: (ResumeItem) -> Unit,
    onRemoveContinue: (String) -> Unit,
    onOpenSaved: (TitleSummary) -> Unit,
    active: MenuItem,
    onSelect: (MenuItem) -> Unit,
    refreshed: SharedFlow<Unit>,
    libraryGeneration: () -> Int,
) {
    val load by vm.load.collectAsStateWithLifecycle()
    val content = (load as? HomeLoad.Ready)?.content
    val resumeItems by vm.resumeItems.collectAsStateWithLifecycle()
    val menuFocus = remember { FocusRequester() }
    val playFocus = remember { FocusRequester() }
    val thumbFocus = remember { FocusRequester() }
    val continueFocus = remember { FocusRequester() }
    val watchlistFocus = remember { FocusRequester() }
    val hasWatchlist = LocalWatchlist.current.saved.isNotEmpty()
    val retryFocus = remember { FocusRequester() }
    var navFocused by remember { mutableStateOf(false) }
    // A key was pressed on the nav while there was no content, so the focus there is the user's own.
    var navUsed by remember { mutableStateOf(false) }
    val userOnNav = { navUsed && navFocused }

    // Also on arrival: a run that ended while this screen was away had nobody to tell.
    LaunchedEffect(vm) {
        vm.refreshLibrary(libraryGeneration())
        refreshed.collect { vm.refreshLibrary(libraryGeneration()) }
    }

    // The loader has nothing to focus, so the nav takes it.
    if (load == HomeLoad.Loading) {
        LaunchedEffect(Unit) {
            withFrameNanos {}
            menuFocus.requestFocus()
        }
    }

    Box(Modifier.fillMaxSize().background(Tokens.Background)) {
        when (val current = load) {
            HomeLoad.Loading ->
                LoadingIndicator(Modifier.fillMaxSize(), reduceMotion = vm.motionReduced)
            is HomeLoad.Failed -> Failure(
                current.message,
                retryFocus,
                userOnNav,
                onUp = { menuFocus.requestFocus() },
                onRetry = {
                    navUsed = false
                    vm.retry()
                },
            )
            is HomeLoad.Ready -> Home(
                vm, current.content, resumeItems, onOpenTitle, onPlay, onResume,
                onRemoveContinue, onOpenSaved,
                menuFocus, playFocus, continueFocus, watchlistFocus, thumbFocus, userOnNav,
            )
        }
        // One nav for every state, so whatever it has focused stays put when the content arrives.
        // Outside the slideshow's layer, so it also stays put while the preview panel is open.
        TopMenu(
            active = active,
            menuFocus = menuFocus,
            onSelect = onSelect,
            onFocused = {
                if (content != null) {
                    vm.send(HomeEvent.Focus(Zone.MENU, nowMs = SystemClock.elapsedRealtime()))
                }
            },
            onDown = {
                when {
                    content == null -> if (load is HomeLoad.Failed) retryFocus.requestFocus()
                    content.slides.isNotEmpty() -> playFocus.requestFocus()
                    resumeItems.isNotEmpty() -> continueFocus.requestFocus()
                    hasWatchlist -> watchlistFocus.requestFocus()
                    content.popular.isNotEmpty() -> thumbFocus.requestFocus()
                }
            },
            modifier = Modifier
                .onFocusChanged { navFocused = it.hasFocus }
                .onPreviewKeyEvent {
                    if (content == null && it.type == KeyEventType.KeyDown) navUsed = true
                    false
                },
        )
    }
}

@Composable
private fun Home(
    vm: HomeViewModel,
    content: HomeContent,
    resumeItems: List<ResumeItem>,
    onOpenTitle: (PlayableTitle) -> Unit,
    onPlay: (PlayableTitle) -> Unit,
    onResume: (ResumeItem) -> Unit,
    onRemoveContinue: (String) -> Unit,
    onOpenSaved: (TitleSummary) -> Unit,
    menuFocus: FocusRequester,
    playFocus: FocusRequester,
    continueFocus: FocusRequester,
    watchlistFocus: FocusRequester,
    thumbFocus: FocusRequester,
    userOnNav: () -> Boolean,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val details by vm.details.collectAsStateWithLifecycle()
    val hasSlides = content.slides.isNotEmpty()
    val hasRow = content.popular.isNotEmpty()
    val hasContinue = resumeItems.isNotEmpty()
    val hasWatchlist = LocalWatchlist.current.saved.isNotEmpty()

    // No preview may open behind a card's menu.
    if (LocalCardMenu.current.isShowing) {
        DisposableEffect(vm) {
            vm.send(HomeEvent.MenuOpen(true))
            onDispose { vm.send(HomeEvent.MenuOpen(false)) }
        }
    }

    fun focused(zone: Zone, thumb: Int = 0) =
        vm.send(HomeEvent.Focus(zone, thumb, SystemClock.elapsedRealtime()))

    // False again after leaving the screen, so coming back restores focus.
    var focusPlaced by remember { mutableStateOf(false) }

    // Puts focus where the state says it was, on first show and on coming back. When the titles are
    // swapped underneath, focus is only moved if what held it has gone; the rows look after their own.
    LaunchedEffect(content, hasContinue, hasWatchlist) {
        val saved = vm.state.value
        val stillThere = when (saved.zone) {
            Zone.MENU -> true
            Zone.SLIDESHOW -> hasSlides
            Zone.CONTINUE -> hasContinue
            Zone.WATCHLIST -> hasWatchlist
            Zone.ROW -> hasRow
        }
        if (focusPlaced && stillThere) return@LaunchedEffect
        // The user got to the nav while this was loading: leave them there.
        if (!focusPlaced && userOnNav()) {
            focused(Zone.MENU)
            focusPlaced = true
            return@LaunchedEffect
        }
        val target = when {
            saved.zone == Zone.ROW && hasRow -> thumbFocus
            saved.zone == Zone.CONTINUE && hasContinue -> continueFocus
            saved.zone == Zone.WATCHLIST && hasWatchlist -> watchlistFocus
            saved.zone == Zone.SLIDESHOW && hasSlides -> playFocus
            // The last card of Continue Watching has just been finished or removed.
            saved.zone == Zone.CONTINUE && hasWatchlist -> watchlistFocus
            saved.zone == Zone.CONTINUE && hasSlides -> playFocus
            saved.zone == Zone.CONTINUE && hasRow -> thumbFocus
            // The last title of My Watchlist has just been removed.
            saved.zone == Zone.WATCHLIST && hasContinue -> continueFocus
            saved.zone == Zone.WATCHLIST && hasSlides -> playFocus
            saved.zone == Zone.WATCHLIST && hasRow -> thumbFocus
            else -> menuFocus
        }
        withFrameNanos {}
        target.requestFocus()
        focusPlaced = true
    }

    BackHandler(enabled = state.panelOpen) { vm.send(HomeEvent.ClosePanel) }

    // 0 is the slideshow home, 1 the open preview panel.
    val open = animateFloatAsState(
        targetValue = if (state.panelOpen) 1f else 0f,
        animationSpec = if (state.reduceMotion) snap() else tween(Tokens.PanelMs),
        label = "panel",
    )
    val panelShown by remember { derivedStateOf { open.value > 0f } }
    // The page scrolls up a rail at a time, to bring the focused one to where the first rests.
    // These run whether or not the rail is there, so that one appearing above the focus, as when
    // a poster is added to the watchlist, does not move what has it.
    val pastContinue = animateFloatAsState(
        targetValue = if (state.zone == Zone.WATCHLIST || state.zone == Zone.ROW) 1f else 0f,
        animationSpec = if (state.reduceMotion) snap() else tween(Tokens.PanelMs),
        label = "pastContinue",
    )
    val pastWatchlist = animateFloatAsState(
        targetValue = if (state.zone == Zone.ROW) 1f else 0f,
        animationSpec = if (state.reduceMotion) snap() else tween(Tokens.PanelMs),
        label = "pastWatchlist",
    )
    val continueRoom = if (hasContinue) ContinueHeight else 0.dp
    val watchlistRoom = if (hasWatchlist) WatchlistHeight else 0.dp
    fun scrolled() = continueRoom * pastContinue.value + watchlistRoom * pastWatchlist.value
    // With both rails above it, Most Popular leaves no room for Continue Watching under the nav:
    // it fades, and the slideshow stays behind to fill the space over the watchlist.
    fun continueGone() = if (hasWatchlist && hasContinue) pastWatchlist.value else 0f
    // What is above Most Popular leaves by the top as the panel opens.
    fun Modifier.aboveRow(top: Dp, shift: () -> Dp = ::scrolled, fade: () -> Float = { 0f }) = this
        .offset {
            val y = top.toPx() - shift().toPx() - SlideshowHeight.toPx() * open.value
            IntOffset(0, y.roundToInt())
        }
        .graphicsLayer { alpha = (1f - open.value) * (1f - fade()) }

    val slideshowShift = {
        continueRoom * pastContinue.value * (1f - continueGone()) + watchlistRoom * pastWatchlist.value
    }
    Box(Modifier.fillMaxSize().aboveRow(0.dp, slideshowShift)) {
        Slideshow(
            slides = content.slides,
            index = state.slide,
            details = details,
            reduceMotion = state.reduceMotion,
            playFocus = playFocus,
            onPlay = onPlay,
            onMore = onOpenTitle,
            onStep = { vm.send(HomeEvent.SlideStep(it, SystemClock.elapsedRealtime())) },
            onFocused = { focused(Zone.SLIDESHOW) },
            onUp = { menuFocus.requestFocus() },
            onDown = {
                when {
                    hasContinue -> continueFocus.requestFocus()
                    hasWatchlist -> watchlistFocus.requestFocus()
                    hasRow -> thumbFocus.requestFocus()
                }
            },
        )
    }

    // An empty row would still draw its heading.
    if (hasContinue) {
        ContinueRow(
            items = resumeItems,
            active = state.zone == Zone.CONTINUE,
            rowFocus = continueFocus,
            onResume = onResume,
            onFocused = { focused(Zone.CONTINUE) },
            onUp = { if (hasSlides) playFocus.requestFocus() else menuFocus.requestFocus() },
            onDown = {
                when {
                    hasWatchlist -> watchlistFocus.requestFocus()
                    hasRow -> thumbFocus.requestFocus()
                }
            },
            onRemove = onRemoveContinue,
            modifier = Modifier.aboveRow(RowTop, fade = ::continueGone).height(ContinueHeight),
        )
    }

    if (hasWatchlist) {
        WatchlistRow(
            active = state.zone == Zone.WATCHLIST,
            rowFocus = watchlistFocus,
            onOpen = onOpenSaved,
            onFocused = { focused(Zone.WATCHLIST) },
            onUp = {
                when {
                    hasContinue -> continueFocus.requestFocus()
                    hasSlides -> playFocus.requestFocus()
                    else -> menuFocus.requestFocus()
                }
            },
            onDown = { if (hasRow) thumbFocus.requestFocus() },
            modifier = Modifier.aboveRow(RowTop + continueRoom).height(WatchlistHeight),
        )
    }

    val previewed = content.popular.getOrNull(state.thumb)
    if (panelShown && previewed != null) {
        PreviewPanel(
            title = previewed,
            details = details[previewed.key],
            modifier = Modifier
                .offset {
                    IntOffset(0, lerp(ScreenHeight, PanelTop, open.value).roundToPx())
                }
                .graphicsLayer { alpha = open.value }
                .fillMaxWidth()
                .height(ScreenHeight - PanelTop),
        )
    }

    if (hasRow) {
        PopularRow(
            titles = content.popular,
            state = state,
            thumbFocus = thumbFocus,
            onFocused = { focused(Zone.ROW, it) },
            onOpen = onOpenTitle,
            onUp = {
                when {
                    state.panelOpen -> vm.send(HomeEvent.ClosePanel)
                    hasWatchlist -> watchlistFocus.requestFocus()
                    hasContinue -> continueFocus.requestFocus()
                    hasSlides -> playFocus.requestFocus()
                    else -> menuFocus.requestFocus()
                }
            },
            modifier = Modifier.offset {
                val below = continueRoom + watchlistRoom - scrolled()
                IntOffset(0, lerp(RowTop + below, RowTopOpen, open.value).roundToPx())
            },
        )
    }
}

@Composable
private fun Failure(
    message: String,
    retryFocus: FocusRequester,
    userOnNav: () -> Boolean,
    onUp: () -> Unit,
    onRetry: () -> Unit,
) {
    LaunchedEffect(Unit) {
        withFrameNanos {}
        if (!userOnNav()) retryFocus.requestFocus()
    }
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
                .onDpad { key -> (key == Key.DirectionUp).also { if (it) onUp() } },
            onClick = onRetry,
        )
    }
}
