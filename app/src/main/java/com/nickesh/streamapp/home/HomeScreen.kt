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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nickesh.streamapp.data.HomeContent
import com.nickesh.streamapp.data.HomeLoad
import com.nickesh.streamapp.data.PlayableTitle
import com.nickesh.streamapp.ui.SkeletonBlock
import com.nickesh.streamapp.ui.theme.Tokens
import com.nickesh.streamapp.ui.tvFocusable
import kotlin.math.roundToInt

// At rest the row's label and cards end at 1017, inside the bottom safe area even when scaled.
private val RowTop = 800.dp
// With the panel open the row sits just under the pinned menu, and the panel under the row.
private val RowTopOpen = MenuBarHeight + 12.dp
private val PanelTop = 392.dp
private val ScreenHeight = 1080.dp

@Composable
fun HomeScreen(
    vm: HomeViewModel,
    onOpenTitle: (PlayableTitle) -> Unit,
    onPlay: (PlayableTitle) -> Unit,
    onMenu: (MenuItem) -> Unit,
) {
    val load by vm.load.collectAsStateWithLifecycle()
    Box(Modifier.fillMaxSize().background(Tokens.Background)) {
        when (val current = load) {
            HomeLoad.Loading -> Skeleton()
            is HomeLoad.Failed -> Failure(current.message, vm::retry)
            is HomeLoad.Ready -> Home(vm, current.content, onOpenTitle, onPlay, onMenu)
        }
    }
}

@Composable
private fun Home(
    vm: HomeViewModel,
    content: HomeContent,
    onOpenTitle: (PlayableTitle) -> Unit,
    onPlay: (PlayableTitle) -> Unit,
    onMenu: (MenuItem) -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val details by vm.details.collectAsStateWithLifecycle()
    val menuFocus = remember { FocusRequester() }
    val playFocus = remember { FocusRequester() }
    val thumbFocus = remember { FocusRequester() }
    val hasSlides = content.slides.isNotEmpty()
    val hasRow = content.popular.isNotEmpty()

    fun focused(zone: Zone, thumb: Int = 0) =
        vm.send(HomeEvent.Focus(zone, thumb, SystemClock.elapsedRealtime()))

    // False again after leaving the screen, so coming back restores focus.
    var focusPlaced by remember { mutableStateOf(false) }

    // Puts focus where the state says it was, on first show and on coming back. When the titles are
    // swapped underneath, focus is only moved if what held it has gone; PopularRow looks after its own.
    LaunchedEffect(content) {
        val saved = vm.state.value
        val stillThere = when (saved.zone) {
            Zone.MENU -> true
            Zone.SLIDESHOW -> hasSlides
            Zone.ROW -> hasRow
        }
        if (focusPlaced && stillThere) return@LaunchedEffect
        val target = when {
            saved.zone == Zone.ROW && hasRow -> thumbFocus
            saved.zone == Zone.SLIDESHOW && hasSlides -> playFocus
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

    Box(
        Modifier
            .fillMaxSize()
            .offset { IntOffset(0, -(SlideshowHeight.toPx() * open.value).roundToInt()) }
            .graphicsLayer { alpha = 1f - open.value },
    ) {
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
            onDown = { if (hasRow) thumbFocus.requestFocus() },
        )
    }

    // Outside the slideshow's layer, so the bar stays put while the preview panel is open.
    TopMenu(
        menuFocus = menuFocus,
        onMenu = onMenu,
        onFocused = { focused(Zone.MENU) },
        onDown = {
            if (hasSlides) playFocus.requestFocus() else if (hasRow) thumbFocus.requestFocus()
        },
    )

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
                .height(ScreenHeight - PanelTop - Tokens.SafeV)
                .padding(horizontal = Tokens.SafeH),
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
                    hasSlides -> playFocus.requestFocus()
                    else -> menuFocus.requestFocus()
                }
            },
            modifier = Modifier.offset { IntOffset(0, lerp(RowTop, RowTopOpen, open.value).roundToPx()) },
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
        SkeletonBlock(Modifier.size(320.dp, 32.dp))
        SkeletonBlock(Modifier.size(760.dp, 72.dp))
        SkeletonBlock(Modifier.size(360.dp, 64.dp))
        Text(
            "Loading your library… the first time can take a minute.",
            modifier = Modifier.padding(bottom = 6.dp),
            color = Tokens.TextSecondary,
            fontSize = 24.sp,
        )
        Row(Modifier.width(1728.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            repeat(5) { SkeletonBlock(Modifier.size(Tokens.CardW, Tokens.CardH)) }
        }
    }
}

@Composable
private fun Failure(message: String, onRetry: () -> Unit) {
    val retryFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos {}
        retryFocus.requestFocus()
    }
    Column(
        Modifier.fillMaxSize().padding(horizontal = Tokens.SafeH),
        verticalArrangement = Arrangement.spacedBy(40.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(message, color = Tokens.Text, fontSize = 30.sp, textAlign = TextAlign.Center)
        Box(
            Modifier
                .focusRequester(retryFocus)
                .tvFocusable(RoundedCornerShape(Tokens.ButtonRadius + 8.dp), onRetry)
                .background(Tokens.Surface, RoundedCornerShape(Tokens.ButtonRadius + 8.dp))
                .padding(horizontal = 48.dp, vertical = 18.dp),
        ) {
            Text("Retry", color = Tokens.Text, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        }
    }
}
