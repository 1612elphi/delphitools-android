package com.delphi.delphitools.tools.pdf

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.delphi.delphitools.R
import com.delphi.delphitools.canon.CanonBar
import com.delphi.delphitools.canon.CanonButton
import com.delphi.delphitools.canon.CanonButtonKind
import com.delphi.delphitools.canon.CanonCanvasSize
import com.delphi.delphitools.canon.CanonDropZone
import com.delphi.delphitools.canon.CanonHeading
import com.delphi.delphitools.canon.CanonLoader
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
import com.delphi.delphitools.canon.CanonTone
import com.delphi.delphitools.canon.pencil
import com.delphi.delphitools.settings.BackgroundJob
import com.delphi.delphitools.settings.JobEffects
import com.delphi.delphitools.settings.OutputPrefs
import com.delphi.delphitools.tools.FileExport
import com.delphi.delphitools.tools.ZipArchive
import com.delphi.delphitools.ui.theme.CanonText
import com.delphi.delphitools.ui.theme.LocalDelphiColours
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlin.math.roundToInt

/** dt-ios ImageToPDFEngine.PageFormat. */
enum class PdfPageFormat(val label: String, val fileExtension: String, val mimeType: String, val encoder: Bitmap.CompressFormat) {
    Png("PNG", "png", "image/png", Bitmap.CompressFormat.PNG),
    Jpeg("JPEG", "jpg", "image/jpeg", Bitmap.CompressFormat.JPEG),
    WebP("WebP", "webp", "image/webp", Bitmap.CompressFormat.WEBP_LOSSY);

    val isLossy get() = this != Png
}

/** dt-ios ImageToPDFViewController(direction: .toImage): a PDF's pages rendered to image files, or to one ZIP of them. */
class PdfToImagesModel(application: Application) : AndroidViewModel(application) {
    val opened = PdfSourceLoader(viewModelScope, application)
    var dpi by mutableIntStateOf(150)
    var format by mutableStateOf(OutputPrefs.imageFormat(PdfPageFormat.Jpeg, PdfPageFormat.entries) { it.mimeType })

    /** Percent. */
    var quality by mutableIntStateOf(maxOf(10, (OutputPrefs.imageQuality(0.85) * 100).roundToInt()))
    var rendering by mutableStateOf(false)
        private set
    var progress by mutableFloatStateOf(0f)
        private set
    var failed by mutableStateOf(false)
        private set
    private var task: Job? = null
    private var background: BackgroundJob? = null

    /** The last shared pages; one folder holds them. */
    private var shared: File? = null

    fun load(uri: Uri) {
        failed = false
        opened.load(uri)
    }

    fun clear() {
        cancel()
        opened.clear()
        failed = false
    }

    fun cancel() {
        task?.cancel()
        task = null
        background?.end(JobEffects.Outcome.Cancelled)
        background = null
        rendering = false
    }

    fun exportAll(context: Context, zipped: Boolean) = export(context, (0 until (opened.source?.pageCount ?: 0)).toList(), zipped)

    fun export(context: Context, pages: List<Int>, zipped: Boolean = false) {
        val source = opened.source ?: return
        if (rendering || pages.isEmpty()) return
        val app = getApplication<Application>()
        val scale = dpi / 72.0
        val format = format
        val quality = quality
        failed = false
        progress = 0f
        rendering = true
        val job = BackgroundJob(app, source.name, ::cancel)
        background = job
        task = viewModelScope.launch {
            val folder = withContext(Dispatchers.IO) {
                shared?.deleteRecursively()
                PdfDocuments.outputFolder(app)
            }
            shared = folder
            val files = try {
                withContext(Dispatchers.IO) {
                    try {
                        PdfDocuments.session(source.file) { renderer ->
                            var done = 0
                            write(folder, source.stem, pages, format.fileExtension, zipped) { index ->
                                ensureActive()
                                val bitmap = PdfDocuments.render(renderer, index, scale, roundsUp = true) ?: throw IOException("render")
                                encode(bitmap, format, quality).also {
                                    progress = (++done).toFloat() / pages.size
                                    job.report(progress.toDouble())
                                }
                            }
                        }
                    } catch (e: CancellationException) {
                        folder.deleteRecursively()
                        throw e
                    }
                }
            } catch (_: IOException) {
                null
            } catch (_: OutOfMemoryError) {
                null
            }
            background = null
            rendering = false
            failed = files == null
            job.end(if (files == null) JobEffects.Outcome.Failed else JobEffects.Outcome.Done)
            if (files != null) FileExport.send(context, files, if (zipped) ZipArchive.MIME else format.mimeType)
        }
    }

    private fun encode(bitmap: Bitmap, format: PdfPageFormat, quality: Int): ByteArray = ByteArrayOutputStream().use { out ->
        if (!bitmap.compress(format.encoder, quality, out)) throw IOException("encode")
        bitmap.recycle()
        out.toByteArray()
    }

    override fun onCleared() {
        cancel()
        opened.clear()
    }

    companion object {
        /** Each page's data from [page] under `stem-page-n`, as files in [folder] or as one ZIP of them. */
        internal inline fun write(folder: File, stem: String, pages: List<Int>, extension: String, zipped: Boolean, page: (Int) -> ByteArray): List<File> {
            val names = pages.map { FileExport.safeFilename("$stem-page-${it + 1}.$extension") }
            if (!zipped) return pages.zip(names) { index, name -> File(folder, name).apply { writeBytes(page(index)) } }
            val archive = File(folder, FileExport.safeFilename(OutputPrefs.filename(stem, "pages", "zip")))
            ZipArchive(archive.outputStream().buffered()).use { zip -> pages.zip(names) { index, name -> zip.entry(name, page(index)) } }
            return listOf(archive)
        }
    }
}

@Composable
fun PdfToImages(model: PdfToImagesModel = viewModel()) {
    val c = LocalDelphiColours.current
    val context = LocalContext.current
    val opened = model.opened
    val rendering = model.rendering
    val ready = opened.source != null && !rendering

    val input = CanonSection.of {
        CanonRows {
            CanonHeading("Source")
            if (!opened.opened) {
                CanonDropZone(
                    "Drop PDF here",
                    icon = pencil(R.drawable.pencil_file),
                    mimeTypes = arrayOf(PdfDocuments.MIME),
                    photos = null,
                    paste = false,
                    onFiles = { uris -> uris.firstOrNull()?.let(model::load) },
                )
            } else {
                PdfFileRow(opened.source, opened.name, opened.failed, model::clear)
            }
        }
    }

    val export = CanonSection.of {
        CanonRows {
            CanonHeading("Resolution")
            CanonSlider(
                model.dpi.toFloat(),
                { model.dpi = it.roundToInt() },
                Modifier.fillMaxWidth().semantics { contentDescription = "Resolution" },
                range = 72f..300f,
                step = 6f,
                readout = "${model.dpi} DPI",
            )
            CanonHeading("Format")
            CanonSegmented(PdfPageFormat.entries.map { it.label }, model.format.ordinal, enabled = !rendering) { model.format = PdfPageFormat.entries[it] }
            if (model.format.isLossy) {
                CanonHeading("Quality")
                CanonSlider(
                    model.quality.toFloat(),
                    { model.quality = it.roundToInt() },
                    Modifier.fillMaxWidth().semantics { contentDescription = "Quality" },
                    range = 10f..100f,
                    step = 5f,
                    readout = "${model.quality}%",
                )
            }
            CanonButton(
                "Export All",
                kind = CanonButtonKind.Primary,
                enabled = ready,
                icon = pencil(R.drawable.pencil_share),
                oversized = true,
            ) { model.exportAll(context, zipped = false) }
            CanonButton("Zip", Modifier.fillMaxWidth(), enabled = ready, icon = pencil(R.drawable.pencil_archive)) { model.exportAll(context, zipped = true) }
            if (rendering) {
                CanonRow("Processing…") {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CanonLoader(cell = 5.dp, gap = 1.dp, colour = c.mutedForeground)
                        Text("${(model.progress * 100).roundToInt()}%", style = CanonText.footnoteSemibold, color = c.mutedForeground)
                    }
                }
                CanonBar(model.progress, Modifier.fillMaxWidth().padding(vertical = 2.dp))
                CanonButton("Cancel", Modifier.fillMaxWidth(), icon = pencil(R.drawable.pencil_x), onClick = model::cancel)
            }
            if (model.failed) CanonStatusRow("Render failed", CanonTone.Warn)
        }
    }

    val pages = opened.source?.sizes?.mapIndexed { index, size -> CanonPageStripPage(size.compose(), opened.thumbnails[index]) }.orEmpty()
    val strip = CanonSection.canvas(CanonCanvasSize.Fixed(CanonPageStripHeight), background = c.muted) {
        CanonPageStrip(pages, menu = { index -> if (rendering) emptyList() else listOf("Share" to { model.export(context, listOf(index)) }) })
    }

    CanonSplit(sidebar = listOf(export), main = listOf(input), banner = strip, mainLeadsStacked = true)
}
