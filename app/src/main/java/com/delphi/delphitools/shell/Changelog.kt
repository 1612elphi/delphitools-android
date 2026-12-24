package com.delphi.delphitools.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect

/** dt-ios Changelog: the web's changelog in a sheet. */
@Composable
fun ChangelogSheet(onDismiss: () -> Unit) {
    LaunchedEffect(Unit) { onDismiss() }
}
