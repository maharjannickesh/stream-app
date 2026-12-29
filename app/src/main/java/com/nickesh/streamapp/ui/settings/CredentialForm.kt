package com.nickesh.streamapp.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nickesh.streamapp.config.AppConfig
import com.nickesh.streamapp.ui.PillButton
import com.nickesh.streamapp.ui.glass
import com.nickesh.streamapp.ui.onDpad
import com.nickesh.streamapp.ui.theme.Tokens
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

private val RowShape = RoundedCornerShape(16.dp)
// The column right of the fields, where Show sits.
internal val AsideWidth = 160.dp
private const val REQUIRED = "Fill in the server URL, username, password and TMDB key first."

private enum class FieldType { URL, TEXT, PASSWORD, KEY }

/**
 * The credential fields with Save and Test connection. Edits are kept here until Save; a new
 * [saved] (from wherever it was written) replaces them. [onUp] is where Up from the top row goes.
 */
@Composable
internal fun CredentialForm(
    saved: AppConfig,
    http: OkHttpClient,
    saveLabel: String,
    showSubtitles: Boolean,
    firstFocus: FocusRequester,
    onSave: (AppConfig) -> Unit,
    modifier: Modifier = Modifier,
    onUp: (() -> Unit)? = null,
) {
    // Choosing live regions, which is done outside the form, must not drop unsaved edits.
    var draft by remember(saved.copy(liveRegions = emptyList())) { mutableStateOf(saved) }
    var status by remember { mutableStateOf<ConnectionResult?>(null) }
    var testing by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    // Down from the last field goes to Save, though Test connection is nearer its middle.
    val saveFocus = remember { FocusRequester() }

    fun edit(config: AppConfig) {
        draft = config
        // The last result was for other values.
        testing?.cancel()
        status = null
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(13.dp)) {
        Section("Account · IPTV (Xtream)")
        TextRow(
            "Server URL",
            draft.xtreamHost,
            FieldType.URL,
            focus = firstFocus,
            onUp = onUp,
        ) { edit(draft.copy(xtreamHost = it)) }
        TextRow("Username", draft.xtreamUser, FieldType.TEXT) { edit(draft.copy(xtreamUser = it)) }
        TextRow("Password", draft.xtreamPass, FieldType.PASSWORD) { edit(draft.copy(xtreamPass = it)) }
        Section("Artwork & info")
        TextRow(
            "TMDB API key",
            draft.tmdbKey,
            FieldType.KEY,
            down = if (showSubtitles) FocusRequester.Default else saveFocus,
        ) { edit(draft.copy(tmdbKey = it)) }
        if (showSubtitles) {
            Section("Subtitles · Wyzie")
            TextRow("Wyzie API key", draft.wyzieKey, FieldType.KEY) { edit(draft.copy(wyzieKey = it)) }
            ChoiceRow("Default language", languageName(draft.subtitleLang)) {
                edit(draft.copy(subtitleLang = nextLanguage(draft.subtitleLang)))
            }
            Section("Playback")
            ChoiceRow("Max quality", qualityLabel(draft.maxQuality), down = saveFocus) {
                edit(draft.copy(maxQuality = nextQuality(draft.maxQuality)))
            }
        }
        Row(
            Modifier.padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PillButton(saveLabel, Modifier.focusRequester(saveFocus), primary = true) {
                val config = draftToSave(draft, saved)
                testing?.cancel()
                if (config.isConfigured) {
                    draft = config
                    status = ConnectionResult(true, "Saved")
                    onSave(config)
                } else {
                    status = ConnectionResult(false, REQUIRED)
                }
            }
            PillButton("Test connection") {
                testing?.cancel()
                status = ConnectionResult(true, "Testing…")
                testing = scope.launch { status = testConnection(http, draft.normalized()) }
            }
            status?.let {
                Text(
                    it.message,
                    Modifier.padding(start = 12.dp),
                    color = if (it.ok) Tokens.Success else Tokens.Text,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
internal fun Section(title: String) {
    Text(
        title.uppercase(),
        Modifier.padding(top = 9.dp),
        color = Tokens.TextSecondary,
        fontSize = 18.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 2.sp,
    )
}

/** OK opens the keyboard on the value; a secret also has a Show pill to its right. */
@Composable
private fun TextRow(
    label: String,
    value: String,
    type: FieldType,
    focus: FocusRequester = remember { FocusRequester() },
    onUp: (() -> Unit)? = null,
    down: FocusRequester = FocusRequester.Default,
    onValue: (String) -> Unit,
) {
    val secret = type == FieldType.PASSWORD || type == FieldType.KEY
    var editing by remember { mutableStateOf(false) }
    var revealed by remember { mutableStateOf(false) }
    // Set when editing ends on the row itself, which then takes the focus back.
    var refocus by remember { mutableStateOf(false) }

    LaunchedEffect(refocus) {
        if (!refocus) return@LaunchedEffect
        withFrameNanos {}
        focus.requestFocus()
        refocus = false
    }

    Row(
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val row = Modifier.weight(1f)
        if (editing) {
            FieldFrame(label, row.glass(RowShape).border(Tokens.FocusBorder, Tokens.Focus, RowShape)) {
                Editor(
                    value,
                    type,
                    hidden = secret && !revealed,
                    onValue = onValue,
                    onDone = {
                        editing = false
                        refocus = true
                    },
                    onFocusLost = { editing = false },
                )
            }
        } else {
            FieldFrame(
                label,
                row
                    .focusRequester(focus)
                    .focusProperties { this.down = down }
                    .onDpad { key -> (key == Key.DirectionUp && onUp != null).also { if (it) onUp?.invoke() } }
                    .fieldFocusable { editing = true },
            ) {
                Value(
                    when {
                        value.isEmpty() -> "Not set"
                        secret && !revealed -> mask(value, showEnds = type == FieldType.KEY)
                        else -> value
                    },
                    empty = value.isEmpty(),
                )
            }
        }
        // Kept when empty, so the rows stay the same width.
        Box(Modifier.width(AsideWidth)) {
            if (secret && value.isNotEmpty()) {
                PillButton(if (revealed) "Hide" else "Show") { revealed = !revealed }
            }
        }
    }
}

/** A row whose OK steps to the next value, so nothing has to be typed. */
@Composable
private fun ChoiceRow(
    label: String,
    value: String,
    down: FocusRequester = FocusRequester.Default,
    onClick: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        FieldFrame(
            label,
            Modifier.weight(1f).focusProperties { this.down = down }.fieldFocusable(onClick),
        ) {
            Value(value, empty = false, Modifier.weight(1f))
            Text("OK to change", color = Tokens.TextSecondary, fontSize = 18.sp)
        }
        Box(Modifier.width(AsideWidth))
    }
}

@Composable
internal fun FieldFrame(
    label: String,
    modifier: Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier.fillMaxWidth().height(74.dp).padding(horizontal = 26.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            Modifier.width(260.dp),
            color = Tokens.TextSecondary,
            fontSize = 22.sp,
            fontWeight = FontWeight.SemiBold,
        )
        content()
    }
}

@Composable
private fun Value(text: String, empty: Boolean, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier,
        color = if (empty) Tokens.TextSecondary else Tokens.Text,
        fontSize = 24.sp,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/**
 * A glass row with the focus ring but, unlike tvFocusable, no growing: a row this wide would grow
 * over the pill beside it.
 */
internal fun Modifier.fieldFocusable(onClick: () -> Unit): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    this
        .onFocusChanged { focused = it.isFocused }
        .glass(RowShape)
        .border(Tokens.FocusBorder, if (focused) Tokens.Focus else Color.Transparent, RowShape)
        // As tvFocusable: a stray pointer must not leave the remote with no focus.
        .focusProperties { canFocus = true }
        .clickable(interactionSource = null, indication = null, onClick = onClick)
}

@Composable
private fun Editor(
    value: String,
    type: FieldType,
    hidden: Boolean,
    onValue: (String) -> Unit,
    onDone: () -> Unit,
    onFocusLost: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    // The cursor starts at the end, ready to add or delete.
    var field by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    var hadFocus by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        withFrameNanos {}
        focus.requestFocus()
        keyboard?.show()
    }
    BackHandler(onBack = onDone)

    BasicTextField(
        value = field,
        onValueChange = {
            field = it
            if (it.text != value) onValue(it.text)
        },
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(focus)
            .onFocusChanged {
                if (it.isFocused) hadFocus = true else if (hadFocus) onFocusLost()
            }
            // Only reached while the keyboard is closed: an open one takes the D-pad itself.
            .onDpad { key ->
                when (key) {
                    Key.DirectionUp, Key.DirectionDown -> true.also { onDone() }
                    Key.DirectionCenter -> true.also { keyboard?.show() }
                    else -> false
                }
            },
        singleLine = true,
        textStyle = LocalTextStyle.current.copy(
            color = Tokens.Text,
            fontSize = 24.sp,
            fontWeight = FontWeight.Medium,
        ),
        cursorBrush = SolidColor(Tokens.Accent),
        visualTransformation = if (hidden) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            autoCorrectEnabled = false,
            keyboardType = when (type) {
                FieldType.URL -> KeyboardType.Uri
                FieldType.TEXT -> KeyboardType.Ascii
                // Keeps the keyboard from learning or suggesting it.
                FieldType.PASSWORD, FieldType.KEY -> KeyboardType.Password
            },
            imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
    )
}
