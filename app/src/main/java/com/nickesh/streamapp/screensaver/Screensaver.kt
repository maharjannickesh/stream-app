package com.nickesh.streamapp.screensaver

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.imageLoader
import coil.request.ImageRequest
import com.nickesh.streamapp.data.PlayableTitle
import com.nickesh.streamapp.data.TitleSummary
import com.nickesh.streamapp.home.factsLine
import com.nickesh.streamapp.ui.Artwork
import com.nickesh.streamapp.ui.theme.Tokens
import kotlinx.coroutines.delay

private const val SLIDE_MS = 5_000L
private const val CROSSFADE_MS = 800
private const val ZOOM_TO = 1.06f

private val TitleSummary.artworkUrl: String? get() = backdropUrl ?: posterUrl

/**
 * One trending title at a time over the whole screen. It takes no focus and reads no keys: the
 * activity does that, so whatever was focused underneath still is afterwards.
 */
@OptIn(ExperimentalAnimationApi::class)
@Composable
fun Screensaver(
    titles: List<PlayableTitle>,
    index: Int,
    reduceMotion: Boolean,
    onAdvance: () -> Unit,
    onDismiss: () -> Unit,
) {
    val current = titles.getOrNull(index) ?: return
    // For a system that reports Back as a gesture, with no key.
    BackHandler(onBack = onDismiss)

    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    val context = LocalContext.current
    LaunchedEffect(index) {
        titles[nextSlideIndex(index, titles.size)].summary.artworkUrl?.let {
            context.imageLoader.enqueue(ImageRequest.Builder(context).data(it).build())
        }
        delay(SLIDE_MS)
        onAdvance()
    }

    val alpha = remember { Animatable(if (reduceMotion) 1f else 0f) }
    LaunchedEffect(Unit) { alpha.animateTo(1f, tween(CROSSFADE_MS)) }

    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { this.alpha = alpha.value }
            .clipToBounds()
            .background(Tokens.Background),
    ) {
        updateTransition(current, label = "screensaver").Crossfade(
            animationSpec = if (reduceMotion) snap() else tween(CROSSFADE_MS),
            contentKey = { it.summary.kind to it.summary.tmdbId },
        ) { shown -> Slide(shown.summary, reduceMotion) }
    }
}

@Composable
private fun Slide(summary: TitleSummary, reduceMotion: Boolean) {
    val zoom = remember { Animatable(1f) }
    if (!reduceMotion) {
        LaunchedEffect(Unit) {
            // Still moving while it fades out.
            zoom.animateTo(ZOOM_TO, tween(SLIDE_MS.toInt() + CROSSFADE_MS, easing = LinearEasing))
        }
    }
    Box(Modifier.fillMaxSize()) {
        Artwork(
            summary.artworkUrl,
            // Read while drawing, so a frame of the zoom recomposes nothing.
            Modifier.fillMaxSize().graphicsLayer {
                scaleX = zoom.value
                scaleY = zoom.value
            },
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0.6f to Color.Transparent,
                    1f to Tokens.Background.copy(alpha = 0.9f),
                ),
            ),
        )
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .padding(start = Tokens.SafeH, bottom = Tokens.SafeV)
                .width(900.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                summary.title,
                color = Tokens.Text,
                fontSize = 64.sp,
                lineHeight = 72.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(factsLine(summary), color = Tokens.TextSecondary, fontSize = 24.sp)
        }
    }
}
