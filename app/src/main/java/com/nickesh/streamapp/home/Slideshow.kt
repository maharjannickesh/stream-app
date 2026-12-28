package com.nickesh.streamapp.home

import androidx.compose.animation.Crossfade
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.SubcomposeAsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import com.nickesh.streamapp.data.PlayableTitle
import com.nickesh.streamapp.data.TitleDetails
import com.nickesh.streamapp.data.TitleSummary
import com.nickesh.streamapp.ui.Artwork
import com.nickesh.streamapp.ui.NO_DESCRIPTION
import com.nickesh.streamapp.ui.glass
import com.nickesh.streamapp.ui.onDpad
import com.nickesh.streamapp.ui.theme.Tokens
import com.nickesh.streamapp.ui.tvFocusable
import java.util.Locale

val SlideshowHeight = 1080.dp * Tokens.HeroFraction
private const val CROSSFADE_MS = 800
private val RingInset = 9.dp

/** Year, genre and rating, then whatever [extra] adds; unknown parts are left out. */
internal fun factsLine(t: TitleSummary, vararg extra: String?): String =
    listOfNotNull(
        t.year,
        t.genres.firstOrNull(),
        t.rating?.let { String.format(Locale.US, "★ %.1f", it) },
        *extra,
    ).joinToString("  ·  ")

/** The top three quarters: trending titles, crossfading behind a fixed pair of buttons. */
@OptIn(ExperimentalAnimationApi::class)
@Composable
fun Slideshow(
    slides: List<PlayableTitle>,
    index: Int,
    details: Map<TitleKey, TitleDetails>,
    reduceMotion: Boolean,
    playFocus: FocusRequester,
    onPlay: (PlayableTitle) -> Unit,
    onMore: (PlayableTitle) -> Unit,
    onStep: (Int) -> Unit,
    onFocused: () -> Unit,
    onUp: () -> Unit,
    onDown: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxWidth().height(SlideshowHeight)) {
        val current = slides.getOrNull(index)
        if (current == null) {
            Text(
                "Nothing trending right now.",
                Modifier.align(Alignment.Center),
                color = Tokens.TextSecondary,
                fontSize = 28.sp,
            )
            return@Box
        }
        PreloadLogos(slides.mapNotNull { details[it.key]?.logoUrl })
        // Holds the title, not its slot: a refresh can reorder the list, and the outgoing slide
        // must keep showing what it showed.
        updateTransition(current, label = "slide").Crossfade(
            animationSpec = if (reduceMotion) snap() else tween(CROSSFADE_MS),
            contentKey = { it.key },
        ) { shown -> Slide(shown, details[shown.key]?.logoUrl) }
        // The buttons sit outside the crossfade so that focus survives a slide change.
        Row(
            Modifier
                .offset(x = Tokens.SafeH, y = 664.dp)
                .onFocusChanged { if (it.hasFocus) onFocused() },
            horizontalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            SlideButton(
                "▶  Play",
                primary = true,
                modifier = Modifier.focusRequester(playFocus).onDpad { key ->
                    when (key) {
                        Key.DirectionLeft -> true.also { onStep(-1) }
                        Key.DirectionUp -> true.also { onUp() }
                        Key.DirectionDown -> true.also { onDown() }
                        else -> false
                    }
                },
            ) { onPlay(current) }
            SlideButton(
                "More info",
                primary = false,
                modifier = Modifier.onDpad { key ->
                    when (key) {
                        Key.DirectionRight -> true.also { onStep(1) }
                        Key.DirectionUp -> true.also { onUp() }
                        Key.DirectionDown -> true.also { onDown() }
                        else -> false
                    }
                },
            ) { onMore(current) }
        }
        Row(
            Modifier.align(Alignment.TopEnd).offset(x = -Tokens.SafeH, y = 692.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            repeat(slides.size) { dot ->
                Box(
                    Modifier.size(14.dp).background(
                        if (dot == index) Tokens.Text else Tokens.Text.copy(alpha = 0.3f),
                        CircleShape,
                    ),
                )
            }
        }
    }
}

/** Fetches the logo images ahead of their slides, so the text title does not flash first. */
@Composable
private fun PreloadLogos(urls: List<String>) {
    val context = LocalContext.current
    LaunchedEffect(urls) {
        urls.forEach { context.imageLoader.enqueue(ImageRequest.Builder(context).data(it).build()) }
    }
}

@Composable
private fun Slide(title: PlayableTitle, logoUrl: String?) {
    val summary = title.summary
    Box(Modifier.fillMaxSize()) {
        Artwork(summary.backdropUrl, Modifier.fillMaxSize())
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(
                    0f to Tokens.Background.copy(alpha = 0.95f),
                    0.35f to Tokens.Background.copy(alpha = 0.7f),
                    0.7f to Color.Transparent,
                ),
            ),
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0.55f to Color.Transparent,
                    0.93f to Tokens.Background,
                ),
            ),
        )
        Column(
            Modifier
                .height(644.dp)
                .padding(start = Tokens.SafeH)
                .width(820.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.Bottom),
        ) {
            Text(
                "TRENDING TODAY",
                color = Tokens.TextSecondary,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 3.sp,
            )
            SlideTitle(summary.title, logoUrl)
            Text(factsLine(summary), color = Tokens.TextSecondary, fontSize = 24.sp)
            Text(
                summary.overview ?: NO_DESCRIPTION,
                color = Tokens.Text,
                fontSize = 24.sp,
                lineHeight = 34.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SlideTitle(title: String, logoUrl: String?) {
    val text = @Composable {
        Text(
            title,
            color = Tokens.Text,
            fontSize = 64.sp,
            lineHeight = 72.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
    if (logoUrl == null) {
        text()
    } else {
        SubcomposeAsyncImage(
            model = logoUrl,
            contentDescription = title,
            modifier = Modifier.widthIn(max = 520.dp).heightIn(max = 150.dp),
            alignment = Alignment.BottomStart,
            contentScale = ContentScale.Fit,
            loading = { text() },
            error = { text() },
        )
    }
}

/**
 * A pill whose fill is inset from the focus ring. Focusing darkens that gap, so the ring stands
 * clear of the fill even on the near-white Play button.
 */
@Composable
private fun SlideButton(
    label: String,
    primary: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val outer = RoundedCornerShape(Tokens.ButtonRadius + RingInset)
    val pill = RoundedCornerShape(Tokens.ButtonRadius)
    Box(
        modifier
            .onFocusChanged { focused = it.isFocused }
            .tvFocusable(outer, onClick)
            .background(if (focused) Tokens.Background else Color.Transparent, outer)
            .padding(RingInset)
            .then(if (primary) Modifier.background(Tokens.Accent, pill) else Modifier.glass(pill))
            .padding(horizontal = 36.dp, vertical = 12.dp),
    ) {
        Text(
            label,
            color = if (primary) Tokens.AccentInk else Tokens.Text,
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}
