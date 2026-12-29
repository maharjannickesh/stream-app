package com.nickesh.streamapp.services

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

// Where a focused rail lands, below the nav. Clear of the Search chip that hangs under the active
// nav pill, which ends at 189. The hero is not inset: it runs full-bleed behind the nav.
private val ContentTop = 196.dp

/** Where focus is, when it is not on a row of the list. */
private const val ON_NAV = -1

@OptIn(ExperimentalFoundationApi::class)
private val NoAutoScroll = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = 0f
}

/** The Movies or Series page: a slideshow of that kind over one rail per genre. */
@Composable
fun CategoryScreen(
    vm: CategoryViewModel,
    active: MenuItem,
    menuFocus: FocusRequester,
    onSelect: (MenuItem) -> Unit,
    onSearch: () -> Unit,
    onOpenTitle: (PlayableTitle) -> Unit,
    onPlay: (PlayableTitle) -> Unit,
    onSeeAll: (genreId: Int, name: String) -> Unit,
) {
    val load by vm.state.collectAsStateWithLifecycle()
    // Saved, so coming back from a title restores focus.
    var row by rememberSaveable { mutableIntStateOf(ON_NAV) }
    val retryFocus = remember { FocusRequester() }
    // Set by the content, which alone knows how to scroll to its first row.
    val enterContent = remember { arrayOf<() -> Unit>({}) }

    Box(Modifier.fillMaxSize().background(Tokens.Background)) {
        when (val current = load) {
            CategoryLoad.Loading -> {
                // The skeleton has nothing to focus, so the nav takes it.
                LaunchedEffect(Unit) {
                    withFrameNanos {}
                    menuFocus.requestFocus()
                }
                Box(Modifier.fillMaxSize().padding(top = ContentTop)) { Skeleton() }
            }
            is CategoryLoad.Failed -> {
                LaunchedEffect(Unit) {
                    row = ON_NAV
                    withFrameNanos {}
                    menuFocus.requestFocus()
                }
                SideEffect { enterContent[0] = { retryFocus.requestFocus() } }
                Box(Modifier.fillMaxSize().padding(top = ContentTop)) {
                    Failure(current.message, retryFocus, onUp = { menuFocus.requestFocus() }, vm::retry)
                }
            }
            is CategoryLoad.Ready -> Content(
                vm,
                current.home,
                savedRow = row,
                onRow = { row = it },
                onEnter = { enterContent[0] = it },
                menuFocus = menuFocus,
                onOpenTitle = onOpenTitle,
                onPlay = onPlay,
                onSeeAll = onSeeAll,
            )
        }
        // One nav for every state, so whatever it has focused stays put when the content arrives.
        TopMenu(
            active = active,
            menuFocus = menuFocus,
            onSelect = onSelect,
            onFocused = { row = ON_NAV },
            onDown = { if (load != CategoryLoad.Loading) enterContent[0]() },
            onSearch = onSearch,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Content(
    vm: CategoryViewModel,
    home: CategoryHome,
    savedRow: Int,
    onRow: (Int) -> Unit,
    onEnter: (() -> Unit) -> Unit,
    menuFocus: FocusRequester,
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
    val listState = rememberLazyListState()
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
        // A move still under way would take focus back off the nav.
        move?.cancel()
        menuFocus.requestFocus()
    }

    fun down(from: Int) {
        if (from < rows - 1) goTo(from + 1)
    }

    SideEffect { onEnter { goTo(0) } }
    LaunchedEffect(home) {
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
