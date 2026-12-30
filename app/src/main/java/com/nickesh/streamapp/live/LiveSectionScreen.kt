package com.nickesh.streamapp.live

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nickesh.streamapp.data.Channel

/** All of one kind of content, as a grid that fills as focus works down it. */
@Composable
fun LiveSectionScreen(
    type: String,
    vm: LiveGridViewModel,
    onPlay: (Channel) -> Unit,
    onBack: () -> Unit,
    previewUrl: ((Channel) -> String)? = null,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val focus = remember { PageFocus() }
    val hasChannels = state.channels.isNotEmpty()
    LivePage(
        type,
        focus,
        ready = hasChannels,
        failed = state.failed && !hasChannels,
        onBack = onBack,
    ) {
        when {
            hasChannels -> ChannelGrid(
                state.channels,
                focus,
                onPlay,
                loading = state.loading,
                failed = state.failed,
                onNearEnd = vm::loadMore,
                onRetry = vm::retry,
                previewUrl = previewUrl,
            )
            state.failed -> PageFailure(type, focus, vm::retry)
            state.atEnd -> PageMessage("No channels in $type yet.")
            else -> PageLoading()
        }
    }
}
