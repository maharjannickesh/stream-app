package com.nickesh.streamapp.ui

import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import com.nickesh.streamapp.ui.theme.Tokens

/**
 * The one focus style: slightly larger, white focus ring and a soft glow. OK clicks. Put focus
 * requesters and key handlers before this in the chain.
 */
fun Modifier.tvFocusable(onClick: () -> Unit): Modifier =
    tvFocusable(RoundedCornerShape(12.dp), onClick = onClick)

/**
 * As above, with the ring and glow following [shape]. [shadow] is the elevation glow, which falls
 * mostly below the shape; a caller that draws its own glow turns it off.
 */
fun Modifier.tvFocusable(shape: Shape, shadow: Boolean = true, onClick: () -> Unit): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) Tokens.FocusScale else 1f,
        animationSpec = tween(Tokens.FocusMs, easing = EaseOut),
        label = "focusScale",
    )
    this
        .onFocusChanged { focused = it.isFocused }
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
            this.shape = shape
            shadowElevation = if (focused && shadow) 24.dp.toPx() else 0f
            ambientShadowColor = Tokens.Focus
            spotShadowColor = Tokens.Focus
        }
        .border(Tokens.FocusBorder, if (focused) Tokens.Focus else Color.Transparent, shape)
        // Focusable in touch mode too, or a stray pointer would leave the remote with no focus.
        .focusProperties { canFocus = true }
        .clickable(interactionSource = null, indication = null, onClick = onClick)
}

/** D-pad presses seen before focus moves; return true from [handle] to keep focus where it is. */
fun Modifier.onDpad(handle: (Key) -> Boolean): Modifier =
    onPreviewKeyEvent { it.type == KeyEventType.KeyDown && handle(it.key) }
