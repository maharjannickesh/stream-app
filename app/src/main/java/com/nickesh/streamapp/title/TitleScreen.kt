package com.nickesh.streamapp.title

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nickesh.streamapp.data.CastMember
import com.nickesh.streamapp.data.Kind
import com.nickesh.streamapp.data.ProviderEntry
import com.nickesh.streamapp.data.TitleDetails
import com.nickesh.streamapp.ui.Artwork
import com.nickesh.streamapp.ui.NO_DESCRIPTION
import com.nickesh.streamapp.ui.SkeletonBlock
import com.nickesh.streamapp.ui.onDpad
import com.nickesh.streamapp.ui.theme.Tokens
import com.nickesh.streamapp.ui.tvFocusable

/** Fixed, so the buttons sit at the same height however long the text above them is. */
private val HeaderHeight = 600.dp
private val ButtonHeight = 76.dp

/** Scrolling this far dims the backdrop fully. */
private val DimDistance = 300.dp
private const val MAX_DIM = 0.6f

/** The full-screen page for one movie or series. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TitleScreen(
    vm: TitleViewModel,
    onPlay: (url: String, label: String) -> Unit,
    onTrailer: (youtubeKey: String) -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(vm) { vm.load() }

    val summary = vm.title.summary
    val isSeries = summary.kind == Kind.SERIES
    // What the home screen already knew stands in until the details arrive.
    val details = state.details ?: TitleDetails(summary, null, null, null, null, emptyList())
    val episodes = state.episodes as? Episodes.Ready
    val trailerKey = details.trailerYoutubeKey
    val canPlay = !isSeries || episodes != null
    val failed = isSeries && state.episodes == Episodes.Failed

    val playFocus = remember { FocusRequester() }
    val trailerFocus = remember { FocusRequester() }
    val retryFocus = remember { FocusRequester() }
    val castFocus = remember { FocusRequester() }

    // Focus starts on Play; a page without it takes the next thing that can be focused.
    val initial = when {
        canPlay -> playFocus
        state.episodes == Episodes.Loading || !state.detailsDone -> null
        failed -> retryFocus
        trailerKey != null -> trailerFocus
        details.cast.isNotEmpty() -> castFocus
        else -> null
    }
    var focusPlaced by remember { mutableStateOf(false) }
    var pageHasFocus by remember { mutableStateOf(false) }
    LaunchedEffect(initial) {
        if (!focusPlaced && initial != null) {
            withFrameNanos {}
            // While episodes load the remote may already have moved to Trailer or the cast.
            if (!pageHasFocus) initial.requestFocus()
            focusPlaced = true
        }
    }
    // Retry disappears when pressed, taking focus with it.
    LaunchedEffect(state.episodes) {
        if (state.episodes == Episodes.Loading) focusPlaced = false
    }

    val scroll = rememberScrollState()
    // Holds the focused item at the buttons' height, so the top of the page is at rest on Play and
    // each row further down comes up to the same place.
    val pivot = with(LocalDensity.current) { (HeaderHeight - ButtonHeight).toPx() }
    val pivotSpec = remember(pivot) {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) =
                offset - pivot
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .onFocusChanged { pageHasFocus = it.hasFocus }
            .background(Tokens.Background),
    ) {
        Backdrop(details.summary.backdropUrl ?: summary.backdropUrl)
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = (scroll.value / DimDistance.toPx()).coerceIn(0f, 1f) * MAX_DIM }
                .background(Tokens.Background),
        )
        CompositionLocalProvider(LocalBringIntoViewSpec provides pivotSpec) {
            Column(
                Modifier.fillMaxSize().verticalScroll(scroll).padding(bottom = Tokens.SafeV),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Column(
                    Modifier.fillMaxWidth().height(HeaderHeight).padding(horizontal = Tokens.SafeH),
                    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.Bottom),
                ) {
                    Header(
                        title = details.summary.title.ifEmpty { summary.title },
                        facts = TitleLogic.factsLine(
                            // The tabs below show the provider's seasons, so the count must match them.
                            episodes?.let { ready -> details.copy(seasonCount = ready.seasons.count { it > 0 }) }
                                ?: details,
                            vm.title.sources.firstOrNull(),
                        ),
                        overview = details.summary.overview ?: summary.overview ?: NO_DESCRIPTION,
                    )
                    Row(
                        Modifier.height(ButtonHeight),
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (!isSeries) {
                            PageButton("▶  Play", Modifier.focusRequester(playFocus), primary = true) {
                                vm.title.sources.firstOrNull()?.let { onPlay(vm.movieUrl(it), summary.title) }
                            }
                        } else if (episodes != null) {
                            val target = episodes.bySeason.getValue(episodes.firstSeason).first()
                            PageButton(
                                "▶  Play S${target.season} E${target.number}",
                                Modifier.focusRequester(playFocus),
                                primary = true,
                            ) {
                                onPlay(vm.episodeUrl(target), episodeLabel(summary.title, target.season, target.number))
                            }
                        } else if (state.episodes == Episodes.Loading) {
                            SkeletonBlock(Modifier.size(240.dp, 64.dp))
                        } else {
                            Text(
                                if (failed) "Couldn't load episodes." else "No episodes available",
                                color = Tokens.Text,
                                fontSize = 28.sp,
                            )
                            if (failed) {
                                PageButton("Retry", Modifier.focusRequester(retryFocus)) { vm.load() }
                            }
                        }
                        if (trailerKey != null) {
                            PageButton("▷  Trailer", Modifier.focusRequester(trailerFocus)) {
                                onTrailer(trailerKey)
                            }
                        }
                    }
                }

                if (episodes != null) {
                    SeasonTabs(episodes.seasons, state.season, vm::selectSeason)
                    val items = TitleLogic.mergeEpisodes(
                        episodes.bySeason[state.season].orEmpty(),
                        state.meta[state.season].orEmpty(),
                    )
                    // A new season starts its row from the first episode.
                    key(state.season) {
                        EpisodeRow(
                            episodes = items,
                            focusedNumber = state.focusedEpisode,
                            onFocused = vm::focusEpisode,
                            onPlay = {
                                onPlay(
                                    vm.episodeUrl(it.provider),
                                    episodeLabel(summary.title, it.provider.season, it.provider.number),
                                )
                            },
                        )
                    }
                }

                // A series' cast waits for the episodes, which would otherwise push it off screen
                // from under the focus.
                val awaitingEpisodes = isSeries && state.episodes == Episodes.Loading
                if (details.cast.isNotEmpty() && !awaitingEpisodes) CastRow(details.cast, castFocus)

                val others = if (isSeries) emptyList() else vm.title.sources.drop(1)
                if (others.isNotEmpty()) {
                    OtherSources(others) { onPlay(vm.movieUrl(it), summary.title) }
                }
            }
        }
    }
}

private fun episodeLabel(title: String, season: Int, episode: Int) = "$title · S$season E$episode"

@Composable
private fun Backdrop(url: String?) {
    Box(Modifier.fillMaxSize()) {
        Artwork(url, Modifier.fillMaxSize())
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(
                    0f to Tokens.Background.copy(alpha = 0.96f),
                    0.45f to Tokens.Background.copy(alpha = 0.75f),
                    0.8f to Color.Transparent,
                ),
            ),
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0.45f to Color.Transparent,
                    1f to Tokens.Background.copy(alpha = 0.95f),
                ),
            ),
        )
    }
}

@Composable
private fun Header(title: String, facts: String, overview: String) {
    Text(
        title,
        Modifier.width(1100.dp),
        color = Tokens.Text,
        fontSize = 64.sp,
        lineHeight = 72.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
    Text(facts, color = Tokens.TextSecondary, fontSize = 24.sp)
    Text(
        overview,
        Modifier.width(1000.dp),
        color = Tokens.Text,
        fontSize = 24.sp,
        lineHeight = 34.sp,
        maxLines = 4,
        overflow = TextOverflow.Ellipsis,
    )
}

/** The fill is inset so the focus border reads as a ring even around the accent button. */
@Composable
private fun PageButton(
    label: String,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .tvFocusable(onClick)
            .padding(7.dp)
            .background(
                if (primary) Tokens.Accent else Tokens.Surface.copy(alpha = 0.9f),
                RoundedCornerShape(8.dp),
            )
            .padding(horizontal = 34.dp, vertical = 12.dp),
    ) {
        Text(
            label,
            color = if (primary) Tokens.Background else Tokens.Text,
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun SeasonTabs(seasons: List<Int>, selected: Int, onSelect: (Int) -> Unit) {
    val selectedFocus = remember { FocusRequester() }
    SafeAreaScrolling {
        Row(
            Modifier
                // Coming into the row lands on the season being shown, not the nearest tab.
                .focusProperties { onEnter = { selectedFocus.requestFocus() } }
                .focusGroup()
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = Tokens.SafeH, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            seasons.forEachIndexed { i, season ->
                var focused by remember { mutableStateOf(false) }
                Box(
                    Modifier
                        .onFocusChanged { focused = it.isFocused }
                        .then(if (season == selected) Modifier.focusRequester(selectedFocus) else Modifier)
                        .rowEnds(i, seasons.lastIndex)
                        .tvFocusable { onSelect(season) }
                        .focusFill(focused)
                        .background(
                            if (season == selected) Tokens.Text.copy(alpha = 0.18f) else Color.Transparent,
                            RoundedCornerShape(12.dp),
                        )
                        .padding(horizontal = 26.dp, vertical = 12.dp),
                ) {
                    Text(
                        if (season == 0) "Specials" else "Season $season",
                        color = if (season == selected) Tokens.Text else Tokens.TextSecondary,
                        fontSize = 26.sp,
                        fontWeight = if (season == selected) FontWeight.Bold else FontWeight.Medium,
                    )
                }
            }
        }
    }
}

/** Focusable only so that the page can be scrolled down to it. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun CastRow(cast: List<CastMember>, first: FocusRequester) {
    Column {
        RowLabel("Cast")
        SafeAreaScrolling {
            LazyRow(
                modifier = Modifier.focusRestorer(first),
                contentPadding = PaddingValues(horizontal = Tokens.SafeH, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                itemsIndexed(cast) { i, member ->
                    var focused by remember { mutableStateOf(false) }
                    Column(
                        Modifier
                            .width(170.dp)
                            .onFocusChanged { focused = it.isFocused }
                            .then(if (i == 0) Modifier.focusRequester(first) else Modifier)
                            .rowEnds(i, cast.lastIndex)
                            .tvFocusable {}
                            .focusFill(focused)
                            .padding(vertical = 10.dp, horizontal = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Artwork(
                            member.photoUrl,
                            Modifier.size(96.dp).clip(CircleShape),
                            label = member.name.split(" ").mapNotNull { it.firstOrNull() }.take(2).joinToString(""),
                        )
                        Text(
                            member.name,
                            Modifier.padding(top = 8.dp),
                            color = Tokens.Text,
                            fontSize = 20.sp,
                            lineHeight = 26.sp,
                            textAlign = TextAlign.Center,
                            minLines = 2,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun OtherSources(sources: List<ProviderEntry>, onPlay: (ProviderEntry) -> Unit) {
    val first = remember { FocusRequester() }
    Column {
        RowLabel("Other sources")
        SafeAreaScrolling {
            LazyRow(
                modifier = Modifier.focusRestorer(first),
                contentPadding = PaddingValues(horizontal = Tokens.SafeH, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                itemsIndexed(sources) { i, source ->
                    Box(
                        Modifier
                            .then(if (i == 0) Modifier.focusRequester(first) else Modifier)
                            .rowEnds(i, sources.lastIndex)
                            .onDpad { it == Key.DirectionDown }
                            .tvFocusable { onPlay(source) }
                            .background(Tokens.Surface.copy(alpha = 0.9f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 26.dp, vertical = 12.dp),
                    ) {
                        Text(
                            listOfNotNull(source.quality, source.language).joinToString(" ")
                                .ifEmpty { source.rawName },
                            Modifier.widthIn(max = 420.dp),
                            color = Tokens.Text,
                            fontSize = 24.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/** The focus glow is a shadow, which shows through an item that paints nothing behind itself. */
private fun Modifier.focusFill(focused: Boolean): Modifier =
    if (focused) background(Tokens.Surface, RoundedCornerShape(12.dp)) else this

@Composable
private fun RowLabel(text: String) {
    Text(
        text,
        Modifier.padding(horizontal = Tokens.SafeH),
        color = Tokens.Text,
        fontSize = 28.sp,
        fontWeight = FontWeight.Bold,
    )
}
