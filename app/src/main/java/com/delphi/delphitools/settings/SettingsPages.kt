package com.delphi.delphitools.settings

import android.Manifest
import android.content.Context
import android.graphics.BitmapFactory
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.delphi.delphitools.R
import com.delphi.delphitools.canon.CanonButton
import com.delphi.delphitools.canon.CanonButtonKind
import com.delphi.delphitools.canon.CanonHeading
import com.delphi.delphitools.canon.CanonMetrics
import com.delphi.delphitools.canon.CanonRows
import com.delphi.delphitools.canon.canonClickable
import com.delphi.delphitools.canon.pencil
import com.delphi.delphitools.colour.ColourFormat
import com.delphi.delphitools.colour.CuratedPalette
import com.delphi.delphitools.colour.LocalColourFormats
import com.delphi.delphitools.colour.rememberUserPalettes
import com.delphi.delphitools.colour.toArgb
import com.delphi.delphitools.shell.BackdropGallery
import com.delphi.delphitools.shell.HeroArt
import com.delphi.delphitools.shell.LocalShellStores
import com.delphi.delphitools.shell.ToolCategory
import com.delphi.delphitools.shell.toolWithId
import com.delphi.delphitools.shell.tools
import com.delphi.delphitools.tools.audiovideo.Timecode
import com.delphi.delphitools.tools.audiovideo.WhisperActions
import com.delphi.delphitools.tools.audiovideo.WhisperEngine
import com.delphi.delphitools.tools.audiovideo.WhisperModelStore
import com.delphi.delphitools.tools.audiovideo.WhisperModelsList
import com.delphi.delphitools.tools.devtools.PasswordEngine
import com.delphi.delphitools.tools.images.ImageCompressFormat
import com.delphi.delphitools.ui.theme.CanonText
import com.delphi.delphitools.ui.theme.LocalDelphiColours
import com.delphi.delphitools.ui.theme.isDarkTheme
import com.delphi.delphitools.widgets.Daily
import java.text.Collator
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The pages a row opens over the settings. */
internal enum class SettingsSub(val title: String) {
    Order("Category order"),
    Hero("Hero art"),
    Start("Start page"),
    Palettes("Saved palettes"),
    Whisper("Whisper models"),
    Language("Transcription language"),
    Password("Password defaults"),
    Code("Settings QR"),
    Scan("Scan settings"),
    Thanks("Thanks"),
    Privacy("Privacy"),
}

// subtitles: dt-ios SettingsPages

private val shuffle = "random" to "Shuffle"
private fun heroChoices() = listOf(shuffle) + AppSettings.heroArtIds.zip(HeroArt.all) { id, hero -> id to hero.artist }

@Composable
internal fun AppearanceSettings(open: (SettingsSub) -> Unit) = SettingsPage {
    val c = LocalDelphiColours.current
    SettingChoice(
        "Mode", "Set display mode to light, dark or follow the system style", AppSettings.mode,
        listOf("system" to "System", "light" to "Light", "dark" to "Dark"),
    )
    ThemePicker(Modifier.fillMaxWidth().background(c.card))
    Column {
        SettingLabel("Backdrop", modifier = Modifier.fillMaxWidth().background(c.card).padding(start = 16.dp, top = 16.dp, end = 16.dp))
        BackdropGallery(LocalShellStores.current, isDarkTheme())
    }
    SettingLink(
        "Hero art", "Change or shuffle the hero art above the home page",
        heroChoices().firstOrNull { it.first == AppSettings.heroArt.value }?.second,
    ) { open(SettingsSub.Hero) }
    SettingSwitch("Hide hero art", "Hide the home header entirely", AppSettings.hidesHeroArt)
}

@Composable
internal fun HeroArtPage() {
    val arts = remember { AppSettings.heroArtIds.zip(HeroArt.all).toMap() }
    SettingsPicker(remember { heroChoices() }, AppSettings.heroArt.value, onSelect = { AppSettings.heroArt.value = it }) { id ->
        val hero = arts[id]
        if (hero == null) {
            Icon(pencil(R.drawable.pencil_shuffle), null, tint = LocalDelphiColours.current.foreground, modifier = Modifier.size(20.dp))
        } else {
            Thumbnail(hero.drawable)
        }
    }
}

/** A quarter of the picture's size, decoded off the main thread. */
@Composable
private fun Thumbnail(@DrawableRes drawable: Int) {
    val resources = LocalContext.current.resources
    val image by produceState<ImageBitmap?>(null, drawable) {
        value = withContext(Dispatchers.IO) {
            BitmapFactory.decodeResource(resources, drawable, BitmapFactory.Options().apply { inSampleSize = 4; inScaled = false })?.asImageBitmap()
        }
    }
    image?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
}


private fun startChoices(): List<Pair<String, String>> {
    val order = Collator.getInstance()
    return listOf("home" to "Home", "last" to "Last tool") +
        tools.sortedWith { a, b -> order.compare(a.name, b.name) }.map { WebNames.tool(it.id) to it.name }
}

@Composable
internal fun HomeSettings(open: (SettingsSub) -> Unit) = SettingsPage {
    val stores = LocalShellStores.current
    SettingLink("Category order", "Set order of categories in menu and home page") { open(SettingsSub.Order) }
    SettingSwitch("Show experiments", "Show Alien Delphi's Experiments", AppSettings.showsExperiments)
    SettingLink(
        "Start page", "Set page on launch",
        when (val id = AppSettings.startPage.value) {
            "home" -> "Home"
            "last" -> "Last tool"
            else -> toolWithId(WebNames.localTool(id))?.name
        },
    ) { open(SettingsSub.Start) }
    SettingChoice(
        "Favourites position", "Move starred tools up or down", AppSettings.favouritesPosition, listOf("top" to "Top", "bottom" to "Bottom"),
    )
    SettingSwitch("Greatest Hits", "Show favourite tools on home page", AppSettings.greatestHits)
    SettingSwitch("What’s New", "Show changelog on home page", AppSettings.whatsNew)
    SettingCount("Recent tools", "Select number of recent tools", AppSettings.recentsCount.value, 0..10) { AppSettings.recentsCount.value = it }
    SettingAction("Clear recents", enabled = stores.recents.isNotEmpty(), onClick = stores::clearRecents)
    CanonHeading("Keyboard")
    SettingChoice(
        "Search shortcut", "Set which key opens the omnibox", AppSettings.searchShortcut, listOf("mod+k" to "Ctrl+K", "/" to "/", "off" to "Off"),
    )
    SettingSwitch("Favourite shortcuts", "Use Alt+1-9 for tool shortcuts", AppSettings.favouriteShortcuts)
}

@Composable
internal fun StartPagePage() = SettingsPicker(
    remember { startChoices() }, AppSettings.startPage.value, 96.dp, { AppSettings.startPage.value = it },
) { id ->
    val icon = when (id) {
        "home" -> R.drawable.pencil_grid_2x2
        "last" -> R.drawable.pencil_history
        else -> toolWithId(WebNames.localTool(id))?.icon ?: R.drawable.pencil_grid_2x2
    }
    Icon(pencil(icon), null, tint = LocalDelphiColours.current.foreground, modifier = Modifier.size(24.dp))
}

/** dt-ios HomeOrderPage: the categories, dragged into the order the home, the jump grid and the fan use. */
@Composable
internal fun CategoryOrderPage() {
    val c = LocalDelphiColours.current
    val stores = LocalShellStores.current
    Column(
        Modifier
            .fillMaxSize()
            .background(c.muted)
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(CanonMetrics.panelPadding),
        verticalArrangement = Arrangement.spacedBy(CanonMetrics.panelSpacing),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CanonRows(Modifier.widthIn(max = 720.dp)) {
            stores.categoryOrder.forEachIndexed { index, category -> key(category) { OrderRow(category, index, stores.categoryOrder.lastIndex, stores::moveCategory) } }
        }
        CanonRows(Modifier.widthIn(max = 720.dp)) {
            CanonButton("Reset order", kind = CanonButtonKind.Secondary, enabled = !stores.isDefaultOrder, icon = pencil(R.drawable.pencil_rotate_ccw)) {
                stores.resetOrder()
            }
        }
    }
}

/** Rows a dragged row passes at [shift] px, clamped to the list. */
internal fun dragSteps(shift: Float, pitch: Float, index: Int, last: Int): Int =
    if (pitch <= 0f) 0 else Math.round(shift / pitch).coerceIn(-index, last - index)

@Composable
private fun OrderRow(category: ToolCategory, index: Int, last: Int, move: (Int, Int) -> Unit) {
    val c = LocalDelphiColours.current
    val haptics = LocalHapticFeedback.current
    var held by remember { mutableStateOf(false) }
    var shift by remember { mutableFloatStateOf(0f) }
    var height by remember { mutableFloatStateOf(0f) }
    val at by rememberUpdatedState(index)
    Row(
        Modifier
            .zIndex(if (held) 1f else 0f)
            .graphicsLayer {
                translationY = shift
                shadowElevation = if (held) 6.dp.toPx() else 0f
            }
            .onSizeChanged { height = it.height.toFloat() }
            .fillMaxWidth()
            .height(CanonMetrics.rowHeight)
            .background(if (held) c.accentBg else c.card)
            .semantics(mergeDescendants = true) {
                customActions = listOfNotNull(
                    if (index > 0) CustomAccessibilityAction("Move up") { move(index, index - 1); true } else null,
                    if (index < last) CustomAccessibilityAction("Move down") { move(index, index + 1); true } else null,
                )
            }
            .padding(start = CanonMetrics.panelPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(pencil(category.icon), null, tint = c.mutedForeground, modifier = Modifier.size(20.dp))
        Text(category.title, style = CanonText.body, color = c.foreground, modifier = Modifier.weight(1f))
        Box(
            Modifier
                .size(CanonMetrics.rowHeight)
                .pointerInput(category) {
                    val rest = {
                        held = false
                        shift = 0f
                    }
                    detectVerticalDragGestures(
                        onDragStart = {
                            held = true
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        },
                        onDragEnd = rest,
                        onDragCancel = rest,
                    ) { change, amount ->
                        change.consume()
                        shift += amount
                        val pitch = height + CanonMetrics.hairline.toPx()
                        val steps = dragSteps(shift, pitch, at, last)
                        if (steps != 0) {
                            move(at, at + steps)
                            shift -= steps * pitch
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) { Icon(pencil(R.drawable.pencil_grip_vertical), null, tint = c.mutedForeground, modifier = Modifier.size(20.dp)) }
    }
}


private val notations = ColourFormat.entries.map { it to it.name }

@Composable
internal fun ColourSettings(open: (SettingsSub) -> Unit) = SettingsPage {
    val formats = LocalColourFormats.current
    SettingChoice("Primary notation", "Change the primary colour format", formats.primary, notations) { formats.primary = it }
    SettingChoice("Secondary notation", "Change the secondary colour format", formats.secondary, notations) { formats.secondary = it }
    SettingSwitch("Colour names", "Show the nearest named colour", AppSettings.colourNames)
    SettingChoice(
        "Hex case", "Set letter case for hex codes", AppSettings.hexCase, listOf("auto" to "Auto", "lower" to "Lower", "upper" to "Upper"),
    )
    SettingSwitch("Hex hash", "Set #-prefix for hex codes", AppSettings.hexHash)
    SettingSlider("Precision", "Show decimals in colour values", AppSettings.colourPrecision, 0..6)
    SettingChoice(
        "Contrast method", "Select which standard to use for contrast hazards", AppSettings.contrastMethod, listOf("wcag2" to "WCAG 2", "apca" to "APCA"),
    )
    SettingLink("Saved palettes", detail = "${rememberUserPalettes().palettes.size}") { open(SettingsSub.Palettes) }
}

@Composable
internal fun SavedPalettesPage() {
    val store = rememberUserPalettes()
    var removing by remember { mutableStateOf<CuratedPalette?>(null) }
    SettingsList(store.palettes, { it.id }, empty = "None") { palette ->
        SettingRow {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SettingLabel(palette.name)
                Row(Modifier.fillMaxWidth().height(20.dp)) {
                    for (colour in palette.rgb) Box(Modifier.weight(1f).fillMaxHeight().background(Color(colour.toArgb())))
                }
            }
            Box(
                Modifier.size(CanonMetrics.controlHeight).canonClickable { removing = palette }.semantics { contentDescription = "Delete" },
                contentAlignment = Alignment.Center,
            ) { Icon(pencil(R.drawable.pencil_trash_2), null, tint = LocalDelphiColours.current.foreground, modifier = Modifier.size(20.dp)) }
        }
    }
    removing?.let { palette -> ConfirmDialog(palette.name, null, "Delete", { removing = null }) { store.remove(palette.id) } }
}

/** Rows built as they scroll in; [empty] when there are none. */
@Composable
private fun <T> SettingsList(rows: List<T>, id: (T) -> Any, empty: String = "", start: Int = 0, row: @Composable (T) -> Unit) {
    val c = LocalDelphiColours.current
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Box(Modifier.fillMaxSize().background(c.muted), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.widthIn(max = 752.dp).fillMaxSize(),
            rememberLazyListState(start),
            PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp + bottom),
        ) {
            if (rows.isEmpty()) item { Bordered { SettingRow { Text(empty, style = CanonText.body, color = c.mutedForeground) } } }
            items(rows, key = id) { Bordered { row(it) } }
            item { Box(Modifier.fillMaxWidth().height(1.dp).background(c.border)) }
        }
    }
}

@Composable
private fun Bordered(content: @Composable () -> Unit) =
    Box(Modifier.background(LocalDelphiColours.current.border).padding(start = 1.dp, top = 1.dp, end = 1.dp)) { content() }


@Composable
internal fun OutputSettings() = SettingsPage {
    // slow encoder lookup
    val writable by produceState(listOf(ImageCompressFormat.Png, ImageCompressFormat.Jpeg, ImageCompressFormat.WebP)) {
        value = withContext(Dispatchers.Default) { ImageCompressFormat.available }
    }
    val formats = listOf("auto" to "Auto") + listOf(ImageCompressFormat.Png, ImageCompressFormat.Jpeg, ImageCompressFormat.WebP, ImageCompressFormat.Heic)
        .filter { it in writable }.map { it.mimeType.substringAfter('/') to it.label }
    SettingChoice("Image Format", "Set default image export format", AppSettings.imageFormat, formats)
    SettingSlider("Image quality", "Set default quality for lossy image exports", AppSettings.imageQuality, 5..100, step = 5)
    SettingChoice(
        "File names", "Set naming schema for exported files", AppSettings.fileNames, listOf("suffix" to "Suffix", "original" to "Original"),
    )
    // web-only "ask" saves
    SettingChoice(
        "Save or share", "Choose between download or sharing any given output", if (AppSettings.saveOrShare.value == "share") "share" else "save",
        listOf("save" to "Save", "share" to "Share"),
    ) { AppSettings.saveOrShare.value = it }
    SettingSwitch("Copy feedback", "Show a confirmation after copying", AppSettings.copyFeedback)
    SettingSwitch("Auto-copy", "Copy results to the clipboard automatically", AppSettings.autoCopy)
    SettingChoice(
        "Paper Size", "Set default paper size for print and PDF tools", AppSettings.paperSize, listOf("a4" to "A4", "letter" to "Letter"),
    )
    SettingChoice(
        "Units", "Set units for paper and print sizes", AppSettings.paperUnits,
        listOf("mm" to "mm", "in" to "in", "eighths" to "⅛ in", "pt" to "pt", "px" to "px"),
    )
}


// web settings/pickers.gts
private val qrStyles = listOf(
    QrStyle() to "Classic",
    QrStyle("rounded", "extra-rounded", "dot") to "Rounded",
    QrStyle("dots", "dot", "dot") to "Dots",
    QrStyle("classy-rounded", "extra-rounded", "dot") to "Classy",
    QrStyle("extra-rounded", "extra-rounded", "dot") to "Blobby",
    QrStyle("classy") to "Calligraph",
)

// dt-ios LargeTypeTheme.all
private val largeTypeThemes = listOf("Default", "Paper", "Night", "Sign", "Terminal").mapIndexed { index, name -> index to name }

private fun languageName(code: String) =
    if (code.isEmpty()) "Auto" else Locale.forLanguageTag(code).displayLanguage.ifEmpty { code }

@Composable
internal fun ToolSettings(open: (SettingsSub) -> Unit) = SettingsPage {
    CanonHeading("Auto Subtitle")
    SettingLink("Whisper models") { open(SettingsSub.Whisper) }
    SettingLink(
        "Transcription language", "Set spoken language or detect it automatically", languageName(AppSettings.whisperLanguage.value),
    ) { open(SettingsSub.Language) }
    SettingChoice("Subtitle Format", "Set default export format for subtitles", AppSettings.subtitleFormat, listOf("srt" to "SRT", "vtt" to "VTT"))
    CanonHeading("Calculators")
    SettingChoice(
        "Angle unit", "Set angle unit for calculators", AppSettings.angleUnit, listOf("auto" to "Auto", "deg" to "Degrees", "rad" to "Radians"),
    )
    SettingSlider("Mantissa", "Set Mantissa precision for calculator results", AppSettings.calculatorPrecision, 1..17)
    SettingChoice("Timecode rate", "Set default frame rate for timecodes", AppSettings.timecodeRate, Timecode.rates.map { it.id to it.label })
    CanonHeading("Generators")
    // imported styles stay selectable
    val style = AppSettings.qrStyle.value
    SettingChoice(
        "QR style", "Set default style for QR Generator", style,
        if (qrStyles.any { it.first == style }) qrStyles else qrStyles + (style to "Custom"),
    ) { AppSettings.qrStyle.value = it }
    SettingLink("Password defaults", "Set defaults for Password Generator") { open(SettingsSub.Password) }
    CanonHeading("Text")
    SettingChoice(
        "Large Type theme", "Set default colours for Large Type", AppSettings.largeTypeTheme.value.coerceAtMost(largeTypeThemes.lastIndex), largeTypeThemes,
    ) { AppSettings.largeTypeTheme.value = it }
    SettingChoice(
        "JSON Indent", "Set indentation for formatted JSON", AppSettings.jsonIndent, listOf("2" to "2", "4" to "4", "tab" to "Tab", "minify" to "Minify"),
    )
}

@Composable
internal fun LanguagePage() {
    val c = LocalDelphiColours.current
    val languages = remember {
        val order = Collator.getInstance()
        listOf("" to languageName("")) + WhisperEngine.languages.map { it to languageName(it) }.sortedWith { a, b -> order.compare(a.second, b.second) }
    }
    val chosen = AppSettings.whisperLanguage.value
    SettingsList(languages, { it.first }, start = remember { (languages.indexOfFirst { it.first == chosen } - 3).coerceAtLeast(0) }) { (code, name) ->
        SettingRow(Modifier.canonClickable(role = Role.RadioButton) { AppSettings.whisperLanguage.value = code }.semantics { selected = code == chosen }) {
            SettingLabel(name, modifier = Modifier.weight(1f))
            if (code == chosen) Icon(pencil(R.drawable.pencil_check), null, tint = c.primary, modifier = Modifier.size(18.dp))
        }
    }
}

// downloads outlive the page
private val downloads = MainScope()

@Composable
internal fun WhisperPage() {
    val app = LocalContext.current.applicationContext
    val actions = remember {
        WhisperActions(
            download = { WhisperModelStore.download(app, it, downloads) },
            cancel = WhisperModelStore::cancel,
            remove = { model -> downloads.launch { WhisperModelStore.remove(app, model) } },
        )
    }
    Column(
        Modifier.fillMaxSize().background(LocalDelphiColours.current.muted).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(CanonMetrics.panelPadding),
    ) { WhisperModelsList(actions, heading = false) }
}

@Composable
internal fun PasswordDefaultsPage() = SettingsPage {
    val value = AppSettings.password.value
    val set = { next: PasswordDefaults -> AppSettings.password.value = next }
    val classes = listOf(value.lowercase, value.uppercase, value.digits, value.symbols).count { it }

    // generator needs one class
    @Composable
    fun characters(title: String, subtitle: String, on: Boolean, change: (Boolean) -> Unit) =
        SettingSwitch(title, subtitle, on, enabled = !on || classes > 1, onChange = change)

    SettingChoice("Mode", "Use random characters or words", value.phrase, listOf(false to "Password", true to "Passphrase")) { set(value.copy(phrase = it)) }
    CanonHeading("Password")
    SettingCount("Length", "Set password length", value.length, PasswordEngine.MINIMUM_LENGTH..PasswordEngine.MAXIMUM_LENGTH) { set(value.copy(length = it)) }
    characters("Lowercase", "Include lowercase letters", value.lowercase) { set(value.copy(lowercase = it)) }
    characters("Uppercase", "Include uppercase letters", value.uppercase) { set(value.copy(uppercase = it)) }
    characters("Digits", "Include numbers", value.digits) { set(value.copy(digits = it)) }
    characters("Symbols", "Include symbols", value.symbols) { set(value.copy(symbols = it)) }
    SettingSwitch("Exclude ambiguous", "Exclude look-alikes like l and 1", value.excludeAmbiguous) { set(value.copy(excludeAmbiguous = it)) }
    CanonHeading("Passphrase")
    SettingCount("Words", "Set number of words in a passphrase", value.words, PasswordEngine.MINIMUM_WORDS..PasswordEngine.MAXIMUM_WORDS) { set(value.copy(words = it)) }
    SettingChoice("Separator", "Set separator between words", value.separator, listOf("-" to "-", " " to "Space", "." to ".", "_" to "_")) {
        set(value.copy(separator = it))
    }
    SettingSwitch("Capitalise first", "Capitalise the first letter of each word", value.capitaliseFirst) { set(value.copy(capitaliseFirst = it)) }
    SettingSwitch("Trailing digit", "Add a digit at the end", value.trailingDigit) { set(value.copy(trailingDigit = it)) }
}


@Composable
internal fun SystemSettings() = SettingsPage {
    val context = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { AppSettings.jobNotifications.value = it }
    SettingSwitch("Job notifications", "Notify when a long job finishes", AppSettings.jobNotifications.value) { on ->
        AppSettings.jobNotifications.value = on
        if (on && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !JobEffects.mayNotify(context)) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    SettingSwitch("Keep screen awake", "Keep the screen on while a job runs", AppSettings.keepAwake)
    SettingSwitch("Sounds", "Play a short sound when a task or job is completed", AppSettings.sounds)
    CanonHeading("Widgets")
    KirkRow(context)
}

@Composable
private fun KirkRow(context: Context) {
    var kirk by remember { mutableStateOf(Daily.isKirk(context)) }
    SettingSwitch("Permanent Captain Kirk", checked = kirk) {
        kirk = it
        Daily.setKirk(context, it)
    }
}
