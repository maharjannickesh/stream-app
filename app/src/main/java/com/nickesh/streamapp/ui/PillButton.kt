package com.nickesh.streamapp.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nickesh.streamapp.ui.theme.Tokens

val RingInset = 9.dp

/**
 * A pill whose fill is inset from the focus ring. Focusing darkens that gap, so the ring stands
 * clear of the fill even on the near-white [primary] one. Size and padding modifiers that follow
 * apply to the fill, which the ring surrounds by [RingInset].
 */
fun Modifier.ringedPill(primary: Boolean, onClick: () -> Unit): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    val outer = RoundedCornerShape(Tokens.ButtonRadius + RingInset)
    val pill = RoundedCornerShape(Tokens.ButtonRadius)
    this
        .onFocusChanged { focused = it.isFocused }
        .tvFocusable(outer, onClick)
        .background(if (focused) Tokens.Background else Color.Transparent, outer)
        .padding(RingInset)
        .then(if (primary) Modifier.background(Tokens.Accent, pill) else Modifier.glass(pill))
}

@Composable
fun PillButton(
    label: String,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .ringedPill(primary, onClick)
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
