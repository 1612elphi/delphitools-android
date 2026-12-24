package com.delphi.delphitools.tools.devtools

import android.app.Application
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.delphi.delphitools.R
import com.delphi.delphitools.canon.CanonButton
import com.delphi.delphitools.canon.CanonButtonKind
import com.delphi.delphitools.canon.CanonCanvasSize
import com.delphi.delphitools.canon.CanonColourWell
import com.delphi.delphitools.canon.CanonDropZone
import com.delphi.delphitools.canon.CanonGrid
import com.delphi.delphitools.canon.CanonHeading
import com.delphi.delphitools.canon.CanonMetrics
import com.delphi.delphitools.canon.CanonNumberField
import com.delphi.delphitools.canon.CanonRow
import com.delphi.delphitools.canon.CanonRows
import com.delphi.delphitools.canon.CanonSection
import com.delphi.delphitools.canon.CanonSegmented
import com.delphi.delphitools.canon.CanonPinnable
import com.delphi.delphitools.canon.CanonSharedText
import com.delphi.delphitools.canon.CanonSplit
import com.delphi.delphitools.canon.CanonStatusRow
import com.delphi.delphitools.canon.CanonSwitch
import com.delphi.delphitools.canon.CanonTextCell
import com.delphi.delphitools.canon.CanonTile
import com.delphi.delphitools.canon.CanonTiles
import com.delphi.delphitools.canon.CanonTone
import com.delphi.delphitools.canon.canonClickable
import com.delphi.delphitools.canon.pencil
import com.delphi.delphitools.canon.toCanonColor
import com.delphi.delphitools.colour.Rgb
import com.delphi.delphitools.colour.contrastFigure
import com.delphi.delphitools.colour.contrastRatio
import com.delphi.delphitools.settings.AppSettings
import com.delphi.delphitools.settings.RememberedInput
import com.delphi.delphitools.shell.ShareKind
import com.delphi.delphitools.tools.FileExport
import com.delphi.delphitools.widgets.Shortcuts
import com.delphi.delphitools.tools.TYPING_DELAY_MS
import com.delphi.delphitools.tools.ToolUndoActions
import com.delphi.delphitools.tools.UndoStack
import com.delphi.delphitools.tools.audiovideo.AVEditJob
import com.delphi.delphitools.tools.audiovideo.avEditRoot
import com.delphi.delphitools.tools.images.ImageFiles
import com.delphi.delphitools.ui.theme.CanonText
import com.delphi.delphitools.ui.theme.DelphiFont
import com.delphi.delphitools.ui.theme.DelphiMono
import com.delphi.delphitools.ui.theme.LocalDelphiColours
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val DASH = "—"
private const val LOGO_MAX = 512
private const val TOOL_ID = "qr-genny"
private val fieldMono = TextStyle(fontFamily = DelphiMono, fontSize = 16.sp)
private val swatchWidth = 76.dp

private fun placeholder(type: QrContentType) = when (type) {
    QrContentType.Text -> "Enter text"
    QrContentType.Url -> "https://example.com"
    QrContentType.Email -> "hello@example.com"
    QrContentType.Phone, QrContentType.Sms -> "+1234567890"
    QrContentType.Wifi -> "Network name"
    QrContentType.Event -> "Event title"
}

private fun keyboard(type: QrContentType) = when (type) {
    QrContentType.Text, QrContentType.Wifi, QrContentType.Event -> KeyboardType.Text
    QrContentType.Url -> KeyboardType.Uri
    QrContentType.Email -> KeyboardType.Email
    QrContentType.Phone, QrContentType.Sms -> KeyboardType.Phone
}

/** dt-ios QRGeneratorViewModel and its controller's state: one code of the chosen kind, or a batch with one text payload per row. */
class QrGeneratorModel(private val application: Application) : AndroidViewModel(application) {
    var isBatch by mutableStateOf(false)
        private set
    val batch = CodeBatch()
    val job = AVEditJob(viewModelScope, avEditRoot(application, TOOL_ID))

    var type by mutableStateOf(QrContentType.Text)
        private set

    /** The text fields as shown; the code follows them after a typing pause. */
    var contentField by mutableStateOf("")
        private set
    var passwordField by mutableStateOf("")
        private set
    var messageField by mutableStateOf("")
        private set
    var locationField by mutableStateOf("")
        private set
    var notesField by mutableStateOf("")
        private set

    var encryption by mutableStateOf("WPA")
        private set
    var hidden by mutableStateOf(false)
        private set
    var event by mutableStateOf(QrEvent.startingAfter(Instant.now()))
        private set
    var correction by mutableStateOf(QrCorrection.Quartile)
        private set
    var foreground by mutableStateOf(Rgb.black)
        private set
    var background by mutableStateOf(Rgb.white)
        private set
    var size by mutableIntStateOf(600)
        private set
    var dot by mutableStateOf(QrDotStyle.Square)
        private set
    var eye by mutableStateOf(QrEyeStyle.Square)
        private set
    var pupil by mutableStateOf(QrPupilStyle.Square)
        private set
    var logo by mutableStateOf<QrLogo?>(null)
        private set
    var logoModules by mutableIntStateOf(9)
        private set
    var showInfo by mutableStateOf(false)
        private set
    var svg by mutableStateOf(false)

    var payload by mutableStateOf("")
        private set
    var matrix by mutableStateOf<List<BooleanArray>?>(null)
        private set
    var sheet by mutableStateOf<CodeSheet?>(null)
        private set
    var pixelsPerModule by mutableStateOf(1f)
        private set

    private var content = ""
    private var password = ""
    private var message = ""
    private var typing: Job? = null
    val history = UndoStack<Snapshot>()
    private var colourEdit: Pair<Boolean, Long>? = null
    private var cached: Pair<Pair<String, QrCorrection>, List<BooleanArray>?>? = null
    private val measurer = TextMeasurer(createFontFamilyResolver(application), Density(1f), LayoutDirection.Ltr)

    /** A logo needs the highest level to survive the modules it covers. */
    val effectiveCorrection get() = if (logo != null) QrCorrection.High else correction

    val tooLong get() = payload.isNotBlank() && matrix == null
    val extended get() = if (isBatch) batch.items.any { QrEngine.isExtended(it.text) } else QrEngine.isExtended(payload)
    val backwards get() = !isBatch && type == QrContentType.Event && event.endsBeforeStart()

    /** Typed content not yet stored. */
    private var unsaved = false

    init {
        val (dot, eye, pupil) = AppSettings.qrStyle.value.shapes()
        this.dot = dot
        this.eye = eye
        this.pupil = pupil
        contentField = RememberedInput.recall(application, TOOL_ID).orEmpty()
        content = contentField
        refresh()
    }

    /** Stores typed text and addresses; the other kinds put a network, a number or an event title in the same field. */
    fun remember() {
        if (!unsaved) return
        unsaved = false
        if (type == QrContentType.Text || type == QrContentType.Url) RememberedInput.store(application, TOOL_ID, contentField)
    }

    fun chooseBatch(value: Boolean) {
        isBatch = value
        refresh()
    }

    fun changeBatch(typed: Boolean) {
        typing?.cancel()
        if (!typed) return refresh()
        typing = viewModelScope.launch {
            delay(TYPING_DELAY_MS)
            refresh()
        }
    }

    fun type(field: Int, text: String) {
        when (field) {
            0 -> {
                contentField = text
                unsaved = true
            }
            1 -> passwordField = text
            2 -> messageField = text
            3 -> locationField = text
            else -> notesField = text
        }
        typing?.cancel()
        typing = viewModelScope.launch {
            delay(TYPING_DELAY_MS)
            content = contentField
            password = passwordField
            message = messageField
            event = event.copy(location = locationField, notes = notesField)
            remember()
            refresh()
        }
    }

    fun take(text: String) {
        val url = text.trim().takeIf(ShareKind::isWebUrl)
        typing?.cancel()
        type = if (url != null) QrContentType.Url else QrContentType.Text
        contentField = url ?: text
        content = contentField
        refresh()
    }

    fun chooseType(value: QrContentType) = change(record = true) { type = value }
    fun chooseEncryption(value: String) = change { encryption = value }
    fun changeHidden(value: Boolean) = change { hidden = value }
    fun changeAllDay(value: Boolean) = change(record = true) { event = event.copy(allDay = value) }
    fun changeStart(value: Instant) = change(record = true) { event = event.copy(start = value) }
    fun changeEnd(value: Instant) = change(record = true) { event = event.copy(end = value) }
    fun changeForeground(value: Rgb) = changeColour(true) { foreground = value }
    fun changeBackground(value: Rgb) = changeColour(false) { background = value }
    fun chooseCorrection(value: QrCorrection) = change(record = true) { correction = value }
    fun chooseDot(value: QrDotStyle) = change(record = true) { dot = value }
    fun chooseEye(value: QrEyeStyle) = change(record = true) { eye = value }
    fun choosePupil(value: QrPupilStyle) = change(record = true) { pupil = value }
    fun changeInfo(value: Boolean) = change { showInfo = value }
    fun changeLogoModules(value: Int) = change { logoModules = value }
    fun removeLogo() = change { logo = null }

    fun applyPreset(preset: QrStylePreset) = change(record = true) {
        dot = preset.dot
        eye = preset.eye
        pupil = preset.pupil
        foreground = preset.foreground
        background = preset.background
    }

    /** A typed size waits for the typing pause; a step applies at once. */
    fun changeSize(value: Int, typed: Boolean) {
        size = value
        typing?.cancel()
        if (!typed) return refresh()
        typing = viewModelScope.launch {
            delay(TYPING_DELAY_MS)
            refresh()
        }
    }

    fun setLogo(image: ImageBitmap) {
        viewModelScope.launch {
            val made = withContext(Dispatchers.Default) {
                val source = image.asAndroidBitmap()
                val scale = min(1f, LOGO_MAX.toFloat() / max(source.width, source.height))
                val fitted = if (scale < 1f) {
                    Bitmap.createScaledBitmap(source, max(1, (source.width * scale).roundToInt()), max(1, (source.height * scale).roundToInt()), true)
                } else {
                    source
                }
                ImageFiles.png(fitted)?.let { QrLogo(fitted.asImageBitmap(), it, fitted.width, fitted.height) }
            } ?: return@launch
            change { logo = made }
        }
    }

    private fun changeColour(foreground: Boolean, block: () -> Unit) {
        val now = SystemClock.uptimeMillis()
        val continues = QrEngine.continuesColour(colourEdit, foreground, now)
        change(record = !continues, block)
        colourEdit = foreground to now
    }

    private fun change(record: Boolean = false, block: () -> Unit) {
        val before = if (record) snapshot() else null
        block()
        if (before != null && snapshot() != before) {
            history.push(before)
            colourEdit = null
        }
        refresh()
    }

    /** dt-ios QRGeneratorViewModel.Snapshot; the event carries the location and notes fields. */
    data class Snapshot(
        val type: QrContentType,
        val content: String,
        val password: String,
        val message: String,
        val encryption: String,
        val hidden: Boolean,
        val event: QrEvent,
        val correction: QrCorrection,
        val foreground: Rgb,
        val background: Rgb,
        val size: Int,
        val dot: QrDotStyle,
        val eye: QrEyeStyle,
        val pupil: QrPupilStyle,
        val logoModules: Int,
    )

    private fun snapshot() = Snapshot(
        type, contentField, passwordField, messageField, encryption, hidden, event.copy(location = locationField, notes = notesField),
        correction, foreground, background, size, dot, eye, pupil, logoModules,
    )

    fun undo(redo: Boolean) {
        val s = (if (redo) history.redo(snapshot()) else history.undo(snapshot())) ?: return
        typing?.cancel()
        colourEdit = null
        type = s.type
        contentField = s.content
        passwordField = s.password
        messageField = s.message
        locationField = s.event.location
        notesField = s.event.notes
        content = s.content
        password = s.password
        message = s.message
        encryption = s.encryption
        hidden = s.hidden
        event = s.event
        correction = s.correction
        foreground = s.foreground
        background = s.background
        size = s.size
        dot = s.dot
        eye = s.eye
        pupil = s.pupil
        logoModules = s.logoModules
        unsaved = true
        remember()
        refresh()
    }

    private fun refresh() {
        job.reset()
        show()
    }

    /** Draws the content or the shown row; a written ZIP stays. */
    fun show() {
        payload = if (isBatch) batch.shownText else QrEngine.payload(type, content, password, encryption, hidden, message, event)
        val key = payload to effectiveCorrection
        val found = cached?.takeIf { it.first == key }?.second ?: QrEngine.matrix(payload, effectiveCorrection)
        cached = key to found
        matrix = found
        if (found == null) {
            sheet = null
            return
        }
        logo?.let { logoModules = logoModules.coerceIn(5, max(5, QrEngine.largestLogo(found.size))) }
        val info = if (showInfo && !isBatch) QrEngine.infoLines(type, content, password, encryption, hidden, event) else emptyList()
        val (made, pixels) = QrEngine.sheet(found, look(info)) { text, px ->
            measurer.measure(text, TextStyle(fontFamily = DelphiFont, fontSize = px.sp, fontWeight = FontWeight.Medium)).size.width.toFloat()
        }
        sheet = made
        pixelsPerModule = pixels
    }

    private fun look(info: List<String>) = QrEngine.Look(dot, eye, pupil, foreground, background, size, logo, logoModules, info)

    fun exportBatch() {
        val look = look(emptyList())
        val correction = effectiveCorrection
        job.exportCodes(
            "qr-codes-batch-${System.currentTimeMillis()}.zip",
            batch.items.map { it.text },
            fileName = { text, taken ->
                val name = "qr-${CodeBatch.asciiName(text)}"
                CodeBatch.uniqueName("$name.png", taken) { "$name ($it).png" }
            },
        ) { text ->
            QrEngine.matrix(text, correction)?.let { found ->
                val (sheet, pixels) = QrEngine.sheet(found, look) { _, _ -> 0f }
                sheet.png(application, pixels)
            }
        }
    }

    fun copy(context: Context) {
        val written = sheet ?: return
        val pixels = pixelsPerModule
        viewModelScope.launch {
            if (svg) {
                context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("SVG", written.svg(pixels)))
            } else {
                val data = withContext(Dispatchers.Default) { written.png(context, pixels) } ?: return@launch
                ImageFiles.copyPng(context, data, "qr-code.png")
            }
        }
    }

    fun export(context: Context) {
        val written = sheet ?: return
        val pixels = pixelsPerModule
        viewModelScope.launch {
            if (svg) {
                FileExport.share(context, written.svg(pixels).toByteArray(), "qr-code.svg", "image/svg+xml")
            } else {
                val data = withContext(Dispatchers.Default) { written.png(context, pixels) } ?: return@launch
                FileExport.share(context, data, "qr-code.png", "image/png")
            }
        }
    }
}

@Composable
fun QrGenerator(model: QrGeneratorModel = viewModel()) {
    val c = LocalDelphiColours.current
    val context = LocalContext.current
    val types = QrContentType.entries
    val type = model.type
    val sheet = model.sheet
    CanonSharedText(model::take)
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { model.remember() }
    DisposableEffect(model) { onDispose(model::remember) }
    CanonPinnable("QR tag", model.matrix != null) { Shortcuts.pinCode(context, model.payload) }
    ToolUndoActions(model.history.canUndo, model.history.canRedo, { model.undo(false) }, { model.undo(true) })
    val keyboardOptions = { kind: KeyboardType, words: Boolean ->
        KeyboardOptions(
            capitalization = if (words) KeyboardCapitalization.Sentences else KeyboardCapitalization.None,
            autoCorrectEnabled = false,
            keyboardType = kind,
            imeAction = ImeAction.Done,
        )
    }

    val contentBlock = CanonSection.of {
        CanonRows {
            CanonHeading("Input")
            CanonSegmented(listOf("Solo", "Batch"), if (model.isBatch) 1 else 0, Modifier.semantics { contentDescription = "Input" }) { model.chooseBatch(it == 1) }
            CanonHeading("Content")
            if (model.isBatch) {
                CodeBatchRows(model.batch, "Enter content...", model.job, showsUploaded = false, onExport = model::exportBatch, onChange = model::changeBatch)
                CodeWarnings(model)
                return@CanonRows
            }
            CanonSegmented(types.map { it.title }, types.indexOf(type), Modifier.semantics { contentDescription = "Type" }, columns = 4) { model.chooseType(types[it]) }
            CanonTextCell(
                model.contentField,
                { model.type(0, it) },
                Modifier.fillMaxWidth().semantics { contentDescription = type.title },
                placeholder = placeholder(type),
                textStyle = fieldMono,
                keyboardOptions = keyboardOptions(keyboard(type), false),
            )
            if (type == QrContentType.Wifi) {
                CanonRow("Password", flush = true) {
                    CanonTextCell(model.passwordField, { model.type(1, it) }, Modifier.fillMaxWidth(), textStyle = fieldMono, keyboardOptions = keyboardOptions(KeyboardType.Password, false))
                }
                CanonHeading("Encryption")
                CanonSegmented(
                    QrEngine.wifiEncryptions,
                    QrEngine.wifiEncryptions.indexOf(model.encryption),
                    Modifier.semantics { contentDescription = "Encryption" },
                ) { model.chooseEncryption(QrEngine.wifiEncryptions[it]) }
                CanonRow("Hidden network") { CanonSwitch(model.hidden, onCheckedChange = model::changeHidden) }
            }
            if (type == QrContentType.Sms) {
                CanonRow("Message", flush = true) {
                    CanonTextCell(
                        model.messageField,
                        { model.type(2, it) },
                        Modifier.fillMaxWidth(),
                        placeholder = "Message body (optional)",
                        textStyle = fieldMono,
                        keyboardOptions = keyboardOptions(KeyboardType.Text, false),
                    )
                }
            }
            if (type == QrContentType.Event) {
                val event = model.event
                CanonRow("Location", flush = true) {
                    CanonTextCell(model.locationField, { model.type(3, it) }, Modifier.fillMaxWidth(), textStyle = fieldMono, keyboardOptions = keyboardOptions(KeyboardType.Text, true))
                }
                CanonRow("All day") { CanonSwitch(event.allDay, onCheckedChange = model::changeAllDay) }
                CanonRow("Starts", flush = true) { DateCell(event.start, event.allDay, "Starts", model::changeStart) }
                CanonRow("Ends", flush = true) { DateCell(event.end, event.allDay, "Ends", model::changeEnd) }
                CanonRow("Notes", flush = true) {
                    CanonTextCell(model.notesField, { model.type(4, it) }, Modifier.fillMaxWidth(), textStyle = fieldMono, keyboardOptions = keyboardOptions(KeyboardType.Text, true))
                }
            }
            if (model.backwards) CanonStatusRow("Causality violation: End date before start date.", CanonTone.Warn)
            CodeWarnings(model)
        }
    }

    val styleBlock = CanonSection.of {
        CanonRows {
            val ink = model.foreground
            val paper = model.background
            CanonHeading("Presets")
            Swatches(
                QrStylePreset.all.map { preset -> Swatch(preset.name, preset.background) { drawSample(it, preset.dot, preset.eye, preset.pupil, preset.foreground) } },
                QrStylePreset.all.indexOfFirst { p ->
                    p.dot == model.dot && p.eye == model.eye && p.pupil == model.pupil &&
                        CodeSheet.hex(p.foreground) == CodeSheet.hex(ink) && CodeSheet.hex(p.background) == CodeSheet.hex(paper)
                }.takeIf { it >= 0 },
            ) { model.applyPreset(QrStylePreset.all[it]) }
            CanonHeading("Dots")
            Swatches(QrDotStyle.entries.map { style -> Swatch(style.title, paper) { drawDots(it, style, ink) } }, model.dot.ordinal) {
                model.chooseDot(QrDotStyle.entries[it])
            }
            CanonHeading("Eyes")
            Swatches(QrEyeStyle.entries.map { style -> Swatch(style.title, paper) { drawEye(it, style, model.pupil, ink) } }, model.eye.ordinal) {
                model.chooseEye(QrEyeStyle.entries[it])
            }
            CanonHeading("Pupils")
            Swatches(QrPupilStyle.entries.map { style -> Swatch(style.title, paper) { drawEye(it, model.eye, style, ink) } }, model.pupil.ordinal) {
                model.choosePupil(QrPupilStyle.entries[it])
            }
        }
    }

    val logoBlock = CanonSection.of {
        CanonRows {
            val logo = model.logo
            CanonHeading("Logo")
            if (logo == null) {
                CanonDropZone("Add a logo to the centre", icon = pencil(R.drawable.pencil_stamp), onImages = { images, _ -> images.firstOrNull()?.let(model::setLogo) })
            } else {
                CanonRow("Logo", detail = "${logo.width} × ${logo.height} px", flush = true) {
                    CanonButton("", icon = pencil(R.drawable.pencil_trash_2), contentDescription = "Remove", onClick = model::removeLogo)
                }
                val largest = max(5, QrEngine.largestLogo(model.matrix?.size ?: 21))
                CanonRow("Logo size", flush = true) {
                    CanonNumberField(model.logoModules, model::changeLogoModules, range = 5..largest)
                }
            }
        }
    }

    val outputBlock = CanonSection.of {
        CanonRows {
            var sizeTyped by remember { mutableStateOf(false) }
            val corrections = QrCorrection.entries
            val level = model.effectiveCorrection
            val n = model.matrix?.size ?: 0
            CanonHeading("Colours")
            CanonColourWell(model.foreground, model::changeForeground, label = "Foreground")
            CanonColourWell(model.background, model::changeBackground, label = "Background")
            CanonHeading("Error Correction")
            CanonSegmented(
                corrections.map { it.label },
                corrections.indexOf(level),
                Modifier.semantics { contentDescription = "Error Correction" },
                columns = 2,
                // logo forces level h
                disabledIndices = if (model.logo != null) setOf(0, 1, 2) else emptySet(),
            ) { model.chooseCorrection(corrections[it]) }
            CanonRow("Size", flush = true) {
                CanonNumberField(model.size, { model.changeSize(it, sizeTyped) }, Modifier.onFocusChanged { sizeTyped = it.hasFocus }, range = 200..1200, step = 50, unit = "px")
            }
            CanonRow("Add information") { CanonSwitch(model.showInfo, onCheckedChange = model::changeInfo) }
            if (model.isBatch) return@CanonRows
            CanonHeading("Code")
            CanonTiles(
                listOf(
                    CanonTile("Version", if (n > 0) "${(n - 17) / 4}" else DASH),
                    CanonTile("Modules", if (n > 0) "$n × $n" else DASH),
                    CanonTile("Error Correction", level.code + " · " + level.label.filter { it.isDigit() || it == '%' }),
                    CanonTile("Payload", "${model.payload.toByteArray().size} B"),
                    CanonTile("Contrast", contrastFigure(contrastRatio(model.foreground, model.background)) + ":1"),
                ),
            )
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
        CodeSheetPicture(sheet, "QR code", sheet?.pixelSize(model.pixelsPerModule), pencil(R.drawable.pencil_qr_code), model.payload.ifBlank { null }, model.batch.takeIf { model.isBatch }, model::show)
    }

    CanonSplit(sidebar = listOf(canvas), main = listOf(contentBlock, styleBlock, logoBlock, outputBlock), halves = true, collapsesTo = 240.dp)
}

@Composable
private fun CodeWarnings(model: QrGeneratorModel) {
    if (model.tooLong) {
        CanonStatusRow("Too long for a QR code. Shorten your text!", CanonTone.Warn)
    } else if (model.extended) {
        CanonStatusRow("Code contains extended characters, this may break with some older scanners", CanonTone.Warn)
    }
}

@Composable
private fun DateCell(value: Instant, dateOnly: Boolean, label: String, onChange: (Instant) -> Unit) {
    val c = LocalDelphiColours.current
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    val shown = QrEvent(allDay = dateOnly, start = value, end = value).shown(value)
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = CanonMetrics.controlHeight)
            .background(c.card)
            .canonClickable {
                val at = LocalDateTime.ofInstant(value, zone)
                DatePickerDialog(context, { _, year, month, day ->
                    val date = at.withYear(year).withMonth(month + 1).withDayOfMonth(day)
                    if (dateOnly) {
                        onChange(date.atZone(zone).toInstant())
                    } else {
                        TimePickerDialog(context, { _, hour, minute ->
                            onChange(date.withHour(hour).withMinute(minute).withSecond(0).withNano(0).atZone(zone).toInstant())
                        }, at.hour, at.minute, DateFormat.is24HourFormat(context)).show()
                    }
                }, at.year, at.monthValue - 1, at.dayOfMonth).show()
            }
            .semantics { contentDescription = label }
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Text(shown, style = TextStyle(fontFamily = DelphiMono, fontSize = 15.sp), color = c.foreground)
    }
}

private class Swatch(val title: String, val paper: Rgb, val draw: DrawScope.(SheetRect) -> Unit)

// dt-ios QRStyleSwatches
@Composable
private fun Swatches(items: List<Swatch>, selected: Int?, onPick: (Int) -> Unit) {
    val c = LocalDelphiColours.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = min(6, max(3, (maxWidth / swatchWidth).toInt()))
        CanonGrid(columns) {
            items.forEachIndexed { index, item ->
                val lit = index == selected
                Column(
                    Modifier
                        .background(if (lit) c.accentBg else c.card)
                        .canonClickable { if (!lit) onPick(index) }
                        .clearAndSetSemantics {
                            contentDescription = item.title
                            role = Role.Button
                            this.selected = lit
                        }
                        .padding(start = 4.dp, top = 10.dp, end = 4.dp, bottom = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val border = if (lit) c.primary else c.border
                    Canvas(Modifier.size(40.dp)) {
                        drawRect(item.paper.toCanonColor())
                        val inset = 6.dp.toPx()
                        item.draw(this, SheetRect(inset, inset, size.width - inset * 2, size.height - inset * 2))
                        val width = (if (lit) CanonMetrics.frame else CanonMetrics.hairline).toPx()
                        drawRect(border, Offset(width / 2, width / 2), Size(size.width - width, size.height - width), style = Stroke(width))
                    }
                    Text(
                        item.title,
                        style = if (lit) CanonText.captionSemibold else CanonText.caption,
                        color = if (lit) c.primary else c.foreground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

private val patch = listOf(booleanArrayOf(true, true, false), booleanArrayOf(true, false, true), booleanArrayOf(false, true, true))

private fun DrawScope.drawDots(rect: SheetRect, style: QrDotStyle, ink: Rgb) {
    val module = rect.width / 3
    fun dark(r: Int, c: Int) = r in patch.indices && c in 0..2 && patch[r][c]
    val path = Path()
    for (r in 0 until 3) for (c in 0 until 3) {
        if (!patch[r][c]) continue
        val cell = SheetRect(rect.x + c * module, rect.y + r * module, module, module)
        QrEngine.dotPath(cell, style, dark(r - 1, c), dark(r + 1, c), dark(r, c - 1), dark(r, c + 1)).toPath(path)
    }
    drawPath(path, ink.toCanonColor())
}

private fun DrawScope.drawEye(rect: SheetRect, eye: QrEyeStyle, pupil: QrPupilStyle, ink: Rgb) {
    val (ring, centre) = QrEngine.eyePaths(rect, eye, pupil, rect.width / 7)
    val colour = ink.toCanonColor()
    drawPath(ring.toPath().apply { fillType = PathFillType.EvenOdd }, colour)
    drawPath(centre.toPath(), colour)
}

private fun DrawScope.drawSample(rect: SheetRect, dot: QrDotStyle, eye: QrEyeStyle, pupil: QrPupilStyle, ink: Rgb) {
    val module = rect.width / 10
    drawEye(SheetRect(rect.x, rect.y, module * 7, module * 7), eye, pupil, ink)
    val cells = listOf(0 to 8, 1 to 8, 1 to 9, 3 to 9, 8 to 0, 8 to 1, 9 to 1, 9 to 3, 8 to 5, 9 to 5, 9 to 6, 7 to 8, 8 to 8, 8 to 9)
    val set = cells.toSet()
    val path = Path()
    for ((r, c) in cells) {
        val cell = SheetRect(rect.x + c * module, rect.y + r * module, module, module)
        QrEngine.dotPath(cell, dot, (r - 1 to c) in set, (r + 1 to c) in set, (r to c - 1) in set, (r to c + 1) in set).toPath(path)
    }
    drawPath(path, ink.toCanonColor())
}
