package com.delphi.delphitools.tools.devtools

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.delphi.delphitools.R
import com.delphi.delphitools.canon.CanonButton
import com.delphi.delphitools.canon.CanonGrid
import com.delphi.delphitools.canon.CanonMetrics
import com.delphi.delphitools.canon.CanonTextCell
import com.delphi.delphitools.canon.pencil
import com.delphi.delphitools.canon.rememberCanonTextFilePicker
import com.delphi.delphitools.tools.audiovideo.AVEditJob
import com.delphi.delphitools.tools.audiovideo.AVEditJobPanel
import com.delphi.delphitools.ui.theme.CanonText
import com.delphi.delphitools.ui.theme.DelphiMono
import com.delphi.delphitools.ui.theme.LocalDelphiColours
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private val rowMono = TextStyle(fontFamily = DelphiMono, fontSize = 16.sp)
private val numberMono = TextStyle(fontFamily = DelphiMono, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)

/** dt-ios CodeBatchList's items: one payload per row of the QR and barcode tools' Batch input. [shown] is the one the picture previews. */
class CodeBatch {
    class Item(text: String) {
        var text by mutableStateOf(text)
    }

    val items = mutableStateListOf<Item>()
    var shown by mutableIntStateOf(0)
        private set

    val shownText get() = items.getOrNull(shown)?.text.orEmpty()

    fun add(texts: List<String>, show: Boolean) {
        if (texts.isEmpty()) return
        val first = items.size
        items += texts.map(::Item)
        if (show) shown = first
    }

    fun show(index: Int) {
        shown = index.coerceIn(0, maxOf(items.size - 1, 0))
    }

    fun remove(item: Item) {
        items.remove(item)
        show(shown)
    }

    companion object {
        /** The web's upload split: trimmed lines, empty ones dropped. */
        fun lines(text: String): List<String> = text.split('\n').map { it.trim() }.filter { it.isNotEmpty() }

        /** The first 30 UTF-16 units, each unit outside ASCII letters and digits as "_" (web `qr-genny`). */
        fun asciiName(content: String): String = content.take(30).replace(Regex("[^a-zA-Z0-9]")) { "_".repeat(it.value.length) }

        /** The first 30 UTF-16 units, each character that is no letter or number as "_" (web `code-genny`). */
        fun letterName(content: String): String = content.take(30).replace(Regex("""[^\p{L}\p{N}]"""), "_")

        /** [name], or [numbered] from 2 up until it is not in [taken]. */
        fun uniqueName(name: String, taken: Set<String>, numbered: (Int) -> String): String =
            if (name !in taken) name else generateSequence(2) { it + 1 }.map(numbered).first { it !in taken }
    }
}

/** Writes a ZIP with one PNG per text; as on the web, a blank text or one that fails is left out. [fileName] gets the names already taken. */
fun AVEditJob.exportCodes(name: String, texts: List<String>, fileName: (String, Set<String>) -> String, png: (String) -> ByteArray?) = start(name) { file, progress ->
    val taken = mutableSetOf<String>()
    ZipOutputStream(file.outputStream().buffered()).use { zip ->
        texts.forEachIndexed { index, text ->
            progress(index.toDouble() / texts.size)
            currentCoroutineContext().ensureActive()
            val data = (if (text.isBlank()) null else png(text)) ?: return@forEachIndexed
            val entry = fileName(text, taken)
            taken += entry
            zip.putNextEntry(ZipEntry(entry))
            zip.write(data)
            zip.closeEntry()
        }
    }
    if (taken.isEmpty()) throw IOException("no code to write")
    progress(1.0)
}

/** dt-ios CodeBatchList: a numbered text row per payload with Remove, then Add Item, Upload List (a text file, one payload per line) and Export All. */
@Composable
internal fun ColumnScope.CodeBatchRows(
    batch: CodeBatch,
    placeholder: String,
    job: AVEditJob,
    keyboardType: KeyboardType = KeyboardType.Text,
    /** Shows the first uploaded line. */
    showsUploaded: Boolean,
    onExport: () -> Unit,
    /** True after typing: the caller waits for a pause. */
    onChange: (typed: Boolean) -> Unit,
) {
    val c = LocalDelphiColours.current
    val picker = rememberCanonTextFilePicker(arrayOf("text/plain")) {
        batch.add(CodeBatch.lines(it), show = showsUploaded)
        onChange(false)
    }
    batch.items.forEachIndexed { index, item ->
        key(item) {
            val lit = index == batch.shown
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).background(c.border), horizontalArrangement = Arrangement.spacedBy(CanonMetrics.hairline)) {
                Box(Modifier.width(40.dp).fillMaxHeight().background(c.card), contentAlignment = Alignment.Center) {
                    if (lit) Box(Modifier.align(Alignment.CenterStart).width(4.dp).fillMaxHeight().background(c.primary))
                    Text("${index + 1}", style = numberMono, color = if (lit) c.primary else c.mutedForeground)
                }
                CanonTextCell(
                    item.text,
                    {
                        item.text = it
                        onChange(true)
                    },
                    Modifier.weight(1f).semantics { contentDescription = "Batch content" }.onFocusChanged {
                        if (!it.isFocused || index == batch.shown) return@onFocusChanged
                        batch.show(index)
                        onChange(false)
                    },
                    placeholder = placeholder,
                    textStyle = rowMono,
                    keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = keyboardType, imeAction = ImeAction.Done),
                )
                CanonButton("", Modifier.width(52.dp).fillMaxHeight(), icon = pencil(R.drawable.pencil_trash_2), contentDescription = "Remove item") {
                    batch.remove(item)
                    onChange(false)
                }
            }
        }
    }
    CanonGrid {
        val cell = Modifier.weight(1f).fillMaxHeight()
        CanonButton("Add Item", cell, icon = pencil(R.drawable.pencil_plus)) {
            batch.add(listOf(""), show = true)
            onChange(false)
        }
        CanonButton("Upload List", cell, icon = pencil(R.drawable.pencil_download), onClick = picker::open)
    }
    AVEditJobPanel(job, "Export All", pencil(R.drawable.pencil_archive), "Export failed", enabled = batch.items.isNotEmpty(), onStart = onExport)
}

/** dt-ios BatchPager: previous, "n / count", next. */
@Composable
internal fun CodePager(batch: CodeBatch, modifier: Modifier, onStep: () -> Unit) {
    val c = LocalDelphiColours.current
    val step = { delta: Int ->
        batch.show(batch.shown + delta)
        onStep()
    }
    Row(
        modifier.fillMaxWidth().height(codePagerHeight).background(c.border).padding(top = CanonMetrics.hairline),
        horizontalArrangement = Arrangement.spacedBy(CanonMetrics.hairline),
    ) {
        val cell = Modifier.weight(1f).fillMaxHeight()
        CanonButton("", cell, enabled = batch.shown > 0, icon = pencil(R.drawable.pencil_chevron_left), contentDescription = "Previous") { step(-1) }
        Box(cell.background(c.card), contentAlignment = Alignment.Center) {
            Text("${batch.shown + 1} / ${batch.items.size}", style = CanonText.footnoteSemibold, color = c.foreground)
        }
        CanonButton("", cell, enabled = batch.shown < batch.items.size - 1, icon = pencil(R.drawable.pencil_chevron_right), contentDescription = "Next") { step(1) }
    }
}

internal val codePagerHeight = CanonMetrics.controlHeight + CanonMetrics.hairline
