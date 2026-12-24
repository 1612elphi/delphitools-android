package com.delphi.delphitools.tools.turbonerd

class RecipeIngredient(val name: String, val quantity: String, val detail: List<String>)

class RecipeReference(val name: String, val detail: List<String>, val line: Int)

sealed interface RecipeInput {
    class Ingredient(val ingredient: RecipeIngredient) : RecipeInput
    class Reference(val reference: RecipeReference) : RecipeInput
    class Step(val step: RecipeStep) : RecipeInput
}

class RecipeStep(val label: String, val detail: List<String>) {
    val inputs = mutableListOf<RecipeInput>()
    val discard = mutableListOf<String>()
    var name = ""
    var marks = emptyList<Int>()
}

data class RecipeProblem(val line: Int, val kind: Kind, val name: String = "") {
    enum class Kind { NoStepAbove, UnknownName, DuplicateName, UnusedChain }

    val message
        get() = when (kind) {
            Kind.NoStepAbove -> "No step above"
            Kind.UnknownName -> "Unknown name: $name"
            Kind.DuplicateName -> "Duplicate name: $name"
            Kind.UnusedChain -> "Unused chain"
        }
}

class ParsedRecipe(
    val title: String = "",
    val serves: Double? = null,
    val banners: List<String> = emptyList(),
    val notes: List<String> = emptyList(),
    val root: RecipeStep? = null,
    val problems: List<RecipeProblem> = emptyList(),
)

data class RecipeCell(
    val kind: Kind,
    val row: Int,
    val col: Int,
    val rows: Int = 1,
    val cols: Int = 1,
    val text: String = "",
    val detail: List<String> = emptyList(),
    val discard: List<String> = emptyList(),
    val name: String = "",
    val marks: List<Int> = emptyList(),
    val vertical: Boolean = false,
) {
    enum class Kind { Ingredient, Reference, Step, Pad, Banner }

    /** Names the cell among those struck through. */
    val key get() = "$row:$col"
}

data class RecipeGrid(val cells: List<RecipeCell> = emptyList(), val rows: Int = 0, val cols: Int = 0)

data class RecipeListed(val name: String, val amount: String)

data class RecipeRendered(
    val title: String = "",
    val banners: List<String> = emptyList(),
    val notes: List<String> = emptyList(),
    val ingredients: List<RecipeListed> = emptyList(),
    val grid: RecipeGrid = RecipeGrid(),
) {
    val isBlank get() = title.isEmpty() && ingredients.isEmpty() && grid.rows == 0 && notes.isEmpty()
}

data class RecipeRun(val text: String, val kind: Kind?) {
    enum class Kind { Meta, Value, Note, Step, Ingredient, Quantity, Detail, Name, Discard, Mark }
}

/**
 * dt-ios RecipeEngine: ClaraScript, parsed, laid out as a Cooking for Engineers table and exported.
 * The grammar is in clarascript-reference.pdf.
 */
object RecipeEngine {
    private val meta = Regex("^(title|serves|units)\\s*:\\s*(.*)$", RegexOption.IGNORE_CASE)
    private val discardLine = Regex("^x(\\s|$)")
    private val leadingFloat = Regex("^[+-]?(?:[0-9]+\\.?[0-9]*|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?")
    private const val PREP = " / "

    private fun fields(text: String) = text.split("|").map(String::trim)
    private fun rest(fields: List<String>) = fields.drop(1).filter(String::isNotEmpty)

    private class Chain(val line: Int) {
        val steps = mutableListOf<RecipeStep>()
        var consumed = false
    }

    fun parse(text: String): ParsedRecipe {
        var title = ""
        var serves: Double? = null
        val banners = mutableListOf<String>()
        val notes = mutableListOf<String>()
        val problems = mutableListOf<RecipeProblem>()
        val chains = mutableListOf<Chain>()
        val named = HashMap<String, Pair<RecipeStep, Chain>>()
        var chain: Chain? = null
        var step: RecipeStep? = null
        var started = false
        var pending = emptyList<Int>()

        text.split("\n").forEachIndexed { index, raw ->
            val body = raw.trim()
            val line = index + 1
            fun attach() = step ?: run {
                problems += RecipeProblem(line, RecipeProblem.Kind.NoStepAbove)
                null
            }
            val m = if (started) null else meta.find(body)
            when {
                body.isEmpty() -> {
                    chain = null
                    step = null
                }
                body.startsWith(">") -> {
                    val note = body.drop(1).trim()
                    if (note.isEmpty()) return@forEachIndexed
                    if (!started) {
                        banners += note
                    } else {
                        notes += note
                        pending = pending + notes.size
                    }
                }
                m != null -> {
                    val value = m.groupValues[2].trim()
                    when (m.groupValues[1].lowercase()) {
                        "title" -> title = value
                        "serves" -> serves = leadingFloat.find(value)?.value?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }
                    }
                }
                body.startsWith("-") -> {
                    val owner = attach() ?: return@forEachIndexed
                    val given = body.drop(1).trim()
                    val own = fields(given.substringBefore(PREP))
                    val ingredient = RecipeInput.Ingredient(
                        RecipeIngredient(own[0].substringBefore(":").trim(), own[0].substringAfter(":", "").trim(), rest(own)),
                    )
                    if (PREP !in given) {
                        owner.inputs += ingredient
                    } else {
                        val prep = fields(given.substringAfter(PREP))
                        owner.inputs += RecipeInput.Step(RecipeStep(prep[0], rest(prep)).also { it.inputs += ingredient })
                    }
                }
                body.startsWith("@") -> {
                    val owner = attach() ?: return@forEachIndexed
                    val parts = fields(body.drop(1).trim())
                    val (target, source) = named[parts[0]] ?: run {
                        problems += RecipeProblem(line, RecipeProblem.Kind.UnknownName, parts[0])
                        return@forEachIndexed
                    }
                    if (source !== chain && target === source.steps.last() && !source.consumed) {
                        source.consumed = true
                        owner.inputs += RecipeInput.Step(target)
                    } else {
                        owner.inputs += RecipeInput.Reference(RecipeReference(parts[0], rest(parts), line))
                    }
                }
                discardLine.containsMatchIn(body) -> {
                    val owner = attach() ?: return@forEachIndexed
                    body.drop(1).trim().takeIf(String::isNotEmpty)?.let(owner.discard::add)
                }
                body.startsWith("=") -> {
                    val owner = attach() ?: return@forEachIndexed
                    val name = body.drop(1).trim()
                    if (name.isEmpty()) return@forEachIndexed
                    if (name in named) problems += RecipeProblem(line, RecipeProblem.Kind.DuplicateName, name)
                    owner.name = name
                    // step implies chain
                    named[name] = owner to chain!!
                }
                else -> {
                    started = true
                    val parts = fields(body)
                    val next = RecipeStep(parts[0], rest(parts))
                    next.marks = pending
                    pending = emptyList()
                    val current = chain ?: Chain(line).also(chains::add)
                    chain = current
                    step?.let { next.inputs += RecipeInput.Step(it) }
                    current.steps += next
                    step = next
                }
            }
        }

        val root = chains.lastOrNull()
        for (other in chains) if (other !== root && !other.consumed) problems += RecipeProblem(other.line, RecipeProblem.Kind.UnusedChain)
        return ParsedRecipe(title, serves, banners, notes, root?.steps?.last(), problems)
    }

    private class Measured(val input: RecipeInput, val top: Int, val rows: Int, val left: Int, val kids: List<Measured>)

    /** Leaves in the first column, each step to the right of its inputs, spanning their rows. */
    fun layout(root: RecipeStep?, factor: Double, display: RecipeDisplay, banners: List<String> = emptyList()): RecipeGrid {
        if (root == null) return RecipeGrid()
        fun prose(text: String) = RecipeScale.convertProse(text, display)
        fun amount(text: String) = RecipeScale.scaleIngredient(text, factor, display)

        var rows = 0
        fun measure(input: RecipeInput): Measured {
            if (input !is RecipeInput.Step || input.step.inputs.isEmpty()) {
                return Measured(input, rows++, 1, if (input is RecipeInput.Step) 1 else 0, emptyList())
            }
            val kids = input.step.inputs.map(::measure)
            return Measured(input, kids[0].top, kids.sumOf { it.rows }, 1 + kids.maxOf { it.left }, kids)
        }
        val measured = measure(RecipeInput.Step(root))
        val cols = measured.left + 1

        val cells = mutableListOf<RecipeCell>()
        fun place(node: Measured, right: Int) {
            when (val input = node.input) {
                is RecipeInput.Ingredient -> cells += RecipeCell(
                    RecipeCell.Kind.Ingredient, node.top, 0,
                    text = listOf(amount(input.ingredient.quantity), input.ingredient.name).filter(String::isNotEmpty).joinToString(" "),
                    detail = input.ingredient.detail.map(::prose),
                )
                is RecipeInput.Reference -> cells += RecipeCell(
                    RecipeCell.Kind.Reference, node.top, 0, text = input.reference.name, detail = input.reference.detail.map(::amount),
                )
                is RecipeInput.Step -> {
                    for (kid in node.kids) place(kid, node.left - 1)
                    val step = input.step
                    val span = maxOf(1, right - node.left + 1)
                    val text = prose(step.label)
                    cells += RecipeCell(
                        RecipeCell.Kind.Step, node.top, node.left, node.rows, span, text,
                        step.detail.map(::prose), step.discard.map(::prose), step.name, step.marks,
                        vertical = span == 1 && node.rows >= 4 && text.length > 6,
                    )
                }
            }
        }
        place(measured, cols - 1)

        val taken = Array(rows) { BooleanArray(cols) }
        for (cell in cells) for (r in cell.row until cell.row + cell.rows) taken[r].fill(true, cell.col, cell.col + cell.cols)
        for (r in 0 until rows) {
            var c = 0
            while (c < cols) {
                val start = c
                while (c < cols && !taken[r][c]) c++
                if (c > start) cells += RecipeCell(RecipeCell.Kind.Pad, r, start, cols = c - start) else c++
            }
        }
        if (banners.isEmpty()) return RecipeGrid(cells, rows, cols)
        // banners shift rows down
        val top = banners.mapIndexed { index, text -> RecipeCell(RecipeCell.Kind.Banner, index, 0, cols = cols, text = prose(text)) }
        return RecipeGrid(top + cells.map { it.copy(row = it.row + banners.size) }, rows + banners.size, cols)
    }

    /** The shopping list: each ingredient once, in table order, its quantities added. */
    fun ingredients(root: RecipeStep?, factor: Double, display: RecipeDisplay): List<RecipeListed> {
        val found = LinkedHashMap<String, MutableList<String>>()
        fun walk(step: RecipeStep) {
            for (input in step.inputs) when (input) {
                is RecipeInput.Step -> walk(input.step)
                is RecipeInput.Reference -> {}
                is RecipeInput.Ingredient -> input.ingredient.run { if (name.isNotEmpty()) found.getOrPut(name, ::mutableListOf) += quantity }
            }
        }
        root?.let(::walk)
        return found.map { (name, amounts) -> RecipeListed(name, RecipeScale.addQuantities(amounts, factor, display)) }
    }

    /** [amount] servings when the recipe gives its serves, else a plain multiplier; null keeps the recipe as written. */
    fun factor(recipe: ParsedRecipe, amount: Double?): Double = (amount ?: recipe.serves ?: 1.0) / (recipe.serves ?: 1.0)

    fun render(recipe: ParsedRecipe, factor: Double, display: RecipeDisplay) = RecipeRendered(
        recipe.title,
        recipe.banners.map { RecipeScale.convertProse(it, display) },
        recipe.notes.map { RecipeScale.convertProse(it, display) },
        ingredients(recipe.root, factor, display),
        layout(recipe.root, factor, display, recipe.banners),
    )

    private fun numbered(notes: List<String>) = notes.mapIndexed { index, note -> "${index + 1}. $note" }
    private fun listed(items: List<RecipeListed>) = items.map { if (it.amount.isEmpty()) it.name else "${it.name}: ${it.amount}" }

    /** The lines of a cell, each with its class in the HTML. */
    private fun parts(cell: RecipeCell): List<Pair<String, String>> {
        val head = when {
            cell.kind == RecipeCell.Kind.Reference -> "↩ ${cell.text}"
            cell.marks.isNotEmpty() -> "(${cell.marks.joinToString(", ")}) ${cell.text}"
            else -> cell.text
        }
        return (listOf("l" to head) + cell.detail.map { "d" to it } + cell.discard.map { "x" to "✕ $it" } +
            if (cell.name.isEmpty()) emptyList() else listOf("n" to "[${cell.name}]")).filter { it.second.isNotEmpty() }
    }

    // banners list without table
    fun notesWithBanners(rendered: RecipeRendered) = if (rendered.grid.rows > 0) rendered.notes else rendered.banners + rendered.notes

    private fun byRow(grid: RecipeGrid): List<List<RecipeCell>> {
        val rows = grid.cells.groupBy { it.row }
        return List(grid.rows) { row -> rows[row].orEmpty().sortedBy { it.col } }
    }

    private fun escaped(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    fun html(rendered: RecipeRendered): String = buildString {
        val span = maxOf(rendered.grid.cols, 1)
        fun block(name: String, lines: List<String>) {
            if (lines.isNotEmpty()) append("<tr class=\"$name\"><td colspan=\"$span\">${lines.joinToString("<br>", transform = ::escaped)}</td></tr>")
        }
        append("<table border=\"1\" cellspacing=\"0\" cellpadding=\"6\">")
        if (rendered.title.isNotEmpty()) append("<caption>${escaped(rendered.title)}</caption>")
        block("shopping", listed(rendered.ingredients))
        block("notes", numbered(notesWithBanners(rendered)))
        for (cells in byRow(rendered.grid)) {
            append("<tr>")
            for (cell in cells) {
                append("<td")
                if (cell.rows > 1) append(" rowspan=\"${cell.rows}\"")
                if (cell.cols > 1) append(" colspan=\"${cell.cols}\"")
                when (cell.kind) {
                    RecipeCell.Kind.Step -> append(" class=\"op\" align=\"center\" bgcolor=\"#f3f3f3\"")
                    RecipeCell.Kind.Reference -> append(" class=\"ref\" bgcolor=\"#eaeaea\"")
                    RecipeCell.Kind.Banner -> append(" class=\"banner\" align=\"center\" bgcolor=\"#f8f8f8\"")
                    RecipeCell.Kind.Ingredient, RecipeCell.Kind.Pad -> {}
                }
                if (cell.vertical) append(" style=\"writing-mode: vertical-rl\"")
                append(parts(cell).joinToString("<br>", ">", "</td>") { (name, text) -> "<span class=\"$name\">${escaped(text)}</span>" })
            }
            append("</tr>")
        }
        append("</table>")
    }

    fun text(rendered: RecipeRendered): String {
        val notes = notesWithBanners(rendered)
        val out = mutableListOf<String>()
        if (rendered.title.isNotEmpty()) out += listOf(rendered.title, "")
        out += listed(rendered.ingredients)
        if (rendered.ingredients.isNotEmpty()) out += ""
        out += numbered(notes)
        if (notes.isNotEmpty()) out += ""
        for (cells in byRow(rendered.grid)) out += cells.joinToString("\t") { cell -> parts(cell).joinToString(" / ") { it.second } }
        return out.joinToString("\n")
    }

    // light palette for print
    private const val PRINT_CSS = """
@font-face {
    font-family: "Open Sans Condensed";
    src: url("file:///android_res/font/open_sans_condensed.ttf");
    font-weight: 400 700;
}
:root {
    --foreground: oklch(0.25 0.05 140);
    --card: oklch(0.98 0.015 90);
    --primary: oklch(0.45 0.12 145);
    --muted: oklch(0.93 0.02 90);
    --muted-foreground: oklch(0.5 0.04 140);
    --border: oklch(0.88 0.03 95);
}
@page { margin: 14mm; }
* { box-sizing: border-box; }
body {
    margin: 0;
    background: #fff;
    color: var(--foreground);
    font-family: "Open Sans Condensed", system-ui, sans-serif;
    font-size: 10pt;
    line-height: 1.45;
    print-color-adjust: exact;
    -webkit-print-color-adjust: exact;
}
table { width: 100%; border: 2px solid var(--border); border-collapse: collapse; }
caption { padding-bottom: 8pt; font-size: 15pt; font-weight: 700; text-align: left; }
td { padding: 6pt 8pt; border: 1px solid var(--border); background: var(--card); vertical-align: middle; }
tr.shopping td, tr.notes td { background: #fff; font-size: 9pt; }
tr.shopping td { border-bottom: 1px solid var(--border); }
tr.notes td { border-bottom: 2px solid var(--border); color: var(--muted-foreground); }
td.op { background: color-mix(in oklch, var(--muted) 40%, var(--card)); text-align: center; }
td.ref { background: color-mix(in oklch, var(--muted) 60%, var(--card)); }
td.banner { background: color-mix(in oklch, var(--muted) 25%, var(--card)); text-align: center; }
.l { font-weight: 500; }
.d { color: var(--muted-foreground); font-size: 8.5pt; }
.x { display: inline-block; padding: 0 2pt; border: 0.75pt dashed var(--muted-foreground); color: var(--muted-foreground); font-size: 8.5pt; }
.n { color: var(--primary); font-size: 8.5pt; }
tr { break-inside: avoid; }
"""

    fun printable(rendered: RecipeRendered) =
        "<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\"><title>${escaped(rendered.title.ifEmpty { "Recipe" })}</title>" +
            "<style>$PRINT_CSS</style></head><body>${html(rendered)}</body></html>"

    // `.` stops at \r
    private val syntaxMeta = Regex("^(\\s*)(title|serves|units)(\\s*:)([\\s\\S]*)$", RegexOption.IGNORE_CASE)

    private fun mark(text: String) = RecipeRun(text, RecipeRun.Kind.Mark)

    /** The first part in [kind], then each `| part` as detail, pipes as marks. */
    private fun fielded(text: String, kind: RecipeRun.Kind): List<RecipeRun> {
        val parts = text.split("|")
        return listOf(RecipeRun(parts[0], kind)) + parts.drop(1).flatMap { listOf(mark("|"), RecipeRun(it, RecipeRun.Kind.Detail)) }
    }

    private fun ingredientRuns(text: String): List<RecipeRun> {
        val own = fielded(text.substringBefore(PREP), RecipeRun.Kind.Ingredient)
        val head = own[0].text
        val named = if (":" !in head) own else listOf(
            RecipeRun(head.substringBefore(":"), RecipeRun.Kind.Ingredient), mark(":"),
            RecipeRun(head.substringAfter(":"), RecipeRun.Kind.Quantity),
        ) + own.drop(1)
        return if (PREP !in text) named else named + mark(PREP) + fielded(text.substringAfter(PREP), RecipeRun.Kind.Step)
    }

    /** Null for a step, which ends the metadata. */
    private fun attachedRuns(raw: String, started: Boolean): List<RecipeRun>? {
        val body = raw.trim()
        if (body.isEmpty()) return listOf(RecipeRun(raw, null))
        val first = raw.indexOfFirst { !it.isWhitespace() }
        val lead = RecipeRun(raw.substring(0, first), null)
        val rest = raw.substring(first + 1)
        val sigil = listOf(lead, mark(raw[first].toString()))
        val m = if (!started && meta.containsMatchIn(body)) syntaxMeta.find(raw) else null
        return when {
            body.startsWith(">") -> listOf(lead, RecipeRun(raw.substring(first), RecipeRun.Kind.Note))
            m != null -> listOf(
                RecipeRun(m.groupValues[1], null), RecipeRun(m.groupValues[2] + m.groupValues[3], RecipeRun.Kind.Meta),
                RecipeRun(m.groupValues[4], RecipeRun.Kind.Value),
            )
            body.startsWith("-") -> sigil + ingredientRuns(rest)
            body.startsWith("@") -> sigil + fielded(rest, RecipeRun.Kind.Name)
            discardLine.containsMatchIn(body) -> sigil + RecipeRun(rest, RecipeRun.Kind.Discard)
            body.startsWith("=") -> sigil + RecipeRun(rest, RecipeRun.Kind.Name)
            else -> null
        }
    }

    /**
     * ClaraScript coloured by role, one run list a line, as [parse] reads it: metadata only before the first step.
     * The runs of a line join to the line.
     */
    fun syntaxLines(text: String): List<List<RecipeRun>> {
        var started = false
        return text.split("\n").map { raw ->
            val runs = attachedRuns(raw, started) ?: run {
                started = true
                val first = raw.indexOfFirst { !it.isWhitespace() }
                listOf(RecipeRun(raw.substring(0, first), null)) + fielded(raw.substring(first), RecipeRun.Kind.Step)
            }
            runs.filter { it.text.isNotEmpty() }
        }
    }
}
