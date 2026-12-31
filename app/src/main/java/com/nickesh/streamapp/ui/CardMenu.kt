package com.nickesh.streamapp.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nickesh.streamapp.ui.theme.Tokens

data class CardMenuItem(val label: String, val onSelect: () -> Unit)

/** The card last long-pressed, until the menu it opens takes it. */
internal var longPressOrigin: FocusRequester? = null

internal class CardMenuRequest(val title: String, val items: List<CardMenuItem>)

/** What [CardMenuHost] shows. A card's long press calls [show]. */
class CardMenuController {
    internal var request by mutableStateOf<CardMenuRequest?>(null)
        private set

    val isShowing: Boolean get() = request != null

    /** Where focus goes once the menu has closed. */
    internal var returnFocus: FocusRequester? = null

    /** Opens the menu for the item named [title]; with no [items] there is nothing to open. */
    fun show(title: String, items: List<CardMenuItem>) {
        if (items.isEmpty()) return
        returnFocus = longPressOrigin ?: returnFocus
        longPressOrigin = null
        request = CardMenuRequest(title, items)
    }

    fun dismiss() {
        request = null
    }
}

@Composable
fun rememberCardMenuController(): CardMenuController = remember { CardMenuController() }

/**
 * The OK that opened the menu is still held when the first row takes focus, and its repeats and
 * release would select that row. So OK is swallowed until it is pressed afresh.
 */
internal class FreshPressGate {
    private var open = false

    fun swallows(keyDown: Boolean, repeatCount: Int): Boolean {
        if (keyDown && repeatCount == 0) open = true
        return !open
    }
}

/**
 * The menu over a dimmed screen, or nothing. Put it last in the screen's outermost Box, so that it
 * covers the content. Focus stays inside until a row is picked or Back is pressed.
 */
@Composable
fun CardMenuHost(controller: CardMenuController, modifier: Modifier = Modifier) {
    val request = controller.request
    // Once the menu is gone, as until then it lets no focus out. A card that has since been removed
    // ignores this, and its screen places focus.
    LaunchedEffect(request) {
        if (request != null) return@LaunchedEffect
        val target = controller.returnFocus ?: return@LaunchedEffect
        controller.returnFocus = null
        withFrameNanos {}
        runCatching { target.requestFocus() }
    }
    if (request != null) {
        key(request) { CardMenu(request, controller::dismiss, modifier) }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun CardMenu(request: CardMenuRequest, dismiss: () -> Unit, modifier: Modifier) {
    val first = remember { FocusRequester() }
    val gate = remember { FreshPressGate() }
    LaunchedEffect(Unit) {
        withFrameNanos {}
        first.requestFocus()
    }
    BackHandler(onBack = dismiss)
    Box(
        modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            .onPreviewKeyEvent {
                val down = it.type == KeyEventType.KeyDown
                when (it.key) {
                    // Taken here, or Compose may spend Back on moving focus.
                    Key.Back, Key.Escape -> down.also { pressed -> if (pressed) dismiss() }
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter ->
                        gate.swallows(down, it.nativeKeyEvent.repeatCount)
                    Key.DirectionLeft, Key.DirectionRight -> true
                    else -> false
                }
            }
            .focusProperties { onExit = { cancelFocusChange() } }
            .focusGroup(),
        contentAlignment = Alignment.Center,
    ) {
        val panel = RoundedCornerShape(Tokens.PanelRadius)
        Column(
            Modifier
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                // Under the glass, which alone is too thin to read over posters.
                .background(Tokens.GlassFillStrong, panel)
                .glass(panel)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                request.title,
                Modifier.padding(start = 20.dp, bottom = 8.dp),
                color = Tokens.TextSecondary,
                fontSize = 20.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            request.items.forEachIndexed { i, item ->
                val row = RoundedCornerShape(Tokens.CardRadius)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .then(if (i == 0) Modifier.focusRequester(first) else Modifier)
                        .onDpad { key ->
                            (key == Key.DirectionUp && i == 0) ||
                                (key == Key.DirectionDown && i == request.items.lastIndex)
                        }
                        .tvFocusable(row, shadow = false) {
                            item.onSelect()
                            dismiss()
                        }
                        .padding(horizontal = 20.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(
                        item.label,
                        color = Tokens.Text,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
