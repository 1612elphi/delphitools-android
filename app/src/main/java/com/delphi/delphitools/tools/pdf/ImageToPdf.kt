package com.delphi.delphitools.tools.pdf

import android.app.Application
import android.content.ClipData
import android.content.Context
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.delphi.delphitools.R
import com.delphi.delphitools.canon.CanonButton
import com.delphi.delphitools.canon.CanonCanvasSize
import com.delphi.delphitools.canon.CanonDropZone
import com.delphi.delphitools.canon.CanonGrid
import com.delphi.delphitools.canon.CanonHeading
import com.delphi.delphitools.canon.CanonPageStrip
import com.delphi.delphitools.canon.CanonPageStripHeight
import com.delphi.delphitools.canon.CanonPageStripPage
import com.delphi.delphitools.canon.CanonRow
import com.delphi.delphitools.canon.CanonRows
import com.delphi.delphitools.canon.CanonSection
import com.delphi.delphitools.canon.CanonSegmented
import com.delphi.delphitools.canon.CanonSlider
import com.delphi.delphitools.canon.CanonSplit
import com.delphi.delphitools.canon.CanonStatusRow
import com.delphi.delphitools.canon.CanonSwitch
import com.delphi.delphitools.canon.CanonTone
import com.delphi.delphitools.canon.canonDisplayName
import com.delphi.delphitools.canon.pencil
import com.delphi.delphitools.settings.AppSettings
import com.delphi.delphitools.tools.images.ImageFiles
import com.delphi.delphitools.tools.print.PaperPick
import com.delphi.delphitools.ui.theme.LocalDelphiColours
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

private const val MATCH = "Match image"

// ponytail: images decoded at most 4096 px on the long edge (about 350 DPI on A4); raise it if posters need more
private const val MAX_EDGE = 4096

/** dt-ios ImageToPDFItem: an image copied into the cache, its upright pixel size and a thumbnail. */
class ImageToPdfItem(val file: File, val name: String, val pixels: PdfSize, val thumbnail: ImageBitmap) {
    val id: String = UUID.randomUUID().toString()

    companion object {
        /** The file's name, and null for the item when it does not decode. */
        suspend fun load(context: Context, uri: Uri): Pair<String, ImageToPdfItem?> {
            val (file, name) = PdfDocuments.copy(context, uri, "image")
                ?: return (withContext(Dispatchers.IO) { context.contentResolver.canonDisplayName(uri) } ?: "image") to null
            return name to withContext(Dispatchers.IO) {
                val decoded = ImageFiles.decode(ImageDecoder.createSource(file), 480)
                if (decoded == null) file.delete()
                decoded?.let { ImageToPdfItem(file, name, PdfSize(it.width.toDouble(), it.height.toDouble()), it.image.asImageBitmap()) }
            }
        }
    }
}

class ImageToPdfModel(application: Application) : AndroidViewModel(application) {
    private val app get() = getApplication<Application>()
    var paper by mutableStateOf<PaperChoice>(PaperPick.named(AppSettings.paperSize.value)?.let(PaperChoice::Paper) ?: PaperChoice.Extra)
        private set
    var orientation by mutableIntStateOf(0)
        private set
    var fit by mutableIntStateOf(0)
        private set
    var marginMm by mutableIntStateOf(0)
        private set
    var bleed by mutableStateOf(false)
        private set

    /** The last image that did not decode. */
    var unread by mutableStateOf<String?>(null)
        private set
    val items = mutableStateListOf<ImageToPdfItem>()
    val job = PdfJob(viewModelScope, application)

    val options
        get() = ImageToPdfEngine.Options(
            paperMm = paper.millimetres,
            orientation = PdfPagesEngine.PageOrientation.entries[orientation],
            fit = PdfPagesEngine.FitMode.entries[fit],
            marginMm = marginMm.toDouble(),
            bleed = bleed,
        )

    fun pick(choice: PaperChoice) {
        paper = choice
        job.reset()
    }

    fun orientation(index: Int) {
        orientation = index
        job.reset()
    }

    fun fit(index: Int) {
        fit = index
        job.reset()
    }

    fun margin(millimetres: Int) {
        marginMm = millimetres
        job.reset()
    }

    fun bleed(on: Boolean) {
        bleed = on
        job.reset()
    }

    fun add(uris: List<Uri>, at: Int) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val read = uris.map { ImageToPdfItem.load(app, it) }
            unread = read.firstOrNull { it.second == null }?.first
            items.addAll(minOf(at, items.size), read.mapNotNull { it.second })
            job.reset()
        }
    }

    fun move(from: Int, to: Int) {
        if (from !in items.indices || to !in items.indices) return
        items.add(to, items.removeAt(from))
        job.reset()
    }

    fun moveToEnd(id: String, toStart: Boolean) {
        val from = items.indexOfFirst { it.id == id }.takeIf { it >= 0 } ?: return
        val item = items.removeAt(from)
        items.add(if (toStart) 0 else items.size, item)
        job.reset()
    }

    fun remove(id: String) {
        items.removeAll { (it.id == id).also { gone -> if (gone) it.file.delete() } }
        job.reset()
    }

    fun clearImages() {
        items.forEach { it.file.delete() }
        items.clear()
        unread = null
        job.reset()
    }

    fun sort(ascending: Boolean) {
        val sorted = ImageToPdfEngine.sortedByName(items.toList(), ascending) { it.name }
        items.clear()
        items.addAll(sorted)
        job.reset()
    }

    fun buildPdf() {
        val files = items.map { it.file to it.pixels }
        if (files.isEmpty()) return
        val options = options
        job.start("images.pdf") { output, progress ->
            output.outputStream().buffered().use { out ->
                val document = PdfImageDocument(out)
                files.forEachIndexed { index, (file, pixels) ->
                    kotlin.coroutines.coroutineContext.ensureActive()
                    val decoded = ImageFiles.decode(ImageDecoder.createSource(file), MAX_EDGE) ?: error("decode")
                    val layout = ImageToPdfEngine.layout(pixels, options) ?: error("layout")
                    val picture = PdfDocuments.picture(decoded.image, 90) ?: error("encode")
                    decoded.image.recycle()
                    document.add(layout.page, layout.placement, picture, clip = layout.area, trim = layout.trim.takeIf { options.bleed })
                    progress((index + 1f) / files.size)
                }
                document.finish()
            }
        }
    }

    override fun onCleared() {
        items.forEach { it.file.delete() }
        job.reset()
    }
}

@Composable
fun ImageToPdf(model: ImageToPdfModel = viewModel()) {
    val c = LocalDelphiColours.current
    var picking by remember { mutableStateOf(false) }
    val busy = model.job.busy
    val matches = model.paper.millimetres == null

    val input = CanonSection.of {
        CanonRows {
            CanonHeading("Images")
            CanonDropZone(
                "Drop images here",
                icon = pencil(R.drawable.pencil_images),
                photos = PickVisualMedia.ImageOnly,
                multiple = true,
                paste = false,
                onFiles = { if (!busy) model.add(it, model.items.size) },
            )
            model.unread?.let { CanonStatusRow("Could not read $it", CanonTone.Warn) }
            if (model.items.isNotEmpty()) {
                CanonGrid {
                    val cell = Modifier.weight(1f).fillMaxHeight()
                    CanonButton("A–Z", cell, icon = pencil(R.drawable.pencil_arrow_down), enabled = !busy) { model.sort(true) }
                    CanonButton("Z–A", cell, icon = pencil(R.drawable.pencil_arrow_up), enabled = !busy) { model.sort(false) }
                    CanonButton("Clear", cell, icon = pencil(R.drawable.pencil_trash_2), enabled = !busy, onClick = model::clearImages)
                }
            }
        }
    }

    val paper = CanonSection.of {
        CanonRows {
            CanonHeading("Page size")
            CanonButton(model.paper.title(MATCH), Modifier.fillMaxWidth(), icon = pencil(R.drawable.pencil_chevron_right), enabled = !busy) {
                picking = true
            }
            CanonHeading("Orientation")
            CanonSegmented(listOf("Auto", "Portrait", "Landscape"), model.orientation, enabled = !matches && !busy, onSelect = model::orientation)
            CanonHeading("Fit")
            CanonSegmented(listOf("Fit", "Fill", "Stretch"), model.fit, enabled = !matches && !busy, onSelect = model::fit)
            CanonHeading("Margin")
            CanonSlider(
                model.marginMm.toFloat(),
                { if (!busy) model.margin(it.roundToInt()) },
                Modifier.fillMaxWidth().semantics { contentDescription = "Margin" },
                range = 0f..30f,
                step = 1f,
                readout = "${model.marginMm} mm",
            )
            CanonRow("Add 3mm bleed") { CanonSwitch(model.bleed, enabled = !busy, onCheckedChange = model::bleed) }
        }
    }

    val export = CanonSection.of {
        CanonRows {
            PdfJobPanel(model.job, "Export PDF", pencil(R.drawable.pencil_file_image), "Build failed", enabled = model.items.isNotEmpty(), onStart = model::buildPdf)
        }
    }

    val options = model.options
    val pages = model.items.mapNotNull { item ->
        ImageToPdfEngine.layout(item.pixels, options)?.let {
            CanonPageStripPage(it.page.compose(), item.thumbnail, item.name, it.area.compose(), it.placement.compose())
        }
    }
    val strip = CanonSection.canvas(CanonCanvasSize.Fixed(CanonPageStripHeight), background = c.muted) {
        CanonPageStrip(
            pages,
            reorders = !busy,
            onMove = model::move,
            onDrop = { index, clip -> model.add(clip.uris(), index) },
            menu = { index ->
                val id = model.items.getOrNull(index)?.id
                if (busy || id == null) {
                    emptyList()
                } else {
                    listOf(
                        "Move to start" to { model.moveToEnd(id, true) },
                        "Move to end" to { model.moveToEnd(id, false) },
                        "Remove" to { model.remove(id) },
                    )
                }
            },
        )
    }

    CanonSplit(
        sidebar = listOf(paper, export),
        main = listOf(input),
        banner = strip,
        mainLeadsStacked = true,
    )

    if (picking) PaperSizePicker(MATCH, model.paper, onDismiss = { picking = false }, onPick = model::pick)
}

internal fun ClipData.uris(): List<Uri> = (0 until itemCount).mapNotNull { getItemAt(it).uri }

internal fun PdfSize.compose() = Size(width.toFloat(), height.toFloat())

internal fun PdfRect.compose() = Rect(x.toFloat(), y.toFloat(), maxX.toFloat(), maxY.toFloat())
