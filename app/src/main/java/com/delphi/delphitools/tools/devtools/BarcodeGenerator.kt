package com.delphi.delphitools.tools.devtools

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.delphi.delphitools.R
import com.delphi.delphitools.canon.CanonButton
import com.delphi.delphitools.canon.CanonButtonKind
import com.delphi.delphitools.canon.CanonCanvasSize
import com.delphi.delphitools.canon.CanonColourWell
import com.delphi.delphitools.canon.CanonGrid
import com.delphi.delphitools.canon.CanonHeading
import com.delphi.delphitools.canon.CanonNumberField
import com.delphi.delphitools.canon.CanonRow
import com.delphi.delphitools.canon.CanonRows
import com.delphi.delphitools.canon.CanonSection
import com.delphi.delphitools.canon.CanonSegmented
import com.delphi.delphitools.canon.CanonSplit
import com.delphi.delphitools.canon.CanonStatusRow
import com.delphi.delphitools.canon.CanonSwitch
import com.delphi.delphitools.canon.CanonTextCell
import com.delphi.delphitools.canon.CanonTile
import com.delphi.delphitools.canon.CanonTiles
import com.delphi.delphitools.canon.CanonTone
import com.delphi.delphitools.canon.pencil
import com.delphi.delphitools.colour.Rgb
import com.delphi.delphitools.colour.contrastFigure
import com.delphi.delphitools.colour.contrastRatio
import com.delphi.delphitools.tools.FileExport
import com.delphi.delphitools.tools.TYPING_DELAY_MS
import com.delphi.delphitools.tools.audiovideo.AVEditJob
import com.delphi.delphitools.tools.audiovideo.avEditRoot
import com.delphi.delphitools.tools.images.ImageFiles
import com.delphi.delphitools.ui.theme.DelphiMono
import com.delphi.delphitools.ui.theme.LocalDelphiColours
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val DASH = "—"
private val fieldMono = TextStyle(fontFamily = DelphiMono, fontSize = 16.sp)

/** dt-ios BarcodeGeneratorViewModel and its controller's state: one typed content, or a batch with one payload per row. */
class BarcodeGeneratorModel(private val application: Application) : AndroidViewModel(application) {
    var isBatch by mutableStateOf(false)
        private set
    val batch = CodeBatch()
    val job = AVEditJob(viewModelScope, avEditRoot(application, "code-genny"), media = false)
    var extended by mutableStateOf(false)
        private set
    var kind by mutableStateOf(BarcodeKind.Code128)
        private set

    /** What the field shows; [content] follows it after a typing pause. */
    var field by mutableStateOf("")
        private set
    var content by mutableStateOf("")
        private set
    var foreground by mutableStateOf(Rgb.black)
        private set
    var background by mutableStateOf(Rgb.white)
        private set
    var transparent by mutableStateOf(false)
        private set
    var padding by mutableIntStateOf(BarcodeKind.Code128.defaultPadding)
        private set
    var module by mutableIntStateOf(6)
        private set
    var numbers by mutableStateOf(true)
        private set
    var svg by mutableStateOf(false)

    var sheet by mutableStateOf<CodeSheet?>(null)
        private set
    var failure by mutableStateOf<String?>(null)
        private set
    var shownText by mutableStateOf("")
        private set
    private var typing: Job? = null

    fun chooseBatch(value: Boolean) {
        isBatch = value
        if (value && batch.items.isEmpty() && content.isNotEmpty()) batch.add(listOf(content), show = true)
        refresh()
    }

    fun changeExtended(value: Boolean) {
        extended = value
        refresh()
    }

    fun chooseKind(value: BarcodeKind) {
        kind = value
        padding = value.defaultPadding
        refresh()
    }

    fun type(text: String) {
        field = text
        typing?.cancel()
        typing = viewModelScope.launch {
            delay(TYPING_DELAY_MS)
            content = text
            refresh()
        }
    }

    fun changeForeground(value: Rgb) {
        foreground = value
        refresh()
    }

    fun changeBackground(value: Rgb) {
        background = value
        refresh()
    }

    fun changeTransparent(value: Boolean) {
        transparent = value
        refresh()
    }

    fun changeNumbers(value: Boolean) {
        numbers = value
        refresh()
    }

    /** A typed number waits for the typing pause; a step applies at once. */
    fun changePadding(value: Int, typed: Boolean) {
        padding = value
        later(typed)
    }

    fun changeModule(value: Int, typed: Boolean) {
        module = value
        later(typed)
    }

    fun later(typed: Boolean) {
        typing?.cancel()
        if (!typed) return refresh()
        typing = viewModelScope.launch {
            delay(TYPING_DELAY_MS)
            refresh()
        }
    }

    private fun refresh() {
        job.reset()
        show()
    }

    /** Draws the content or the shown row; a written ZIP stays. */
    fun show() {
        when (val found = BarcodeEngine.modules(if (isBatch) batch.shownText else content, kind, extended)) {
            BarcodeModules.Empty -> {
                sheet = null
                failure = null
            }
            is BarcodeModules.Failure -> {
                sheet = null
                failure = found.message
            }
            is BarcodeModules.Code -> {
                sheet = lay(found)
                failure = null
                shownText = found.text
            }
        }
    }

    private fun lay(code: BarcodeModules.Code) =
        BarcodeEngine.sheet(code.rows, code.rowHeight, code.text, kind, padding, foreground, if (transparent) null else background, numbers)

    fun exportBatch() {
        val stem = kind.fileStem
        job.exportCodes(
            "$stem-batch-${System.currentTimeMillis()}.zip",
            batch.items.map { it.text },
            fileName = { text, taken ->
                val name = "$stem-${CodeBatch.letterName(text)}"
                CodeBatch.uniqueName("$name.png", taken) { "$name-$it.png" }
            },
        ) { text -> (BarcodeEngine.modules(text, kind, extended) as? BarcodeModules.Code)?.let { lay(it).png(application, module.toFloat()) } }
    }

    val pixels get() = sheet?.pixelSize(module.toFloat())

    fun copy(context: Context) {
        val written = sheet ?: return
        val pixels = module.toFloat()
        viewModelScope.launch {
            if (svg) {
                context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("SVG", written.svg(pixels)))
            } else {
                val data = withContext(Dispatchers.Default) { written.png(context, pixels) } ?: return@launch
                ImageFiles.copyPng(context, data, "${kind.fileStem}.png")
            }
        }
    }

    fun export(context: Context) {
        val written = sheet ?: return
        val pixels = module.toFloat()
        viewModelScope.launch {
            if (svg) {
                FileExport.share(context, written.svg(pixels).toByteArray(), "${kind.fileStem}.svg", "image/svg+xml")
            } else {
                val data = withContext(Dispatchers.Default) { written.png(context, pixels) } ?: return@launch
                FileExport.share(context, data, "${kind.fileStem}.png", "image/png")
            }
        }
    }
}

@Composable
fun BarcodeGenerator(model: BarcodeGeneratorModel = viewModel()) {
    val c = LocalDelphiColours.current
    val context = LocalContext.current
    val kinds = BarcodeKind.entries
    val kind = model.kind
    val sheet = model.sheet

    val contentBlock = CanonSection.of {
        CanonRows {
            CanonHeading("Input")
            CanonSegmented(listOf("Solo", "Batch"), if (model.isBatch) 1 else 0, Modifier.semantics { contentDescription = "Input" }) { model.chooseBatch(it == 1) }
            CanonHeading("Content")
            CanonSegmented(kinds.map { it.label }, kinds.indexOf(kind), Modifier.semantics { contentDescription = "Barcode Type" }) { model.chooseKind(kinds[it]) }
            if (kind.extends) {
                CanonRow("Extended character support", detail = "May break with some older scanners") { CanonSwitch(model.extended, onCheckedChange = model::changeExtended) }
            }
            val keyboardType = if (kind == BarcodeKind.Ean13) KeyboardType.Number else KeyboardType.Text
            if (!model.isBatch) CanonTextCell(
                model.field,
                model::type,
                Modifier.fillMaxWidth().semantics { contentDescription = "Content" },
                placeholder = kind.placeholder,
                textStyle = fieldMono,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    keyboardType = keyboardType,
                    imeAction = ImeAction.Done,
                ),
            )
            model.failure?.let { CanonStatusRow(it, CanonTone.Warn) }
            if (model.isBatch) CodeBatchRows(model.batch, kind.placeholder, model.job, keyboardType, showsUploaded = true, model::exportBatch, model::later)
        }
    }

    val lookBlock = CanonSection.of {
        CanonRows {
            var paddingTyped by remember { mutableStateOf(false) }
            var moduleTyped by remember { mutableStateOf(false) }
            CanonHeading("Colours")
            CanonColourWell(model.foreground, model::changeForeground, label = "Foreground")
            // ponytail: dimmed while transparent but still editable; the iOS well also stops taking input
            CanonColourWell(model.background, model::changeBackground, Modifier.alpha(if (model.transparent) 0.4f else 1f), label = "Background")
            CanonRow("Transparent") { CanonSwitch(model.transparent, onCheckedChange = model::changeTransparent) }
            CanonRow("Padding", detail = "Modules", flush = true) {
                CanonNumberField(model.padding, { model.changePadding(it, paddingTyped) }, Modifier.onFocusChanged { paddingTyped = it.hasFocus }, range = 0..40)
            }
            CanonRow("Module", flush = true) {
                CanonNumberField(model.module, { model.changeModule(it, moduleTyped) }, Modifier.onFocusChanged { moduleTyped = it.hasFocus }, range = 1..20, unit = "px")
            }
            if (kind.is1D) CanonRow("Show numbers") { CanonSwitch(model.numbers, onCheckedChange = model::changeNumbers) }
        }
    }

    val outputBlock = CanonSection.of {
        CanonRows {
            val paper = if (model.transparent) Rgb.white else model.background
            val tiles = mutableListOf(
                CanonTile("Modules", sheet?.let { if (it.rows == 1) "${it.columns}" else "${it.columns} × ${it.rows}" } ?: DASH),
                CanonTile("Characters", "${model.content.codePointCount(0, model.content.length)}"),
                CanonTile("Contrast", contrastFigure(contrastRatio(model.foreground, paper)) + ":1"),
            )
            if (kind == BarcodeKind.Ean13) tiles += CanonTile("Check digit", if (sheet == null) DASH else model.shownText.takeLast(1))
            CanonHeading("Code")
            CanonTiles(tiles)
            CanonHeading("Format")
            CanonSegmented(listOf("PNG", "SVG"), if (model.svg) 1 else 0, Modifier.semantics { contentDescription = "Format" }) { model.svg = it == 1 }
            CanonGrid {
                CanonButton("Copy", Modifier.weight(1f).fillMaxHeight(), enabled = sheet != null, icon = pencil(R.drawable.pencil_copy), flashesCopied = true) {
                    model.copy(context)
                }
                CanonButton("Export", Modifier.weight(1f).fillMaxHeight(), kind = CanonButtonKind.Primary, enabled = sheet != null, icon = pencil(R.drawable.pencil_share), oversized = true) {
                    model.export(context)
                }
            }
        }
    }

    val canvas = CanonSection.canvas(CanonCanvasSize.Aspect(1f), background = c.card, maxHeight = 520.dp) {
        CodeSheetPicture(sheet, kind.label, model.pixels, pencil(R.drawable.pencil_barcode), if (sheet == null) null else model.shownText, model.batch.takeIf { model.isBatch }, model::show)
    }

    CanonSplit(sidebar = listOf(canvas), main = listOfNotNull(contentBlock, lookBlock, outputBlock.takeIf { !model.isBatch }), halves = true, collapsesTo = 240.dp)
}
