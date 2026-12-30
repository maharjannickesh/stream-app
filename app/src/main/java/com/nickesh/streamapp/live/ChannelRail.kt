package com.nickesh.streamapp.live

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nickesh.streamapp.data.Channel
import com.nickesh.streamapp.data.LiveNaming
import com.nickesh.streamapp.data.NowPlaying
import com.nickesh.streamapp.data.Region
import com.nickesh.streamapp.ui.RingInset
import com.nickesh.streamapp.ui.glass
import com.nickesh.streamapp.ui.onDpad
import com.nickesh.streamapp.ui.ringedPill
import com.nickesh.streamapp.ui.theme.Tokens
import com.nickesh.streamapp.ui.tvFocusable

// A rail is a preview; See all has the rest.
private const val RAIL_LIMIT = 10

// Space around the cards so the focus ring is not cut off flat by the row's bounds.
private val GlowRoom = 16.dp

/** One kind of content: its name, "See all", and a row of channels. */
@Composable
fun ChannelRail(
    title: String,
    channels: List<Channel>,
    onFocusChannel: (Channel) -> Unit,
    onClickChannel: (Channel) -> Unit,
    onSeeAll: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    entryFocus: FocusRequester = remember { FocusRequester() },
    onFocused: () -> Unit = {},
    onUp: () -> Unit = {},
    onDown: () -> Unit = {},
    limit: Int = RAIL_LIMIT,
    nowPlayingFor: (Channel) -> NowPlaying? = { null },
    previewUrl: ((Channel) -> String)? = null,
) {
    val shown = channels.take(limit)
    Rail(title, shown, { it.streamId }, onSeeAll, modifier, entryFocus, onFocused, onUp, onDown) {
            channel, cardModifier ->
        ChannelCard(
            channel,
            nowPlaying = nowPlayingFor(channel),
            onFocus = { onFocusChannel(channel) },
            onClick = { onClickChannel(channel) },
            modifier = cardModifier,
            previewUrl = previewUrl,
        )
    }
}

/** The regions, each a tile of flag, code and name. */
@Composable
fun CountryRail(
    countries: List<Region>,
    onOpen: (Region) -> Unit,
    onSeeAll: () -> Unit,
    modifier: Modifier = Modifier,
    entryFocus: FocusRequester = remember { FocusRequester() },
    onFocused: () -> Unit = {},
    onUp: () -> Unit = {},
    onDown: () -> Unit = {},
) {
    val shown = countries.take(RAIL_LIMIT)
    Rail("Countries", shown, { it.code }, onSeeAll, modifier, entryFocus, onFocused, onUp, onDown) {
            region, cardModifier ->
        CountryCard(region, cardModifier) { onOpen(region) }
    }
}

@Composable
private fun CountryCard(region: Region, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(Tokens.CardRadius)
    Column(
        modifier
            .size(220.dp, 150.dp)
            .tvFocusable(shape, shadow = false, onClick = onClick)
            .glass(shape)
            .padding(12.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(LiveNaming.flag(region.code), color = Tokens.Text, fontSize = 40.sp)
        Text(
            region.code,
            color = Tokens.Text,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            region.name,
            color = Tokens.TextSecondary,
            fontSize = 18.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * A titled row, after the Movies and Series rails. [entryFocus] lands on the card last focused. Up
 * from a card goes to "See all" if there is one; [onUp] and [onDown] leave the rail.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun <T> Rail(
    title: String,
    items: List<T>,
    key: (T) -> Any,
    onSeeAll: (() -> Unit)?,
    modifier: Modifier,
    entryFocus: FocusRequester,
    onFocused: () -> Unit,
    onUp: () -> Unit,
    onDown: () -> Unit,
    card: @Composable (T, Modifier) -> Unit,
) {
    var last by rememberSaveable { mutableIntStateOf(0) }
    val seeAllFocus = remember { FocusRequester() }
    val entry = last.coerceIn(0, maxOf(0, items.lastIndex))
    val edge = with(LocalDensity.current) { Tokens.SafeH.toPx() }
    // Scrolls only as far as needed to keep the focused card inside the safe area.
    val keepInSafeArea = remember(edge) {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) =
                when {
                    offset < edge -> offset - edge
                    offset + size > containerSize - edge -> offset + size - (containerSize - edge)
                    else -> 0f
                }
        }
    }
    Column(modifier.onFocusChanged { if (it.hasFocus) onFocused() }) {
        Row(
            Modifier.padding(start = Tokens.SafeH).height(48.dp + RingInset),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                title,
                color = Tokens.Text,
                fontSize = 26.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.5.sp,
            )
            if (onSeeAll != null) {
                Box(
                    Modifier
                        .focusRequester(seeAllFocus)
                        .onDpad { pressed ->
                            when (pressed) {
                                Key.DirectionUp -> true.also { onUp() }
                                Key.DirectionDown -> true.also { entryFocus.requestFocus() }
                                // Nothing is beside it.
                                Key.DirectionLeft, Key.DirectionRight -> true
                                else -> false
                            }
                        }
                        .ringedPill(primary = false, onClick = onSeeAll)
                        .height(48.dp - RingInset)
                        .padding(horizontal = 18.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("See all →", color = Tokens.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        CompositionLocalProvider(LocalBringIntoViewSpec provides keepInSafeArea) {
            LazyRow(
                contentPadding = PaddingValues(
                    start = Tokens.SafeH,
                    end = Tokens.SafeH,
                    top = GlowRoom,
                    bottom = 24.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                itemsIndexed(items, key = { _, item -> key(item) }) { i, item ->
                    card(
                        item,
                        Modifier
                            .then(if (i == entry) Modifier.focusRequester(entryFocus) else Modifier)
                            .onFocusChanged { if (it.isFocused) last = i }
                            .onDpad { pressed ->
                                when (pressed) {
                                    Key.DirectionUp -> true.also {
                                        if (onSeeAll != null) seeAllFocus.requestFocus() else onUp()
                                    }
                                    Key.DirectionDown -> true.also { onDown() }
                                    // Focus must not escape off either end of the row.
                                    Key.DirectionLeft -> i == 0
                                    Key.DirectionRight -> i == items.lastIndex
                                    else -> false
                                }
                            },
                    )
                }
            }
        }
    }
}
