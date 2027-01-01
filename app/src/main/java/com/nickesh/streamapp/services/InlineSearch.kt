package com.nickesh.streamapp.services

import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nickesh.streamapp.data.PlayableTitle
import com.nickesh.streamapp.ui.PillButton
import com.nickesh.streamapp.ui.glass
import com.nickesh.streamapp.ui.onDpad
import com.nickesh.streamapp.ui.ringedPill
import com.nickesh.streamapp.ui.theme.Tokens
import com.nickesh.streamapp.ui.tvFocusable
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

// The content starts below the nav, clear of the search affordance that hangs under the active pill.
private val ContentTop = 196.dp

// Nine cards and their gaps are what fits between the gutters.
private const val COLUMNS = 9
private val CardGap = 24.dp

// Space around the cards so the focus glow is not cut off flat by the grid's bounds.
private val GlowRoom = 16.dp

private const val MAX_RECENT_CHIPS = 5
private val ChipTextMax = 260.dp

private val FieldShape = RoundedCornerShape(Tokens.ButtonRadius)

// The magnifier is a circle; grown wide it becomes a pill-ended bar.
internal val CollapsedSize = 56.dp
private val BarWidth = 760.dp
private val BarShape = RoundedCornerShape(28.dp)

private fun icon(path: String): ImageVector =
    ImageVector.Builder(
        defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f,
    ).addPath(addPathNodes(path), fill = SolidColor(Color.White)).build()

private val MagnifierIcon = icon(
    "M15.5,14h-0.79l-0.28,-0.27C15.41,12.59 16,11.11 16,9.5 16,5.91 13.09,3 9.5,3S3,5.91 3,9.5 " +
        "5.91,16 9.5,16c1.61,0 3.09,-0.59 4.23,-1.57l0.27,0.28v0.79l5,4.99L20.49,19l-4.99,-5z" +
        "M9.5,14C7.01,14 5,11.99 5,9.5S7.01,5 9.5,5 14,7.01 14,9.5 11.99,14 9.5,14z",
)
private val ClearIcon = icon(
    "M19,6.41L17.59,5 12,10.59 6.41,5 5,6.41 10.59,12 5,17.59 6.41,19 12,13.41 17.59,19 19,17.59" +
        "L13.41,12z",
)
private val MicIcon = icon(
    "M12,14c1.66,0 3,-1.34 3,-3L15,5c0,-1.66 -1.34,-3 -3,-3S9,3.34 9,5v6c0,1.66 1.34,3 3,3z" +
        "M17,11c0,2.76 -2.24,5 -5,5s-5,-2.24 -5,-5L5,11c0,3.53 2.61,6.43 6,6.92L11,21h2v-3.08" +
        "c3.39,-0.49 6,-3.39 6,-6.92h-2z",
)

/**
 * The one affordance that morphs: a magnifier that grows into a search bar. Collapsed it is a
 * single focusable glass circle; OK opens it. Expanded it is a [BarWidth] bar holding the magnifier,
 * the field, a clear ✕ (only while there is text) and a voice mic. The width animates, so pressing
 * OK reads as the bar expanding out of the icon.
 */
@Composable
fun SearchBar(
    searchActive: Boolean,
    query: String,
    reduceMotion: Boolean,
    searchFocus: FocusRequester,
    fieldFocus: FocusRequester,
    onExpand: () -> Unit,
    onQuery: (String) -> Unit,
    onClear: () -> Unit,
    onFieldFocused: () -> Unit,
    onUp: () -> Unit,
    onDown: () -> Unit,
    onMagnifierDown: () -> Unit,
    placeholder: String = "Title",
    onMagnifierRight: () -> Unit = {},
) {
    val clearFocus = remember { FocusRequester() }
    val micFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val hasText = query.isNotBlank()

    // The spoken words drop straight into the query; a missing recognizer is a no-op.
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { onQuery(it) }
    }
    fun launchVoice() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "Search")
        try {
            voice.launch(intent)
        } catch (e: ActivityNotFoundException) {
            // No voice app installed: nothing to open, so leave the field as it is.
        }
    }

    val width by animateDpAsState(
        targetValue = if (searchActive) BarWidth else CollapsedSize,
        animationSpec = if (reduceMotion) snap() else tween(250),
        label = "searchWidth",
    )
    val contentAlpha by animateFloatAsState(
        targetValue = if (searchActive) 1f else 0f,
        animationSpec = if (reduceMotion) snap() else tween(250),
        label = "searchContentAlpha",
    )

    Box(
        Modifier
            .width(width)
            .height(CollapsedSize)
            .glass(BarShape),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (!searchActive) {
            // One focusable unit: OK opens the bar, Up returns to the nav, Down enters the page.
            Box(
                Modifier
                    .fillMaxSize()
                    .focusRequester(searchFocus)
                    .onDpad { key ->
                        when (key) {
                            Key.DirectionUp -> true.also { onUp() }
                            Key.DirectionDown -> true.also { onMagnifierDown() }
                            Key.DirectionLeft -> true
                            Key.DirectionRight -> true.also { onMagnifierRight() }
                            else -> false
                        }
                    }
                    .tvFocusable(BarShape, shadow = false, onClick = onExpand),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    MagnifierIcon,
                    contentDescription = "Search",
                    Modifier.size(28.dp),
                    colorFilter = ColorFilter.tint(Tokens.Text),
                )
            }
        } else {
            Row(
                Modifier.fillMaxSize().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Always the leading element; the field and the trailing icons fade in beside it.
                Image(
                    MagnifierIcon,
                    contentDescription = null,
                    Modifier.size(28.dp),
                    colorFilter = ColorFilter.tint(Tokens.Text),
                )
                SearchField(
                    query = query,
                    placeholder = placeholder,
                    modifier = Modifier.weight(1f).alpha(contentAlpha),
                    focusRequester = fieldFocus,
                    onQuery = onQuery,
                    onFocused = onFieldFocused,
                    onUp = onUp,
                    onDown = onDown,
                    onRight = { (if (hasText) clearFocus else micFocus).requestFocus() },
                    onDone = {
                        keyboard?.hide()
                        onDown()
                    },
                )
                if (hasText) {
                    BarIcon(
                        ClearIcon,
                        description = "Clear",
                        focusRequester = clearFocus,
                        modifier = Modifier.alpha(contentAlpha),
                        onDpad = { key ->
                            when (key) {
                                Key.DirectionUp -> true.also { onUp() }
                                Key.DirectionDown -> true.also { onDown() }
                                Key.DirectionLeft -> true.also { fieldFocus.requestFocus() }
                                Key.DirectionRight -> true.also { micFocus.requestFocus() }
                                else -> false
                            }
                        },
                        onClick = onClear,
                    )
                }
                BarIcon(
                    MicIcon,
                    description = "Voice search",
                    focusRequester = micFocus,
                    modifier = Modifier.alpha(contentAlpha),
                    onDpad = { key ->
                        when (key) {
                            Key.DirectionUp -> true.also { onUp() }
                            Key.DirectionDown -> true.also { onDown() }
                            Key.DirectionLeft ->
                                true.also { (if (hasText) clearFocus else fieldFocus).requestFocus() }
                            Key.DirectionRight -> true
                            else -> false
                        }
                    },
                    onClick = ::launchVoice,
                )
            }
        }
    }
}

// Between the magnifier and refresh; together they are no wider than a nav pill.
private val PairGap = 8.dp

/** How far left of centre [search] sits to make room for a refresh button beside it. */
internal fun searchShift(hasRefresh: Boolean, searchProgress: Float): Dp =
    if (hasRefresh) (CollapsedSize + PairGap) / 2 * (searchProgress - 1f) else 0.dp

/**
 * [search], alone or with [refresh] beside it, centred while search is collapsed. As search opens
 * [refresh] leaves composition, so it cannot catch focus, and the bar slides to the middle.
 */
@Composable
fun SearchCluster(
    searchActive: Boolean,
    searchProgress: Float,
    modifier: Modifier = Modifier,
    refresh: (@Composable (Modifier) -> Unit)? = null,
    search: @Composable () -> Unit,
) {
    Box(modifier, contentAlignment = Alignment.TopCenter) {
        val shift = searchShift(refresh != null, searchProgress)
        Box(Modifier.offset { IntOffset(shift.toPx().roundToInt(), 0) }) {
            search()
        }
        if (refresh != null && refreshIconVisible(searchActive, searchProgress)) {
            refresh(Modifier.offset(x = (CollapsedSize + PairGap) / 2))
        }
    }
}

/** A round, focusable icon that lives inside the bar. */
@Composable
private fun RowScope.BarIcon(
    image: ImageVector,
    description: String,
    focusRequester: FocusRequester,
    modifier: Modifier,
    onDpad: (Key) -> Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .size(44.dp)
            .focusRequester(focusRequester)
            .onDpad(onDpad)
            .tvFocusable(CircleShape, shadow = false, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            image,
            contentDescription = description,
            Modifier.size(26.dp),
            colorFilter = ColorFilter.tint(Tokens.Text),
        )
    }
}

/** Focus opens the TV keyboard, which takes the D-pad until it is closed. */
@Composable
private fun SearchField(
    query: String,
    placeholder: String,
    modifier: Modifier,
    focusRequester: FocusRequester,
    onQuery: (String) -> Unit,
    onFocused: () -> Unit,
    onUp: () -> Unit,
    onDown: () -> Unit,
    onRight: () -> Unit,
    onDone: () -> Unit,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    // The cursor starts at the end, ready to add or delete.
    var field by remember { mutableStateOf(TextFieldValue(query, TextRange(query.length))) }
    var focused by remember { mutableStateOf(false) }

    // Clear and voice set the query from outside; keep what is shown in step with it.
    LaunchedEffect(query) {
        if (query != field.text) field = TextFieldValue(query, TextRange(query.length))
    }

    BasicTextField(
        value = field,
        onValueChange = {
            field = it
            onQuery(it.text)
        },
        modifier = modifier
            .focusRequester(focusRequester)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            // Only reached while the keyboard is closed.
            .onDpad { key ->
                when (key) {
                    Key.DirectionUp -> true.also { onUp() }
                    Key.DirectionDown -> true.also { onDown() }
                    // The magnifier on the left is not focusable; the icons are on the right.
                    Key.DirectionLeft -> true
                    Key.DirectionRight -> true.also { onRight() }
                    Key.DirectionCenter -> true.also { keyboard?.show() }
                    else -> false
                }
            },
        singleLine = true,
        textStyle = LocalTextStyle.current.copy(
            color = Tokens.Text,
            fontSize = 26.sp,
            fontWeight = FontWeight.Medium,
        ),
        cursorBrush = SolidColor(Tokens.Accent),
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onDone() }),
        decorationBox = { text ->
            Box(
                Modifier
                    .height(48.dp)
                    .fillMaxWidth()
                    .border(
                        Tokens.FocusBorder,
                        if (focused) Tokens.Focus else Color.Transparent,
                        FieldShape,
                    )
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (field.text.isEmpty()) {
                    Text(placeholder, color = Tokens.TextSecondary, fontSize = 26.sp)
                }
                text()
            }
        },
    )
}

/**
 * The hosted results region: the grid of matches, or the message that stands in for it. The field
 * that drives it lives in [SearchBar]; [fieldFocus] lets the grid's top row return to it, and
 * [onEnter] hands the caller a way to drop focus into the grid.
 */
@Composable
fun SearchResults(
    state: SearchState,
    fieldFocus: FocusRequester,
    onEnter: (() -> Unit) -> Unit,
    onInGrid: () -> Unit,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
    onOpenTitle: (PlayableTitle) -> Unit,
    recent: List<String>,
    onRunRecent: (String) -> Unit,
    onRemoveRecent: (String) -> Unit,
    onClearRecents: () -> Unit,
) {
    val retryFocus = remember { FocusRequester() }
    // Saved, so coming back from a title restores focus.
    var position by rememberSaveable { mutableIntStateOf(0) }
    val hasResults = state.results.isNotEmpty()

    Column(Modifier.fillMaxSize().padding(top = ContentTop)) {
        when {
            hasResults -> Results(
                state,
                position = position,
                onPosition = {
                    position = it
                    onInGrid()
                },
                onEnter = onEnter,
                fieldFocus = fieldFocus,
                retryFocus = retryFocus,
                onLoadMore = onLoadMore,
                onRetry = onRetry,
                onOpenTitle = onOpenTitle,
            )
            state.failed -> {
                // The grid is not here to carry focus down, so DOWN from the bar lands on Retry.
                SideEffect { onEnter { retryFocus.requestFocus() } }
                Message("Couldn't search. Check your connection and try again.") {
                    RetryButton(retryFocus, onUp = { fieldFocus.requestFocus() }) {
                        // The button is about to go, and would take focus with it.
                        fieldFocus.requestFocus()
                        onRetry()
                    }
                }
            }
            state.query.isBlank() ->
                if (recent.isNotEmpty()) {
                    RecentSearches(
                        recent,
                        fieldFocus = fieldFocus,
                        onEnter = onEnter,
                        onRun = onRunRecent,
                        onRemove = onRemoveRecent,
                        onClear = onClearRecents,
                    )
                } else {
                    // Nothing below the bar to enter, and no chip left behind to aim at.
                    SideEffect { onEnter {} }
                    Message("Type a title to search.")
                }
            state.loading -> Message("Searching…")
            else -> Message("No results")
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Results(
    state: SearchState,
    position: Int,
    onPosition: (Int) -> Unit,
    onEnter: (() -> Unit) -> Unit,
    fieldFocus: FocusRequester,
    retryFocus: FocusRequester,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
    onOpenTitle: (PlayableTitle) -> Unit,
) {
    val titles = state.results
    val last = titles.lastIndex
    val at = position.coerceIn(0, last)
    val gridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val cardFocus = remember { FocusRequester() }
    var move by remember { mutableStateOf<Job?>(null) }
    // The poster that holds [cardFocus].
    var target by remember { mutableIntStateOf(at) }

    // Scrolls to an item if need be, and only then focuses it, as it may not have been composed.
    fun focus(item: Int, requester: FocusRequester) {
        move?.cancel()
        move = scope.launch {
            if (gridState.layoutInfo.visibleItemsInfo.none { it.index == item }) {
                gridState.scrollToItem(item)
            }
            withFrameNanos {}
            requester.requestFocus()
        }
    }

    fun goTo(index: Int) {
        target = index
        focus(index, cardFocus)
    }

    SideEffect { onEnter { goTo(at) } }
    // Asked for two rows ahead, so the next page is usually there before focus is.
    LaunchedEffect(at, titles.size) {
        if (at >= titles.size - 2 * COLUMNS) onLoadMore()
    }

    val margin = with(LocalDensity.current) { GlowRoom.toPx() }
    // Scrolls only as far as needed to keep the focused poster and its glow in view.
    val keepGlowInView = remember(margin) {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) =
                when {
                    offset < margin -> offset - margin
                    offset + size > containerSize - margin ->
                        offset + size - (containerSize - margin)
                    else -> 0f
                }
        }
    }

    CompositionLocalProvider(LocalBringIntoViewSpec provides keepGlowInView) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(COLUMNS),
            state = gridState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = Tokens.SafeH,
                end = Tokens.SafeH,
                top = GlowRoom,
                bottom = Tokens.SafeV,
            ),
            horizontalArrangement = Arrangement.spacedBy(CardGap),
            verticalArrangement = Arrangement.spacedBy(CardGap),
        ) {
            itemsIndexed(
                titles,
                key = { _, t -> "${t.summary.kind}-${t.summary.tmdbId}" },
            ) { i, title ->
                PosterCard(
                    title,
                    focusRequester = if (i == target) cardFocus else null,
                    onClick = { onOpenTitle(title) },
                    onDpad = { key ->
                        val lastRow = i / COLUMNS == last / COLUMNS
                        when (key) {
                            Key.DirectionUp ->
                                (i < COLUMNS).also { if (it) fieldFocus.requestFocus() }
                            Key.DirectionDown -> when {
                                lastRow -> true.also {
                                    if (state.failed) focus(titles.size, retryFocus)
                                }
                                // Nothing is straight below a short last row.
                                i + COLUMNS > last -> true.also { goTo(last) }
                                else -> false
                            }
                            // Focus must not wrap or escape off either side.
                            Key.DirectionLeft -> i % COLUMNS == 0
                            Key.DirectionRight -> i % COLUMNS == COLUMNS - 1 || i == last
                            else -> false
                        }
                    },
                    modifier = Modifier.onFocusChanged { if (it.isFocused) onPosition(i) },
                )
            }
            if (state.loading) {
                item(key = "loading", span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        "Loading…",
                        Modifier.fillMaxWidth(),
                        color = Tokens.TextSecondary,
                        fontSize = 24.sp,
                        textAlign = TextAlign.Center,
                    )
                }
            } else if (state.failed) {
                item(key = "retry", span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        RetryButton(retryFocus, onUp = { goTo(at) }) {
                            goTo(at)
                            onRetry()
                        }
                    }
                }
            }
        }
    }
}

/**
 * The earlier searches, each with a ✕ to forget it, and Clear all under them. Left and Right walk
 * the chips and their ✕ in order, across any wrap; Up returns to the field, Down goes to Clear all.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecentSearches(
    recent: List<String>,
    fieldFocus: FocusRequester,
    onEnter: (() -> Unit) -> Unit,
    onRun: (String) -> Unit,
    onRemove: (String) -> Unit,
    onClear: () -> Unit,
) {
    val shown = recent.take(MAX_RECENT_CHIPS)
    // A chip and then its ✕, for each search.
    val stops = remember { List(MAX_RECENT_CHIPS * 2) { FocusRequester() } }
    val clearAll = remember { FocusRequester() }

    SideEffect { onEnter { stops[0].requestFocus() } }

    fun stop(index: Int) = Modifier
        .focusRequester(stops[index])
        .onDpad { key ->
            when (key) {
                Key.DirectionUp -> fieldFocus.requestFocus()
                Key.DirectionDown -> clearAll.requestFocus()
                Key.DirectionLeft -> if (index > 0) stops[index - 1].requestFocus()
                Key.DirectionRight ->
                    if (index < shown.size * 2 - 1) stops[index + 1].requestFocus()
                else -> return@onDpad false
            }
            true
        }

    Column(
        Modifier.fillMaxSize().padding(horizontal = Tokens.SafeH, vertical = GlowRoom),
        verticalArrangement = Arrangement.spacedBy(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Recent searches", color = Tokens.TextSecondary, fontSize = 30.sp)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(CardGap, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            shown.forEachIndexed { i, query ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RecentChip(query, stop(i * 2)) {
                        // The chips are about to go, and would take focus with them.
                        fieldFocus.requestFocus()
                        onRun(query)
                    }
                    RecentChip("✕", stop(i * 2 + 1)) {
                        // Moved first, to a chip that stays: the next one slides into this place,
                        // and the last one has only the one before it. A second OK removes nothing.
                        if (shown.size == 1) {
                            fieldFocus.requestFocus()
                        } else {
                            stops[minOf(i, shown.size - 2) * 2].requestFocus()
                        }
                        onRemove(query)
                    }
                }
            }
        }
        PillButton(
            "Clear all",
            Modifier
                .focusRequester(clearAll)
                .onDpad { key ->
                    if (key == Key.DirectionUp) stops[0].requestFocus()
                    key == Key.DirectionUp || key == Key.DirectionDown ||
                        key == Key.DirectionLeft || key == Key.DirectionRight
                },
            onClick = {
                fieldFocus.requestFocus()
                onClear()
            },
        )
    }
}

/** A [PillButton] in look, but a long search is cut short so the chips stay compact. */
@Composable
private fun RecentChip(label: String, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .ringedPill(primary = false, onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 12.dp),
    ) {
        Text(
            label,
            Modifier.widthIn(max = ChipTextMax),
            color = Tokens.Text,
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The only thing to focus where it stands: Up leaves it, the other directions stay. */
@Composable
private fun RetryButton(focusRequester: FocusRequester, onUp: () -> Unit, onRetry: () -> Unit) {
    PillButton(
        "Retry",
        Modifier
            .focusRequester(focusRequester)
            .onDpad { key ->
                if (key == Key.DirectionUp) onUp()
                key == Key.DirectionUp || key == Key.DirectionDown ||
                    key == Key.DirectionLeft || key == Key.DirectionRight
            },
        onClick = onRetry,
    )
}

@Composable
private fun Message(text: String, action: @Composable () -> Unit = {}) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = Tokens.SafeH),
        verticalArrangement = Arrangement.spacedBy(40.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text, color = Tokens.Text, fontSize = 30.sp, textAlign = TextAlign.Center)
        action()
    }
}
