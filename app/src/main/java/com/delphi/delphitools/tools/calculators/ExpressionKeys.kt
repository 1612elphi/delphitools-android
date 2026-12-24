package com.delphi.delphitools.tools.calculators

import com.delphi.delphitools.canon.MathBox
import com.delphi.delphitools.canon.MathFamily
import com.delphi.delphitools.canon.MathSpan
import com.delphi.delphitools.canon.familyOf
import com.delphi.delphitools.canon.keyLabel
import com.delphi.delphitools.canon.keySpoken
import com.delphi.delphitools.canon.math.CanonMathFence
import com.delphi.delphitools.canon.math.CanonMathItem
import com.delphi.delphitools.canon.math.CanonMathKey
import com.delphi.delphitools.canon.math.CanonMathRow
import com.delphi.delphitools.tools.calculators.ExpressionStructure.Accent
import com.delphi.delphitools.tools.calculators.ExpressionStructure.Bracket
import com.delphi.delphitools.tools.calculators.ExpressionStructure.MultiIntegral

/** dt-ios ExpressionKeys: pages of titled modules, each a grid of keys. */
internal object ExpressionKeys {
    /** A null [key] is a blanking plate. */
    class Cell(
        val key: CanonMathKey?,
        override val x: Int,
        override val y: Int,
        override val w: Int = 1,
        override val h: Int = 1,
        val scale: Float = 1f,
    ) : MathSpan

    class Module(
        val id: String,
        val title: String,
        val columns: Int,
        val rows: Int,
        val cells: List<Cell>,
        /** Colours every key alike; null colours each by what it types. */
        val family: MathFamily? = null,
    )

    const val CALCULUS = "calculus"
    private const val LETTER_ROWS = 6
    private const val LATIN_ALPHABETS = 2

    private fun symbols(text: String): List<CanonMathKey?> = text.scalars().map { CanonMathKey.Symbol(it) }
    private fun names(vararg names: String, arity: Int = 1): List<CanonMathKey?> = names.map { CanonMathKey.Function(it, arity) }

    private fun cells(keys: List<CanonMathKey?>, columns: Int, from: Int = 0) =
        keys.mapIndexed { index, key -> Cell(key, index % columns, from + index / columns) }

    private fun module(id: String, title: String, rows: Int, keys: List<CanonMathKey?>, columns: Int = 6, family: MathFamily? = null) =
        Module(id, title, columns, rows, cells(keys, columns), family)

    private val numbers = Module(
        "numbers", "Numbers", 5, 5,
        cells(symbols("πei"), 5) + Cell(CanonMathKey.Symbol("∞"), 3, 0, w = 2) +
            cells(symbols("789") + CanonMathKey.Divide + symbols(",456×±123−∓"), 5, from = 1) +
            listOf(
                Cell(CanonMathKey.Symbol("0"), 0, 4, w = 2), Cell(CanonMathKey.Symbol("."), 2, 4),
                Cell(CanonMathKey.Symbol("+"), 3, 4), Cell(CanonMathKey.Symbol("="), 4, 4),
            ),
    )
    private val structure = Module(
        "structure", "Structure", 5, 3,
        listOf(
            Cell(CanonMathKey.Fraction, 0, 0, w = 2, h = 2, scale = 1.5f), Cell(CanonMathKey.Open, 2, 0, h = 2, scale = 1.3f),
            Cell(CanonMathKey.Fence(CanonMathFence.Abs), 3, 0), Cell(ExpressionStructure.Bracketed(Bracket.Norm).key, 4, 0),
            Cell(CanonMathKey.Fence(CanonMathFence.Floor), 3, 1), Cell(CanonMathKey.Fence(CanonMathFence.Ceil), 4, 1),
            Cell(ExpressionStructure.Lowered.key, 0, 2), Cell(ExpressionStructure.Bracketed(Bracket.Angle).key, 1, 2),
            Cell(CanonMathKey.Scientific, 2, 2), Cell(ExpressionStructure.Text.key, 3, 2, w = 2),
        ),
    )

    // powers above their inverses
    private val powers = module(
        "powers", "Powers", 2,
        listOf(
            CanonMathKey.Square, CanonMathKey.Cube, CanonMathKey.Power,
            CanonMathKey.Exponential("e"), CanonMathKey.Exponential("10"), CanonMathKey.Inverse,
            CanonMathKey.Root, CanonMathKey.CubeRoot, CanonMathKey.NthRoot,
            CanonMathKey.Function("log"), CanonMathKey.Function("log10"), CanonMathKey.LogBase,
        ),
    )

    // the kit prints asech plain
    private val trigonometry = module(
        "trigonometry", "Trigonometry", 4,
        names("sin", "cos", "tan", "sec", "csc", "cot", "asin", "acos", "atan", "asec", "acsc", "acot") +
            names("sinh", "cosh", "tanh", "sech", "csch", "coth", "asinh", "acosh", "atanh") + listOf(null, null, null),
    )
    private val functions = module(
        "functions", "Functions", 2,
        names("exp", "sgn", "arg", "Re", "Im", "erf", "det", "tr", "dim", "ker", "sup", "inf"),
    )
    private val calculus = Module(
        CALCULUS, "Calculus", 6, 3,
        listOf(
            CanonMathKey.Derivative, ExpressionStructure.Partial.key, CanonMathKey.Limit, CanonMathKey.Integral(false),
            CanonMathKey.Integral(true), ExpressionStructure.Integral(MultiIntegral.Contour).key,
        ).mapIndexed { index, key -> Cell(key, index, 0, h = 2, scale = 1.3f) } + listOf(
            Cell(CanonMathKey.Series(false), 0, 2), Cell(CanonMathKey.Series(true), 1, 2),
            Cell(ExpressionStructure.Integral(MultiIntegral.Double).key, 2, 2, w = 2),
            Cell(ExpressionStructure.Integral(MultiIntegral.Triple).key, 4, 2, w = 2),
        ),
    )
    private val overSets = module(
        "over", "Over a set", 2,
        listOf("sum", "prod", "bigcup", "bigcap", "max", "min", "sup", "inf", "limsup", "liminf", "argmax", "argmin")
            .map { ExpressionStructure.Over(it).key },
    )
    private val discrete = Module(
        "discrete", "Discrete", 6, 2,
        cells(
            listOf(CanonMathKey.Symbol("!"), CanonMathKey.Binomial, CanonMathKey.Permutation) + names("mod", "gcd", "lcm", arity = 2), 6,
        ) + listOf(
            Cell(CanonMathKey.Function("min", 2), 0, 1, w = 2), Cell(CanonMathKey.Function("max", 2), 2, 1, w = 2),
            Cell(CanonMathKey.Function("round"), 4, 1, w = 2),
        ),
    )
    private val relations = module("relations", "Relations", 3, symbols("≠<>≤≥≈≡≢∼≃≅∝≪≫∣∥⊥≔"), family = MathFamily.Operation)
    private val operators = module("operators", "Operators", 2, symbols("·∘∗⊕⊗∂∇′″°…⋯"), family = MathFamily.Operation)
    private val sets = module("sets", "Sets", 3, symbols("∈∉∋⊂⊆⊄⊃⊇∪∩∖∅ℕℤℚℝℂℙ"), family = MathFamily.Digit)
    private val logic = module("logic", "Logic", 3, symbols("∀∃∄¬∧∨⇒⇐⇔⊢⊨⊤→←↔↦∴∵"), family = MathFamily.Digit)
    private val accents = module("accents", "Accents", 1, Accent.entries.map { ExpressionStructure.Accented(it).key })

    val pages = listOf(
        listOf(numbers, structure),
        listOf(powers, trigonometry, functions),
        listOf(calculus, overSets, discrete),
        listOf(relations, operators, sets, logic),
        listOf(accents),
    )
    val cases = module("cases", "Cases", 1, listOf(ExpressionStructure.Cases(2).key, ExpressionStructure.Cases(3).key), columns = 2)

    /** An alphabet's letters, blanks after them; a Latin alphabet ends in a space key, for words in a text slot. */
    fun letters(index: Int): Module {
        val letters = ExpressionAlphabet.all[index].letters
        val end = letters.size
        val hasSpace = index < LATIN_ALPHABETS
        val blanks = if (hasSpace) (end / 6 + 1) * 6 until 6 * LETTER_ROWS else end until 6 * LETTER_ROWS
        val cells = cells(letters.map { CanonMathKey.Symbol(it) }, 6) + blanks.map { Cell(null, it % 6, it / 6) } +
            if (hasSpace) listOf(Cell(CanonMathKey.Symbol(" "), end % 6, end / 6, w = 6 - end % 6)) else emptyList()
        return Module("letters", ExpressionAlphabet.all[index].name, 6, LETTER_ROWS, cells, MathFamily.Letter)
    }

    fun family(key: CanonMathKey): MathFamily {
        val structure = (key as? CanonMathKey.Function)?.let { ExpressionStructure.of(it.name) }
        return when {
            structure == ExpressionStructure.Partial || structure is ExpressionStructure.Integral || structure is ExpressionStructure.Over ->
                MathFamily.Calculus
            structure != null -> MathFamily.Structure
            key is CanonMathKey.Symbol && key.symbol in ExpressionSigns.operators -> MathFamily.Operation
            else -> familyOf(key)
        }
    }

    fun label(key: CanonMathKey, variable: String, size: Float): MathBox {
        val setter = ExpressionTypesetter(size)
        fun row(vararg items: CanonMathItem) = setter.layout(CanonMathRow(items.toMutableList()), variable = variable)
        fun letters(text: String) = CanonMathRow(text.map { CanonMathItem.Symbol(it.toString()) }.toMutableList<CanonMathItem>())
        if (key is CanonMathKey.Symbol && key.symbol != "!") return row(CanonMathItem.Symbol(key.symbol))
        val structure = (key as? CanonMathKey.Function)?.let { ExpressionStructure.of(it.name) } ?: return keyLabel(key, variable, size)
        return when (structure) {
            ExpressionStructure.Lowered -> row(CanonMathItem.Symbol("x"), structure.item(listOf(letters("n"))))
            is ExpressionStructure.Accented, is ExpressionStructure.Bracketed -> row(structure.item(listOf(letters("x"))))
            ExpressionStructure.Partial -> setter.partialOperator(setter.text(variable, ExpressionSigns.isItalic(variable), 1), 0)
            is ExpressionStructure.Integral -> {
                val region = if (structure.sign == MultiIntegral.Contour) null else setter.text("D", italic = true, level = 2)
                setter.multiIntegral(structure.sign, region, 0)
            }
            ExpressionStructure.Text -> setter.text("text")
            is ExpressionStructure.Matrix, is ExpressionStructure.Cases, is ExpressionStructure.Over ->
                row(structure.item(List((key as CanonMathKey.Function).arity) { CanonMathRow() }))
        }
    }

    fun matrixTitle(rows: Int, columns: Int) = "Matrix $rows×$columns"

    /** What TalkBack reads for a key. */
    fun spoken(key: CanonMathKey, variable: String): String {
        if (key == CanonMathKey.Symbol(" ")) return "Space"
        return when (val structure = (key as? CanonMathKey.Function)?.let { ExpressionStructure.of(it.name) }) {
            null -> keySpoken(key, variable)
            ExpressionStructure.Lowered -> "Subscript"
            is ExpressionStructure.Matrix -> matrixTitle(structure.rows, structure.columns)
            ExpressionStructure.Partial -> "Partial derivative"
            is ExpressionStructure.Cases -> "Cases ${structure.rows}"
            ExpressionStructure.Text -> "Text"
            is ExpressionStructure.Over -> ExpressionStructure.words[structure.name] ?: structure.name
            is ExpressionStructure.Bracketed -> if (structure.bracket == Bracket.Norm) "Norm" else "Angle brackets"
            is ExpressionStructure.Integral -> "${structure.sign.name} integral"
            is ExpressionStructure.Accented -> when (structure.accent) {
                Accent.Ddot -> "Double dot"
                Accent.Vec -> "Vector"
                else -> structure.accent.name
            }
        }
    }
}
