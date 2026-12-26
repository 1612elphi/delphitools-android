package com.delphi.delphitools.tools.typography

import android.app.Application
import android.graphics.Typeface
import android.net.Uri
import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.delphi.delphitools.R
import com.delphi.delphitools.canon.CanonButton
import com.delphi.delphitools.canon.CanonButtonKind
import com.delphi.delphitools.canon.CanonCanvasSize
import com.delphi.delphitools.canon.CanonCodeBlock
import com.delphi.delphitools.canon.CanonCompressionScale
import com.delphi.delphitools.canon.CanonDropZone
import com.delphi.delphitools.canon.CanonEmptyRow
import com.delphi.delphitools.canon.CanonGrid
import com.delphi.delphitools.canon.CanonHeading
import com.delphi.delphitools.canon.CanonLoader
import com.delphi.delphitools.canon.CanonMetrics
import com.delphi.delphitools.canon.CanonRow
import com.delphi.delphitools.canon.CanonRows
import com.delphi.delphitools.canon.CanonSection
import com.delphi.delphitools.canon.CanonSegmented
import com.delphi.delphitools.canon.CanonSplit
import com.delphi.delphitools.canon.CanonStatusRow
import com.delphi.delphitools.canon.CanonTextArea
import com.delphi.delphitools.canon.CanonTextCell
import com.delphi.delphitools.canon.CanonTextFilePicker
import com.delphi.delphitools.canon.CanonTile
import com.delphi.delphitools.canon.CanonTiles
import com.delphi.delphitools.canon.CanonTone
import com.delphi.delphitools.canon.LocalCanonCanvas
import com.delphi.delphitools.canon.canonDisplayName
import com.delphi.delphitools.canon.decodeTextFile
import com.delphi.delphitools.canon.pencil
import com.delphi.delphitools.canon.rememberCanonTextFilePicker
import com.delphi.delphitools.settings.OutputPrefs
import com.delphi.delphitools.tools.TYPING_DELAY_MS
import com.delphi.delphitools.tools.audiovideo.AVEditJob
import com.delphi.delphitools.tools.audiovideo.AVEditJobPanel
import com.delphi.delphitools.tools.audiovideo.avEditRoot
import com.delphi.delphitools.tools.typography.FontSubsetSelection.Format
import com.delphi.delphitools.ui.theme.CanonText
import com.delphi.delphitools.ui.theme.LocalDelphiColours
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.BreakIterator

private const val DEFAULT_PREVIEW = "The quick brown fox jumps over the lazy dog"
private const val COUNT_DELAY_MS = 120L
private const val DASH = "—"
private val fontExtensions = setOf("ttf", "otf", "woff", "woff2")
private val previewStyle = TextStyle(fontSize = 44.sp, lineHeight = 54.sp)

/** The opened font. */
class SubsetSource(val name: String, val size: Long, val font: SfntFont) {
    val facts = FontSubsetFacts(font)
    val cmap = font.cmap
    val style = FontSubsetSelection.faceStyle(font)
    val typeface: Typeface? = runCatching { fontTypeface(font.data()) }.getOrNull()
    val family = facts.family.ifEmpty { name.substringBeforeLast('.') }
}

class SubsetTextFile(val name: String, codes: Set<Int>) {
    val ranges = FontSubsetSelection.mergeRanges(codes.map { it..it })
    val characters = codes.size
}

/** The finished file read back: its size, tables, and the face the preview sets the kept characters in. */
class SubsetResult(file: File) {
    val size = file.length()
    val tables: List<String>
    val typeface: Typeface?

    init {
        val font = SfntFont.read(file.readBytes())
        tables = font.tags
        typeface = runCatching { fontTypeface(font.data()) }.getOrNull()
    }
}

/** What the page's inputs ask for, and which of it the font holds. */
class SubsetSelection(text: String, presets: Set<String>, custom: String, files: List<SubsetTextFile>, cmap: Map<Int, Int>) {
    private val parsed = FontSubsetSelection.parseRanges(custom)
    val invalid = parsed.invalid
    val ranges = FontSubsetSelection.selectedRanges(text, presets, parsed.ranges + files.flatMap { it.ranges })
    val kept = FontSubsetSelection.keptCodes(ranges, cmap)
    val keptSet = kept.toHashSet()
}

/** dt-ios FontSubsetterViewController's state. */
class FontSubsetterModel(application: Application) : AndroidViewModel(application) {
    val job = AVEditJob(viewModelScope, avEditRoot(application, "font-subsetter"), media = false)
    var source by mutableStateOf<SubsetSource?>(null)
        private set
    var opening by mutableStateOf<String?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var text by mutableStateOf("")
        private set
    var presets by mutableStateOf(setOf("basic-latin"))
        private set
    var custom by mutableStateOf("")
        private set
    var files by mutableStateOf<List<SubsetTextFile>>(emptyList())
        private set
    var format by mutableStateOf(Format.Woff)
        private set
    var selection by mutableStateOf(select())
        private set
    var glyphs by mutableStateOf<Int?>(null)
        private set
    var result by mutableStateOf<SubsetResult?>(null)
        private set
    var preview by mutableStateOf(DEFAULT_PREVIEW)

    private var loading: Job? = null
    private var selecting: Job? = null
    private var reading: Job? = null

    val outputName get() = source?.let { OutputPrefs.filename(FontSubsetSelection.stem(it.name), "subset", format.ext) } ?: ""

    init {
        viewModelScope.launch { snapshotFlow { job.output }.collect(::read) }
    }

    private fun select() = SubsetSelection(text, presets, custom, files, source?.cmap.orEmpty())

    private fun name(uri: Uri) = getApplication<Application>().contentResolver.canonDisplayName(uri) ?: ""

    private suspend fun bytes(uri: Uri): ByteArray? = withContext(Dispatchers.IO) {
        runCatching { getApplication<Application>().contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
    }

    /** A drop: the first font opens, every text file adds its characters. */
    fun take(uris: List<Uri>) {
        val resolver = getApplication<Application>().contentResolver
        val named = uris.map { it to name(it) }
        val font = named.firstOrNull { (uri, name) -> name.substringAfterLast('.').lowercase() in fontExtensions || resolver.getType(uri)?.startsWith("font/") == true }
        val texts = named.filter { it != font && resolver.getType(it.first)?.startsWith("text/") == true }
        if (font != null) open(font.first, font.second)
        else if (texts.isEmpty()) error = "Please upload a font file (.ttf, .otf, .woff, .woff2)"
        for ((uri, name) in texts) viewModelScope.launch { bytes(uri)?.let { addText(decodeTextFile(it), name) } }
    }

    private fun open(uri: Uri, name: String) {
        clear()
        opening = name
        loading = viewModelScope.launch {
            val data = bytes(uri)
            val loaded = withContext(Dispatchers.Default) { runCatching { SubsetSource(name, data!!.size.toLong(), SfntFont.read(data)) }.getOrNull() }
            opening = null
            source = loaded
            if (loaded == null) {
                error = "Failed to load font. The file may be corrupted or invalid."
                return@launch
            }
            if (loaded.font.isCff && format == Format.Ttf) format = Format.Otf
            selectionChanged()
        }
    }

    fun clear() {
        loading?.cancel()
        source = null
        opening = null
        error = null
        selectionChanged()
    }

    fun type(new: String) {
        text = new
        selectionChanged(TYPING_DELAY_MS)
    }

    fun typeCustom(new: String) {
        custom = new
        selectionChanged(TYPING_DELAY_MS)
    }

    fun addText(text: String, name: String) {
        viewModelScope.launch {
            files += withContext(Dispatchers.Default) { SubsetTextFile(name, FontSubsetSelection.textCodes(text).toHashSet()) }
            selectionChanged()
        }
    }

    fun remove(file: SubsetTextFile) {
        files -= file
        selectionChanged()
    }

    fun toggle(preset: String) {
        presets = if (preset in presets) presets - preset else presets + preset
        selectionChanged()
    }

    fun pick(new: Format) {
        format = new
        job.reset()
    }

    private fun selectionChanged(wait: Long = 0) {
        selecting?.cancel()
        selecting = viewModelScope.launch {
            delay(wait)
            job.reset()
            selection = withContext(Dispatchers.Default) { select() }
            val font = source?.font
            val codes = selection.kept
            if (font == null || codes.isEmpty()) {
                glyphs = null
                return@launch
            }
            delay(COUNT_DELAY_MS)
            glyphs = withContext(Dispatchers.Default) {
                try {
                    FontSubsetEngine.plan(font, codes) { ensureActive() }.count
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                } catch (_: OutOfMemoryError) {
                    null
                } catch (_: StackOverflowError) {
                    null
                }
            }
        }
    }

    fun subset() {
        val font = source?.font ?: return
        val woff = format == Format.Woff
        job.start(outputName) { file, progress ->
            val context = currentCoroutineContext()
            val sfnt = FontSubsetEngine.subset(font, select().kept) { context.ensureActive() }.data()
            progress(0.5)
            file.writeBytes(if (woff) SfntFont.woff(sfnt) else sfnt)
            progress(1.0)
        }
    }

    private fun read(output: File?) {
        reading?.cancel()
        result = null
        output ?: return
        reading = viewModelScope.launch { result = withContext(Dispatchers.IO) { runCatching { SubsetResult(output) }.getOrNull() } }
    }
}

/**
 * The web's `font-subsetter.gts`: a font cut to the characters a text, presets, custom ranges and text files ask for, and
 * whatever its layout reaches from them. WOFF2 stays greyed: Android ships no Brotli encoder.
 */
@Composable
fun FontSubsetter(model: FontSubsetterModel = viewModel()) {
    val context = LocalContext.current
    val source = model.source
    val selection = model.selection
    val result = model.result
    val cff = source?.font?.isCff == true
    lateinit var picker: CanonTextFilePicker
    picker = rememberCanonTextFilePicker(arrayOf("text/*")) { model.addText(it, picker.fileName ?: "") }

    val banner = CanonSection.canvas(CanonCanvasSize.Fixed(220.dp)) {
        SubsetPreview(model.preview, { model.preview = it }, source?.typeface, result, selection.keptSet.takeIf { source != null })
    }

    val font = CanonSection.of {
        CanonRows {
            val opening = model.opening
            if (source != null) {
                val size = Formatter.formatFileSize(context, source.size)
                CanonHeading("Source")
                CanonRow(source.name, detail = size, flush = true) { CanonButton("Clear", icon = pencil(R.drawable.pencil_trash_2), onClick = model::clear) }
                CanonTiles(
                    listOf(
                        CanonTile("Family", source.facts.family.ifEmpty { DASH }),
                        CanonTile("Style", source.facts.style),
                        CanonTile("Glyphs", "%,d".format(source.facts.glyphCount)),
                        CanonTile("Size", size),
                    ),
                )
            } else if (opening != null) {
                CanonHeading("Source")
                CanonRow(opening) { CanonLoader(cell = 5.dp, gap = 1.dp, colour = LocalDelphiColours.current.mutedForeground) }
            } else {
                CanonDropZone(
                    "Drop font file here",
                    icon = pencil(R.drawable.pencil_file_text),
                    mimeTypes = fontTypes + "text/*",
                    photos = null,
                    multiple = true,
                    paste = false,
                    onFiles = model::take,
                )
            }
            model.error?.let { CanonStatusRow(it, CanonTone.Warn) }
        }
    }

    val characters = CanonSection.of {
        CanonRows {
            CanonHeading("Text")
            CanonTextArea(model.text, model::type, placeholder = "Type or paste", height = 96.dp, label = "Text")
            for (file in model.files) {
                val detail = if (file.characters == 1) "1 character" else "%,d characters".format(file.characters)
                CanonRow(file.name, detail = detail, flush = true) { CanonButton("Remove", icon = pencil(R.drawable.pencil_trash_2)) { model.remove(file) } }
            }
            CanonButton("Add text file", kind = CanonButtonKind.Secondary, icon = pencil(R.drawable.pencil_file_text)) { picker.open() }
            CanonHeading("Ranges")
            CanonGrid(columns = 2) {
                for (preset in FontSubsetSelection.presets) {
                    CanonButton(preset.label, kind = CanonButtonKind.Segment, selected = preset.id in model.presets) { model.toggle(preset.id) }
                }
            }
            CanonHeading("Custom")
            CanonTextCell(
                model.custom,
                model::typeCustom,
                Modifier.fillMaxWidth().semantics { contentDescription = "Custom" },
                placeholder = "U+0000-00FF, U+20AC",
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Characters, autoCorrectEnabled = false, imeAction = ImeAction.Done),
            )
            if (selection.invalid.isNotEmpty()) {
                CanonStatusRow("Please specify range as U+0000-00FF: ${selection.invalid.joinToString(", ")}", CanonTone.Warn)
            }
            CanonTiles(
                listOf(
                    CanonTile("Characters", "%,d".format(selection.kept.size)),
                    CanonTile("Glyphs", model.glyphs?.let { "%,d".format(it) } ?: DASH),
                ),
            )
        }
    }

    val output = CanonSection.of {
        CanonRows {
            CanonHeading("Format")
            CanonSegmented(
                Format.entries.map { it.label },
                model.format.ordinal,
                enabled = !model.job.busy,
                disabledIndices = setOfNotNull(Format.Woff2.ordinal, Format.Ttf.ordinal.takeIf { cff }),
            ) { model.pick(Format.entries[it]) }
            if (cff) CanonStatusRow("TTF: CFF outlines", CanonTone.Muted)
            CanonStatusRow("WOFF2: No encoder", CanonTone.Muted)
            AVEditJobPanel(model.job, "Subset", pencil(R.drawable.pencil_scissors), "Failed", enabled = selection.kept.isNotEmpty(), onStart = model::subset)
            if (source != null && result != null) {
                CanonHeading("Size")
                CanonCompressionScale(source.size, result.size, model.format.label, Modifier.height(140.dp))
            }
        }
    }

    val css = if (source == null || selection.ranges.isEmpty()) null else CanonSection.of {
        val face = FontSubsetSelection.Face(source.family, model.outputName, model.format, source.style, selection.ranges)
        CanonRows { CanonCodeBlock(remember(source, model.outputName, model.format, selection) { FontSubsetSelection.fontFaceCss(face) }, language = "CSS") }
    }

    val dropped = if (source == null || result == null) emptyList() else source.facts.tables - result.tables.toSet()
    val droppedTables = if (dropped.isEmpty()) null else CanonSection.of {
        CanonRows {
            CanonHeading("Dropped tables")
            for (tag in dropped) FontTableRow(tag.trim(), FontEngine.tableDescriptions[tag])
        }
    }

    val placeholder = if (source != null) null else CanonSection.of {
        CanonRows { CanonEmptyRow("Open a font to see its @font-face rule with the associated unicode range") }
    }

    CanonSplit(
        sidebar = listOf(font, characters, output),
        main = listOfNotNull(css, droppedTables, placeholder),
        banner = banner,
        collapsesTo = 110.dp,
    )
}

/**
 * dt-ios FontSubsetPreview: the preview text set in the font, the characters the subset keeps in ink, the ones it leaves out
 * faint. Once a subset exists the kept characters are drawn by the subset font itself. [kept] null: no font yet, all faint.
 */
@Composable
private fun SubsetPreview(text: String, onChange: (String) -> Unit, source: Typeface?, result: SubsetResult?, kept: Set<Int>?) {
    val c = LocalDelphiColours.current
    val faint = c.mutedForeground.copy(alpha = 0.45f)
    val sourceFamily = remember(source) { source?.let { FontFamily(it) } }
    val subsetFamily = remember(result, sourceFamily) { result?.typeface?.let { FontFamily(it) } ?: sourceFamily }
    val styled = remember(kept, sourceFamily, subsetFamily, c) {
        VisualTransformation { typed ->
            val shown = keptRuns(typed.text) { kept != null && it in kept }.fold(AnnotatedString.Builder()) { out, (run, keeps) ->
                out.apply { withStyle(SpanStyle(if (keeps) c.foreground else faint, fontFamily = if (keeps) subsetFamily else sourceFamily)) { append(run) } }
            }
            TransformedText(shown.toAnnotatedString(), OffsetMapping.Identity)
        }
    }
    Column(Modifier.fillMaxSize().padding(top = LocalCanonCanvas.current.top + CanonMetrics.panelPadding)) {
        Text(
            if (result == null) "Original" else "Subset",
            Modifier.align(Alignment.End).padding(horizontal = CanonMetrics.panelPadding),
            style = CanonText.captionSemibold,
            color = c.mutedForeground,
        )
        BasicTextField(
            text,
            onChange,
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = CanonMetrics.panelPadding).semantics { contentDescription = "Preview" },
            textStyle = previewStyle.copy(color = c.foreground),
            cursorBrush = SolidColor(c.primary),
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false),
            visualTransformation = styled,
        )
    }
}

/** [text] in runs whose graphemes are all kept or all left out; controls count as kept. */
internal fun keptRuns(text: String, keeps: (Int) -> Boolean): List<Pair<String, Boolean>> {
    val breaks = BreakIterator.getCharacterInstance().apply { setText(text) }
    val runs = ArrayList<Pair<String, Boolean>>()
    var runStart = 0
    var runKept: Boolean? = null
    var start = breaks.first()
    var end = breaks.next()
    while (end != BreakIterator.DONE) {
        val kept = text.substring(start, end).codePoints().allMatch { keeps(it) || Character.getType(it).toByte() == Character.CONTROL }
        if (runKept != null && kept != runKept) {
            runs += text.substring(runStart, start) to !kept
            runStart = start
        }
        runKept = kept
        start = end
        end = breaks.next()
    }
    if (runKept != null) runs += text.substring(runStart) to runKept
    return runs
}
