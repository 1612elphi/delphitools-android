package com.delphi.delphitools.tools.calculators

import com.delphi.delphitools.canon.math.CanonMathExpression
import com.delphi.delphitools.canon.math.CanonMathItem
import com.delphi.delphitools.canon.math.CanonMathKey
import com.delphi.delphitools.canon.math.CanonMathPlace
import com.delphi.delphitools.canon.math.CanonMathRow
import com.delphi.delphitools.canon.math.slot

/**
 * dt-ios ExpressionStructure: the notation the Canon model has no item for. Each one is stored as a function item whose
 * name starts with `#`, which nothing typed can produce, with one argument row per slot.
 */
internal sealed interface ExpressionStructure {
    enum class Accent { Bar, Hat, Dot, Ddot, Vec, Tilde;

        val id get() = name.lowercase()
    }

    enum class Bracket { Norm, Angle;

        val id get() = name.lowercase()
    }

    /** ∬, ∭ or ∮ over a region, with no differential: it is typed. */
    enum class MultiIntegral(val sign: String) { Double("∬"), Triple("∭"), Contour("∮") }

    /** On the item before it, as a power is. */
    data object Lowered : ExpressionStructure
    data class Matrix(val rows: Int, val columns: Int) : ExpressionStructure
    data class Accented(val accent: Accent) : ExpressionStructure
    data object Partial : ExpressionStructure

    /** Rows of a value and its condition. */
    data class Cases(val rows: Int) : ExpressionStructure
    data class Integral(val sign: MultiIntegral) : ExpressionStructure

    /** Words set upright. */
    data object Text : ExpressionStructure

    /** max, sup, ⋃ and the like with a condition set under them. */
    data class Over(val name: String) : ExpressionStructure
    data class Bracketed(val bracket: Bracket) : ExpressionStructure

    /** Rows of slots, and slots in each. */
    val shape: Pair<Int, Int>
        get() = when (this) {
            is Matrix -> rows to columns
            is Cases -> rows to 2
            is Integral -> 1 to 2
            else -> 1 to 1
        }

    val id: String
        get() = when (this) {
            Lowered -> "#sub"
            is Matrix -> "#matrix:$rows:$columns"
            is Accented -> "#accent:" + accent.id
            Partial -> "#partial"
            is Cases -> "#cases:$rows"
            is Integral -> "#integral:" + sign.sign
            Text -> "#text"
            is Over -> "#over:$name"
            is Bracketed -> "#bracket:" + bracket.id
        }

    val key: CanonMathKey.Function get() = CanonMathKey.Function(id, shape.first * shape.second)

    fun item(slots: List<CanonMathRow>) = CanonMathItem.Function(id, slots)

    /** The slots in the structure's own rows. */
    fun <T> table(slots: List<T>): List<List<T>> = slots.chunked(shape.second)

    /** The slot above or below [slot]. */
    fun slot(slot: Int, up: Boolean): Int? = when (this) {
        is Matrix, is Cases -> {
            val (rows, columns) = shape
            (slot + if (up) -columns else columns).takeIf { it in 0 until rows * columns }
        }
        is Integral -> if (up) (if (slot == 0) 1 else null) else (if (slot == 1) 0 else null)
        else -> null
    }

    companion object {
        val signs = mapOf("sum" to "Σ", "prod" to "Π", "bigcup" to "⋃", "bigcap" to "⋂")
        val words = mapOf(
            "max" to "max", "min" to "min", "sup" to "sup", "inf" to "inf",
            "limsup" to "lim sup", "liminf" to "lim inf", "argmax" to "arg max", "argmin" to "arg min",
        )

        fun of(id: String): ExpressionStructure? {
            if (!id.startsWith("#")) return null
            val parts = id.drop(1).split(":")
            val value = parts.getOrNull(1)
            return when (parts[0]) {
                "sub" -> Lowered
                "matrix" -> Matrix(value?.toIntOrNull() ?: return null, parts.getOrNull(2)?.toIntOrNull() ?: return null)
                "accent" -> Accent.entries.firstOrNull { it.id == value }?.let(::Accented)
                "partial" -> Partial
                "cases" -> value?.toIntOrNull()?.let(::Cases)
                "integral" -> MultiIntegral.entries.firstOrNull { it.sign == value }?.let(::Integral)
                "text" -> Text
                "over" -> value?.let(::Over)
                "bracket" -> Bracket.entries.firstOrNull { it.id == value }?.let(::Bracketed)
                else -> null
            }
        }

        fun of(item: CanonMathItem?) = (item as? CanonMathItem.Function)?.let { of(it.name) }
    }
}

/** The code points of a string, each as a string. */
internal fun String.scalars(): List<String> = codePoints().toArray().map { String(Character.toChars(it)) }

/** dt-ios ExpressionSigns. */
internal object ExpressionSigns {
    val relations = "=<>≤≥≠≈≡≢∼≃≅∝≪≫∣∥⊥≔∈∉∋⊂⊆⊄⊃⊇→←↔↦⇒⇐⇔⊢⊨".scalars().toSet()

    /** Binary operators beyond + − ×. */
    private val binary = "±∓·∘∗⊕⊗∪∩∖∧∨".scalars().toSet()
    val sums = "+−×".scalars().toSet() + binary

    /** What a fraction key stops at when it takes the operand before the caret. */
    val operators = sums + relations + ","

    private val upright = setOf("π", "∞", "∅")

    fun isLetter(text: String) = text.isNotEmpty() && Character.isLetter(text.codePointAt(0))

    fun isNumber(point: Int) = when (Character.getType(point).toByte()) {
        Character.DECIMAL_DIGIT_NUMBER, Character.LETTER_NUMBER, Character.OTHER_NUMBER -> true
        else -> false
    }

    /** Letters are italic. Constants, Greek capitals, letterlike symbols and the maths alphabets are upright, as TeX sets them. */
    fun isItalic(shown: String) = shown !in upright &&
        shown.codePoints().allMatch { Character.isLetter(it) && it !in 0x391..0x3A9 && it !in 0x2100..0x214F && it !in 0x1D400..0x1D7FF }
}

private fun symbol(item: CanonMathItem?) = (item as? CanonMathItem.Symbol)?.symbol

/**
 * [CanonMathExpression.apply] for an expression that holds structures: the keys that depend on the kind of structure
 * around the caret are answered here.
 */
internal fun CanonMathExpression.type(key: CanonMathKey) {
    when (key) {
        CanonMathKey.Divide -> divide()
        CanonMathKey.Close -> close()
        CanonMathKey.Up -> moveVertically(true)
        CanonMathKey.Down -> moveVertically(false)
        else -> apply(key)
    }
}

private fun CanonMathExpression.divide() {
    val (row, index) = caret
    var start = index
    while (start > 0 && symbol(row.items[start - 1]) !in ExpressionSigns.operators) start--
    val taken = row.items.subList(start, index)
    val top = CanonMathRow(taken.toMutableList())
    val bottom = CanonMathRow()
    taken.clear()
    row.items.add(start, CanonMathItem.Fraction(top, bottom))
    caret = CanonMathPlace(if (top.items.isEmpty()) top else bottom, 0)
}

private fun CanonMathExpression.close() {
    var current = caret.row
    while (true) {
        val found = parent(current) ?: return
        val item = found.row.items[found.index]
        val structure = ExpressionStructure.of(item)
        val closes = if (structure != null) {
            structure == ExpressionStructure.Partial || structure is ExpressionStructure.Accented ||
                structure == ExpressionStructure.Text || structure is ExpressionStructure.Bracketed
        } else {
            item is CanonMathItem.Group || item is CanonMathItem.Function || item is CanonMathItem.Fence ||
                item is CanonMathItem.LogBase || item is CanonMathItem.Derivative
        }
        if (closes) {
            caret = CanonMathPlace(found.row, found.index + 1)
            return
        }
        current = found.row
    }
}

/** To the slot above or below in the nearest structure that has one, out of a script, or into a script beside the caret. */
private fun CanonMathExpression.moveVertically(up: Boolean) {
    var current = caret.row
    while (true) {
        val found = parent(current) ?: break
        val item = found.row.items[found.index]
        val structure = ExpressionStructure.of(item)
        val target = if (structure != null) structure.slot(found.slot, up) else item.slot(found.slot, up)
        if (target != null) {
            val row = item.slots[target]
            caret = CanonMathPlace(row, row.items.size)
            return
        }
        if (script(item, !up) != null) {
            caret = CanonMathPlace(found.row, found.index + 1)
            return
        }
        current = found.row
    }
    val (row, index) = caret
    val before = script(row.items.getOrNull(index - 1), up)
    val after = script(row.items.getOrNull(index), up)
    if (before != null) caret = CanonMathPlace(before, before.items.size)
    else if (after != null) caret = CanonMathPlace(after, 0)
}

/** The row of a superscript ([up]) or a subscript. */
private fun script(item: CanonMathItem?, up: Boolean): CanonMathRow? = when {
    up -> (item as? CanonMathItem.Power)?.exponent
    ExpressionStructure.of(item) == ExpressionStructure.Lowered -> item!!.slots[0]
    else -> null
}

/** The expression in the web's text syntax: nerdamer's, with names for the structures nerdamer has none for. */
internal val CanonMathExpression.plainText: String get() = ExpressionText(variable).row(root)

private class ExpressionText(private val v: String) {
    private fun isNumeral(item: CanonMathItem) =
        symbol(item)?.codePoints()?.allMatch { it == '.'.code || ExpressionSigns.isNumber(it) } == true

    private fun isName(symbol: String) = symbol == "∞" || ExpressionSigns.isLetter(symbol)

    private fun endsOperand(item: CanonMathItem): Boolean {
        val symbol = symbol(item) ?: return true
        return isNumeral(item) || isName(symbol) || symbol == "!"
    }

    private fun startsOperand(item: CanonMathItem) = when (item) {
        is CanonMathItem.Symbol -> isNumeral(item) || isName(item.symbol)
        is CanonMathItem.Power -> false
        else -> ExpressionStructure.of(item) != ExpressionStructure.Lowered
    }

    fun row(row: CanonMathRow): String = buildString {
        row.items.forEachIndexed { index, item ->
            val previous = row.items.getOrNull(index - 1)
            if (previous != null && endsOperand(previous) && startsOperand(item) && !(isNumeral(previous) && isNumeral(item))) append("*")
            val piece = item(item)
            // exponent covers whole fraction
            if (item is CanonMathItem.Fraction && row.items.getOrNull(index + 1) is CanonMathItem.Power) append("($piece)") else append(piece)
        }
    }

    private fun item(item: CanonMathItem): String {
        ExpressionStructure.of(item)?.let { return structure(it, item.slots) }
        return when (item) {
            is CanonMathItem.Symbol -> when (item.symbol) {
                "×" -> "*"
                "−" -> "-"
                "π" -> "pi"
                "∞" -> "Infinity"
                else -> item.symbol
            }
            is CanonMathItem.Fraction -> "(${row(item.top)})/(${row(item.bottom)})"
            is CanonMathItem.Power -> {
                val only = item.exponent.items.singleOrNull()
                if (only != null && only.slots.isEmpty() && startsOperand(only)) "^" + row(item.exponent) else "^(${row(item.exponent)})"
            }
            is CanonMathItem.Root -> "sqrt(${row(item.radicand)})"
            is CanonMathItem.NthRoot -> "nthroot(${row(item.radicand)},${row(item.index)})"
            is CanonMathItem.Group -> "(${row(item.inner)})"
            is CanonMathItem.Fence -> item.kind.name.lowercase() + "(${row(item.inner)})"
            is CanonMathItem.Function -> item.name + "(" + item.arguments.joinToString(",", transform = ::row) + ")"
            is CanonMathItem.LogBase -> "log(${row(item.argument)},${row(item.base)})"
            is CanonMathItem.Series ->
                (if (item.product) "product(" else "sum(") + listOf(item.body, item.index, item.from, item.to).joinToString(",", transform = ::row) + ")"
            is CanonMathItem.Integral -> {
                val lower = item.lower
                val upper = item.upper
                if (lower == null || upper == null) "integrate(${row(item.body)},$v)" else "defint(${row(item.body)},${row(lower)},${row(upper)},$v)"
            }
            is CanonMathItem.Derivative -> "diff(${row(item.body)},$v)"
            is CanonMathItem.Limit -> "limit(${row(item.body)},$v,${row(item.to)})"
            is CanonMathItem.Binomial ->
                "(factorial(${row(item.n)})/(factorial(${row(item.r)})*factorial((${row(item.n)})-(${row(item.r)}))))"
            is CanonMathItem.Permutation -> "(factorial(${row(item.n)})/factorial((${row(item.n)})-(${row(item.r)})))"
        }
    }

    private fun structure(structure: ExpressionStructure, slots: List<CanonMathRow>): String {
        val texts = slots.map(::row)
        return when (structure) {
            ExpressionStructure.Lowered -> {
                val plain = texts[0].isNotEmpty() && texts[0].codePoints().allMatch { Character.isLetter(it) || ExpressionSigns.isNumber(it) }
                if (plain) "_" + texts[0] else "_(${texts[0]})"
            }
            is ExpressionStructure.Matrix -> structure.table(texts).joinToString(",", "matrix(", ")") { it.joinToString(",", "[", "]") }
            is ExpressionStructure.Accented -> "${structure.accent.id}(${texts[0]})"
            ExpressionStructure.Partial -> "pdiff(${texts[0]},$v)"
            is ExpressionStructure.Cases -> texts.joinToString(",", "cases(", ")")
            is ExpressionStructure.Integral -> {
                val name = when (structure.sign) {
                    ExpressionStructure.MultiIntegral.Double -> "iint"
                    ExpressionStructure.MultiIntegral.Triple -> "iiint"
                    ExpressionStructure.MultiIntegral.Contour -> "oint"
                }
                "$name(${texts[1]},${texts[0]})"
            }
            ExpressionStructure.Text -> "\"" + ExpressionWriter.words(slots[0]).replace("\"", "") + "\""
            is ExpressionStructure.Over -> "${structure.name}_(${texts[0]})"
            is ExpressionStructure.Bracketed -> "${structure.bracket.id}(${texts[0]})"
        }
    }
}
