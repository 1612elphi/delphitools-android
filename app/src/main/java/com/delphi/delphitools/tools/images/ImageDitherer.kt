package com.delphi.delphitools.tools.images

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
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
import com.delphi.delphitools.canon.canonDisplayName
import com.delphi.delphitools.canon.pencil
import com.delphi.delphitools.tools.FileExport
import com.delphi.delphitools.tools.ZipArchive
import com.delphi.delphitools.tools.audiovideo.AVEditJob
import com.delphi.delphitools.tools.audiovideo.AVEditJobPanel
import com.delphi.delphitools.tools.audiovideo.avEditRoot
import com.delphi.delphitools.ui.theme.LocalDelphiColours
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val SETTLE_MS = 120L

/** A private copy: a pasted or dropped URI is readable only for a while. */
class DitherSource(val file: File, val name: String) {
    val exportName = "${name.substringBeforeLast('.').ifEmpty { "image" }}.png"
}

/** dt-ios ImageDithererViewController: the file list, the shown file, and its dither again on each change. */
class ImageDithererModel(application: Application) : AndroidViewModel(application) {
    private val root = avEditRoot(application, "image-ditherer")
    val job = AVEditJob(viewModelScope, root)

    var batch by mutableStateOf(false)
        private set
    var files by mutableStateOf<List<DitherSource>>(emptyList())
        private set
    var current by mutableStateOf<DitherSource?>(null)
        private set
    var options by mutableStateOf(DitherOptions())
        private set

    /** the shown file, undithered until its first dither */
    var preview by mutableStateOf<ImageBitmap?>(null)
        private set
    var decoded by mutableStateOf<Bitmap?>(null)
        private set
    var failed by mutableStateOf(false)
        private set
    var painting by mutableStateOf(false)
        private set
    var exporting by mutableStateOf(false)
        private set
    private var copying by mutableIntStateOf(0)
    private var pending = false
    private var loading: Job? = null
    private var settling: Job? = null

    internal val state
        get() = when {
            failed -> PictureState.Failed
            preview != null -> PictureState.Shown
            current != null || copying > 0 -> PictureState.Loading
            else -> PictureState.Empty
        }

    fun add(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val resolver = getApplication<Application>().contentResolver
        copying++
        viewModelScope.launch {
            val incoming = withContext(Dispatchers.IO) {
                root.dir.mkdirs()
                uris.mapNotNull { uri ->
                    val file = File(root.dir, UUID.randomUUID().toString())
                    runCatching {
                        resolver.openInputStream(uri)!!.use { input -> file.outputStream().use(input::copyTo) }
                        DitherSource(file, resolver.canonDisplayName(uri) ?: "image")
                    }.onFailure { file.delete() }.getOrNull()
                }
            }
            copying--
            val first = incoming.firstOrNull()
            if (first == null) {
                failed = files.isEmpty()
                return@launch
            }
            if (!batch && incoming.size == 1 && files.size == 1) {
                discard(files)
                files = incoming
            } else {
                if (incoming.size > 1) batch = true
                files = files + incoming
            }
            job.reset()
            show(first)
        }
    }

    private fun discard(sources: List<DitherSource>) {
        viewModelScope.launch(Dispatchers.IO) { sources.forEach { it.file.delete() } }
    }

    fun selectBatch(on: Boolean) {
        batch = on
    }

    fun remove(source: DitherSource) {
        val at = files.indexOf(source)
        if (at < 0) return
        files = files - source
        discard(listOf(source))
        job.reset()
        if (source === current) show(files.getOrNull(minOf(at, files.lastIndex)))
    }

    fun clear() {
        discard(files)
        files = emptyList()
        job.reset()
        show(null)
    }

    fun step(delta: Int) {
        val at = files.indexOf(current)
        if (at >= 0) show(files[(at + delta).coerceIn(files.indices)])
    }

    fun show(source: DitherSource?) {
        if (source != null && source === current) return
        loading?.cancel()
        current = source
        failed = false
        decoded = null
        preview = null
        if (source == null) return
        loading = viewModelScope.launch {
            val image = withContext(Dispatchers.IO) { decode(source) }
            if (image == null) {
                failed = true
                return@launch
            }
            decoded = image
            preview = image.asImageBitmap()
            paint()
        }
    }

    private fun decode(source: DitherSource): Bitmap? =
        ImageFiles.decode(ImageDecoder.createSource(source.file), DitherEngine.MAX_SIDE)?.image?.apply { setHasMipMap(true) }

    fun change(options: DitherOptions) {
        if (options == this.options) return
        this.options = options
        job.reset()
        settling?.cancel()
        settling = viewModelScope.launch {
            delay(SETTLE_MS)
            paint()
        }
    }

    private fun paint() {
        pending = true
        if (painting) return
        painting = true
        viewModelScope.launch {
            while (pending) {
                pending = false
                val image = decoded ?: break
                val out = ImageFiles.unlessOutOfMemory { DitherEngine.dither(image, options) }
                if (decoded !== image) continue
                failed = out == null
                if (out != null) preview = out.asImageBitmap()
            }
            painting = false
        }
    }

    fun exportShown(context: Context) {
        val image = decoded ?: return
        val source = current ?: return
        if (exporting) return
        val options = options
        exporting = true
        viewModelScope.launch {
            val png = png(image, options)
            if (png != null) FileExport.share(context, png, source.exportName, "image/png")
            exporting = false
        }
    }

    private suspend fun png(image: Bitmap, options: DitherOptions): ByteArray? = withContext(Dispatchers.Default) {
        ImageFiles.unlessOutOfMemory { ImageFiles.png(DitherEngine.dither(image, options, drawn = false)) }
    }

    /** Each file decoded, dithered and written in turn, so one image's pixels are held at a time. */
    fun exportAll() {
        val list = files
        val options = options
        job.start("dithered-images.zip") { file, progress ->
            var written = 0
            ZipArchive(file.outputStream().buffered()).use { zip ->
                list.forEachIndexed { index, source ->
                    progress(index.toDouble() / list.size)
                    currentCoroutineContext().ensureActive()
                    // a failed file is omitted
                    val png = decode(source)?.let { png(it, options) } ?: return@forEachIndexed
                    zip.entry(source.exportName, png)
                    written++
                }
                if (written == 0) throw IOException("no image")
            }
            progress(1.0)
        }
    }
}

@Composable
fun ImageDitherer(model: ImageDithererModel = viewModel()) {
    val c = LocalDelphiColours.current
    val context = LocalContext.current
    val options = model.options
    val files = model.files
    val shown = model.decoded

    val aspect = shown?.let { maxOf(1f, it.width.toFloat() / it.height) } ?: 1.5f
    val canvas = CanonSection.canvas(CanonCanvasSize.Aspect(aspect), background = c.muted) {
        DitherPicture(
            model.preview, model.state, model.painting || model.exporting,
            files.indexOf(model.current).coerceAtLeast(0), files.size.takeIf { model.batch && it > 0 }, model::step, model::add,
        )
    }

    val controls = CanonSection.of {
        CanonRows {
            CanonHeading("Input")
            CanonSegmented(listOf("Solo", "Batch"), if (model.batch) 1 else 0) { model.selectBatch(it == 1) }
            CanonHeading("Source")
            val sources = if (model.batch) files else files.filter { it === model.current }
            sources.forEach { source ->
                BatchFileRow(source.name, model.batch, source === model.current, { model.show(source) }, { model.remove(source) })
            }
            CanonDropZone(
                when {
                    sources.isEmpty() -> "Drop images here"
                    model.batch -> "Drop additional images here"
                    else -> "Replace image"
                },
                multiple = true,
                onFiles = model::add,
            )
            if (model.batch && sources.isNotEmpty()) {
                CanonGrid {
                    CanonButton("Clear all", Modifier.weight(1f).fillMaxHeight(), icon = pencil(R.drawable.pencil_trash_2), onClick = model::clear)
                }
            }
            CanonHeading("Dither")
            DitherTiles(options.algorithm, options.colour) { model.change(options.copy(algorithm = it)) }
            CanonSegmented(listOf("Monochrome", "Colour"), if (options.colour) 1 else 0) { model.change(options.copy(colour = it == 1)) }
            CanonRow("Levels", flush = true) {
                CanonSlider(
                    options.levels.toFloat(), { model.change(options.copy(levels = it.roundToInt())) }, Modifier.fillMaxSize(),
                    range = 2f..8f, step = 1f, readout = options.levels.toString(),
                )
            }
            CanonRow("Cell size", flush = true) {
                CanonSlider(
                    options.scale.toFloat(), { model.change(options.copy(scale = it.roundToInt())) }, Modifier.fillMaxSize(),
                    range = 1f..16f, step = 1f, readout = "${options.scale} px",
                )
            }
            if (files.isNotEmpty()) {
                CanonButton(
                    "Export PNG", kind = CanonButtonKind.Primary, enabled = shown != null && !model.exporting,
                    icon = pencil(R.drawable.pencil_share), oversized = true,
                ) { model.exportShown(context) }
                if (model.batch) {
                    AVEditJobPanel(model.job, "Export All", pencil(R.drawable.pencil_archive), "Export failed", enabled = true, oversized = false, onStart = model::exportAll)
                }
            }
        }
    }

    CanonSplit(sidebar = listOf(canvas), main = listOf(controls), halves = true, collapsesTo = 240.dp)
}
