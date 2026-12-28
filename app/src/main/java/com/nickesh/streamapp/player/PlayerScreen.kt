package com.nickesh.streamapp.player

import android.view.View
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.AudioAttributes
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
import com.nickesh.streamapp.data.ResumeItem
import com.nickesh.streamapp.data.ResumeStore
import com.nickesh.streamapp.data.progressToSave
import com.nickesh.streamapp.data.startPosition
import com.nickesh.streamapp.ui.theme.Tokens
import kotlinx.coroutines.delay

private const val TAG = "PlayerScreen"

private const val SAVE_EVERY_MS = 5_000L

/**
 * A stand-in player with Media3's own controls. [url] carries the provider password. With a
 * [resume] item, playback starts where it was left and the place is saved as it goes.
 */
@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    url: String,
    label: String,
    resume: ResumeItem?,
    store: ResumeStore,
    onExit: () -> Unit,
) {
    val context = LocalContext.current
    val player = remember(url) {
        // Media3 logs load errors with their messages, which can quote the url.
        Media3Log.setLogLevel(Media3Log.LOG_LEVEL_OFF)
        // Providers redirect streams to other hosts, sometimes switching between http and https.
        val http = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(context, http)))
            .setAudioAttributes(AudioAttributes.DEFAULT, true)
            .build()
            .apply {
                addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        android.util.Log.w(TAG, "Playback failed: ${error.errorCodeName}")
                    }
                })
                // A small file, read here so that playback never starts from the wrong place.
                val start = resume?.let { startPosition(it, store.find(it.key)) } ?: 0
                setMediaItem(MediaItem.fromUri(url), start)
                playWhenReady = true
                prepare()
            }
    }
    // Written on this thread: the file is small, and Home must find it written when it comes back.
    fun save() {
        if (resume == null) return
        // An idle player failed or never started, and its position says nothing.
        if (player.playbackState == Player.STATE_IDLE) return
        progressToSave(
            resume,
            store.find(resume.key),
            player.currentPosition,
            player.duration,
            System.currentTimeMillis(),
        )?.let(store::upsert)
    }
    DisposableEffect(player) {
        onDispose {
            save()
            player.release()
        }
    }
    LaunchedEffect(player) {
        while (true) {
            delay(SAVE_EVERY_MS)
            if (player.isPlaying) save()
        }
    }
    // Otherwise the sound carries on after the TV's Home button.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        player.pause()
        save()
    }
    BackHandler(onBack = onExit)

    var controlsShown by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = {
                PlayerView(it).apply {
                    keepScreenOnWhilePlaying(player)
                    setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                    setErrorMessageProvider { error ->
                        android.util.Pair.create(
                            error.errorCode,
                            "Couldn't play this stream. (${error.errorCodeName})",
                        )
                    }
                    setControllerVisibilityListener(
                        PlayerView.ControllerVisibilityListener { visibility ->
                            controlsShown = visibility == View.VISIBLE
                        },
                    )
                    // Set after the listener, so the controls' first appearance is reported.
                    this.player = player
                    // Android would otherwise wash the whole picture grey for holding focus.
                    defaultFocusHighlightEnabled = false
                    // The remote's keys reach the controls only through a focused view.
                    isFocusable = true
                    isFocusableInTouchMode = true
                    post { requestFocus() }
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        if (controlsShown) {
            Text(
                label,
                Modifier.padding(horizontal = Tokens.SafeH, vertical = Tokens.SafeV),
                color = Tokens.Text,
                fontSize = 32.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

/** Lets the TV sleep once playback is paused, over or failed. Buffering still counts as playing. */
private fun View.keepScreenOnWhilePlaying(player: Player) {
    fun update() {
        keepScreenOn = player.playWhenReady &&
            (player.playbackState == Player.STATE_BUFFERING || player.playbackState == Player.STATE_READY)
    }
    player.addListener(object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = update()
    })
    update()
}
