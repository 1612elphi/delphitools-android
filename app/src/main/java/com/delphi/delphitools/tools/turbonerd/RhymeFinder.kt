package com.delphi.delphitools.tools.turbonerd

import android.app.Application
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.delphi.delphitools.canon.CanonCanvasSize
import com.delphi.delphitools.canon.CanonEmptyRow
import com.delphi.delphitools.canon.CanonFigure
import com.delphi.delphitools.canon.CanonHeading
import com.delphi.delphitools.canon.CanonLoader
import com.delphi.delphitools.canon.CanonMetrics
import com.delphi.delphitools.canon.CanonRow
import com.delphi.delphitools.canon.CanonRows
import com.delphi.delphitools.canon.CanonSection
import com.delphi.delphitools.canon.CanonSegmented
import com.delphi.delphitools.canon.CanonSplit
import com.delphi.delphitools.canon.CanonTextCell
import com.delphi.delphitools.canon.LocalCanonCanvas
import com.delphi.delphitools.canon.canonClickable
import com.delphi.delphitools.tools.TYPING_DELAY_MS
import com.delphi.delphitools.ui.theme.CanonText
import com.delphi.delphitools.ui.theme.DelphiFont
import com.delphi.delphitools.ui.theme.DelphiMono
import com.delphi.delphitools.ui.theme.LocalDelphiColours
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Words shown per syllable group, as the web caps them. */
private const val SHOWN = 200

/** Rhymes drawn on the ladder under the word. */
private const val LADDER_RHYMES = 4

/** Word cells added per frame. */
private const val CELLS_PER_FRAME = 48

internal data class Rung(val word: String, val phones: List<String>)

/** [groups] is null when there is no answer: no word, or one the dictionary lacks. */
internal data class RhymeAnswer(
    val word: String = "",
    val mode: RhymeMode = RhymeMode.Perfect,
    val groups: List<RhymeGroup>? = null,
    val rungs: List<Rung> = emptyList(),
)

/** dt-ios RhymeFinderViewController's state: the core dictionary answers first, the full one takes over when it has loaded. */
class RhymeFinderModel(application: Application) : AndroidViewModel(application) {
    var field by mutableStateOf("")
        private set
    var mode by mutableStateOf(RhymeMode.Perfect)
        private set
    var loading by mutableStateOf(true)
        private set
    internal var answer by mutableStateOf(RhymeAnswer())
        private set
    private var table: RhymeTable? = null

    /** Common words, listed first in each group. */
    private var common: Set<String> = emptySet()
    private var lookup: Job? = null

    init {
        val assets = application.assets
        viewModelScope.launch {
            val core = ShavianDictionary.core(assets)
            common = core.keys
            table = withContext(Dispatchers.Default) { RhymeTable(core) }
            find()
            val full = ShavianDictionary.full(assets)
            // an unreadable full file leaves the core answering
            if (full.isNotEmpty()) table = withContext(Dispatchers.Default) { RhymeTable(full) }
            loading = false
            find()
        }
    }

    fun type(text: String) {
        field = text
        find(TYPING_DELAY_MS)
    }

    fun pick(word: String) {
        field = word
        find()
    }

    fun choose(mode: RhymeMode) {
        this.mode = mode
        find()
    }

    private fun find(after: Long = 0) {
        lookup?.cancel()
        lookup = viewModelScope.launch {
            delay(after)
            val word = RhymeEngine.normalise(field)
            val mode = mode
            val table = table
            val common = common
            answer = withContext(Dispatchers.Default) {
                val groups = if (word.isEmpty()) null else table?.rhymes(word, mode, common)
                val words = if (groups == null) emptyList() else listOf(word) + RhymeEngine.sample(groups, LADDER_RHYMES)
                RhymeAnswer(word, mode, groups, words.map { Rung(it, table!!.lexicon.getValue(it)) })
            }
        }
    }
}

@Composable
fun RhymeFinder(model: RhymeFinderModel = viewModel()) {
    val answer = model.answer
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val top = remember { BringIntoViewRequester() }
    val resultsTop = remember { BringIntoViewRequester() }
    val word = CanonSection.of {
        CanonRows {
            CanonHeading("Word")
            CanonTextCell(
                model.field,
                model::type,
                Modifier.fillMaxWidth().semantics { contentDescription = "Word" },
                placeholder = "Word",
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Done),
            )
        }
    }
    val mode = CanonSection.of {
        CanonRows {
            CanonHeading("Rhyme")
            CanonSegmented(RhymeMode.entries.map { it.label }, model.mode.ordinal) { model.choose(RhymeMode.entries[it]) }
        }
    }
    val results = CanonSection.of {
        Results(answer, model.loading, Modifier.bringIntoViewRequester(resultsTop)) {
            focus.clearFocus()
            model.pick(it)
            scope.launch {
                resultsTop.bringIntoView()
                top.bringIntoView()
            }
        }
    }
    val banner = CanonSection.canvas(CanonCanvasSize.Fitting) { RhymeLadder(answer, Modifier.bringIntoViewRequester(top)) }
    CanonSplit(sidebar = listOf(word, mode), main = listOf(results), banner = banner)
}

@Composable
private fun Results(answer: RhymeAnswer, loading: Boolean, top: Modifier, onPick: (String) -> Unit) {
    val groups = answer.groups.orEmpty()
    // cells arrive over several frames
    var room by remember(answer) { mutableIntStateOf(CELLS_PER_FRAME) }
    LaunchedEffect(answer) {
        val total = groups.sumOf { minOf(it.words.size, SHOWN) }
        while (room < total) {
            withFrameNanos {}
            room += CELLS_PER_FRAME
        }
    }
    CanonRows {
        Box(top)
        if (loading) CanonRow("Loading") { CanonLoader() }
        when {
            answer.word.isEmpty() -> CanonEmptyRow("Type a word")
            answer.groups == null -> if (!loading) CanonEmptyRow("Unknown word")
            groups.isEmpty() -> CanonEmptyRow("No rhymes")
        }
        var left = room
        for (group in groups) {
            if (left <= 0) break
            CanonHeading(if (group.syllables == 1) "1 syllable" else "${group.syllables} syllables")
            val words = group.words.take(minOf(SHOWN, left))
            left -= words.size
            RhymeWordGrid(words, if (words.size == SHOWN) group.words.size - SHOWN else 0, onPick)
        }
    }
}

private val cellWidth = 136.dp

/** Rhymes as equal cells in as many columns as fit, divided by hairlines; a tap looks the word up. A last cell counts the [more] words left out. */
@Composable
private fun RhymeWordGrid(words: List<String>, more: Int, onPick: (String) -> Unit) {
    val c = LocalDelphiColours.current
    val line = CanonMetrics.hairline
    val cells = if (more > 0) words + "+$more more" else words
    BoxWithConstraints(Modifier.fillMaxWidth().background(c.border)) {
        val columns = ((maxWidth + line) / (cellWidth + line)).toInt().coerceAtLeast(1)
        Column(verticalArrangement = Arrangement.spacedBy(line)) {
            cells.chunked(columns).forEachIndexed { index, row ->
                Row(Modifier.fillMaxWidth().height(CanonMetrics.rowHeight), horizontalArrangement = Arrangement.spacedBy(line)) {
                    row.forEachIndexed { column, word ->
                        val counts = index * columns + column == words.size
                        Box(
                            Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .then(if (counts) Modifier else Modifier.canonClickable { onPick(word) })
                                .background(c.card)
                                .padding(horizontal = CanonMetrics.panelPadding),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            Text(word, style = CanonText.body, color = if (counts) c.mutedForeground else c.foreground, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    repeat(columns - row.size) { Box(Modifier.weight(1f).fillMaxHeight().background(c.card)) }
                }
            }
        }
    }
}

private val titleStyle = TextStyle(fontFamily = DelphiFont, fontSize = 28.sp, fontWeight = FontWeight.Bold)
private val rungHeight = 26.dp

/** The word over a ladder of its sounds and a few rhymes' sounds, aligned at the stressed vowel; the rhyme count as a figure. */
@Composable
private fun RhymeLadder(answer: RhymeAnswer, modifier: Modifier) {
    val c = LocalDelphiColours.current
    val pad = CanonMetrics.panelPadding
    val count = answer.groups?.sumOf { it.words.size }
    var last by remember { mutableIntStateOf(0) }
    if (count != null) last = count
    val shown by animateFloatAsState(if (count != null) 1f else 0f, tween(200), label = "count")
    Column(
        modifier
            .fillMaxWidth()
            .padding(start = pad, end = pad, top = LocalCanonCanvas.current.top + pad * 0.75f, bottom = pad)
            .semantics(mergeDescendants = true) { stateDescription = answer.rungs.firstOrNull()?.phones?.joinToString(" ") ?: "" },
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                answer.word.ifEmpty { "Word" },
                Modifier.weight(1f).alignByBaseline(),
                style = titleStyle,
                color = if (answer.word.isEmpty()) c.mutedForeground else c.foreground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (shown > 0f) CanonFigure("%,d".format(last), Modifier.alignByBaseline().alpha(shown), unit = if (last == 1) "rhyme" else "rhymes", size = 28.sp)
        }
        Crossfade(answer.rungs to answer.mode, animationSpec = tween(200), label = "ladder") { (rungs, mode) -> Rungs(rungs, mode) }
    }
}

@Composable
private fun Rungs(rungs: List<Rung>, mode: RhymeMode) {
    if (rungs.isEmpty()) return
    val c = LocalDelphiColours.current
    val measurer = rememberTextMeasurer()
    Canvas(Modifier.fillMaxWidth().height(rungHeight * rungs.size)) {
        val pitch = rungHeight.toPx()
        val gap = 12.dp.toPx()
        val styles = rungs.indices.map { if (it == 0) CanonText.bodySemibold.copy(color = c.foreground) else CanonText.body.copy(color = c.mutedForeground) }
        val widest = rungs.indices.maxOf { measurer.measure(rungs[it].word, styles[it]).size.width }
        val wordWidth = minOf(size.width * 0.32f, widest.toFloat())
        val heads = rungs.map { RhymeEngine.tailStart(it.phones) ?: it.phones.size }
        val maxHead = heads.max()
        val maxTail = rungs.indices.maxOf { rungs[it].phones.size - heads[it] }
        // three characters a sound at most, EY1
        val cell = minOf(38.dp.toPx(), (size.width - wordWidth - gap) / maxOf(1, maxHead + maxTail))
        val mono = TextStyle(fontFamily = DelphiMono, fontSize = (cell / 2.2f).coerceIn(7.dp.toPx(), 14.dp.toPx()).toSp())
        val pivot = wordWidth + gap + maxHead * cell

        // a short banner holds fewer
        val fit = (size.height / pitch).toInt()
        // the shared rhyme column
        drawRect(c.primary.copy(alpha = 0.12f), Offset(pivot, 0f), Size(maxTail * cell, minOf(fit, rungs.size) * pitch))
        rungs.take(fit).forEachIndexed { index, rung ->
            val y = index * pitch
            val word = measurer.measure(rung.word, styles[index], TextOverflow.Ellipsis, maxLines = 1, constraints = Constraints(maxWidth = wordWidth.toInt()))
            drawText(word, topLeft = Offset(0f, y + (pitch - word.size.height) / 2))
            rung.phones.forEachIndexed { position, phone ->
                val inTail = position >= heads[index]
                val lit = inTail && (mode == RhymeMode.Perfect || RhymeEngine.isVowel(phone))
                val ink = if (lit) c.primary else if (inTail) c.mutedForeground.copy(alpha = 0.55f) else c.mutedForeground
                val weight = if (position == heads[index]) FontWeight.Bold else FontWeight.Normal
                val sound = measurer.measure(phone, mono.copy(color = ink, fontWeight = weight))
                val x = pivot + (position - heads[index]) * cell
                drawText(sound, topLeft = Offset(x + (cell - sound.size.width) / 2, y + (pitch - sound.size.height) / 2))
            }
        }
    }
}
