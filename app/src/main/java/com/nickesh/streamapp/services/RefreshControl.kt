package com.nickesh.streamapp.services

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nickesh.streamapp.ui.glass
import com.nickesh.streamapp.ui.onDpad
import com.nickesh.streamapp.ui.theme.Tokens
import com.nickesh.streamapp.ui.tvFocusable

/** How long a refresh toast stays up. */
internal const val REFRESH_TOAST_MS = 2500L

private const val SPIN_MS = 900

/** Refresh sits beside the collapsed magnifier only; an open or closing search has the row. */
internal fun refreshIconVisible(searchActive: Boolean, searchProgress: Float): Boolean =
    !searchActive && searchProgress == 0f

internal data class RefreshToast(val text: String, val color: Color)

internal fun refreshToast(outcome: RefreshOutcome): RefreshToast = when (outcome) {
    RefreshOutcome.UPDATED -> RefreshToast("Updated", Tokens.Success)
    RefreshOutcome.FAILED -> RefreshToast("Couldn't refresh. Try again.", Tokens.Text)
}

private val RefreshIcon: ImageVector =
    ImageVector.Builder(
        defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f,
    ).addPath(
        addPathNodes(
            "M17.65,6.35C16.2,4.9 14.21,4 12,4c-4.42,0 -7.99,3.58 -7.99,8s3.57,8 7.99,8" +
                "c3.73,0 6.84,-2.55 7.73,-6h-2.08c-0.82,2.33 -3.04,4 -5.65,4 -3.31,0 -6,-2.69 -6,-6" +
                "s2.69,-6 6,-6c1.66,0 3.14,0.69 4.22,1.78L13,11h7V4l-2.35,2.35z",
        ),
        fill = SolidColor(Color.White),
    ).build()

/**
 * A glass circle of [size] that matches the collapsed magnifier. While [refreshing] its icon turns
 * teal and spins; under [reduceMotion] it is only tinted.
 */
@Composable
fun RefreshButton(
    size: Dp,
    refreshing: Boolean,
    reduceMotion: Boolean,
    focusRequester: FocusRequester,
    onDpad: (Key) -> Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val angle = if (refreshing && !reduceMotion) spinAngle() else remember { mutableFloatStateOf(0f) }
    Box(modifier.size(size).glass(CircleShape)) {
        Box(
            Modifier
                .fillMaxSize()
                .focusRequester(focusRequester)
                .onDpad(onDpad)
                .tvFocusable(CircleShape, shadow = false, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                RefreshIcon,
                contentDescription = "Refresh",
                // The angle is read in the layer block, so each frame only redraws.
                Modifier.size(30.dp).graphicsLayer { rotationZ = angle.value },
                colorFilter = ColorFilter.tint(if (refreshing) Tokens.Teal else Tokens.Text),
            )
        }
    }
}

@Composable
private fun spinAngle(): State<Float> =
    rememberInfiniteTransition(label = "refreshSpin").animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(SPIN_MS, easing = LinearEasing)),
        label = "refreshAngle",
    )

/** The glass toast that says how a refresh went, ringed in [ring] if given; it takes no focus. */
@Composable
internal fun RefreshToastView(toast: RefreshToast, modifier: Modifier = Modifier, ring: Color? = null) {
    val shape = RoundedCornerShape(Tokens.ButtonRadius)
    Box(
        modifier
            // Under the glass, which alone is too thin to read over posters.
            .background(Tokens.GlassFillStrong, shape)
            .glass(shape)
            // Drawn over the glass's hairline.
            .then(if (ring != null) Modifier.border(2.dp, ring, shape) else Modifier)
            .padding(horizontal = 28.dp, vertical = 12.dp),
    ) {
        Text(toast.text, color = toast.color, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
    }
}
