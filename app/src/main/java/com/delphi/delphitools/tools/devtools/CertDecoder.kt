package com.delphi.delphitools.tools.devtools

import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.delphi.delphitools.R
import com.delphi.delphitools.canon.CanonButton
import com.delphi.delphitools.canon.CanonCanvasSize
import com.delphi.delphitools.canon.CanonEmptyRow
import com.delphi.delphitools.canon.CanonGrid
import com.delphi.delphitools.canon.CanonHeading
import com.delphi.delphitools.canon.CanonRows
import com.delphi.delphitools.canon.CanonSection
import com.delphi.delphitools.canon.CanonSharedText
import com.delphi.delphitools.canon.CanonSplit
import com.delphi.delphitools.canon.CanonStatusRow
import com.delphi.delphitools.canon.CanonTextArea
import com.delphi.delphitools.canon.CanonTiles
import com.delphi.delphitools.canon.CanonTone
import com.delphi.delphitools.canon.CanonValueLayout
import com.delphi.delphitools.canon.CanonValueLine
import com.delphi.delphitools.canon.pencil
import com.delphi.delphitools.tools.TYPING_DELAY_MS
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val CLOCK_MS = 30_000L

private const val FILE_LIMIT = 1L shl 20

private fun nowSeconds() = System.currentTimeMillis() / 1000.0

/** dt-ios CertDecoderViewController's state. */
class CertDecoderModel : ViewModel() {
    class Decoded(val text: String, val blocks: List<CertBlock>, val pieces: List<List<CertRun>>, val entries: List<CertEntry>)

    var text by mutableStateOf("")
        private set
    var decoded by mutableStateOf(Decoded("", emptyList(), emptyList(), emptyList()))
        private set
    private var now by mutableDoubleStateOf(nowSeconds())

    /** One per block; their time left follows the clock. */
    val cards by derivedStateOf { CertificateCards.cards(decoded.blocks, now) }

    private var run: Job? = null

    fun type(value: String) = decode(value, TYPING_DELAY_MS)

    fun set(value: String) = decode(value, 0)

    fun tick() {
        now = nowSeconds()
    }

    private fun decode(value: String, wait: Long) {
        text = value
        run?.cancel()
        run = viewModelScope.launch {
            delay(wait)
            val found = withContext(Dispatchers.Default) {
                val blocks = CertificateEngine.readInput(value)
                val cards = CertificateCards.cards(blocks, nowSeconds())
                Decoded(value, blocks, CertificateCards.pieces(CertificateCards.runs(value, blocks)), cards.map(CertificateCards::entry))
            }
            tick()
            decoded = found
        }
    }

    fun load(context: Context, uri: Uri) {
        viewModelScope.launch {
            val read = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.use { it.readAtMost(FILE_LIMIT) } }.getOrNull()?.let(CertificateEngine::fileText)
            }
            if (read != null) set(read)
        }
    }
}

@Composable
fun CertDecoder(model: CertDecoderModel = viewModel()) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val decoded = model.decoded
    val cards = model.cards
    CanonSharedText(model::set)
    LaunchedEffect(Unit) {
        while (true) {
            delay(CLOCK_MS)
            model.tick()
        }
    }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { model.load(context, it) } }
    val drop = remember(activity) {
        object : DragAndDropTarget {
            override fun onDrop(event: DragAndDropEvent): Boolean {
                val drag = event.toAndroidDragEvent()
                val clip = drag.clipData ?: return false
                val item = (0 until clip.itemCount).map(clip::getItemAt).firstOrNull { it.uri != null }
                if (item == null) {
                    model.set(clip.getItemAt(0)?.coerceToText(context)?.toString() ?: return false)
                    return true
                }
                // content uris need the grant
                activity?.requestDragAndDropPermissions(drag)
                model.load(context, item.uri)
                return true
            }
        }
    }

    val input = CanonSection.of {
        CanonRows(Modifier.dragAndDropTarget(shouldStartDragAndDrop = { true }, target = drop)) {
            CanonHeading("Certificate")
            CanonTextArea(model.text, model::type, placeholder = "Paste or drop a certificate PEM file", height = 200.dp, label = "Certificate")
            CanonGrid {
                val cell = Modifier.weight(1f).fillMaxHeight()
                CanonButton("Paste", cell, icon = pencil(R.drawable.pencil_clipboard)) {
                    context.getSystemService(ClipboardManager::class.java)?.primaryClip
                        ?.takeIf { it.itemCount > 0 }
                        ?.getItemAt(0)?.coerceToText(context)?.toString()
                        ?.let(model::set)
                }
                CanonButton("Files", cell, icon = pencil(R.drawable.pencil_folder)) { files.launch(arrayOf("*/*")) }
                CanonButton("Clear", cell, enabled = model.text.isNotEmpty(), icon = pencil(R.drawable.pencil_trash_2)) { model.set("") }
            }
        }
    }

    val details = CanonSection.of {
        // one section a frame, to a screen below the window
        var shown by remember(decoded) { mutableIntStateOf(1) }
        var ends by remember(decoded) { mutableFloatStateOf(0f) }
        val window = LocalWindowInfo.current.containerSize.height
        LaunchedEffect(decoded, window) {
            while (shown < decoded.entries.size) {
                snapshotFlow { ends }.first { it < window * 2 }
                withFrameNanos {}
                shown++
                withFrameNanos {}
            }
        }
        CanonRows {
            if (decoded.entries.isEmpty()) CanonEmptyRow("Paste a certificate")
            decoded.entries.take(shown).forEachIndexed { index, entry ->
                when (entry) {
                    is CertEntry.Failed -> CanonStatusRow(entry.error, CanonTone.Warn)
                    is CertEntry.Section -> Section(entry, cards.getOrNull(index)?.timing)
                }
            }
        }
        Spacer(Modifier.onGloballyPositioned { ends = it.positionInWindow().y })
    }

    // the split cannot measure fitting
    val size = if (decoded.text.isEmpty()) CanonCanvasSize.Fixed(certPictureEmptyHeight) else CanonCanvasSize.Fitting
    val canvas = CanonSection.canvas(size) { CertDecoderPicture(decoded.pieces, cards) }

    CanonSplit(sidebar = listOf(canvas), main = listOf(input, details), halves = true, collapsesTo = 150.dp)
}

@Composable
private fun ColumnScope.Section(section: CertEntry.Section, timing: CertTiming?) {
    CanonHeading(section.heading)
    val tiles = CertificateCards.tiles(timing)
    if (tiles.isNotEmpty()) CanonTiles(tiles)
    section.lines.forEach { CanonValueLine(it.label, it.value, layout = CanonValueLayout.Above) }
    if (section.names.isNotEmpty()) {
        CanonHeading("Alternative names")
        section.names.forEach { CanonValueLine(it.label, it.value, layout = CanonValueLayout.Wrapping) }
    }
    if (section.extensions.isNotEmpty()) {
        CanonHeading("Extensions")
        section.extensions.forEach { CanonValueLine(it.label, it.value, layout = CanonValueLayout.Above) }
    }
    CanonHeading("Fingerprints")
    section.prints.forEach { CanonValueLine(it.label, it.value, layout = CanonValueLayout.Above) }
    section.link?.let { CanonStatusRow(CertificateCards.linkText(it), if (it) CanonTone.Ok else CanonTone.Warn) }
}
