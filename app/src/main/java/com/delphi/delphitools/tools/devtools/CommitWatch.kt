package com.delphi.delphitools.tools.devtools

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalDensity

/**
 * dt-ios CommitObserver, the web's `change` event: [onCommit] runs when editing ends with [text] changed. Call the
 * result with whether the field has focus; the keyboard closing also ends an edit, as Android keeps the focus then.
 */
@Composable
internal fun rememberCommitWatch(text: String, onCommit: () -> Unit): (Boolean) -> Unit {
    val latest by rememberUpdatedState(text)
    val commit by rememberUpdatedState(onCommit)
    val before = remember { arrayOfNulls<String>(1) }
    val finish = remember {
        { keeps: Boolean ->
            val changed = before[0]?.let { it != latest } ?: false
            before[0] = if (keeps && before[0] != null) latest else null
            if (changed) commit()
        }
    }
    val ime = WindowInsets.ime
    val density = LocalDensity.current
    val typing by remember(ime, density) { derivedStateOf { ime.getBottom(density) > 0 } }
    LaunchedEffect(typing) { if (!typing) finish(true) }
    return remember { { focused: Boolean -> if (focused) before[0] = before[0] ?: latest else finish(false) } }
}
