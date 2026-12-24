package com.delphi.delphitools.tools.typography

import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.delphi.delphitools.canon.CanonFigure
import com.delphi.delphitools.canon.CanonMetrics
import com.delphi.delphitools.canon.LocalCanonCanvas
import com.delphi.delphitools.canon.MenuCellPopup
import com.delphi.delphitools.canon.mix
import com.delphi.delphitools.tools.devtools.TextMark
import com.delphi.delphitools.tools.devtools.TextMarks
import com.delphi.delphitools.tools.devtools.TextRail
import com.delphi.delphitools.tools.devtools.TextSpan
import com.delphi.delphitools.tools.devtools.drawSpans
import com.delphi.delphitools.ui.theme.CanonText
import com.delphi.delphitools.ui.theme.DelphiMono
import com.delphi.delphitools.ui.theme.LocalDelphiColours
import kotlin.math.abs
import kotlin.math.roundToInt

private val headerHeight = 44.dp
private val widest = 736.dp

/** The pass: tracers split this many landings between them, round-robin; times in seconds. */
private const val TRACERS = 3
private const val LANDINGS = 9
private const val TRAVEL = 0.56f
private const val FADE = 0.14f
private const val LIT = 0.42f

private class Trail(val length: Float, val width: Float, val alpha: Float)

/** The fading trail, longest and faintest first, then the head, in dp. */
private val trails = listOf(Trail(64f, 2f, 0.2f), Trail(34f, 2f, 0.45f), Trail(14f, 2.5f, 0.9f), Trail(1f, 5f, 1f))

/** One line of the source as drawn, where a boxed cell is one hidden figure. */
private class InspectedLine(inspection: UnicodeInspection, val cells: IntRange, inks: Map<UnicodeFlag, Color>) {
    private val all = inspection.cells
    private val starts = IntArray(cells.count())
    val text: String
    val marks: TextMarks

    /** Where the boxes stand in [text], with their colours. */
    val boxes: List<Pair<Int, Color>>

    init {
        val drawn = StringBuilder()
        val boxes = ArrayList<Pair<Int, Color>>()
        val spans = ArrayList<TextMark>()
        val rails = ArrayList<TextRail>()
        val squiggles = ArrayList<TextMark>()
        for ((slot, index) in cells.withIndex()) {
            val cell = all[index]
            val start = drawn.length
            starts[slot] = start
            if (cell.isBreak) continue
            if (cell.isBoxed) {
                boxes += start to inks.getValue(cell.kinds.first { it.isBoxed })
                drawn.append('0')
            } else {
                drawn.append(inspection.text, cell.start, cell.end)
            }
            val range = TextSpan(start, drawn.length)
            val kinds = cell.kinds
            if (!cell.isBoxed) {
                val hidden = kinds.firstOrNull { it.isBoxed }
                if (hidden != null) spans += TextMark(range, inks.getValue(hidden).copy(alpha = 0.3f))
                else if (UnicodeFlag.Confusable in kinds) spans += TextMark(range, inks.getValue(UnicodeFlag.Confusable).copy(alpha = 0.45f))
                else if (UnicodeFlag.Space in kinds) spans += TextMark(range, inks.getValue(UnicodeFlag.Space).copy(alpha = 0.3f))
            }
            if (UnicodeFlag.Nfc in kinds) rails += TextRail(range, 1, inks.getValue(UnicodeFlag.Nfc))
            if (UnicodeFlag.Mixed in kinds) {
                val last = squiggles.lastOrNull()?.takeIf { it.range.end == start }
                if (last != null) squiggles.removeAt(squiggles.lastIndex)
                val from = last?.range?.start ?: start
                squiggles += TextMark(TextSpan(from, drawn.length), inks.getValue(UnicodeFlag.Mixed))
            }
        }
        text = drawn.toString()
        this.boxes = boxes
        marks = TextMarks(spans = spans, rails = rails, squiggles = squiggles)
    }

    /** The cell drawn at [offset] in [text]. */
    fun cell(offset: Int): Int? {
        val found = starts.asList().binarySearch(offset).let { if (it >= 0) it else -it - 2 }
        return (cells.first + found).takeIf { it in cells && !all[it].isBreak }
    }

    fun frame(cell: Int, layout: TextLayoutResult): Rect? {
        val slot = cell - cells.first
        val start = starts.getOrNull(slot)?.takeIf { it < text.length } ?: return null
        val end = starts.getOrElse(slot + 1) { text.length }.coerceAtLeast(start + 1)
        val boxes = (start until end).map(layout::getBoundingBox)
        return Rect(boxes.minOf { it.left }, boxes[0].top, boxes.maxOf { it.right }, boxes[0].bottom)
    }
}

/** A composed line: where it is and how its text is laid out. */
private class PlacedLine(val line: InspectedLine) {
    var coordinates: LayoutCoordinates? = null
    var layout by mutableStateOf<TextLayoutResult?>(null)

    fun frame(cell: Int, picture: LayoutCoordinates): Rect? {
        val coordinates = coordinates?.takeIf { it.isAttached } ?: return null
        return line.frame(cell, layout ?: return null)?.translate(picture.localPositionOf(coordinates, Offset.Zero))
    }
}

private class Landing(val frame: Rect, val ink: Color, val at: Float)

private class Tracer(val path: Path, val length: Float, val landings: List<Landing>)

private class Picked(val inspection: UnicodeInspection, val cell: Int, val frame: Rect)

/**
 * The text as a document under inspection, on ruled lines, one cell per grapheme: what draws nothing is a box in its flag's
 * colour (so a bidi control can no longer reorder the line), lookalikes and odd spaces are filled, mixed-script words get a
 * wavy rule, graphemes that are not NFC a bracket. The flag count stands over it. When new flags turn up, tracers run from the
 * count to the flagged characters on screen and light each one as they land. A tap on a character opens [card] for its cell.
 */
@Composable
internal fun UnicodeInspectorPicture(inspection: UnicodeInspection, inks: Map<UnicodeFlag, Color>, card: @Composable (cell: Int) -> Unit) {
    val c = LocalDelphiColours.current
    val density = LocalDensity.current
    val beam = c.destructive
    val flags = inspection.marks.size
    val placed = remember(inspection) { HashMap<Int, PlacedLine>() }
    val origins = remember { arrayOfNulls<LayoutCoordinates>(3) }
    var picked by remember { mutableStateOf<Picked?>(null) }
    val open = picked?.takeIf { it.inspection === inspection }
    var tracers by remember { mutableStateOf<List<Tracer>>(emptyList()) }
    val clock = remember { Animatable(0f) }
    val lastFlags = remember { intArrayOf(flags) }

    LaunchedEffect(inspection) {
        tracers = emptyList()
        val more = flags > lastFlags[0]
        lastFlags[0] = flags
        if (!more || !ValueAnimator.areAnimatorsEnabled()) return@LaunchedEffect
        // new lines need a layout
        repeat(2) { withFrameNanos {} }
        tracers = pass(inspection, placed, origins, inks, with(density) { 6.dp.toPx() })
        if (tracers.isEmpty()) return@LaunchedEffect
        val seconds = TRAVEL + FADE + LIT
        clock.snapTo(0f)
        clock.animateTo(seconds, tween((seconds * 1000).toInt(), easing = LinearEasing))
        tracers = emptyList()
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(mix(c.card, beam, 0.04f))
            .onGloballyPositioned { origins[0] = it }
            .drawBehind { for (tracer in tracers) tracer.drawLandings(this, clock.value) },
    ) {
        Column(Modifier.fillMaxSize().padding(top = LocalCanonCanvas.current.top + 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(
                Modifier.widthIn(max = widest).fillMaxWidth().height(headerHeight).padding(horizontal = CanonMetrics.panelPadding).semantics(mergeDescendants = true) {
                    contentDescription = "Flags"
                    stateDescription = "$flags"
                },
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CanonFigure(
                    "%,d".format(flags),
                    Modifier.onGloballyPositioned { origins[1] = it },
                    size = 26.sp,
                    colour = if (flags > 0) c.destructive else c.mutedForeground,
                )
                Text("Flags", Modifier.padding(bottom = 5.dp), style = CanonText.footnoteSemibold, color = c.mutedForeground)
            }
            if (inspection.text.isEmpty()) {
                Box(
                    Modifier.widthIn(max = widest).fillMaxWidth().padding(horizontal = CanonMetrics.panelPadding).height(96.dp).drawBehind {
                        val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))
                        drawRect(c.mutedForeground, style = Stroke(CanonMetrics.hairline.toPx(), pathEffect = dash))
                    },
                    contentAlignment = Alignment.Center,
                ) { Text("Text", style = CanonText.subheadline, color = c.mutedForeground) }
            } else {
                Document(inspection, inks, placed, open?.cell, Modifier.weight(1f).onGloballyPositioned { origins[2] = it }) { line, cell ->
                    origins[0]?.let { picture -> line.frame(cell, picture)?.let { picked = Picked(inspection, cell, it) } }
                }
            }
        }
        Canvas(Modifier.fillMaxSize()) { for (tracer in tracers) tracer.drawTrail(this, clock.value, beam) }
        if (open != null) {
            with(density) {
                Box(Modifier.offset(open.frame.left.toDp(), open.frame.top.toDp()).size(open.frame.width.toDp(), open.frame.height.toDp())) {
                    MenuCellPopup(true, { picked = null }) { card(open.cell) }
                }
            }
        }
    }
}

@Composable
private fun Document(
    inspection: UnicodeInspection,
    inks: Map<UnicodeFlag, Color>,
    placed: MutableMap<Int, PlacedLine>,
    active: Int?,
    modifier: Modifier,
    onPick: (PlacedLine, Int) -> Unit,
) {
    val c = LocalDelphiColours.current
    val measurer = rememberTextMeasurer()
    val rule = c.destructive.copy(alpha = 0.14f)
    BoxWithConstraints(modifier.fillMaxWidth().clipToBounds()) {
        val size = if (maxWidth >= 560.dp) 20.sp else if (maxWidth >= 420.dp) 18.sp else 16.sp
        val style = TextStyle(
            fontFamily = DelphiMono,
            fontSize = size,
            lineHeight = 1.6.em,
            lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
        )
        val natural = remember(size, LocalDensity.current) { measurer.measure("0", style.copy(lineHeight = TextUnit.Unspecified)) }
        val ascent = natural.firstBaseline
        val descent = natural.size.height - ascent
        val pitch = with(LocalDensity.current) { (size * 1.6f).toPx() }
        val state = rememberLazyListState()
        LazyColumn(
            Modifier.fillMaxSize().semantics { contentDescription = "Text" }.drawBehind {
                // rules below the text
                val last = state.layoutInfo.visibleItemsInfo.lastOrNull() ?: return@drawBehind
                var y = last.offset + last.size - state.layoutInfo.viewportStartOffset + pitch
                while (y < this.size.height) {
                    drawRect(rule, Offset(0f, y - 1.dp.toPx()), Size(this.size.width, 1.dp.toPx()))
                    y += pitch
                }
            },
            state,
            contentPadding = PaddingValues(top = 4.dp, bottom = CanonMetrics.panelPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            items(inspection.lines.size) { index ->
                val line = remember(inspection, index, inks) { PlacedLine(InspectedLine(inspection, inspection.lines[index], inks)) }
                DisposableEffect(line) {
                    placed[index] = line
                    onDispose { if (placed[index] === line) placed.remove(index) }
                }
                LineText(line, style, ascent, descent, rule, active) { onPick(line, it) }
            }
        }
    }
}

@Composable
private fun LineText(placed: PlacedLine, style: TextStyle, ascent: Float, descent: Float, rule: Color, active: Int?, onPick: (Int) -> Unit) {
    val c = LocalDelphiColours.current
    val line = placed.line
    val pick by rememberUpdatedState(onPick)
    val shown = remember(line) {
        buildAnnotatedString {
            var from = 0
            for ((at) in line.boxes) {
                append(line.text, from, at)
                withStyle(SpanStyle(color = Color.Transparent)) { append(line.text[at]) }
                from = at + 1
            }
            append(line.text, from, line.text.length)
        }
    }
    Box(
        Modifier.fillMaxWidth().drawBehind {
            val layout = placed.layout ?: return@drawBehind
            for (row in 0 until layout.lineCount) drawRect(rule, Offset(0f, layout.getLineBottom(row) - 1.dp.toPx()), Size(size.width, 1.dp.toPx()))
        },
        contentAlignment = Alignment.TopCenter,
    ) {
        Text(
            shown,
            Modifier
                .widthIn(max = widest)
                .fillMaxWidth()
                .padding(horizontal = CanonMetrics.panelPadding)
                .onGloballyPositioned { placed.coordinates = it }
                .pointerInput(line) {
                    detectTapGestures { point ->
                        val layout = placed.layout ?: return@detectTapGestures
                        if (line.text.isEmpty() || point.x > layout.getLineRight(layout.getLineForVerticalPosition(point.y)) + 8.dp.toPx()) return@detectTapGestures
                        val near = layout.getOffsetForPosition(point)
                        val offset = listOf(near, near - 1).firstOrNull { it in line.text.indices && layout.getBoundingBox(it).contains(point) } ?: (near - 1).coerceAtLeast(0)
                        line.cell(offset)?.let(pick)
                    }
                }
                .drawBehind {
                    val layout = placed.layout ?: return@drawBehind
                    if (active != null && active in line.cells) {
                        line.frame(active, layout)?.let { frame ->
                            val box = Rect(frame.left - 1.dp.toPx(), frame.top + 2.dp.toPx(), frame.right + 1.dp.toPx(), frame.bottom - 2.dp.toPx())
                            drawRect(c.primary.copy(alpha = 0.28f), box.topLeft, box.size)
                            drawRect(c.primary, box.topLeft, box.size, style = Stroke(2.dp.toPx()))
                        }
                    }
                    drawSpans(layout, line.marks, line.text, ascent, descent)
                    for ((at, ink) in line.boxes) {
                        val glyph = layout.getBoundingBox(at)
                        val baseline = layout.getLineBaseline(layout.getLineForOffset(at))
                        val em = style.fontSize.toPx()
                        val height = (em * 1.15f).roundToInt().toFloat()
                        val top = baseline + (em * 0.2f).roundToInt() - height
                        val inset = 1.dp.toPx()
                        val box = Size(glyph.width - inset * 2, height)
                        drawRect(ink.copy(alpha = 0.22f), Offset(glyph.left + inset, top), box)
                        drawRect(ink, Offset(glyph.left + inset * 2, top + inset), Size(box.width - inset * 2, box.height - inset * 2), style = Stroke(2.dp.toPx()))
                    }
                },
            style = style,
            color = c.foreground,
            onTextLayout = { placed.layout = it },
        )
    }
}

/**
 * Tracers leave the flag count and run right-angled traces, in reading order, to the flagged characters on screen (one stop
 * per run of them, a spread when there are many), split between them round-robin. Each landing lights its character.
 * [origins] are the picture, the flag count and the document.
 */
private fun pass(
    inspection: UnicodeInspection,
    placed: Map<Int, PlacedLine>,
    origins: Array<LayoutCoordinates?>,
    inks: Map<UnicodeFlag, Color>,
    spread: Float,
): List<Tracer> {
    val (picture, count, document) = origins.map { it?.takeIf(LayoutCoordinates::isAttached) ?: return emptyList() }
    val seen = picture.localBoundingBoxOf(document)
    val cells = inspection.cells
    val runs = placed.toSortedMap().values.flatMap { line ->
        line.line.cells
            .filter { cells[it].kinds.isNotEmpty() && (it == 0 || cells[it - 1].kinds.isEmpty()) }
            .mapNotNull { cell -> line.frame(cell, picture)?.takeIf(seen::overlaps)?.let { cell to it } }
    }
    val picks = minOf(LANDINGS, runs.size)
    if (picks == 0) return emptyList()
    val stops = List(picks) { runs[if (picks == 1) 0 else (it * (runs.size - 1) / (picks - 1).toDouble()).roundToInt()] }
    val start = picture.localBoundingBoxOf(count).center
    val tracerCount = minOf(TRACERS, stops.size)
    return List(tracerCount) { tracer ->
        val mine = stops.filterIndexed { index, _ -> index % tracerCount == tracer }
        // side by side leaving
        val exit = UnicodeInspectorEngine.Point(start.x + (tracer - (tracerCount - 1) / 2f) * spread, start.y)
        val ends = mine.map { UnicodeInspectorEngine.Point(it.second.center.x, it.second.center.y) }
        val points = UnicodeInspectorEngine.tracePath(listOf(exit) + ends)
        val path = Path().apply { moveTo(exit.x, exit.y) }
        val arrivals = ArrayList<Float>()
        var length = 0f
        points.zipWithNext { a, b ->
            path.lineTo(b.x, b.y)
            length += abs(b.x - a.x) + abs(b.y - a.y)
            if (arrivals.size < ends.size && b == ends[arrivals.size]) arrivals += length
        }
        val landings = mine.zip(arrivals) { (cell, frame), arrival ->
            Landing(frame, inks.getValue(cells[cell].kinds.first()), TRAVEL * arrival / maxOf(length, 1f))
        }
        Tracer(path, length, landings)
    }
}

private fun Tracer.drawLandings(scope: DrawScope, now: Float) = with(scope) {
    for (landing in landings) {
        val share = (now - landing.at) / LIT
        if (share !in 0f..1f) continue
        val grow = 3.dp.toPx()
        drawRect(landing.ink.copy(alpha = (1 - share) * (1 - share)), landing.frame.topLeft - Offset(grow, 0f), Size(landing.frame.width + grow * 2, landing.frame.height))
    }
}

private fun Tracer.drawTrail(scope: DrawScope, now: Float, beam: Color) = with(scope) {
    val fade = 1 - ((now - TRAVEL) / FADE).coerceIn(0f, 1f)
    if (fade == 0f) return@with
    val measure = PathMeasure().apply { setPath(path, false) }
    val head = length * (now / TRAVEL).coerceAtMost(1f)
    for (trail in trails) {
        val part = Path()
        measure.getSegment(maxOf(0f, head - trail.length.dp.toPx()), head, part, true)
        drawPath(part, beam.copy(alpha = trail.alpha * fade), style = Stroke(trail.width.dp.toPx(), cap = StrokeCap.Square))
    }
}
