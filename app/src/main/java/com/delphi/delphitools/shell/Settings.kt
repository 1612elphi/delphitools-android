package com.delphi.delphitools.shell

import android.animation.ValueAnimator
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.delphi.delphitools.R
import com.delphi.delphitools.canon.CanonMetrics
import com.delphi.delphitools.canon.LayoutBackDismiss
import com.delphi.delphitools.canon.canonClickable
import com.delphi.delphitools.canon.pencil
import com.delphi.delphitools.settings.AppearanceSettings
import com.delphi.delphitools.settings.CategoryOrderPage
import com.delphi.delphitools.settings.ColourSettings
import com.delphi.delphitools.settings.DataSettings
import com.delphi.delphitools.settings.HeroArtPage
import com.delphi.delphitools.settings.HomeSettings
import com.delphi.delphitools.settings.LanguagePage
import com.delphi.delphitools.settings.OutputSettings
import com.delphi.delphitools.settings.PasswordDefaultsPage
import com.delphi.delphitools.settings.SavedPalettesPage
import com.delphi.delphitools.settings.SettingInfo
import com.delphi.delphitools.settings.SettingLink
import com.delphi.delphitools.settings.SettingRow
import com.delphi.delphitools.settings.SettingsCodePage
import com.delphi.delphitools.settings.SettingsPage
import com.delphi.delphitools.settings.SettingsScanPage
import com.delphi.delphitools.settings.SettingsSub
import com.delphi.delphitools.settings.StartPagePage
import com.delphi.delphitools.settings.SystemSettings
import com.delphi.delphitools.settings.ToolSettings
import com.delphi.delphitools.settings.WhisperPage
import com.delphi.delphitools.ui.theme.CanonText
import com.delphi.delphitools.ui.theme.LocalDelphiColours

/** dt-ios SettingsView.Tab; [id] is the value of the debug extra `settings`. */
enum class SettingsTab(val id: String, val title: String) {
    Appearance("appearance", "Appearance"),
    Home("home", "Home"),
    Colour("colour", "Colour"),
    Output("output", "Output"),
    Tools("tools", "Tools"),
    Data("data", "Privacy & data"),
    System("system", "System"),
    About("about", "About");

    companion object {
        internal val rows = entries.chunked(4)
        fun of(id: String?) = entries.firstOrNull { it.id == id } ?: Appearance
    }
}

private val tabGap = 2.dp

// 720 dp rows, padded
private val sheetWidth = 752.dp
private val title = CanonText.title2.copy(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic, fontSize = 22.sp)

// larger text truncates titles
private const val MAX_TAB_SCALE = 1.3f

/** dt-ios SettingsView: the web's property sheet, two rows of tabs over the chosen tab's rows; a row's page opens over them. */
@Composable
internal fun SettingsPane(initialTab: SettingsTab = SettingsTab.Appearance, onDismiss: () -> Unit) {
    val c = LocalDelphiColours.current
    var tab by rememberSaveable { mutableStateOf(initialTab) }
    var sub by rememberSaveable { mutableStateOf<SettingsSub?>(null) }
    var scanned by rememberSaveable { mutableStateOf<String?>(null) }
    var changelog by rememberSaveable { mutableStateOf(false) }
    var welcome by rememberSaveable { mutableStateOf(false) }
    val sheetInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)
    val back = remember { Animatable(0f) }
    val subBack = remember { Animatable(0f) }
    val tabs = rememberSaveableStateHolder()
    val covered = sub != null || changelog || welcome
    val open = { page: SettingsSub -> sub = page }
    val close = { sub = null }
    LayoutBackDismiss(!covered, back) { onDismiss() }
    LayoutBackDismiss(sub != null, subBack) {
        close()
        subBack.snapTo(0f)
    }
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                scaleX = 1f - 0.1f * back.value
                scaleY = 1f - 0.1f * back.value
                alpha = 1f - 0.5f * back.value
            }
            .background(c.muted),
    ) {
        Column(Modifier.windowInsetsPadding(sheetInsets).then(if (covered) Modifier.clearAndSetSemantics {} else Modifier), horizontalAlignment = Alignment.CenterHorizontally) {
            SheetHeader(tab, onDismiss)
            SheetTabs(tab) { tab = it }
            tabs.SaveableStateProvider(tab) {
                when (tab) {
                    SettingsTab.Appearance -> AppearanceSettings(open)
                    SettingsTab.Home -> HomeSettings(open)
                    SettingsTab.Colour -> ColourSettings(open)
                    SettingsTab.Output -> OutputSettings()
                    SettingsTab.Tools -> ToolSettings(open)
                    SettingsTab.Data -> DataSettings(scanned, { scanned = null }, open)
                    SettingsTab.System -> SystemSettings()
                    SettingsTab.About -> AboutSettings(open, { changelog = true }, { welcome = true })
                }
            }
        }
        sub?.let { page ->
            Column(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { translationX = size.width * 0.3f * subBack.value }
                    // blocks rows beneath
                    .pointerInput(Unit) { detectTapGestures { } }
                    .background(c.muted)
                    .windowInsetsPadding(sheetInsets),
            ) {
                PaneBar(page.title, onBack = close, done = onDismiss)
                when (page) {
                    SettingsSub.Order -> CategoryOrderPage()
                    SettingsSub.Hero -> HeroArtPage()
                    SettingsSub.Start -> StartPagePage()
                    SettingsSub.Palettes -> SavedPalettesPage()
                    SettingsSub.Whisper -> WhisperPage()
                    SettingsSub.Language -> LanguagePage()
                    SettingsSub.Password -> PasswordDefaultsPage()
                    SettingsSub.Code -> SettingsCodePage()
                    SettingsSub.Scan -> SettingsScanPage {
                        scanned = it
                        close()
                    }
                    SettingsSub.Thanks -> ThanksPage()
                    SettingsSub.Privacy -> PrivacyPage()
                }
            }
        }
        if (changelog) ChangelogSheet({ changelog = false }, onOpenTool = onDismiss)
        if (welcome) WhatsNewSheet(onDismiss = { welcome = false })
    }
}

@Composable
private fun SheetHeader(tab: SettingsTab, onDismiss: () -> Unit) {
    val c = LocalDelphiColours.current
    Column {
        Row(
            Modifier.align(Alignment.CenterHorizontally).widthIn(max = sheetWidth).fillMaxWidth().padding(start = CanonMetrics.panelPadding, top = 16.dp, end = CanonMetrics.panelPadding, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Settings", style = title, color = c.foreground, modifier = Modifier.alignByBaseline().semantics { heading() })
                Text(tab.title, style = CanonText.subheadline, color = c.mutedForeground, modifier = Modifier.alignByBaseline().clearAndSetSemantics {})
            }
            Box(
                Modifier.widthIn(min = 80.dp).heightIn(min = CanonMetrics.controlHeight).canonClickable(onClick = onDismiss).background(c.primary),
                contentAlignment = Alignment.Center,
            ) { Text("Done", style = CanonText.body.copy(fontWeight = FontWeight.Bold), color = c.primaryForeground) }
        }
        Spacer(Modifier.fillMaxWidth().height(CanonMetrics.frame).background(c.primary))
    }
}

/** The row holding the chosen tab is in front, next to the panel. */
@Composable
private fun SheetTabs(selected: SettingsTab, onSelect: (SettingsTab) -> Unit) {
    val density = LocalDensity.current
    val front = SettingsTab.rows.first { selected in it }
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(MAX_TAB_SCALE))) {
        Column(
            Modifier.widthIn(max = sheetWidth).padding(start = CanonMetrics.panelPadding, top = 12.dp, end = CanonMetrics.panelPadding).selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(tabGap),
        ) {
            for (row in SettingsTab.rows.sortedBy { it == front }) {
                TabRow(Modifier.padding(horizontal = if (row == front) 0.dp else 12.dp)) {
                    for (tab in row) SheetTab(tab, tab == selected, row == front) { onSelect(tab) }
                }
            }
        }
    }
}

@Composable
private fun SheetTab(tab: SettingsTab, isSelected: Boolean, isFront: Boolean, onClick: () -> Unit) {
    val c = LocalDelphiColours.current
    val haptics = LocalHapticFeedback.current
    Box(
        Modifier
            .height(if (isFront) 42.dp else 36.dp)
            .canonClickable(role = Role.Tab) {
                if (!isSelected) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                onClick()
            }
            .semantics { selected = isSelected }
            .background(if (isSelected) c.muted else c.card),
        contentAlignment = Alignment.Center,
    ) {
        if (isSelected) Spacer(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(2.dp).background(c.primary))
        Text(
            tab.title,
            style = CanonText.subheadline.copy(fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal),
            color = if (isSelected) c.foreground else c.mutedForeground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

/** Equal tabs, unless a title needs more than its share: then each gets room in proportion to its title. */
internal fun tabWidths(ideal: List<Int>, room: Int): List<Int> {
    if (ideal.isEmpty()) return emptyList()
    val share = room / ideal.size
    val total = ideal.sum()
    return when {
        ideal.max() <= share || total <= 0 -> ideal.map { share }
        total >= room -> ideal.map { (it.toLong() * room / total).toInt() }
        else -> ideal.map { it + (room - total) / ideal.size }
    }
}

@Composable
private fun TabRow(modifier: Modifier, content: @Composable () -> Unit) = Layout(content, modifier.fillMaxWidth()) { measurables, constraints ->
    val gap = tabGap.roundToPx()
    val room = constraints.maxWidth - gap * (measurables.size - 1)
    val widths = tabWidths(measurables.map { it.maxIntrinsicWidth(Constraints.Infinity) }, room)
    val cells = measurables.mapIndexed { index, cell -> cell.measure(Constraints.fixedWidth(widths[index])) }
    layout(constraints.maxWidth, cells.maxOf { it.height }) {
        var x = 0
        cells.forEach {
            it.placeRelative(x, 0)
            x += it.width + gap
        }
    }
}

/** Title in the middle, an optional back chevron, Done on the trailing side. */
@Composable
internal fun PaneBar(title: String, onBack: (() -> Unit)? = null, done: () -> Unit, doneLabel: String = "Done") {
    val c = LocalDelphiColours.current
    Box(Modifier.fillMaxWidth().height(CanonMetrics.rowHeight).padding(horizontal = 8.dp)) {
        if (onBack != null) {
            Box(
                Modifier.align(Alignment.CenterStart).size(CanonMetrics.controlHeight).canonClickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Icon(pencil(R.drawable.pencil_chevron_left), contentDescription = "Settings", tint = c.foreground, modifier = Modifier.size(18.dp))
            }
        }
        Text(
            title,
            style = CanonText.bodySemibold,
            color = c.foreground,
            modifier = Modifier.align(Alignment.Center).semantics { heading() },
        )
        Text(
            doneLabel,
            style = CanonText.bodyMedium,
            color = c.primary,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .canonClickable(onClick = done)
                .padding(horizontal = 12.dp, vertical = 10.dp),
        )
    }
}

@Composable
private fun AboutSettings(open: (SettingsSub) -> Unit, onChangelog: () -> Unit, onWelcome: () -> Unit) = SettingsPage {
    val c = LocalDelphiColours.current
    val uris = LocalUriHandler.current
    Masthead()
    SettingLink("What’s New", "View changelog", onClick = onChangelog)
    SettingLink("1.0 OOBE", "Replay the DT-Android-1.0 opening", onClick = onWelcome)
    SettingLink("Thanks", "List of people who donated on delphitools' behalf") { open(SettingsSub.Thanks) }
    SettingLink("Privacy", "See the delphitools privacy policy") { open(SettingsSub.Privacy) }
    SettingRow {
        Icon(pencil(R.drawable.pencil_shield_check), null, tint = c.mutedForeground, modifier = Modifier.size(20.dp))
        Text("No analytics. No tracking. Ever.", style = CanonText.body, color = c.mutedForeground)
    }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .canonClickable { uris.openUri("https://delphi.tools") }
            .background(c.primary)
            .padding(horizontal = CanonMetrics.panelPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(pencil(R.drawable.pencil_globe), null, tint = c.primaryForeground, modifier = Modifier.size(20.dp))
        Text("delphi.tools", style = CanonText.title2.copy(fontWeight = FontWeight.Bold), color = c.primaryForeground, modifier = Modifier.weight(1f))
        Icon(pencil(R.drawable.pencil_arrow_up_right), null, tint = c.primaryForeground, modifier = Modifier.size(18.dp))
    }
}

/** The web sidebar's masthead. Tapping the face picks the next mascot, tapping the text shows the build. */
@Composable
private fun Masthead() {
    val c = LocalDelphiColours.current
    val haptics = LocalHapticFeedback.current
    val stores = LocalShellStores.current
    val context = LocalContext.current
    val (name, build) = remember { version(context) }
    var showsBuild by remember { mutableStateOf(false) }
    val version = "v$name" + if (showsBuild) " ($build)" else ""
    val spoken = "${stores.mascot.toolsName}, $version"
    Column {
        Row(
            Modifier.fillMaxWidth().background(c.card).padding(CanonMetrics.panelPadding),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f).canonClickable { showsBuild = !showsBuild }.clearAndSetSemantics { contentDescription = spoken }) {
                RollingName(stores.mascot.toolsName)
                Text("indie toolkit \u00B7 $version", style = CanonText.subheadline.copy(fontWeight = FontWeight.Normal), color = c.mutedForeground)
            }
            AnimatedContent(
                stores.mascot,
                transitionSpec = { (scaleIn(tween(250), 0.6f) + fadeIn(tween(250))).togetherWith(scaleOut(tween(250), 0.6f) + fadeOut(tween(250))) },
                label = "mascot",
                modifier = Modifier
                    .size(68.dp)
                    .clearAndSetSemantics {}
                    .canonClickable {
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        stores.mascot = stores.mascot.next
                    },
            ) { mascot ->
                Image(
                    painterResource(mascot.drawable),
                    contentDescription = null,
                    colorFilter = ColorFilter.tint(mascot.colour ?: c.foreground),
                    modifier = Modifier.size(68.dp),
                )
            }
        }
        Spacer(Modifier.fillMaxWidth().height(CanonMetrics.frame).background(c.primary))
    }
}

// dt-ios RollingText
private const val LETTER_MS = 320
private const val STAGGER_MS = 16
private val nameStyle = CanonText.title2.copy(fontSize = 44.sp, fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic)

/** One line whose letters roll to each new text, shrunk to fit. */
@Composable
private fun RollingName(text: String) {
    val c = LocalDelphiColours.current
    val animates = remember { ValueAnimator.areAnimatorsEnabled() }
    val measurer = rememberTextMeasurer()
    BoxWithConstraints {
        val natural = remember(text) { text.sumOf { measurer.measure("$it", nameStyle).size.width } }
        val fit = (constraints.maxWidth * 0.96f / natural).coerceAtMost(1f)
        val style = nameStyle.copy(fontSize = nameStyle.fontSize * fit)
        Row(Modifier.fillMaxWidth().clipToBounds(), verticalAlignment = Alignment.Bottom) {
            repeat(Mascot.entries.maxOf { it.toolsName.length }) { index ->
                AnimatedContent(
                    text.getOrNull(index),
                    transitionSpec = {
                        val letter = if (animates) tween<Float>(LETTER_MS, index * STAGGER_MS) else snap()
                        val travel = if (animates) tween<IntOffset>(LETTER_MS, index * STAGGER_MS) else snap()
                        (slideInVertically(travel) { it } + fadeIn(letter))
                            .togetherWith(slideOutVertically(travel) { -it } + fadeOut(letter))
                            .using(SizeTransform(clip = false))
                    },
                    label = "letter",
                ) { letter -> Text(letter?.toString().orEmpty(), style = style, color = c.foreground, maxLines = 1, softWrap = false) }
            }
        }
    }
}

// mirrors web components/about-delphitools.tsx
private val donors = listOf(
    "Joe Herby" to "EFF",
    "Val C" to "EFF",
    "Kacper Węgrowski" to "Wikipedia",
    "Carlos Araújo" to "Wikipedia",
)

@Composable
private fun ThanksPage() = SettingsPage {
    SettingRow {
        Text("People who donated to great causes on behalf of delphitools.", style = CanonText.caption.copy(fontSize = 12.sp), color = LocalDelphiColours.current.mutedForeground)
    }
    donors.forEach { (name, org) -> SettingInfo(name, org) }
}

/** The web's /privacy page: one word per line, as large as the screen allows. */
@Composable
private fun PrivacyPage() {
    val c = LocalDelphiColours.current
    val words = "NO DATA COLLECTED.".replace(' ', '\n')
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxSize().background(c.background).navigationBarsPadding().padding(24.dp), contentAlignment = Alignment.CenterStart) {
        val style = CanonText.title2.copy(fontSize = 160.sp, lineHeight = 160.sp, fontWeight = FontWeight.Bold)
        val scale = remember(constraints) {
            val size = measurer.measure(words, style).size
            minOf(1f, constraints.maxWidth * 0.98f / size.width, constraints.maxHeight * 0.98f / size.height)
        }
        Text(words, style = style.copy(fontSize = style.fontSize * scale, lineHeight = style.lineHeight * scale), color = c.foreground, softWrap = false)
    }
}

private fun version(context: Context): Pair<String, Long> {
    val manager = context.packageManager
    val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        manager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
    } else {
        @Suppress("DEPRECATION")
        manager.getPackageInfo(context.packageName, 0)
    }
    return (info.versionName ?: "1.0") to info.longVersionCode
}
