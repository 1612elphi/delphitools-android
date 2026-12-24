package com.delphi.delphitools.canon

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.delphi.delphitools.ui.theme.DelphiMono
import com.delphi.delphitools.ui.theme.LocalDelphiColours

private val areaText = TextStyle(fontFamily = DelphiMono, fontSize = 13.sp, lineHeight = 18.sp)

// a field lays out and draws every line, 1 s a frame at 300 kB
private const val LONG_TEXT = 40_000
private const val PIECE_LINES = 24
private const val PIECE_LENGTH = 4_000

/** [text] cut into pieces of at most [PIECE_LINES] lines, or [PIECE_LENGTH] characters where lines are longer. */
internal fun textPieces(text: String): List<String> = buildList {
    var start = 0
    var end = 0
    var lines = 0
    while (end < text.length) {
        val next = text.indexOf('\n', end)
        val stop = if (next < 0) text.length else next
        if (stop - start > PIECE_LENGTH && end == start) {
            val cut = start + PIECE_LENGTH - if (text[start + PIECE_LENGTH - 1].isHighSurrogate()) 1 else 0
            add(text.substring(start, cut))
            start = cut
            end = cut
            continue
        }
        if (++lines == PIECE_LINES || stop - start > PIECE_LENGTH) {
            add(text.substring(start, stop))
            start = stop + 1
            lines = 0
        }
        end = stop + 1
    }
    if (start < text.length) add(text.substring(start))
}

/**
 * Multi-line monospaced input, wrapping, a fixed height with its own scrolling.
 * A long text is shown line by line until a tap opens it for editing. [onValueChange] runs for typed edits only. [onEditingChange] reports whether the keyboard is up for it.
 */
@Composable
fun CanonTextArea(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    height: Dp = 200.dp,
    label: String? = null,
    onEditingChange: ((Boolean) -> Unit)? = null,
) {
    val c = LocalDelphiColours.current
    // the text as last typed, or opened by a tap
    var typed by remember { mutableStateOf<String?>(null) }
    if (value.length > LONG_TEXT && typed != value) {
        val pieces = remember(value) { textPieces(value) }
        LazyColumn(
            modifier
                .fillMaxWidth()
                .height(height)
                .background(c.muted)
                .clickable(interactionSource = null, indication = null, onClickLabel = "Edit") { typed = value }
                .semantics { if (label != null) contentDescription = label },
            contentPadding = PaddingValues(12.dp),
        ) { items(pieces) { BasicText(it, style = areaText.copy(color = c.foreground)) } }
        return
    }
    val focus = remember { FocusRequester() }
    var held by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (typed != null) focus.requestFocus() }
    BasicTextField(
        value = value,
        onValueChange = {
            typed = it
            onValueChange(it)
        },
        textStyle = areaText.copy(color = c.foreground),
        cursorBrush = SolidColor(c.primary),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .background(c.muted)
            .focusRequester(focus)
            .onFocusChanged {
                if (held && !it.isFocused) typed = null
                held = it.isFocused
                onEditingChange?.invoke(it.isFocused)
            }
            .semantics { if (label != null) contentDescription = label },
        decorationBox = { field ->
            Box(Modifier.padding(12.dp)) {
                if (value.isEmpty()) Text(placeholder, style = areaText, color = c.mutedForeground)
                field()
            }
        },
    )
}
