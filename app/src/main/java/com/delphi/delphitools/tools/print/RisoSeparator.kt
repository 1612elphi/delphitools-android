package com.delphi.delphitools.tools.print

import android.app.Application
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.OpenableColumns
import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.delphi.delphitools.R
import com.delphi.delphitools.canon.CanonButton
import com.delphi.delphitools.canon.CanonCanvasSize
import com.delphi.delphitools.canon.CanonColourWell
import com.delphi.delphitools.canon.CanonDropZone
import com.delphi.delphitools.canon.CanonGrid
import com.delphi.delphitools.canon.CanonHeading
import com.delphi.delphitools.canon.CanonMetrics
import com.delphi.delphitools.canon.CanonRow
import com.delphi.delphitools.canon.CanonRows
import com.delphi.delphitools.canon.CanonSection
import com.delphi.delphitools.canon.CanonSegmented
import com.delphi.delphitools.canon.CanonSlider
import com.delphi.delphitools.canon.CanonSplit
import com.delphi.delphitools.canon.canonDisplayName
import com.delphi.delphitools.canon.canonGrabPan
import com.delphi.delphitools.canon.pencil
import com.delphi.delphitools.canon.toCanonColor
import com.delphi.delphitools.colour.Rgb
import com.delphi.delphitools.colour.takesBlackInk
import com.delphi.delphitools.settings.OutputPrefs
import com.delphi.delphitools.tools.audiovideo.AVEditJob
import com.delphi.delphitools.tools.audiovideo.AVEditJobPanel
import com.delphi.delphitools.tools.audiovideo.avEditRoot
import com.delphi.delphitools.tools.images.DitherAlgorithm
import com.delphi.delphitools.tools.images.DitherEngine
import com.delphi.delphitools.tools.images.DitherTiles
import com.delphi.delphitools.tools.images.ImageFiles
import com.delphi.delphitools.tools.images.OneLineRow
import com.delphi.delphitools.tools.images.PictureState
import com.delphi.delphitools.ui.theme.LocalDelphiColours
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

data class RisoPlate(val ink: RisoInk, val layer: RisoLayer, val previews: Map<DitherAlgorithm, ImageBitmap>? = null)

class RisoSource(val image: Bitmap, val name: String, val detail: String)

/** A finished run, with the names its plates were made under. */
class RisoResult(val rendered: RisoRendered, val names: List<String>) {
    val composite = rendered.composite.asImageBitmap()
    val plates = rendered.plates.map { it.bitmap.asImageBitmap() }
}

private const val CHANGE_MS = 120L
private const val SLIDE_MS = 400L
private val resolutions = listOf(150, 300, 600)

private fun plate(ink: RisoInk, index: Int) = RisoPlate(ink, RisoLayer(angle = RisoEngine.angles[index % RisoEngine.angles.size]))

/** dt-ios RisoSeparatorViewController: an image, up to four spot ink plates, and the print again on each change. */
class RisoSeparatorModel(application: Application) : AndroidViewModel(application) {
    val job = AVEditJob(viewModelScope, avEditRoot(application, "riso-separator"))

    var source by mutableStateOf<RisoSource?>(null)
        private set
    private var loading by mutableStateOf(false)
    private var failed by mutableStateOf(false)
    var plates by mutableStateOf(listOf("Blue", "Fluorescent Pink").mapNotNull(RisoEngine::ink).mapIndexed { index, ink -> plate(ink, index) })
        private set
    var paper by mutableStateOf(Rgb.white)
        private set
    var dpi by mutableIntStateOf(300)
        private set
    var custom by mutableStateOf(Rgb(0.0, 169 / 255.0, 92 / 255.0))
    var viewIndex by mutableIntStateOf(0)
    var result by mutableStateOf<RisoResult?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var progress by mutableFloatStateOf(0f)
        private set

    private var cache: RisoCache? = null
    private var load: Job? = null
    private var work: Job? = null
    private var run = 0

    internal val state
        get() = when {
            failed -> PictureState.Failed
            loading -> PictureState.Loading
            source == null -> PictureState.Empty
            else -> PictureState.Shown
        }

    fun load(uri: Uri) {
        val app = getApplication<Application>()
        load?.cancel()
        loading = true
        failed = false
        load = viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                val image = ImageFiles.decode(ImageDecoder.createSource(app.contentResolver, uri), DitherEngine.MAX_SIDE)?.image ?: return@withContext null
                val bytes = runCatching {
                    app.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { if (it.moveToFirst()) it.getLong(0) else 0L }
                }.getOrNull() ?: 0L
                val detail = "${image.width} × ${image.height} · ${Formatter.formatShortFileSize(app, bytes)}"
                RisoSource(image, app.contentResolver.canonDisplayName(uri) ?: "image", detail)
            }
            loading = false
            if (loaded == null) {
                failed = true
                return@launch
            }
            cancel()
            source = loaded
            cache = null
            result = null
            queue(0)
        }
    }

    fun clear() {
        load?.cancel()
        cancel()
        loading = false
        source = null
        result = null
        cache = null
        failed = false
        viewIndex = 0
        job.reset()
    }

    fun cancel() {
        work?.cancel()
        run++
        busy = false
    }

    private fun queue(wait: Long = CHANGE_MS) {
        job.reset()
        val source = source ?: return
        work?.cancel()
        val run = ++run
        busy = true
        progress = 0f
        failed = false
        work = viewModelScope.launch {
            delay(wait)
            val names = plates.mapIndexed { index, plate -> RisoEngine.plateName(index, plate.ink.name) }
            val request = RisoJob(plates.map { it.ink.colour }, paper, plates.map { it.layer }, dpi)
            val made = ImageFiles.unlessOutOfMemory {
                RisoRun.render(source.image, request, cache) { if (this@RisoSeparatorModel.run == run) progress = it.toFloat() }
            }
            busy = false
            if (made == null) {
                failed = true
                return@launch
            }
            cache = made.second
            result = RisoResult(made.first, names)
            plates = plates.mapIndexed { index, plate -> plate.copy(previews = made.first.previews.getOrNull(index)) }
        }
    }

    fun add(ink: RisoInk) {
        if (plates.size >= RisoEngine.MAX_INKS) return
        plates = plates + plate(ink, plates.size)
        queue()
    }

    fun reorder(from: Int, to: Int) {
        if (from == to || from !in plates.indices || to !in plates.indices) return
        plates = RisoEngine.moved(plates, from, to)
        if (viewIndex > 0) viewIndex = RisoEngine.movedIndex(viewIndex - 1, from, to) + 1
        queue()
    }

    fun remove(index: Int) {
        if (plates.size <= 1) return
        plates = plates.filterIndexed { at, _ -> at != index }
        if (viewIndex == index + 1) viewIndex = 0 else if (viewIndex > index + 1) viewIndex--
        queue()
    }

    fun change(index: Int, layer: RisoLayer, sliding: Boolean = false) {
        val plate = plates.getOrNull(index)?.takeIf { it.layer != layer } ?: return
        plates = plates.toMutableList().also { it[index] = plate.copy(layer = layer) }
        queue(if (sliding) SLIDE_MS else CHANGE_MS)
    }

    fun changePaper(colour: Rgb) {
        paper = colour
        queue()
    }

    fun changeDpi(value: Int) {
        dpi = value
        queue()
    }

    fun export() {
        val result = result ?: return
        val stem = source?.name?.substringBeforeLast('.')?.ifEmpty { null } ?: "image"
        val dpi = dpi
        if (busy) return
        job.start(OutputPrefs.filename(stem, "riso", "zip")) { file, progress -> RisoRun.zip(file, result.rendered, result.names, dpi, progress) }
    }
}

@Composable
fun RisoSeparator(model: RisoSeparatorModel = viewModel()) {
    val c = LocalDelphiColours.current
    val source = model.source
    val result = model.result
    val plates = model.plates
    var picking by remember { mutableStateOf(false) }

    val aspect = source?.takeIf { result != null }?.let { maxOf(1f, it.image.width.toFloat() / it.image.height) } ?: 1.5f
    val canvas = CanonSection.canvas(CanonCanvasSize.Aspect(aspect), background = c.muted) {
        val at = model.viewIndex.takeIf { it <= (result?.plates?.size ?: 0) } ?: 0
        val shown = result?.let {
            if (at == 0) RisoShown(it.composite, "Composite", plate = false)
            else RisoShown(it.plates[at - 1], "${plates.getOrNull(at - 1)?.ink?.name ?: it.names[at - 1]} layer", plate = true)
        }
        val views = result?.rendered?.thumbnails.orEmpty().let { thumbnails ->
            thumbnails.take(1).map { RisoView("Composite", null, it) } +
                plates.zip(thumbnails.drop(1)) { plate, thumbnail -> RisoView(plate.ink.name, plate.ink.colour.toCanonColor(), thumbnail) }
        }
        RisoPicture(shown, model.state, model.progress.takeIf { model.busy }, views, at, { model.viewIndex = it }, model::cancel, model::load)
    }

    val input = CanonSection.of {
        CanonRows {
            CanonHeading("Source")
            if (source == null) {
                CanonDropZone("Drop an image", onFiles = { uris -> uris.firstOrNull()?.let(model::load) })
            } else {
                OneLineRow(source.name, detail = source.detail) {
                    CanonButton("Clear", Modifier.width(96.dp).fillMaxHeight(), icon = pencil(R.drawable.pencil_trash_2), onClick = model::clear)
                }
            }
        }
    }

    val inks = CanonSection.of {
        CanonRows {
            CanonHeading("Inks")
            InkList(plates, model::reorder, model::remove)
            CanonGrid {
                CanonButton(
                    "Add ink", Modifier.weight(1f).fillMaxHeight(), enabled = plates.size < RisoEngine.MAX_INKS,
                    icon = pencil(R.drawable.pencil_plus),
                ) { picking = true }
            }
        }
    }

    val paper = CanonSection.of {
        CanonRows {
            CanonHeading("Paper")
            CanonColourWell(model.paper, model::changePaper, label = "Paper")
            CanonRow("Resolution", stacked = true) {
                CanonSegmented(resolutions.map { "$it dpi" }, resolutions.indexOf(model.dpi)) { model.changeDpi(resolutions[it]) }
            }
        }
    }

    val blocks = plates.mapIndexed { index, plate ->
        CanonSection.of { PlateBlock(plate) { layer, sliding -> model.change(index, layer, sliding) } }
    }

    val export = CanonSection.of {
        CanonRows {
            CanonHeading("Export")
            AVEditJobPanel(model.job, "Export ZIP", pencil(R.drawable.pencil_archive), "Export failed", enabled = result != null && !model.busy, onStart = model::export)
        }
    }

    CanonSplit(sidebar = listOf(canvas), main = listOf(input, inks, paper) + blocks + export, halves = true, collapsesTo = 240.dp)
    if (picking) RisoInkPicker(model.custom, { model.custom = it }, { picking = false }, model::add)
}

/** The inks, each under its grab handle; the list reorders as a dragged one passes a row's middle. */
@Composable
private fun InkList(plates: List<RisoPlate>, onMove: (Int, Int) -> Unit, onRemove: (Int) -> Unit) {
    val c = LocalDelphiColours.current
    var held by remember { mutableStateOf<Int?>(null) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val handle = with(LocalDensity.current) { CanonMetrics.controlHeight.toPx() }
    val flipped = LocalLayoutDirection.current == LayoutDirection.Rtl
    // equal rows
    fun row(y: Float) = (y / (size.height.toFloat() / plates.size)).toInt().coerceIn(plates.indices)
    Column(
        Modifier
            .fillMaxWidth()
            .onSizeChanged { size = it }
            .canonGrabPan(
                grabs = { if (flipped) it.x >= size.width - handle else it.x < handle },
                onStart = { held = row(it.y) },
                onEnd = { held = null },
            ) { change, _ ->
                val from = held ?: return@canonGrabPan
                val to = row(change.position.y)
                if (to != from) {
                    held = to
                    onMove(from, to)
                }
            },
        verticalArrangement = Arrangement.spacedBy(CanonMetrics.hairline),
    ) {
        plates.forEachIndexed { index, plate ->
            val colour = plate.ink.colour
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .background(c.border)
                    .then(if (held == index) Modifier.border(CanonMetrics.frame, c.primary) else Modifier),
                horizontalArrangement = Arrangement.spacedBy(CanonMetrics.hairline),
            ) {
                Box(Modifier.width(CanonMetrics.controlHeight).fillMaxHeight().background(colour.toCanonColor()), contentAlignment = Alignment.Center) {
                    Icon(pencil(R.drawable.pencil_hand), contentDescription = null, tint = if (colour.takesBlackInk) Color.Black else Color.White, modifier = Modifier.size(18.dp))
                }
                OneLineRow(plate.ink.name, Modifier.weight(1f), detail = plate.ink.hex) {
                    val cell = Modifier.width(CanonMetrics.controlHeight).fillMaxHeight()
                    CanonButton("", cell, enabled = index > 0, icon = pencil(R.drawable.pencil_arrow_up), contentDescription = "Move up") { onMove(index, index - 1) }
                    CanonButton("", cell, enabled = index < plates.lastIndex, icon = pencil(R.drawable.pencil_arrow_down), contentDescription = "Move down") { onMove(index, index + 1) }
                    CanonButton("", cell, enabled = plates.size > 1, icon = pencil(R.drawable.pencil_x), contentDescription = "Remove") { onRemove(index) }
                }
            }
        }
    }
}

/** One plate's settings: screen, then angle and frequency or the algorithm tiles, then gamma and grain. */
@Composable
private fun PlateBlock(plate: RisoPlate, onChange: (RisoLayer, sliding: Boolean) -> Unit) {
    val layer = plate.layer
    CanonRows {
        Box(Modifier.height(IntrinsicSize.Min)) {
            CanonHeading(plate.ink.name)
            Box(Modifier.width(6.dp).fillMaxHeight().background(plate.ink.colour.toCanonColor()))
        }
        CanonSegmented(RisoScreen.entries.map { it.label }, layer.screen.ordinal) { onChange(layer.copy(screen = RisoScreen.entries[it]), false) }
        when (layer.screen) {
            RisoScreen.Solid -> Unit
            RisoScreen.Halftone -> {
                Slider("Angle", layer.angle, 0f..90f, 1f, "${layer.angle.roundToInt()}°") { onChange(layer.copy(angle = it), true) }
                Slider("Frequency", layer.lpi, 20f..150f, 1f, "${layer.lpi.roundToInt()} lpi") { onChange(layer.copy(lpi = it), true) }
            }
            RisoScreen.Dither -> DitherTiles(layer.algorithm, previews = plate.previews) { onChange(layer.copy(algorithm = it), false) }
        }
        Slider("Gamma", layer.gamma, 0.3f..3f, 0.05f, String.format(Locale.getDefault(), "%.2f", layer.gamma)) {
            onChange(layer.copy(gamma = (it * 100).roundToInt() / 100.0), true)
        }
        Slider("Grain", layer.grain, 0f..1f, null, "${(layer.grain * 100).roundToInt()}%") { onChange(layer.copy(grain = it), true) }
    }
}

@Composable
private fun Slider(title: String, value: Double, range: ClosedFloatingPointRange<Float>, step: Float?, readout: String, onChange: (Double) -> Unit) {
    CanonRow(title, flush = true) {
        CanonSlider(value.toFloat(), { onChange(it.toDouble()) }, Modifier.fillMaxSize(), range = range, step = step, readout = readout)
    }
}
