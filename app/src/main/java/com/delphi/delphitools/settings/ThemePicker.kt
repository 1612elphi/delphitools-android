package com.delphi.delphitools.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.delphi.delphitools.canon.CanonMetrics
import com.delphi.delphitools.canon.canonClickable
import com.delphi.delphitools.ui.theme.DelphiColours
import com.delphi.delphitools.ui.theme.LocalDelphiColours
import com.delphi.delphitools.ui.theme.ThemeStore
import com.delphi.delphitools.ui.theme.availableThemes
import com.delphi.delphitools.ui.theme.isDarkTheme
import com.delphi.delphitools.ui.theme.selectedTheme

private val swatchWidth = 44.dp
private val swatchGap = 4.dp

/** dt-ios AppearanceSettingsPage's theme row: a swatch per theme, the chosen one's name beside the title. */
@Composable
fun ThemePicker(modifier: Modifier = Modifier) {
    val haptics = LocalHapticFeedback.current
    val store = ThemeStore.of(LocalContext.current)
    val themes = availableThemes()
    val chosen = selectedTheme().id
    val dark = isDarkTheme()
    Column(modifier.padding(CanonMetrics.panelPadding, 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SettingLabel("Theme", "Set colour scheme for the entire app", Modifier.weight(1f))
            SettingDetail(selectedTheme().name)
        }
        BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup()) {
            val columns = ((maxWidth + swatchGap) / (swatchWidth + swatchGap)).toInt().coerceAtLeast(1)
            Column(verticalArrangement = Arrangement.spacedBy(swatchGap)) {
                for (row in themes.chunked(columns)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(swatchGap)) {
                        for (theme in row) {
                            ThemeSwatch(theme.name, theme.colours(dark), theme.id == chosen, Modifier.weight(1f)) {
                                if (theme.id != chosen) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                store.id = theme.id
                            }
                        }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

/** The theme's background with a dot of its primary. */
@Composable
private fun ThemeSwatch(name: String, colours: DelphiColours, isSelected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = LocalDelphiColours.current
    Box(
        modifier
            .height(40.dp)
            .canonClickable(role = Role.RadioButton, onClick = onClick)
            .semantics {
                contentDescription = name
                selected = isSelected
            }
            .background(colours.background)
            .border(CanonMetrics.frame, if (isSelected) c.foreground else c.border)
            .padding(6.dp),
        contentAlignment = Alignment.BottomEnd,
    ) { Box(Modifier.size(14.dp).background(colours.primary)) }
}
