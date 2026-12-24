package com.delphi.delphitools.tools.typography

import android.app.Application
import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.delphi.delphitools.R
import com.delphi.delphitools.canon.CanonButton
import com.delphi.delphitools.canon.CanonButtonKind
import com.delphi.delphitools.canon.CanonCanvasSize
import com.delphi.delphitools.canon.CanonCopyFeedback
import com.delphi.delphitools.canon.CanonFigure
import com.delphi.delphitools.canon.CanonGrid
import com.delphi.delphitools.canon.CanonHeading
import com.delphi.delphitools.canon.CanonMetrics
import com.delphi.delphitools.canon.CanonRows
import com.delphi.delphitools.canon.CanonSection
import com.delphi.delphitools.canon.CanonSharedText
import com.delphi.delphitools.canon.CanonSplit
import com.delphi.delphitools.canon.CanonTextArea
import com.delphi.delphitools.canon.CanonTile
import com.delphi.delphitools.canon.CanonTiles
import com.delphi.delphitools.canon.CanonValueLine
import com.delphi.delphitools.canon.MenuCellPopup
import com.delphi.delphitools.canon.canonClickable
import com.delphi.delphitools.canon.canonMathInks
import com.delphi.delphitools.canon.pencil
import com.delphi.delphitools.canon.rememberCanonTextFilePicker
import com.delphi.delphitools.tools.TYPING_DELAY_MS
import com.delphi.delphitools.ui.theme.CanonText
import com.delphi.delphitools.ui.theme.DelphiMono
import com.delphi.delphitools.ui.theme.LocalDelphiColours
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Code points the card lists for one grapheme. */
private const val CARD_LIMIT = 64
private const val DASH = "—"
private val countMono = TextStyle(fontFamily = DelphiMono, fontSize = 17.sp)
private val nameStyle = CanonText.subheadline.copy(fontWeight = FontWeight.SemiBold)

/** A text and everything the page shows of it. */
class UnicodeInspection(val text: String) {
    val marks = UnicodeInspectorEngine.inspect(text)
    val cells = UnicodeInspectorEngine.cells(text, marks)
    val lines = UnicodeInspectorEngine.lines(text, cells)
    val counts = UnicodeInspectorEngine.countText(text, cells.size)
    val flags = UnicodeInspectorEngine.countFlags(marks)
}

/** dt-ios UnicodeInspectorViewController's state. */
class UnicodeInspectorModel(application: Application) : AndroidViewModel(application) {
    var text by mutableStateOf("")
        private set
    var shown by mutableStateOf(UnicodeInspection(""))
        private set
    var blocks by mutableStateOf<List<UnicodeBlock>>(emptyList())
        private set
    private var run: Job? = null

    init {
        viewModelScope.launch {
            blocks = withContext(Dispatchers.IO) {
                runCatching { GlyphEngine.parseBlocks(application.assets.open("unicode-blocks.json").bufferedReader().use { it.readText() }) }.getOrDefault(emptyList())
            }
        }
    }

    fun type(new: String) = inspect(new, TYPING_DELAY_MS)

    /** Text from code: Paste, Files, Clear, a fix. */
    fun set(new: String) = inspect(new, 0)

    fun fix(change: (String) -> String) {
        val source = text
        run?.cancel()
        run = viewModelScope.launch { set(withContext(Dispatchers.Default) { change(source) }) }
    }

    private fun inspect(new: String, wait: Long) {
        text = new
        run?.cancel()
        run = viewModelScope.launch {
            delay(wait)
            shown = withContext(Dispatchers.Default) { UnicodeInspection(new) }
        }
    }
}

/** The flag's colour in the picture, the flag list and the card. */
@Composable
internal fun unicodeInks(): Map<UnicodeFlag, Color> {
    val c = LocalDelphiColours.current
    val math = canonMathInks()
    return remember(c, math) {
        UnicodeFlag.entries.associateWith {
            when (it) {
                UnicodeFlag.Invisible -> c.destructive
                UnicodeFlag.Bidi -> math.clay
                UnicodeFlag.Control -> c.foreground
                UnicodeFlag.Space -> c.mutedForeground
                UnicodeFlag.Confusable -> math.yellow
                UnicodeFlag.Mixed -> c.primary
                UnicodeFlag.Nfc -> math.blue
            }
        }
    }
}

@Composable
fun UnicodeInspector(model: UnicodeInspectorModel = viewModel()) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val clipboard = context.getSystemService(ClipboardManager::class.java)
    val picker = rememberCanonTextFilePicker(arrayOf("text/*"), model::set)
    CanonSharedText(model::set)
    val text = model.text
    val shown = model.shown
    val inks = unicodeInks()

    val picture = CanonSection.canvas(CanonCanvasSize.Fitting) {
        UnicodeInspectorPicture(shown, inks) { cell ->
            CharacterCard(shown, shown.cells[cell], model.blocks, inks)
        }
    }

    val input = CanonSection.of {
        CanonRows {
            CanonHeading("Text")
            CanonTextArea(text, model::type, placeholder = "Type or paste", label = "Text")
            CanonGrid(columns = 3) {
                CanonButton("Paste", icon = pencil(R.drawable.pencil_clipboard)) {
                    clipboard?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.let { model.set(it.toString()) }
                }
                CanonButton("Files", icon = pencil(R.drawable.pencil_folder)) { picker.open() }
                CanonButton("Clear", icon = pencil(R.drawable.pencil_trash_2), enabled = text.isNotEmpty()) { model.set("") }
            }
        }
    }

    val counts = CanonSection.of {
        CanonRows {
            CanonTiles(
                with(shown.counts) {
                    listOf("Code Points" to codePoints, "UTF-16 Units" to utf16, "UTF-8 Bytes" to utf8, "Graphemes" to graphemes)
                }.map { (label, count) -> CanonTile(label, "%,d".format(count)) },
            )
        }
    }

    val flags = CanonSection.of {
        CanonRows {
            CanonHeading("Flags")
            for (flag in UnicodeFlag.entries) FlagRow(flag, shown.flags[flag] ?: 0, inks.getValue(flag))
        }
    }

    val fixes = CanonSection.of {
        CanonRows {
            CanonHeading("Normalise")
            CanonGrid(columns = 4) {
                for (form in UnicodeForm.entries) {
                    CanonButton(form.label, Modifier.semantics { onClick(form.tip, null) }, enabled = text.isNotEmpty()) {
                        model.fix { UnicodeInspectorEngine.normalise(it, form) }
                    }
                }
            }
            CanonButton("Strip Invisibles", kind = CanonButtonKind.Secondary, enabled = text.isNotEmpty()) {
                model.fix(UnicodeInspectorEngine::stripInvisibles)
            }
            CanonHeading("Copy As")
            CanonGrid(columns = 3) {
                for (format in UnicodeEscape.entries) {
                    CanonButton(format.label, enabled = text.isNotEmpty()) {
                        scope.launch { CanonCopyFeedback.copy(view, withContext(Dispatchers.Default) { UnicodeInspectorEngine.escape(text, format) }) }
                    }
                }
            }
        }
    }

    CanonSplit(sidebar = listOf(picture), main = listOf(input, counts, flags, fixes), halves = true, collapsesTo = 150.dp)
}

/** One flag: its colour swatch, its name, an (i) cell for what it means, and the count; lit when the text has any. */
@Composable
private fun FlagRow(flag: UnicodeFlag, count: Int, ink: Color) {
    val c = LocalDelphiColours.current
    val found = count > 0
    val colour = if (found) c.foreground else c.mutedForeground
    var tip by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = CanonMetrics.controlHeight)
            .height(IntrinsicSize.Min)
            .background(c.card)
            .padding(horizontal = CanonMetrics.panelPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).alpha(if (found) 1f else 0.35f).background(ink))
        Row(Modifier.weight(1f).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(flag.label, Modifier.padding(vertical = 10.dp).weight(1f, fill = false), style = CanonText.body, color = colour)
            Box(propagateMinConstraints = true) {
                val cell = Modifier.width(CanonMetrics.controlHeight).fillMaxHeight()
                CanonButton("", cell, icon = pencil(R.drawable.pencil_info), contentDescription = flag.label) { tip = true }
                MenuCellPopup(tip, { tip = false }) {
                    Column(Modifier.widthIn(max = 300.dp).padding(CanonMetrics.panelPadding), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(flag.label, style = CanonText.bodySemibold, color = c.foreground)
                        Text(flag.info, style = CanonText.body, color = c.mutedForeground)
                    }
                }
            }
        }
        Text(
            "%,d".format(count),
            Modifier.padding(start = 12.dp),
            style = countMono.copy(fontWeight = if (found) FontWeight.SemiBold else FontWeight.Normal),
            color = colour,
        )
    }
}

/**
 * The card for one grapheme: the glyph in a square (a dot or a dotted circle for what draws nothing), the code point to
 * copy, its name and flag, the grapheme's code points to pick from when it has several, and the picked one's category,
 * block and encodings.
 */
@Composable
private fun CharacterCard(shown: UnicodeInspection, cell: UnicodeCell, blocks: List<UnicodeBlock>, inks: Map<UnicodeFlag, Color>) {
    val c = LocalDelphiColours.current
    val view = LocalView.current
    val rows = remember(shown, cell) { UnicodeInspectorEngine.codePointRows(shown.text, cell.start, cell.end, shown.marks, CARD_LIMIT) }
    var picked by remember(shown, cell) { mutableIntStateOf(0) }
    val row = rows.getOrNull(picked) ?: return
    val blank = rows.all { it.shown != it.character }
    Column(Modifier.width(320.dp).background(c.border), verticalArrangement = Arrangement.spacedBy(CanonMetrics.hairline)) {
        Row(
            Modifier.fillMaxWidth().background(c.card).padding(CanonMetrics.panelPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(CanonMetrics.panelPadding),
        ) {
            GlyphSquare(
                if (blank) rows[0].shown else shown.text.substring(cell.start, cell.end),
                Modifier.size(96.dp).background(if (blank) c.muted else c.background),
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CanonFigure(
                    row.code,
                    Modifier.canonClickable { CanonCopyFeedback.copy(view, row.code) }.semantics {
                        contentDescription = "Code Point"
                        stateDescription = row.code
                    },
                    size = 26.sp,
                )
                row.name?.let { Text(it, style = nameStyle, color = c.foreground, maxLines = 3, overflow = TextOverflow.Ellipsis) }
                row.kind?.let {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.size(10.dp).background(inks.getValue(it)))
                        Text(it.label, style = CanonText.footnoteSemibold, color = c.foreground)
                    }
                }
            }
        }
        if (rows.size > 1) {
            CanonGrid(columns = if (rows.size == 2) 2 else 3) {
                rows.forEachIndexed { index, point ->
                    CanonButton("${point.shown}  ${point.code}", kind = CanonButtonKind.Segment, selected = index == picked) { picked = index }
                }
            }
        }
        val units = row.character.toByteArray().joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }
        CanonValueLine("Category", GlyphEngine.category(row.codePoint) + " · " + row.category, labelWidth = 72.dp)
        CanonValueLine("Block", blocks.firstOrNull { row.codePoint in it.range }?.name ?: DASH, labelWidth = 72.dp)
        CanonValueLine("UTF-8", units, labelWidth = 72.dp)
        CanonValueLine("UTF-16", row.character.map { "%04X".format(it.code) }.joinToString(" "), labelWidth = 72.dp)
    }
}
