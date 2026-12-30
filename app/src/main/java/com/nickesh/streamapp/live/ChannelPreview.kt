package com.nickesh.streamapp.live

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.Log as Media3Log
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.nickesh.streamapp.R

private const val TAG = "ChannelPreview"

/** How long a card holds focus before its channel starts playing in it. */
internal const val PREVIEW_DWELL_MS = 3_000L

/** Only a focused card with somewhere to get its stream from previews. */
internal fun shouldPreview(focused: Boolean, enabled: Boolean): Boolean = focused && enabled

/**
 * A live stream, muted and without controls, for as long as this is composed. Nothing shows until
 * the first frame, so what is behind stays up meanwhile, or for good if the stream fails. [url]
 * carries the provider password. While this is composed, [stopHandle] holds the way to stop the
 * stream at once.
 */
@OptIn(UnstableApi::class)
@Composable
internal fun ChannelPreview(
    url: String,
    stopHandle: Array<() -> Unit>,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val player = remember(url) {
        // Media3 logs load errors with their messages, which can quote the url.
        Media3Log.setLogLevel(Media3Log.LOG_LEVEL_OFF)
        // Providers redirect streams to other hosts, sometimes switching between http and https.
        val http = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(context, http)))
            .build()
            .apply {
                addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        android.util.Log.w(TAG, "Preview failed: ${error.errorCodeName}")
                    }
                })
                setMediaItem(MediaItem.fromUri(url))
                volume = 0f
                // Volume alone may not silence audio passed through over HDMI.
                trackSelectionParameters = trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                    .build()
                repeatMode = Player.REPEAT_MODE_OFF
                playWhenReady = true
                prepare()
            }
    }
    DisposableEffect(player) {
        stopHandle[0] = player::stop
        onDispose {
            stopHandle[0] = {}
            player.release()
        }
    }
    // Stopped, not paused: a paused player goes on holding the provider's connection.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { player.stop() }
    // The card may still be focused on return, and nothing else would start it again.
    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        if (player.playbackState == Player.STATE_IDLE) {
            // A live stream is picked up where it is now, not where it was left.
            player.seekToDefaultPosition()
            player.prepare()
        }
    }
    AndroidView(
        factory = {
            (LayoutInflater.from(it).inflate(R.layout.channel_preview, null) as PlayerView).apply {
                // The card keeps the remote's focus.
                isFocusable = false
                isFocusableInTouchMode = false
                descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            }
        },
        modifier = modifier,
        update = { it.player = player },
        onRelease = { it.player = null },
    )
}
