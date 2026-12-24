package com.delphi.delphitools.tools.turbonerd

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.delphi.delphitools.canon.CanonMetrics
import com.delphi.delphitools.canon.LocalCanonCanvas
import com.delphi.delphitools.canon.canonMathInks
import com.delphi.delphitools.canon.mix
import com.delphi.delphitools.ui.theme.CanonText
import com.delphi.delphitools.ui.theme.DelphiColours
import com.delphi.delphitools.ui.theme.DelphiMono
import com.delphi.delphitools.ui.theme.LocalDelphiColours
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val titleText = CanonText.title2.copy(fontWeight = FontWeight.Bold)
private val bodyText = CanonText.subheadline.copy(fontSize = 15.sp, fontWeight = FontWeight.Normal)
private val labelText = bodyText.copy(fontWeight = FontWeight.SemiBold)
private val detailText = TextStyle(fontFamily = DelphiMono, fontSize = 11.sp)
private val amountText = TextStyle(fontFamily = DelphiMono, fontSize = 13.sp)

private class CardLine(val text: TextLayoutResult, val at: Offset) {
    val frame get() = Rect(at, Size(text.size.width.toFloat(), text.size.height.toFloat()))
    val string get() = text.layoutInput.text.text
}

private class CardListed(val name: CardLine, val amount: CardLine?, val rule: Rect)

private enum class BlockKind { Label, Detail, Discard, Name;

    val isTag get() = this == Discard || this == Name
}

private class CardBlock(val kind: BlockKind, val text: TextLayoutResult, val size: Size)

private class CardCell(val cell: RecipeCell, val frame: Rect, val blocks: List<CardBlock>)

private class CardLayout(
    val size: Size,
    val title: CardLine?,
    val shopping: List<CardListed>,
    val notes: List<Pair<CardLine, CardLine>>,
    val empty: Rect?,
    val cells: List<CardCell>,
)

/** Places the card's pieces for a pane [width] pixels wide; colours and struck steps are left to the drawing. */
private class CardSetter(density: Density, private val measurer: TextMeasurer, private val width: Float) : Density by density {
    private val padding = CanonMetrics.panelPadding.toPx()
    private val gap = 12.dp.toPx()
    private val insetX = 12.dp.toPx()
    private val insetY = 8.dp.toPx()
    private val columnMin = 72.dp.toPx()

    private fun measure(text: String, style: TextStyle, width: Float = Float.POSITIVE_INFINITY, centred: Boolean = false): TextLayoutResult {
        if (width.isInfinite()) return measurer.measure(text, style)
        val pixels = max(1, width.toInt())
        return if (centred) measurer.measure(text, style.copy(textAlign = TextAlign.Center), constraints = Constraints.fixedWidth(pixels))
        else measurer.measure(text, style, constraints = Constraints(maxWidth = pixels))
    }

    fun layout(rendered: RecipeRendered): CardLayout {
        val inner = width - padding * 2
        var y = padding
        var right = width
        var empty: Rect? = null
        if (rendered.isBlank) {
            empty = Rect(padding, y, padding + inner, y + 160.dp.toPx())
            y = empty.bottom + gap
        }
        var title: CardLine? = null
        if (rendered.title.isNotEmpty()) {
            title = CardLine(measure(rendered.title, titleText, inner), Offset(padding, y))
            y = title.frame.bottom + gap
        }
        val listWidth = min(inner, 384.dp.toPx())
        val shopping = rendered.ingredients.map { item ->
            val amount = if (item.amount.isEmpty()) null else measure(item.amount, amountText, listWidth * 0.6f)
            val name = measure(item.name, bodyText, listWidth - (amount?.size?.width ?: 0) - 8.dp.toPx())
            val height = max(name.size.height, amount?.size?.height ?: 0)
            val rule = y + height + 1.dp.toPx()
            val listed = CardListed(
                CardLine(name, Offset(padding, y)),
                amount?.let { CardLine(it, Offset(padding + listWidth - it.size.width, y)) },
                Rect(padding, rule, padding + listWidth, rule + CanonMetrics.hairline.toPx()),
            )
            y += height + 3.dp.toPx()
            listed
        }
        if (shopping.isNotEmpty()) y += gap - 2.dp.toPx()
        val notes = RecipeEngine.notesWithBanners(rendered).mapIndexed { index, note ->
            val number = measure("${index + 1}.", bodyText)
            val text = measure(note, bodyText, inner - 20.dp.toPx())
            val pair = CardLine(number, Offset(padding + 16.dp.toPx() - number.size.width, y)) to CardLine(text, Offset(padding + 20.dp.toPx(), y))
            y += text.size.height
            pair
        }
        if (notes.isNotEmpty()) y += gap
        var cells = emptyList<CardCell>()
        if (rendered.grid.rows > 0) {
            cells = grid(rendered.grid, Offset(padding, y), inner)
            right = max(right, cells.maxOf { it.frame.right } + padding)
            y = cells.maxOf { it.frame.bottom } + gap
        }
        return CardLayout(Size(right, ceil(y - gap + padding)), title, shopping, notes, empty, cells)
    }

    private fun strings(cell: RecipeCell): List<Pair<BlockKind, String>> = buildList {
        // force text presentation
        val label = if (cell.kind == RecipeCell.Kind.Reference) "↩\uFE0E " + cell.text else cell.text
        if (label.isNotEmpty()) add(BlockKind.Label to label)
        cell.detail.forEach { add(BlockKind.Detail to it) }
        cell.discard.forEach { add(BlockKind.Discard to "✕ $it") }
        if (cell.name.isNotEmpty()) add(BlockKind.Name to cell.name)
    }

    private fun style(cell: RecipeCell, kind: BlockKind) = when {
        kind != BlockKind.Label -> detailText
        cell.kind == RecipeCell.Kind.Ingredient -> bodyText
        else -> labelText
    }

    private fun blocks(cell: RecipeCell, width: Float) = strings(cell).map { (kind, string) ->
        val style = style(cell, kind)
        if (kind.isTag) {
            val text = measure(string, style, width - 8.dp.toPx())
            CardBlock(kind, text, Size(text.size.width + 8.dp.toPx(), text.size.height + 2.dp.toPx()))
        } else {
            val text = measure(string, style, width, centred = cell.isCentred)
            CardBlock(kind, text, Size(text.size.width.toFloat(), text.size.height.toFloat()))
        }
    }

    /** Columns: the first fits its content up to a cap, the rest share what is left, each at least `columnMin`. */
    private fun grid(grid: RecipeGrid, origin: Offset, width: Float): List<CardCell> {
        var widest = 0f
        var longestWord = 0f
        for (cell in grid.cells) {
            if (cell.col != 0 || cell.cols != 1) continue
            for ((kind, string) in strings(cell)) {
                val style = style(cell, kind)
                widest = max(widest, measure(string, style).size.width.toFloat())
                for (word in string.split(" ")) longestWord = max(longestWord, measure(word, style).size.width.toFloat())
            }
        }
        val others = grid.cols - 1
        val least = longestWord + insetX * 2
        val first = if (others == 0) width
        // overflow shrinks first column
        else max(min(min(widest, max(longestWord, 192.dp.toPx())) + insetX * 2, width - columnMin * others), least)
        val rest = if (others == 0) 0f else max(columnMin, (width - first) / others)
        fun x(column: Int) = if (column == 0) 0f else first + rest * (column - 1)

        val heights = FloatArray(grid.rows) { 36.dp.toPx() }
        val sized = grid.cells.map { cell ->
            val blocks = blocks(cell, if (cell.vertical) Float.POSITIVE_INFINITY else x(cell.col + cell.cols) - x(cell.col) - insetX * 2)
            // rotated: horizontal insets
            val need = if (cell.vertical) (blocks.maxOfOrNull { it.size.width } ?: 0f) + insetX * 2 else stackHeight(blocks) + insetY * 2
            if (cell.rows == 1) heights[cell.row] = max(heights[cell.row], need)
            Triple(cell, blocks, need)
        }
        for ((cell, _, need) in sized.filter { it.first.rows > 1 }.sortedBy { it.first.rows }) {
            val span = cell.row until cell.row + cell.rows
            val deficit = need - span.sumOf { heights[it].toDouble() }.toFloat()
            if (deficit > 0) for (row in span) heights[row] += deficit / cell.rows
        }
        val ys = FloatArray(grid.rows + 1)
        for (row in heights.indices) ys[row + 1] = ys[row] + ceil(heights[row])
        return sized.map { (cell, blocks) ->
            CardCell(cell, Rect(x(cell.col), ys[cell.row], x(cell.col + cell.cols), ys[cell.row + cell.rows]).translate(origin), blocks)
        }
    }
}

private val RecipeCell.isCentred get() = kind == RecipeCell.Kind.Step || kind == RecipeCell.Kind.Banner

private fun Density.stackHeight(blocks: List<CardBlock>) =
    blocks.sumOf { it.size.height.toDouble() }.toFloat() + max(0, blocks.size - 1) * 2.dp.toPx()

/**
 * dt-ios RecipeTablePicture: the Cooking for Engineers card, with its title, shopping list, notes and table.
 * A tap on a step strikes it through. Scrolls when the card is taller or wider than its pane.
 */
@Composable
internal fun RecipeTablePicture(rendered: RecipeRendered, done: Set<String>, onToggle: (String) -> Unit) {
    val c = LocalDelphiColours.current
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer(cacheSize = 1024)
    val top = LocalCanonCanvas.current.top
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = constraints.maxWidth
        val card = remember(rendered, width, density) { CardSetter(density, measurer, width.toFloat()).layout(rendered) }
        val pane = if (constraints.hasBoundedHeight) Modifier.fillMaxSize().verticalScroll(rememberScrollState()) else Modifier
        Box(pane.padding(top = top).horizontalScroll(rememberScrollState())) {
            with(density) {
                Canvas(Modifier.size(card.size.width.toDp(), card.size.height.toDp())) { drawCard(card, done, measurer, c) }
                fun placed(frame: Rect) = Modifier
                    .offset { IntOffset(frame.left.roundToInt(), frame.top.roundToInt()) }
                    .size(frame.width.toDp(), frame.height.toDp())
                card.title?.let { line ->
                    Box(placed(line.frame).semantics {
                        contentDescription = line.string
                        heading()
                    })
                }
                for (item in card.shopping) {
                    val label = listOfNotNull(item.name.string, item.amount?.string).joinToString(", ")
                    Box(placed(Rect(item.rule.left, item.name.frame.top, item.rule.right, item.rule.top)).semantics { contentDescription = label })
                }
                for ((number, note) in card.notes) Box(placed(note.frame).semantics { contentDescription = "${number.string} ${note.string}" })
                for (placed in card.cells) {
                    val cell = placed.cell
                    if (cell.kind == RecipeCell.Kind.Pad) continue
                    val label = placed.blocks.joinToString(", ") { it.text.layoutInput.text.text }
                    val step = if (cell.kind != RecipeCell.Kind.Step) Modifier
                    else Modifier.clickable(null, indication = null, role = Role.Button) { onToggle(cell.key) }
                    Box(placed(placed.frame).then(step).semantics {
                        contentDescription = label
                        if (cell.kind == RecipeCell.Kind.Step) selected = cell.key in done
                    })
                }
            }
        }
    }
}

private fun DrawScope.drawCard(card: CardLayout, done: Set<String>, measurer: TextMeasurer, c: DelphiColours) {
    val hairline = CanonMetrics.hairline.toPx()
    fun outline(colour: Color, frame: Rect, dash: FloatArray? = null) {
        val inner = frame.deflate(hairline / 2)
        drawRect(colour, inner.topLeft, inner.size, style = Stroke(hairline, pathEffect = dash?.let(PathEffect::dashPathEffect)))
    }
    fun line(line: CardLine, colour: Color) = drawText(line.text, colour, line.at)

    card.empty?.let { outline(c.mutedForeground, it, floatArrayOf(4.dp.toPx(), 3.dp.toPx())) }
    card.title?.let { line(it, c.foreground) }
    for (item in card.shopping) {
        line(item.name, c.foreground)
        item.amount?.let { line(it, c.mutedForeground) }
        drawRect(c.border, item.rule.topLeft, item.rule.size)
    }
    for ((number, note) in card.notes) {
        line(number, c.mutedForeground)
        line(note, c.mutedForeground)
    }
    for (placed in card.cells) {
        val share = when (placed.cell.kind) {
            RecipeCell.Kind.Step -> 0.4f
            RecipeCell.Kind.Reference -> 0.6f
            RecipeCell.Kind.Banner -> 0.25f
            RecipeCell.Kind.Ingredient, RecipeCell.Kind.Pad -> 0f
        }
        drawRect(mix(c.card, c.muted, share), placed.frame.topLeft, placed.frame.size)
    }
    for (placed in card.cells) outline(c.border, placed.frame)
    for (placed in card.cells) {
        val centre = placed.frame.center
        val isDone = placed.cell.kind == RecipeCell.Kind.Step && placed.cell.key in done
        // reads bottom to top
        rotate(if (placed.cell.vertical) -90f else 0f, centre) {
            val across = if (placed.cell.vertical) placed.frame.height else placed.frame.width
            var y = centre.y - stackHeight(placed.blocks) / 2
            for (block in placed.blocks) {
                val x = if (placed.cell.isCentred || block.kind.isTag) centre.x - block.size.width / 2 else centre.x - across / 2 + 12.dp.toPx()
                val colour = when (block.kind) {
                    BlockKind.Label -> if (isDone) c.mutedForeground else c.foreground
                    BlockKind.Detail, BlockKind.Discard -> c.mutedForeground
                    BlockKind.Name -> c.primary
                }
                if (block.kind.isTag) {
                    outline(colour, Rect(Offset(x, y), block.size), if (block.kind == BlockKind.Discard) floatArrayOf(3.dp.toPx(), 2.dp.toPx()) else null)
                    drawText(block.text, colour, Offset(x + 4.dp.toPx(), y + 1.dp.toPx()))
                } else {
                    val struck = if (isDone && block.kind == BlockKind.Label) TextDecoration.LineThrough else null
                    drawText(block.text, colour, Offset(x, y), textDecoration = struck)
                }
                y += block.size.height + 2.dp.toPx()
            }
        }
    }
    // badge straddles step edge
    val side = 18.dp.toPx()
    for (placed in card.cells) {
        val marks = placed.cell.marks
        var y = placed.frame.center.y - (marks.size * side + (marks.size - 1) * 1.dp.toPx()) / 2
        for (mark in marks) {
            val box = Rect(Offset(placed.frame.left - side / 2, y), Size(side, side))
            drawRect(c.card, box.topLeft, box.size)
            outline(c.primary, box)
            val text = measurer.measure(mark.toString(), detailText)
            drawText(text, c.primary, Offset(box.center.x - text.size.width / 2f, box.center.y - text.size.height / 2f))
            y += side + 1.dp.toPx()
        }
    }
}

/** dt-ios RecipeThumb: the table's shape in miniature. A null [grid] draws the empty sheet of a new recipe. */
@Composable
internal fun RecipeThumb(grid: RecipeGrid?, modifier: Modifier = Modifier) {
    val c = LocalDelphiColours.current
    val inks = canonMathInks()
    Canvas(modifier) {
        val hairline = CanonMetrics.hairline.toPx()
        val frame = Rect(Offset.Zero, size).deflate(hairline / 2)
        if (grid == null || grid.rows == 0) {
            val dash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx()))
            drawRect(c.mutedForeground, frame.topLeft, frame.size, style = Stroke(hairline, pathEffect = dash))
            val arm = size.width * 0.18f
            drawLine(c.primary, center - Offset(arm, 0f), center + Offset(arm, 0f), 1.5.dp.toPx())
            drawLine(c.primary, center - Offset(0f, arm), center + Offset(0f, arm), 1.5.dp.toPx())
            return@Canvas
        }
        drawRect(c.border, frame.topLeft, frame.size, style = Stroke(hairline))
        val inset = 4.dp.toPx()
        // first column holds words
        val unit = (size.width - inset * 2) / (grid.cols + 1)
        val height = (size.height - inset * 2) / grid.rows
        translate(inset, inset) {
            for (cell in grid.cells) {
                val fill = when (cell.kind) {
                    RecipeCell.Kind.Pad -> continue
                    RecipeCell.Kind.Step -> mix(c.primary, c.card, 0.35f)
                    RecipeCell.Kind.Banner -> mix(inks.green, c.card, 0.55f)
                    RecipeCell.Kind.Reference -> mix(inks.clay, c.card, 0.5f)
                    RecipeCell.Kind.Ingredient -> c.muted
                }
                val left = if (cell.col == 0) 0f else (cell.col + 1) * unit
                val right = (cell.col + cell.cols + 1) * unit
                val box = Rect(left, cell.row * height, right, (cell.row + cell.rows) * height).deflate(0.5.dp.toPx())
                drawRect(fill, box.topLeft, Size(max(0f, box.width), max(0f, box.height)))
            }
        }
    }
}
