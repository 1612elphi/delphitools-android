package com.delphi.delphitools.tools.turbonerd

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextMotion
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.delphi.delphitools.R
import com.delphi.delphitools.canon.CanonButton
import com.delphi.delphitools.canon.CanonCanvasSize
import com.delphi.delphitools.canon.CanonEmptyRow
import com.delphi.delphitools.canon.CanonHeading
import com.delphi.delphitools.canon.CanonMetrics
import com.delphi.delphitools.canon.CanonRow
import com.delphi.delphitools.canon.CanonRows
import com.delphi.delphitools.canon.CanonSection
import com.delphi.delphitools.canon.CanonSplit
import com.delphi.delphitools.canon.CanonStatus
import com.delphi.delphitools.canon.CanonStatusRow
import com.delphi.delphitools.canon.CanonTile
import com.delphi.delphitools.canon.CanonTiles
import com.delphi.delphitools.canon.CanonTone
import com.delphi.delphitools.canon.LocalCanonCanvas
import com.delphi.delphitools.canon.pencil
import com.delphi.delphitools.tools.TYPING_DELAY_MS
import com.delphi.delphitools.ui.theme.CanonText
import com.delphi.delphitools.ui.theme.DelphiMono
import com.delphi.delphitools.ui.theme.LocalDelphiColours
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.ceil

/** dt-ios IBANCheckerViewController's state: the picture follows each key, the report once typing pauses. */
class IbanCheckerModel(application: Application) : AndroidViewModel(application) {
    var text by mutableStateOf("")
    private var settled by mutableStateOf("")
    private var engine by mutableStateOf<IbanEngine?>(null)
    private var table by mutableStateOf<List<GermanBank>?>(null)
    var tableFailed by mutableStateOf(false)
        private set
    private var loading = false

    /** Null until the country formats have loaded. */
    val check by derivedStateOf { engine?.let { IbanCheck(it, text, table) } }
    val report by derivedStateOf { engine?.let { IbanCheck(it, settled, table) } }

    init {
        viewModelScope.launch { engine = withContext(Dispatchers.IO) { IbanEngine.parse(read("iban-countries.json")) } }
    }

    private fun read(name: String) = getApplication<Application>().assets.open(name).reader().use { it.readText() }

    fun settle() {
        settled = text
    }

    fun set(text: String) {
        this.text = text
        settle()
    }

    /** Reads the bank table the first time a check needs it. */
    fun want() {
        if (loading || table != null) return
        loading = true
        viewModelScope.launch {
            table = withContext(Dispatchers.IO) { runCatching { IbanEngine.parseBanks(read("de-banks.json")) }.getOrNull() }
            tableFailed = table == null
        }
    }
}

@Composable
fun IbanChecker(model: IbanCheckerModel = viewModel()) {
    val check = model.check
    LaunchedEffect(model.text) {
        delay(TYPING_DELAY_MS)
        model.settle()
    }
    LaunchedEffect(check?.wantsTable) { if (check?.wantsTable == true) model.want() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val height by animateDpAsState(anatomyHeight(maxWidth, model.text, check?.ibanBicReport != null), tween(240), label = "picture")
        val picture = CanonSection.canvas(CanonCanvasSize.Fixed(height + CanonMetrics.frame)) { IbanAnatomy(model, check) }
        val report = CanonSection.of { model.report?.let { Report(it, model.tableFailed) } }
        CanonSplit(sidebar = listOf(picture), main = listOf(report), halves = true, collapsesTo = 150.dp)
    }
}

@Composable
private fun Report(check: IbanCheck, tableFailed: Boolean) {
    fun tiles(fields: List<IbanCheck.Field>) = fields.map { CanonTile(it.label, it.value) }
    CanonRows {
        if (check.hasReport) {
            CanonTiles(tiles(check.tiles))
            check.errors.forEach { CanonStatusRow(it.title, CanonTone.Warn) }
            check.bankTiles?.let {
                CanonHeading("Bank")
                CanonTiles(tiles(it))
            }
            if (check.iban != null) CanonHeading("Formats")
            check.formats.forEach { FormatRow(it) }
        } else if (!check.listed) {
            CanonEmptyRow("Paste an IBAN")
        }
        if (!check.listed) return@CanonRows
        if (check.lookup != null) {
            CanonHeading("Banks")
            check.found.take(IbanCheck.SHOWN).forEach { CanonRow(it.name, detail = IbanCheck.detail(it)) }
            if (check.found.isEmpty()) CanonStatusRow("No matches", CanonTone.Muted)
            if (check.found.size > IbanCheck.SHOWN) CanonStatusRow("+${check.found.size - IbanCheck.SHOWN}", CanonTone.Muted)
        } else if (tableFailed) {
            CanonStatusRow("Table unavailable", CanonTone.Warn)
        } else {
            CanonStatusRow("Loading", CanonTone.Muted)
        }
    }
}

@Composable
private fun FormatRow(format: IbanCheck.Field) {
    val clipboard = LocalContext.current.getSystemService(ClipboardManager::class.java)
    CanonRow(format.label, flush = true, detail = format.value) {
        CanonButton("Copy", icon = pencil(R.drawable.pencil_copy), flashesCopied = true, contentDescription = "Copy ${format.label}") {
            clipboard?.setPrimaryClip(ClipData.newPlainText(format.label, format.value))
        }
    }
}

private val pad = CanonMetrics.panelPadding
private val stripHeight = CanonMetrics.rowHeight

/** Narrower than this, a bar drops its name. */
private val namedWidth = 44.dp

/** Fewest columns the type is sized for, so a short entry does not set huge type. */
private const val LEAST_COLUMNS = 24

/** Iosevka's advance, in ems. */
private const val ADVANCE = 0.5f

/** Sized to the width, not to the font scale: the type fills the picture. */
private fun typeSize(width: Dp, text: String): Dp =
    ((width - pad * 2) / (maxOf(text.length + 1, LEAST_COLUMNS) * ADVANCE)).coerceIn(12.dp, 64.dp)

private fun lineHeight(size: Dp) = ceil(size.value * 1.5f).dp + 16.dp

private fun anatomyHeight(width: Dp, text: String, drops: Boolean) =
    (stripHeight + lineHeight(typeSize(width, text))) * (if (drops) 2 else 1) + CanonMetrics.controlHeight

/**
 * dt-ios IBANAnatomyPicture: the typed IBAN or BIC on a character grid with each part as a bar over its own characters,
 * wrong parts dashed in red. Under a valid German IBAN the looked-up BIC drops down with its own bars.
 */
@Composable
private fun IbanAnatomy(model: IbanCheckerModel, check: IbanCheck?) {
    val c = LocalDelphiColours.current
    val density = LocalDensity.current
    val focus = LocalFocusManager.current
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf(false) }
    val inset = LocalCanonCanvas.current.top
    val text = model.text
    val bic = check?.ibanBicReport
    BoxWithConstraints(Modifier.fillMaxSize().background(c.card)) {
        val size = typeSize(maxWidth, text)
        // no hinting: columns stay on the grid
        val style = TextStyle(fontFamily = DelphiMono, fontSize = with(density) { size.toSp() }, color = c.foreground, textMotion = TextMotion.Animated)
        // beside the page the picture fills its half: the grid sits in the middle
        val spare = (maxHeight - inset - anatomyHeight(maxWidth, text, bic != null)).coerceAtLeast(0.dp)
        Column(Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true).padding(top = inset + spare / 2)) {
            AnatomyStrip(IbanBar.of(text, check?.parts.orEmpty(), check?.failed.orEmpty()), size)
            BasicTextField(
                value = text,
                onValueChange = { model.text = it },
                singleLine = true,
                textStyle = style,
                cursorBrush = SolidColor(c.primary),
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Characters, autoCorrectEnabled = false, KeyboardType.Ascii, ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(lineHeight(size))
                    .onFocusChanged { editing = it.isFocused }
                    .semantics { contentDescription = "IBAN or BIC" }
                    .drawWithContent {
                        drawContent()
                        val line = (if (editing) 2.dp else CanonMetrics.hairline).toPx()
                        drawRect(if (editing) c.primary else c.border, Offset(0f, this.size.height - line), Size(this.size.width, line))
                    },
                decorationBox = { field ->
                    Box(Modifier.fillMaxSize().padding(horizontal = pad), contentAlignment = Alignment.CenterStart) {
                        if (text.isEmpty()) Text("IBAN or BIC", style = style, color = c.mutedForeground, maxLines = 1)
                        field()
                    }
                },
            )
            AnimatedVisibility(bic != null, enter = expandVertically(tween(240)), exit = ExitTransition.None) {
                Column(Modifier.clipToBounds()) {
                    AnatomyStrip(IbanBar.of(bic?.bic.orEmpty(), bic?.parts.orEmpty(), emptySet()), size)
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(lineHeight(size))
                            .semantics(mergeDescendants = true) { contentDescription = "BIC" }
                            .padding(horizontal = pad),
                        contentAlignment = Alignment.CenterStart,
                    ) { Text(bic?.bic.orEmpty(), style = style, maxLines = 1) }
                }
            }
            Row(Modifier.fillMaxWidth().height(CanonMetrics.controlHeight), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f).padding(start = pad, end = 12.dp)) {
                    check?.status?.let { CanonStatus(it, if (check.errors.isEmpty()) CanonTone.Ok else CanonTone.Warn) }
                }
                Row(Modifier.fillMaxHeight().background(c.border), horizontalArrangement = Arrangement.spacedBy(CanonMetrics.hairline)) {
                    CanonButton("Paste", Modifier.fillMaxHeight(), icon = pencil(R.drawable.pencil_clipboard)) {
                        scope.launch {
                            val clip = clipboard.getClipEntry()?.clipData ?: return@launch
                            if (clip.itemCount > 0) model.set(clip.getItemAt(0).coerceToText(context).toString().trim())
                        }
                    }
                    CanonButton("Clear", Modifier.fillMaxHeight(), enabled = text.isNotEmpty(), icon = pencil(R.drawable.pencil_trash_2)) { model.set("") }
                }
            }
        }
    }
}

/** A row of part bars, each named at its foot. */
@Composable
private fun AnatomyStrip(bars: List<IbanBar>, size: Dp) {
    val c = LocalDelphiColours.current
    val measurer = rememberTextMeasurer()
    val inks = listOf(c.foreground, c.primary, c.mutedForeground)
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(stripHeight)
            .semantics { stateDescription = bars.joinToString { it.label } },
    ) {
        val hairline = CanonMetrics.hairline.toPx()
        val advance = size.toPx() * ADVANCE
        val height = this.size.height - hairline
        for (bar in bars) {
            val left = pad.toPx() + bar.first * advance
            // a hairline of card between neighbours
            val width = (bar.end - bar.first) * advance - hairline
            if (bar.failed) {
                val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))
                drawRect(c.destructive, Offset(left + hairline / 2, hairline / 2), Size(width - hairline, height - hairline), style = Stroke(hairline, pathEffect = dash))
            } else {
                drawRect(inks[bar.ink], Offset(left, 0f), Size(width, height))
            }
            if (width <= namedWidth.toPx()) continue
            val room = Constraints(maxWidth = (width - 10.dp.toPx()).toInt())
            val style = CanonText.captionSemibold.copy(color = if (bar.failed) c.destructive else c.card)
            val name = measurer.measure(bar.label, style, overflow = TextOverflow.Ellipsis, maxLines = 1, constraints = room)
            drawText(name, topLeft = Offset(left + 5.dp.toPx(), height - 4.dp.toPx() - name.size.height))
        }
        drawRect(c.border, Offset(0f, height), Size(this.size.width, hairline))
    }
}
