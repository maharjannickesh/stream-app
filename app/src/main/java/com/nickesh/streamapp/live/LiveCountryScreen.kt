package com.nickesh.streamapp.live

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nickesh.streamapp.data.Channel
import com.nickesh.streamapp.data.RegionNames
import com.nickesh.streamapp.ui.theme.Tokens
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * One country's channels: a rail per category, or one grid when [load] gives a single group, as it
 * does for a small country.
 */
@Composable
fun LiveCountryScreen(
    region: String,
    invalidations: Int,
    load: suspend () -> List<Pair<String, List<Channel>>>,
    onPlay: (Channel) -> Unit,
    onBack: () -> Unit,
    previewUrl: ((Channel) -> String)? = null,
) {
    val vm: LiveLoadViewModel<List<Pair<String, List<Channel>>>> =
        viewModel(key = freshKey("live-load-country-$region", invalidations)) { LiveLoadViewModel(load) }
    val state by vm.state.collectAsStateWithLifecycle()
    val focus = remember { PageFocus() }
    val name = RegionNames.of(region)
    val groups = (state as? Loaded.Ready)?.value
    LivePage(
        name,
        focus,
        ready = !groups.isNullOrEmpty(),
        failed = state == Loaded.Failed,
        onBack = onBack,
    ) {
        when {
            groups == null ->
                if (state == Loaded.Failed) PageFailure(name, focus, vm::retry) else PageLoading()
            groups.isEmpty() -> PageMessage("No channels in $name yet.")
            groups.size == 1 -> ChannelGrid(
                groups.single().second,
                focus,
                onPlay,
                previewUrl = previewUrl,
            )
            else -> CategoryRails(groups, focus, onPlay, previewUrl)
        }
    }
}

/** Every channel of every category, a rail each. The list scrolls a rail at a time. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CategoryRails(
    groups: List<Pair<String, List<Channel>>>,
    focus: PageFocus,
    onPlay: (Channel) -> Unit,
    previewUrl: ((Channel) -> String)?,
) {
    var row by rememberSaveable { mutableIntStateOf(0) }
    val listState = rememberLazyListState()
    val rails = remember(groups.size) { List(groups.size) { FocusRequester() } }
    val scope = rememberCoroutineScope()
    var move by remember { mutableStateOf<Job?>(null) }
    var target by remember { mutableIntStateOf(0) }

    // Brings a rail to the top and only then focuses it, as it may not have been composed.
    fun goTo(wanted: Int) {
        // A held key asks again before the move is done; restarting it would never finish.
        if (move?.isActive == true && target == wanted) return
        target = wanted
        move?.cancel()
        move = scope.launch {
            listState.scrollToItem(wanted)
            withFrameNanos {}
            rails[wanted].requestFocus()
        }
    }

    SideEffect { focus.enter = { goTo(row.coerceIn(0, groups.lastIndex)) } }

    CompositionLocalProvider(LocalBringIntoViewSpec provides NoAutoScroll) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 16.dp, bottom = Tokens.SafeV),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            itemsIndexed(groups, key = { _, group -> group.first }) { i, (category, channels) ->
                ChannelRail(
                    category,
                    channels,
                    onFocusChannel = {},
                    onClickChannel = onPlay,
                    entryFocus = rails[i],
                    onFocused = { row = i },
                    onUp = {
                        if (i > 0) {
                            goTo(i - 1)
                        } else {
                            // A move still under way would take focus back off the pill.
                            move?.cancel()
                            focus.back.requestFocus()
                        }
                    },
                    onDown = { if (i < groups.lastIndex) goTo(i + 1) },
                    // There is no "See all" here, so the rail holds the whole category.
                    limit = channels.size,
                    previewUrl = previewUrl,
                )
            }
        }
    }
}
