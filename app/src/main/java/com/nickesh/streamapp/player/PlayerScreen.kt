package com.nickesh.streamapp.player

import android.content.Context
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.Log as Media3Log
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.text.TextRenderer
import androidx.media3.ui.PlayerView
import com.nickesh.streamapp.R
import com.nickesh.streamapp.config.Config
import com.nickesh.streamapp.data.DONE
import com.nickesh.streamapp.data.ResumeItem
import com.nickesh.streamapp.data.ResumeStore
import com.nickesh.streamapp.data.Subtitle
import com.nickesh.streamapp.data.SubtitleCache
import com.nickesh.streamapp.data.WyzieClient
import com.nickesh.streamapp.data.progressToSave
import com.nickesh.streamapp.data.startPosition
import com.nickesh.streamapp.ui.PillButton
import com.nickesh.streamapp.ui.glass
import com.nickesh.streamapp.ui.theme.Tokens
import com.nickesh.streamapp.ui.tvFocusable
import com.nickesh.streamapp.watchnext.WatchNextPublisher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

private const val TAG = "PlayerScreen"

private const val SAVE_EVERY_MS = 5_000L

/** Marks the subtitle added here among the stream's own text tracks. */
private const val SUBTITLE_ID = "wyzie"

private val wyzie by lazy { WyzieClient(OkHttpClient()) }

/**
 * A stand-in player with Media3's own controls. [url] carries the provider password. With a
 * [resume] item, playback starts where it was left and the place is saved as it goes. With one and
 * a Wyzie key, the controls also get a subtitles button, and with more than one source a
 * button to change between them in place. A [live] stream gets no seek controls. An episode with
 * another after it offers that one near its end, and queues it once finished.
 */
@kotlin.OptIn(ExperimentalComposeUiApi::class)
@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    url: String,
    label: String,
    resume: ResumeItem?,
    store: ResumeStore,
    subtitleCache: SubtitleCache,
    onExit: () -> Unit,
    live: Boolean = false,
    /** The copies of what is playing, [url] among them. */
    sources: List<PlayerSource> = emptyList(),
    /** Asked for the copies when [sources] is empty, while playback gets going. */
    extrasLoader: (suspend () -> PlaybackExtras)? = null,
    onPlayNext: (NextEpisode) -> Unit = {},
) {
    val context = LocalContext.current
    val player = remember(url) {
        // Media3 logs load errors with their messages, which can quote the url.
        Media3Log.setLogLevel(Media3Log.LOG_LEVEL_OFF)
        // Providers redirect streams to other hosts, sometimes switching between http and https.
        val http = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
        ExoPlayer.Builder(context, subtitleRenderers(context))
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(DefaultDataSource.Factory(context, http))
                    // Keeps a subtitle file that fails to load from failing playback with it.
                    .experimentalParseSubtitlesDuringExtraction(false),
            )
            .setAudioAttributes(AudioAttributes.DEFAULT, true)
            .build()
            .apply {
                addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        android.util.Log.w(TAG, "Playback failed: ${error.errorCodeName}")
                    }

                    // Otherwise a text track inside the stream could win over the one picked.
                    override fun onTracksChanged(tracks: Tracks) =
                        this@apply.selectAddedSubtitle(tracks)
                })
                // A small file, read here so that playback never starts from the wrong place.
                val start = resume?.let { startPosition(it, store.find(it.key)) } ?: 0
                setMediaItem(MediaItem.fromUri(url), start)
                playWhenReady = true
                prepare()
            }
    }
    val switchGuard = remember(url) { SwitchGuard() }
    // Written on this thread: the file is small, and Home must find it written when it comes back.
    fun save(): ResumeItem? {
        if (resume == null) return null
        // An idle player failed or never started, and its position says nothing.
        if (player.playbackState == Player.STATE_IDLE) return null
        // What is stored still stands, and is what the TV's row should show.
        if (switchGuard.holdsBack(player.currentPosition, player.duration)) {
            return store.find(resume.key)
        }
        return progressToSave(
            resume,
            store.find(resume.key),
            player.currentPosition,
            player.duration,
            System.currentTimeMillis(),
        )?.also(store::upsert)
    }
    val watchNext = remember { WatchNextPublisher(context) }
    var next by remember(url) { mutableStateOf<NextEpisode?>(null) }
    // On leaving, not with every save: the TV's row is only seen once the player is out of the way.
    // A finished item is taken out of the row, as the store has taken it out.
    fun saveAndPublish() {
        val saved = save()
        saved?.let(watchNext::publish)
        val n = next
        // After the save, which took the finished episode out from under the same key.
        if (n != null && saved != null && saved.progress >= DONE) {
            val queued = n.resume.copy(queued = true, updatedAt = System.currentTimeMillis())
            store.upsert(queued)
            watchNext.publish(queued)
        }
    }
    // A pick that outlives its player must not touch it.
    var picking by remember(url) { mutableStateOf<Job?>(null) }
    DisposableEffect(player) {
        onDispose {
            picking?.cancel()
            saveAndPublish()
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
        saveAndPublish()
    }
    var positionMs by remember(url) { mutableStateOf(0L) }
    var durationMs by remember(url) { mutableStateOf(0L) }
    // Only the next-episode button reads these, so nothing else is recomposed every second.
    LaunchedEffect(player, next, live) {
        if (live || next == null) return@LaunchedEffect
        while (true) {
            positionMs = player.currentPosition
            durationMs = player.duration
            delay(1000)
        }
    }

    val config = remember { Config.current() }
    // Without both there is nothing to search with or for, and Wyzie is never called.
    val subtitlesFor = resume?.takeIf { config.wyzieKey.isNotBlank() }
    val scope = rememberCoroutineScope()
    var playerView by remember { mutableStateOf<PlayerView?>(null) }
    var pickerShown by remember { mutableStateOf(false) }
    // Null while searching.
    var found by remember(url) { mutableStateOf<List<Subtitle>?>(null) }
    var search by remember(url) { mutableStateOf<Job?>(null) }
    // The one added to the stream, kept while subtitles are off so it need not be reopened.
    var added by remember(url) { mutableStateOf<Subtitle?>(null) }
    var subtitlesOn by remember(url) { mutableStateOf(false) }
    // Where the added one is read from: the cached file, or its own address.
    var addedTrackUrl by remember(url) { mutableStateOf<String?>(null) }
    // Moves with each switch of source. The player is not rebuilt for it.
    var currentUrl by remember(url) { mutableStateOf(url) }
    var sourcesShown by remember { mutableStateOf(false) }
    var resolvedSources by remember(url) { mutableStateOf(sources) }
    // Cancelled with the screen, so leaving the player drops the lookup.
    LaunchedEffect(url) {
        if (sources.isEmpty() && extrasLoader != null) {
            val extras = extrasLoader()
            resolvedSources = withPlaying(extras.sources, url)
            next = extras.next
        }
    }
    // Added once there is a choice, which may be after the controls are made.
    val hasChoice = shouldShowSourcesButton(resolvedSources)
    LaunchedEffect(playerView, hasChoice) {
        if (hasChoice) playerView?.addSourcesButton { sourcesShown = true }
    }

    fun openPicker() {
        val item = subtitlesFor ?: return
        pickerShown = true
        // A search that found nothing is tried again.
        if (found?.isEmpty() == true) found = null
        // The picker may be closed and opened again while the first search is still going.
        if (found != null || search?.isActive == true) return
        search = scope.launch {
            // Every language: the preferred one only decides the order.
            val results = wyzie.search(
                item.tmdbId,
                item.season,
                item.episode,
                key = config.wyzieKey,
                language = null,
            )
            found = forPicker(results, config.subtitleLang)
        }
    }
    fun pick(subtitle: Subtitle?) {
        pickerShown = false
        // The latest choice wins over one still on its way.
        picking?.cancel()
        if (subtitle == null || subtitle == added) {
            player.setSubtitlesEnabled(subtitle != null)
            subtitlesOn = subtitle != null
            return
        }
        // The picker is only reached with a title to file it under.
        val item = subtitlesFor ?: return
        picking = scope.launch {
            val local = withContext(Dispatchers.IO) {
                subtitleCache.localUri(item.key, subtitle, item.season, item.episode)
            }
            // Saved first: the length is unknown again until the stream has been reopened.
            save()
            player.addSubtitle(currentUrl, subtitle, local)
            added = subtitle
            addedTrackUrl = local
            subtitlesOn = true
        }
    }
    fun switchTo(source: PlayerSource) {
        sourcesShown = false
        if (!isSwitch(currentUrl, source)) return
        // Saved first, as with a subtitle.
        save()
        val position = switchGuard.switching(player.currentPosition, player.duration)
        // One that is off is not carried over, so picking it again has to add it afresh.
        added = added.takeIf { subtitlesOn }
        added?.let { player.addSubtitle(source.url, it, addedTrackUrl ?: it.url, position) }
            ?: player.switchStream(source.url, position)
        currentUrl = source.url
    }

    var controlsShown by remember { mutableStateOf(false) }
    // Back puts the controls away first. Declared before the panels, so theirs take priority.
    BackHandler {
        val pv = playerView
        if (controlsShown && pv != null) pv.hideController() else onExit()
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = {
                OkPausesPlayerView(it).apply {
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
                    if (subtitlesFor != null) addSubtitlesButton { openPicker() }
                    if (live) hideSeekControls()
                    playerView = this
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
        // Not under a panel: taking focus would pull it out of the list.
        val panelShown = pickerShown || sourcesShown
        next?.let { n ->
            if (!panelShown && shouldShowNextButton(live, durationMs, positionMs, true)) {
                NextEpisodeButton(
                    onClick = { onPlayNext(n) },
                    // Seeking back removes the button, and the remote's keys must go somewhere.
                    onGone = {
                        playerView?.let {
                            it.post { if (!pickerShown && !sourcesShown) it.requestFocus() }
                        }
                    },
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
        if (pickerShown) {
            OverControls(playerView, onBack = { pickerShown = false })
            SubtitlePicker(
                found = found,
                picked = added.takeIf { subtitlesOn },
                onPick = ::pick,
                modifier = Modifier.align(Alignment.CenterEnd),
            )
        }
        if (sourcesShown) {
            OverControls(playerView, onBack = { sourcesShown = false })
            SourcePicker(
                sources = resolvedSources,
                currentUrl = currentUrl,
                onPick = ::switchTo,
                modifier = Modifier.align(Alignment.CenterEnd),
            )
        }
    }
}

/** A [PlayerView] where OK on the bare picture pauses or resumes, not just brings up the controls. */
@OptIn(UnstableApi::class)
private class OkPausesPlayerView(context: Context) : PlayerView(context) {
    // The key whose press toggled: its repeats and release must not reach the controls.
    private var taken = KeyEvent.KEYCODE_UNKNOWN

    // Not a key listener: with the controls hidden, PlayerView keeps OK before any listener is asked.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val player = player ?: return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            taken = KeyEvent.KEYCODE_UNKNOWN
            // Ended or failed, there is nothing to pause: the key brings up the controls.
            val active = player.playbackState != Player.STATE_IDLE && player.playbackState != Player.STATE_ENDED
            if (active && togglesPlayOnOk(event.keyCode, isControllerFullyVisible)) {
                taken = event.keyCode
                player.playWhenReady = !player.playWhenReady
            }
        }
        return event.keyCode == taken || super.dispatchKeyEvent(event)
    }
}

/** Takes focus as it appears, so that OK plays the next episode. */
@Composable
private fun NextEpisodeButton(onClick: () -> Unit, onGone: () -> Unit, modifier: Modifier = Modifier) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        // A panel that has just closed gives focus back to the player first.
        withFrameNanos {}
        focus.requestFocus()
    }
    DisposableEffect(Unit) { onDispose { onGone() } }
    PillButton(
        "▶  Play next episode",
        // Clear of the controls' timeline, which sits along the bottom.
        modifier.padding(bottom = 190.dp).focusRequester(focus),
        primary = true,
        onClick = onClick,
    )
}

/** While a panel is up: Back closes it, and the player's controls are out of the way. */
@Composable
private fun OverControls(playerView: PlayerView?, onBack: () -> Unit) {
    // Composed after the screen's own handler, so it wins.
    BackHandler(onBack = onBack)
    DisposableEffect(Unit) {
        // Both posted. PlayerView shows its controls again after any key it has handled, the
        // button press included, and removing the panel takes focus away from the player.
        playerView?.let { it.post(it::hideController) }
        onDispose { playerView?.let { it.post { it.requestFocus() } } }
    }
}

/** One subtitle for each language, those in [preferred] first and the rest by name. */
internal fun forPicker(found: List<Subtitle>, preferred: String): List<Subtitle> =
    found.distinctBy { it.display }.sortedWith(
        compareBy<Subtitle> { !it.language.equals(preferred, ignoreCase = true) }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.display },
    )

/** The languages found, and Off. Focus stays inside until it is closed. */
@Composable
private fun SubtitlePicker(
    found: List<Subtitle>?,
    picked: Subtitle?,
    onPick: (Subtitle?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val focus = remember { FocusRequester() }
    // Rows are Off, then what was found. With none on, focus starts on the first language.
    val selected = found?.indexOf(picked)?.takeIf { it >= 0 }?.plus(1)
        ?: if (found.isNullOrEmpty()) 0 else 1
    val list = rememberLazyListState()
    // Off is there from the start, so focus has somewhere to be while the search runs.
    LaunchedEffect(found) {
        // One row short of it, which leaves Off in sight above the first language.
        list.scrollToItem((selected - 1).coerceAtLeast(0))
        focus.requestFocus()
    }
    PickerPanel(modifier) {
        Text("Subtitles", color = Tokens.Text, fontSize = 32.sp, fontWeight = FontWeight.SemiBold)
        Text(
            when {
                found == null -> "Searching…"
                found.isEmpty() -> "No subtitles found"
                else -> "Choose a language"
            },
            Modifier.padding(top = 4.dp, bottom = 16.dp),
            color = Tokens.TextSecondary,
            fontSize = 22.sp,
        )
        LazyColumn(state = list, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val rows = listOf<Subtitle?>(null) + found.orEmpty()
            items(rows.size) { index ->
                val subtitle = rows[index]
                PickerRow(
                    (subtitle?.display ?: "Off") + if (subtitle == picked) "  ✓" else "",
                    focus = focus.takeIf { index == selected },
                    onClick = { onPick(subtitle) },
                )
            }
        }
    }
}

/** Every copy of the title, the one playing ticked. Focus stays inside until it is closed. */
@Composable
private fun SourcePicker(
    sources: List<PlayerSource>,
    currentUrl: String,
    onPick: (PlayerSource) -> Unit,
    modifier: Modifier = Modifier,
) {
    val focus = remember { FocusRequester() }
    val playing = currentSourceIndex(sources, currentUrl)
    val selected = playing.coerceAtLeast(0)
    val list = rememberLazyListState()
    LaunchedEffect(Unit) {
        list.scrollToItem((selected - 1).coerceAtLeast(0))
        focus.requestFocus()
    }
    PickerPanel(modifier) {
        Text(
            "Sources",
            Modifier.padding(bottom = 16.dp),
            color = Tokens.Text,
            fontSize = 32.sp,
            fontWeight = FontWeight.SemiBold,
        )
        LazyColumn(state = list, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(sources.size) { index ->
                val source = sources[index]
                PickerRow(
                    source.label + if (index == playing) "  ✓" else "",
                    focus = focus.takeIf { index == selected },
                    onClick = { onPick(source) },
                )
            }
        }
    }
}

/** The glass panel down the side of the picture. */
@kotlin.OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun PickerPanel(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxHeight()
            .padding(end = Tokens.SafeH, top = Tokens.SafeV, bottom = Tokens.SafeV)
            .width(520.dp)
            // Stronger than plain glass: moving picture is behind it.
            .background(Tokens.GlassFillStrong, RoundedCornerShape(Tokens.PanelRadius))
            .glass(RoundedCornerShape(Tokens.PanelRadius))
            .padding(32.dp)
            .focusProperties { exit = { FocusRequester.Cancel } }
            .focusGroup(),
    ) {
        content()
    }
}

@Composable
private fun PickerRow(text: String, focus: FocusRequester?, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier
            // Room for the focused row to grow without being clipped.
            .padding(horizontal = 20.dp, vertical = 4.dp)
            .fillMaxWidth()
            .then(focus?.let { Modifier.focusRequester(it) } ?: Modifier)
            .tvFocusable(shape, shadow = false, onClick = onClick)
            .glass(shape)
            .padding(horizontal = 24.dp, vertical = 14.dp),
    ) {
        Text(text, color = Tokens.Text, fontSize = 26.sp)
    }
}

/**
 * The usual renderers, except that the text one also reads subtitle files as they are, which is
 * how they arrive with parsing during extraction off. One that cannot be parsed shows nothing.
 */
@OptIn(UnstableApi::class)
private fun subtitleRenderers(context: Context) = object : DefaultRenderersFactory(context) {
    override fun buildTextRenderers(
        context: Context,
        output: TextOutput,
        outputLooper: Looper,
        extensionRendererMode: Int,
        out: ArrayList<Renderer>,
    ) {
        super.buildTextRenderers(context, output, outputLooper, extensionRendererMode, out)
        out.filterIsInstance<TextRenderer>().forEach { it.experimentalSetLegacyDecodingEnabled(true) }
    }
}

/** Reopens the stream at the same place with [subtitle], read from [trackUrl], and shows it. */
@OptIn(UnstableApi::class)
private fun Player.addSubtitle(
    streamUrl: String,
    subtitle: Subtitle,
    trackUrl: String,
    position: Long = currentPosition,
) {
    val track = MediaItem.SubtitleConfiguration.Builder(trackUrl.toUri())
        .setId(SUBTITLE_ID)
        .setMimeType(subtitleMimeType(subtitle.format, subtitle.url))
        .setLanguage(subtitle.language.ifEmpty { null })
        .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
        .build()
    setSubtitlesEnabled(true)
    setMediaItem(
        MediaItem.Builder().setUri(streamUrl).setSubtitleConfigurations(listOf(track)).build(),
        position,
    )
    prepare()
}

/** Reopens at [position] from another copy of the title. */
private fun Player.switchStream(url: String, position: Long) {
    setMediaItem(MediaItem.fromUri(url), position)
    prepare()
}

private fun Player.setSubtitlesEnabled(enabled: Boolean) {
    trackSelectionParameters = trackSelectionParameters.buildUpon()
        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !enabled)
        .build()
}

@OptIn(UnstableApi::class)
private fun Player.selectAddedSubtitle(tracks: Tracks) {
    val added = tracks.groups.firstOrNull {
        // Merging sources prefixes the id with the source's number.
        it.type == C.TRACK_TYPE_TEXT && it.getTrackFormat(0).id?.endsWith(SUBTITLE_ID) == true
    } ?: return
    trackSelectionParameters = trackSelectionParameters.buildUpon()
        .setOverrideForType(TrackSelectionOverride(added.mediaTrackGroup, 0))
        .build()
}

/** A live stream has no length or place in it, so nothing to scrub, skip or time. */
@OptIn(UnstableApi::class)
private fun PlayerView.hideSeekControls() {
    setShowRewindButton(false)
    setShowFastForwardButton(false)
    setShowPreviousButton(false)
    setShowNextButton(false)
    // No setters for these. The controller does not set their visibility again itself.
    listOf(androidx.media3.ui.R.id.exo_progress, androidx.media3.ui.R.id.exo_time).forEach {
        findViewById<View>(it)?.visibility = View.GONE
    }
}

/** A CC button among the controls' own, where the remote can reach it. */
@OptIn(UnstableApi::class)
private fun PlayerView.addSubtitlesButton(onClick: () -> Unit) {
    val bar = findViewById<ViewGroup>(androidx.media3.ui.R.id.exo_basic_controls) ?: return
    val button = ImageButton(context, null, 0, androidx.media3.ui.R.style.ExoStyledControls_Button_Bottom_CC)
    button.contentDescription = "Subtitles"
    button.setOnClickListener { onClick() }
    bar.addView(button, 0)
}

/** Opens the list of the title's copies, from among the controls' own buttons. */
@OptIn(UnstableApi::class)
private fun PlayerView.addSourcesButton(onClick: () -> Unit) {
    val bar = findViewById<ViewGroup>(androidx.media3.ui.R.id.exo_basic_controls) ?: return
    // The CC style for its size and focus look, with an icon of its own.
    val button = ImageButton(context, null, 0, androidx.media3.ui.R.style.ExoStyledControls_Button_Bottom_CC)
    button.setImageResource(R.drawable.ic_sources)
    button.contentDescription = "Sources"
    button.setOnClickListener { onClick() }
    bar.addView(button, 0)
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
