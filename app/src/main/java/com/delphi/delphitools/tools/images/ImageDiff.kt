package com.delphi.delphitools.tools.images

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.scale
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.delphi.delphitools.R
import com.delphi.delphitools.canon.CanonButton
import com.delphi.delphitools.canon.CanonButtonKind
import com.delphi.delphitools.canon.CanonCanvasSize
import com.delphi.delphitools.canon.CanonDropZone
import com.delphi.delphitools.canon.CanonGrid
import com.delphi.delphitools.canon.CanonHeading
import com.delphi.delphitools.canon.CanonRow
import com.delphi.delphitools.canon.CanonRows
import com.delphi.delphitools.canon.CanonSection
import com.delphi.delphitools.canon.CanonSegmented
import com.delphi.delphitools.canon.CanonSlider
import com.delphi.delphitools.canon.CanonSplit
import com.delphi.delphitools.canon.CanonStatusRow
import com.delphi.delphitools.canon.CanonTile
import com.delphi.delphitools.canon.CanonTiles
import com.delphi.delphitools.canon.CanonTone
import com.delphi.delphitools.canon.canonDisplayName
import com.delphi.delphitools.canon.pencil
import com.delphi.delphitools.settings.OutputPrefs
import com.delphi.delphitools.tools.FileExport
import com.delphi.delphitools.ui.theme.LocalDelphiColours
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import kotlin.math.roundToInt

// longer sides decode scaled
private const val MAX_SIDE = 4096
private const val DASH = "—"

class DiffSide(val image: Bitmap, val name: String) {
    val shown: ImageBitmap = image.asImageBitmap()
}

/** dt-ios ImageDiffViewController: two images, their frame, and the diff again on each change. */
class ImageDiffModel(application: Application) : AndroidViewModel(application) {
    var sides by mutableStateOf<List<DiffSide?>>(listOf(null, null))
        private set
    var align by mutableStateOf(DiffAlign.TopLeft)
        private set
    var threshold by mutableIntStateOf(10)
        private set
    var mode by mutableStateOf(DiffMode.Swipe)
    var opacity by mutableFloatStateOf(0.5f)
    var stats by mutableStateOf<DiffStats?>(null)
        private set
    var heatmap by mutableStateOf<ImageBitmap?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var exporting by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    private val loads = arrayOfNulls<Job>(2)

    /** B at A's size, for one pair. */
    private var scaled: Triple<Bitmap, Bitmap, Bitmap>? = null
    private var generation = 0
    private var stale = false

    val frame: DiffFrame?
        get() {
            val (a, b) = sides
            if (a == null || b == null) return null
            return ImageDiffEngine.frame(a.image.width, a.image.height, b.image.width, b.image.height, align)
        }
    val differs: Boolean
        get() {
            val (a, b) = sides
            return a != null && b != null && (a.image.width != b.image.width || a.image.height != b.image.height)
        }

    /** Two or more images fill A and B; one fills the first empty slot, else B. */
    fun add(uris: List<Uri>) {
        if (uris.size >= 2) {
            load(0, uris[0])
            load(1, uris[1])
        } else if (uris.size == 1) {
            load(if (sides[0] == null) 0 else 1, uris[0])
        }
    }

    fun load(id: Int, uri: Uri) {
        val resolver = getApplication<Application>().contentResolver
        loads[id]?.cancel()
        loads[id] = viewModelScope.launch {
            val side = withContext(Dispatchers.IO) {
                ImageFiles.decode(ImageDecoder.createSource(resolver, uri), MAX_SIDE)?.let {
                    it.image.setHasMipMap(true)
                    DiffSide(it.image, resolver.canonDisplayName(uri)?.substringBeforeLast('.')?.ifEmpty { null } ?: "Image")
                }
            }
            failed = side == null
            if (side != null) put(id, side)
        }
    }

    private fun put(id: Int, side: DiffSide?) {
        sides = sides.toMutableList().also { it[id] = side }
        refresh()
    }

    fun clear(id: Int) {
        loads[id]?.cancel()
        failed = false
        put(id, null)
    }

    fun swap() {
        sides = sides.reversed()
        refresh()
    }

    fun select(align: DiffAlign) {
        this.align = align
        refresh()
    }

    fun change(threshold: Int) {
        if (threshold == this.threshold) return
        this.threshold = threshold
        post()
    }

    private fun refresh() {
        generation++
        scaled = null
        stats = null
        heatmap = null
        post()
    }

    /** One diff at a time; the latest settings run once it is done. */
    private fun post() {
        stale = true
        if (busy) return
        busy = true
        viewModelScope.launch {
            while (stale) {
                stale = false
                val run = generation
                val result = diff(drawn = true) ?: if (frame == null) break else null
                if (run != generation) continue
                failed = result == null
                stats = result?.first
                heatmap = result?.second?.asImageBitmap()
            }
            busy = false
        }
    }

    private suspend fun diff(drawn: Boolean): Pair<DiffStats, Bitmap>? {
        val a = sides[0]?.image ?: return null
        val b = sides[1]?.image ?: return null
        val frame = frame ?: return null
        val threshold = threshold
        val scales = align == DiffAlign.Scale
        return ImageFiles.unlessOutOfMemory {
            val fitted = if (scales) scaled(b, a) else b
            withContext(Dispatchers.Default) { ImageDiffEngine.run(a, fitted, frame, threshold, drawn) }
        }
    }

    private suspend fun scaled(b: Bitmap, a: Bitmap): Bitmap {
        scaled?.let { (from, to, made) -> if (from === b && to === a) return made }
        val made = withContext(Dispatchers.Default) { resized(b, a.width, a.height) }
        if (sides[0]?.image === a && sides[1]?.image === b) scaled = Triple(b, a, made)
        return made
    }

    /** Halved until the last bilinear step reads every pixel. */
    private fun resized(image: Bitmap, width: Int, height: Int): Bitmap {
        var step = image
        while (step.width >= width * 2 || step.height >= height * 2) {
            step = step.scale(maxOf(width, (step.width + 1) / 2), maxOf(height, (step.height + 1) / 2))
        }
        return if (step.width == width && step.height == height) step else step.scale(width, height)
    }

    private fun withPng(use: suspend (ByteArray) -> Unit) {
        if (exporting || heatmap == null) return
        exporting = true
        viewModelScope.launch {
            val image = diff(drawn = false)?.second
            val png = withContext(Dispatchers.Default) { image?.let { ImageFiles.unlessOutOfMemory { ImageFiles.png(it) } } }
            if (png != null) use(png)
            exporting = false
        }
    }

    private val exportName get() = OutputPrefs.filename(sides[0]?.name ?: "image", "diff", "png")

    fun copy(context: Context) = withPng { ImageFiles.copyPng(context, it, exportName) }

    fun export(context: Context) = withPng { FileExport.share(context, it, exportName, "image/png") }
}

@Composable
fun ImageDiff(model: ImageDiffModel = viewModel()) {
    val c = LocalDelphiColours.current
    val context = LocalContext.current
    val (a, b) = model.sides
    val frame = model.frame
    val stats = model.stats
    val box = stats?.box
    val mode = model.mode
    val numbers = remember { NumberFormat.getIntegerInstance() }

    val aspect = frame?.let { if (mode == DiffMode.Side) ImageDiffEngine.sideAspect(it.width, it.height) else it.aspect } ?: 1.5
    val canvas = CanonSection.canvas(CanonCanvasSize.Aspect(aspect.toFloat().coerceIn(1f, 3f)), background = c.muted, showsPattern = true) {
        ImageDiffPicture(a?.shown, b?.shown, frame, mode, model.opacity, model.heatmap, box, model.busy || model.exporting, model::load)
    }

    val images = CanonSection.of {
        CanonRows {
            CanonHeading("Images")
            listOf("A", "B").forEachIndexed { id, letter ->
                val side = model.sides[id]
                OneLineRow(letter, detail = side?.let { "${it.name} · ${it.image.width} × ${it.image.height}" } ?: DASH) {
                    CanonButton("Clear", Modifier.width(96.dp).fillMaxHeight(), enabled = side != null, icon = pencil(R.drawable.pencil_trash_2)) { model.clear(id) }
                }
            }
            if (a == null || b == null) CanonDropZone("Drop an image here", multiple = true, onFiles = model::add)
            if (model.failed) CanonStatusRow("Failed", CanonTone.Warn)
            CanonGrid {
                CanonButton(
                    "Swap", Modifier.weight(1f).fillMaxHeight(), enabled = a != null || b != null,
                    icon = pencil(R.drawable.pencil_arrow_left_right), onClick = model::swap,
                )
            }
            if (model.differs) {
                CanonStatusRow("Sizes differ", CanonTone.Warn)
                CanonHeading("Align")
                CanonSegmented(listOf("Top left", "Centre", "Scale B"), model.align.ordinal) { model.select(DiffAlign.entries[it]) }
            }
        }
    }

    val modes = CanonSection.of {
        CanonRows {
            CanonHeading("Mode")
            CanonSegmented(DiffMode.entries.map { it.label }, mode.ordinal, columns = 2) { model.mode = DiffMode.entries[it] }
            if (mode == DiffMode.Onion) {
                CanonRow("Opacity", flush = true) {
                    CanonSlider(model.opacity, { model.opacity = it }, Modifier.fillMaxSize(), step = 0.01f, readout = "${(model.opacity * 100).roundToInt()}%")
                }
            }
        }
    }

    val difference = CanonSection.of {
        CanonRows {
            CanonHeading("Difference")
            CanonRow("Threshold", flush = true) {
                CanonSlider(
                    model.threshold.toFloat(), { model.change(it.roundToInt()) }, Modifier.fillMaxSize(),
                    range = 0f..254f, step = 1f, readout = model.threshold.toString(),
                )
            }
            CanonTiles(
                listOf(
                    CanonTile("Changed", stats?.let { "${numbers.format(it.changed)} px" } ?: DASH),
                    CanonTile("Share", stats?.let(ImageDiffEngine::share) ?: DASH),
                    CanonTile("Max delta", stats?.max?.toString() ?: DASH),
                    CanonTile("Box", box?.let { "${it.width} × ${it.height}" } ?: DASH),
                    CanonTile("Origin", box?.let { "${it.x}, ${it.y}" } ?: DASH),
                ),
            )
            val ready = model.heatmap != null && !model.exporting
            CanonGrid {
                CanonButton(
                    "Copy", Modifier.weight(1f).fillMaxHeight(), enabled = ready,
                    icon = pencil(R.drawable.pencil_copy), flashesCopied = true,
                ) { model.copy(context) }
                CanonButton(
                    "Export PNG", Modifier.weight(1f).fillMaxHeight(), kind = CanonButtonKind.Primary, enabled = ready,
                    icon = pencil(R.drawable.pencil_share), oversized = true,
                ) { model.export(context) }
            }
        }
    }

    CanonSplit(sidebar = listOf(canvas), main = listOf(images, modes, difference), halves = true, collapsesTo = 200.dp)
}
