package com.delphi.delphitools.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.delphi.delphitools.R
import com.delphi.delphitools.canon.CanonButton
import com.delphi.delphitools.canon.CanonGrid
import com.delphi.delphitools.canon.CanonHeading
import com.delphi.delphitools.canon.CanonMenuCell
import com.delphi.delphitools.canon.CanonMetrics
import com.delphi.delphitools.canon.CanonNumberField
import com.delphi.delphitools.canon.CanonRowLabel
import com.delphi.delphitools.canon.CanonRows
import com.delphi.delphitools.canon.CanonSegmented
import com.delphi.delphitools.canon.CanonSlider
import com.delphi.delphitools.canon.CanonSwitch
import com.delphi.delphitools.canon.LocalCanonRowLabel
import com.delphi.delphitools.canon.canonClickable
import com.delphi.delphitools.canon.pencil
import com.delphi.delphitools.ui.theme.CanonText
import com.delphi.delphitools.ui.theme.LocalDelphiColours
import kotlin.math.roundToInt

/** Room for a segmented control beside its label. */
internal val LocalSettingsWide = compositionLocalOf { false }

private val maxListWidth = 720.dp

/** dt-ios SettingsPage: flat rows on hairlines, scrolling. */
@Composable
internal fun SettingsPage(content: @Composable ColumnScope.() -> Unit) {
    val c = LocalDelphiColours.current
    BoxWithConstraints(Modifier.fillMaxSize().background(c.muted)) {
        CompositionLocalProvider(LocalSettingsWide provides (maxWidth > 560.dp)) {
            Column(
                Modifier
                    .fillMaxSize()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(start = CanonMetrics.panelPadding, end = CanonMetrics.panelPadding, bottom = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CanonRows(Modifier.widthIn(max = maxListWidth).background(c.border).padding(CanonMetrics.hairline), framed = false, content = content)
            }
        }
    }
}

/** A row's title over its muted explanation. */
@Composable
internal fun SettingLabel(title: String, subtitle: String? = null, modifier: Modifier = Modifier, colour: Color = LocalDelphiColours.current.foreground) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = CanonText.body, color = colour)
        if (subtitle != null) Text(subtitle, style = CanonText.caption, color = LocalDelphiColours.current.mutedForeground)
    }
}

/** The kit's plain row: the whole row takes the touch. */
@Composable
internal fun SettingRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) = Row(
    modifier
        .fillMaxWidth()
        .background(LocalDelphiColours.current.card)
        .heightIn(min = CanonMetrics.rowHeight)
        .padding(horizontal = CanonMetrics.panelPadding, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
    content = content,
)

@Composable
internal fun SettingSwitch(title: String, subtitle: String? = null, setting: Setting<Boolean>) =
    SettingSwitch(title, subtitle, setting.value) { setting.value = it }

@Composable
internal fun SettingSwitch(title: String, subtitle: String? = null, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val haptics = LocalHapticFeedback.current
    val change = { on: Boolean ->
        haptics.performHapticFeedback(if (on) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
        onChange(on)
    }
    SettingRow(Modifier.toggleable(checked, null, null, enabled, Role.Switch, change)) {
        SettingLabel(title, subtitle, Modifier.weight(1f))
        CanonSwitch(checked, Modifier.clearAndSetSemantics {}, enabled, change)
    }
}

/** Up to four options are segments, more are a menu. */
@Composable
internal fun <T> SettingChoice(title: String, subtitle: String? = null, selected: T, options: List<Pair<T, String>>, onSelect: (T) -> Unit) {
    val c = LocalDelphiColours.current
    val haptics = LocalHapticFeedback.current
    val index = options.indexOfFirst { it.first == selected }
    val names = options.map { it.second }
    val select = { picked: Int ->
        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        onSelect(options[picked].first)
    }
    val wide = LocalSettingsWide.current
    if (options.size <= 4 && !wide) {
        Column(Modifier.background(c.border), verticalArrangement = Arrangement.spacedBy(CanonMetrics.hairline)) {
            SettingRow { SettingLabel(title, subtitle, Modifier.weight(1f)) }
            CanonSegmented(names, index, onSelect = select)
        }
        return
    }
    Row(Modifier.height(IntrinsicSize.Min).background(c.border), horizontalArrangement = Arrangement.spacedBy(CanonMetrics.hairline)) {
        SettingRow(Modifier.weight(1f).fillMaxHeight()) { SettingLabel(title, subtitle, Modifier.weight(1f)) }
        if (options.size > 4) {
            CanonMenuCell(names, index.takeIf { it >= 0 }, select, Modifier.widthIn(max = 180.dp).fillMaxHeight(), label = title)
        } else {
            CanonSegmented(names, index, Modifier.width(84.dp * options.size).fillMaxHeight(), onSelect = select)
        }
    }
}

@Composable
internal fun SettingChoice(title: String, subtitle: String? = null, setting: Setting<String>, options: List<Pair<String, String>>) =
    SettingChoice(title, subtitle, setting.value, options) { setting.value = it }

/** The setting one step below [range] is automatic. */
internal fun sliderValue(position: Float, range: IntRange): Int? = position.roundToInt().takeIf { it >= range.first }

/** A number with an automatic value below its range. */
@Composable
internal fun SettingSlider(title: String, subtitle: String? = null, setting: Setting<Int?>, range: IntRange, step: Int = 1) {
    val c = LocalDelphiColours.current
    val automatic = range.first - step
    val slider: @Composable (Modifier) -> Unit = { modifier ->
        CompositionLocalProvider(LocalCanonRowLabel provides remember(title) { CanonRowLabel(title) }) {
            CanonSlider(
                (setting.value ?: automatic).toFloat(),
                { setting.value = sliderValue(it, range) },
                modifier,
                range = automatic.toFloat()..range.last.toFloat(),
                step = step.toFloat(),
                readout = setting.value?.toString() ?: "Auto",
            )
        }
    }
    if (LocalSettingsWide.current) {
        Row(Modifier.height(IntrinsicSize.Min).background(c.border), horizontalArrangement = Arrangement.spacedBy(CanonMetrics.hairline)) {
            SettingRow(Modifier.weight(1f).fillMaxHeight()) { SettingLabel(title, subtitle, Modifier.weight(1f)) }
            slider(Modifier.width(336.dp).fillMaxHeight())
        }
    } else {
        Column(Modifier.background(c.border), verticalArrangement = Arrangement.spacedBy(CanonMetrics.hairline)) {
            SettingRow { SettingLabel(title, subtitle, Modifier.weight(1f)) }
            slider(Modifier.fillMaxWidth())
        }
    }
}

@Composable
internal fun SettingCount(title: String, subtitle: String? = null, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    Row(
        Modifier.height(IntrinsicSize.Min).background(LocalDelphiColours.current.border),
        horizontalArrangement = Arrangement.spacedBy(CanonMetrics.hairline),
    ) {
        SettingRow(Modifier.weight(1f).fillMaxHeight()) { SettingLabel(title, subtitle, Modifier.weight(1f)) }
        CanonNumberField(value, onChange, Modifier.width(168.dp).fillMaxHeight(), range = range, label = title)
    }
}

@Composable
internal fun SettingDetail(text: String, modifier: Modifier = Modifier) =
    Text(text, style = CanonText.subheadline, color = LocalDelphiColours.current.mutedForeground, textAlign = TextAlign.End, modifier = modifier)

@Composable
internal fun SettingInfo(title: String, value: String) = SettingRow(Modifier.semantics(mergeDescendants = true) {}) {
    SettingLabel(title, modifier = Modifier.weight(1f))
    SettingDetail(value)
}

/** Opens a page. */
@Composable
internal fun SettingLink(title: String, subtitle: String? = null, detail: String? = null, onClick: () -> Unit) {
    SettingRow(Modifier.canonClickable(onClick = onClick)) {
        SettingLabel(title, subtitle, Modifier.weight(1f))
        if (detail != null) SettingDetail(detail, Modifier.widthIn(max = 140.dp))
        Icon(pencil(R.drawable.pencil_chevron_right), null, tint = LocalDelphiColours.current.mutedForeground, modifier = Modifier.size(14.dp))
    }
}

@Composable
internal fun SettingAction(title: String, subtitle: String? = null, destructive: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val c = LocalDelphiColours.current
    SettingRow(Modifier.canonClickable(enabled, onClick = onClick)) {
        SettingLabel(title, subtitle, Modifier.weight(1f).alpha(if (enabled) 1f else 0.4f), if (destructive) c.destructive else c.foreground)
    }
}

/** dt-ios SettingsPicker: pictures to pick from, the chosen one framed. */
@Composable
internal fun SettingsPicker(
    choices: List<Pair<String, String>>,
    selected: String,
    minimumWidth: Dp = 150.dp,
    onSelect: (String) -> Unit,
    art: @Composable (String) -> Unit,
) {
    val c = LocalDelphiColours.current
    val haptics = LocalHapticFeedback.current
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val state = rememberLazyGridState(remember { choices.indexOfFirst { it.first == selected }.coerceAtLeast(0) })
    LazyVerticalGrid(
        GridCells.Adaptive(minimumWidth),
        Modifier.fillMaxSize().background(c.muted),
        state,
        PaddingValues(start = 20.dp, top = 20.dp, end = 20.dp, bottom = 20.dp + bottom),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        items(choices, key = { it.first }) { (id, label) ->
            val isSelected = id == selected
            Column(
                Modifier
                    .canonClickable(role = Role.RadioButton) {
                        if (!isSelected) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        onSelect(id)
                    }
                    .semantics { this.selected = isSelected },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(64.dp)
                        .background(c.card)
                        .clipToBounds()
                        .border(if (isSelected) CanonMetrics.frame else CanonMetrics.hairline, if (isSelected) c.foreground else c.border),
                    contentAlignment = Alignment.Center,
                    propagateMinConstraints = false,
                ) { art(id) }
                Text(
                    label,
                    style = CanonText.caption.copy(fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal),
                    color = if (isSelected) c.foreground else c.mutedForeground,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** A question with Cancel and one [verb]. */
@Composable
internal fun ConfirmDialog(title: String, message: String?, verb: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val c = LocalDelphiColours.current
    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.width(320.dp).background(c.border).padding(CanonMetrics.frame), verticalArrangement = Arrangement.spacedBy(CanonMetrics.hairline)) {
            CanonHeading(title)
            if (message != null) SettingRow { Text(message, style = CanonText.body, color = c.foreground) }
            CanonGrid {
                CanonButton("Cancel", Modifier.weight(1f).fillMaxHeight(), onClick = onDismiss)
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .heightIn(min = CanonMetrics.controlHeight)
                        .canonClickable {
                            onDismiss()
                            onConfirm()
                        }
                        .background(c.destructive)
                        .semantics { contentDescription = verb },
                    contentAlignment = Alignment.Center,
                ) { Text(verb, style = CanonText.bodySemibold, color = c.background, modifier = Modifier.clearAndSetSemantics {}) }
            }
        }
    }
}
