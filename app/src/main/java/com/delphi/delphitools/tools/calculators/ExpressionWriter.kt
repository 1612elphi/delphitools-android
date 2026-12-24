package com.delphi.delphitools.tools.calculators

import com.delphi.delphitools.canon.math.CanonMathExpression
import com.delphi.delphitools.canon.math.CanonMathItem
import com.delphi.delphitools.canon.math.CanonMathRow
import com.delphi.delphitools.canon.mathInverses
import com.delphi.delphitools.canon.mathShown
import com.delphi.delphitools.tools.calculators.ExpressionStructure.Accent
import com.delphi.delphitools.tools.calculators.ExpressionStructure.MultiIntegral

/** dt-ios ExpressionFormat. */
internal enum class ExpressionFormat(val title: String) {
    Latex("LaTeX"), Mathml("MathML"), Typst("Typst"), Text("Text");

    fun write(expression: CanonMathExpression): String = when (this) {
        Latex -> ExpressionWriter.write(expression, ExpressionLatex)
        Mathml -> ExpressionWriter.write(expression, ExpressionMathml)
            .let { if (it.isEmpty()) "" else """<math xmlns="http://www.w3.org/1998/Math/MathML" display="block">$it</math>""" }
        Typst -> ExpressionWriter.write(expression, ExpressionTypst)
        Text -> expression.plainText
    }
}

/** How one output language writes each piece; the pieces come already written. */
internal interface ExpressionNotation {
    val empty: String
    fun number(digits: String): String
    fun symbol(glyph: String): String
    fun join(pieces: List<String>): String
    fun group(inner: String): String
    fun fraction(top: String, bottom: String): String
    fun power(base: String, exponent: String): String
    fun lowered(base: String, sub: String): String
    fun root(radicand: String, index: String?): String

    /** [kind] is abs, floor, ceil, norm or angle. */
    fun fence(kind: String, inner: String): String
    fun call(name: String, inverse: Boolean, arguments: List<String>): String
    fun logBase(base: String, argument: String): String
    fun series(product: Boolean, index: String, from: String, to: String, body: String): String

    /** [bounds] are the lower and the upper. */
    fun integral(body: String, variable: String, bounds: Pair<String, String>?): String
    fun derivative(body: String, variable: String): String
    fun partial(body: String, variable: String): String
    fun limit(variable: String, to: String, body: String): String
    fun binomial(n: String, r: String): String
    fun permutation(n: String, r: String): String
    fun matrix(cells: List<List<String>>): String

    /** [wide] when the accent covers several items. */
    fun accent(accent: Accent, inner: String, wide: Boolean): String
    fun cases(rows: List<List<String>>): String

    /** An empty region is "". */
    fun multiIntegral(sign: MultiIntegral, region: String, body: String): String
    fun text(words: String): String
    fun over(name: String, below: String): String
}

internal object ExpressionWriter {
    private val sumSigns = setOf("+", "−", "±", "∓")

    // latex writes these raised
    private val raisedSigns = setOf("′", "″", "°")

    fun write(expression: CanonMathExpression, notation: ExpressionNotation): String {
        val variable = notation.join(expression.variable.scalars().map(notation::symbol))
        return Walk(notation, variable).row(expression.root, isSlot = false)
    }

    /** A text slot's characters. */
    fun words(row: CanonMathRow) = row.items.joinToString("") { (it as? CanonMathItem.Symbol)?.symbol ?: "" }

    private class Walk(private val notation: ExpressionNotation, private val variable: String) {
        fun row(row: CanonMathRow, isSlot: Boolean = true): String {
            if (row.items.isEmpty()) return if (isSlot) notation.empty else ""
            val pieces = mutableListOf<String>()
            val digits = StringBuilder()
            fun flush() {
                if (digits.isNotEmpty()) pieces += notation.number(digits.toString())
                digits.clear()
            }
            row.items.forEachIndexed { index, item ->
                // ascii only: 𝟙 is a letter
                if (item is CanonMathItem.Symbol && item.symbol.length == 1 && item.symbol in "0123456789.") {
                    digits.append(item.symbol)
                    return@forEachIndexed
                }
                flush()
                val previous = row.items.getOrNull(index - 1)
                if (isRaisedSign(item) && previous is CanonMathItem.Power) pieces.removeLastOrNull()?.let { pieces += notation.group(it) }
                val script = script(item)
                if (script == null) {
                    // mod written infix
                    val infix = item is CanonMathItem.Function && item.name == "mod" && row.items.size > 1
                    pieces += if (infix) notation.group(item(item)) else item(item)
                    return@forEachIndexed
                }
                val isPower = item is CanonMathItem.Power
                var base = pieces.removeLastOrNull() ?: notation.empty
                val raised = isPower && isRaisedSign(previous)
                if (raised) pieces.removeLastOrNull()?.let { base = notation.join(listOf(it, base)) }
                val sameScript = script(previous) != null && (previous is CanonMathItem.Power) == isPower
                // script covers whole base
                if (raised || previous is CanonMathItem.Fraction || sameScript) base = notation.group(base)
                pieces += if (isPower) notation.power(base, row(script)) else notation.lowered(base, row(script))
            }
            flush()
            return notation.join(pieces)
        }

        private fun isRaisedSign(item: CanonMathItem?) = item is CanonMathItem.Symbol && item.symbol in raisedSigns

        private fun script(item: CanonMathItem?): CanonMathRow? = when {
            item is CanonMathItem.Power -> item.exponent
            item != null && ExpressionStructure.of(item) == ExpressionStructure.Lowered -> item.slots[0]
            else -> null
        }

        /** A row in brackets when it has several terms. */
        private fun body(row: CanonMathRow): String {
            val hasTerms = row.items.drop(1).any { it is CanonMathItem.Symbol && it.symbol in sumSigns }
            return if (hasTerms) notation.group(row(row)) else row(row)
        }

        private fun item(item: CanonMathItem): String = when (item) {
            is CanonMathItem.Symbol -> notation.symbol(mathShown(item.symbol))
            is CanonMathItem.Fraction -> notation.fraction(row(item.top), row(item.bottom))
            is CanonMathItem.Power -> notation.power(notation.empty, row(item.exponent))
            is CanonMathItem.Root -> notation.root(row(item.radicand), null)
            is CanonMathItem.NthRoot -> notation.root(row(item.radicand), row(item.index).ifEmpty { null })
            is CanonMathItem.Group -> notation.group(row(item.inner))
            is CanonMathItem.Fence -> notation.fence(item.kind.name.lowercase(), row(item.inner))
            is CanonMathItem.Function -> {
                val structure = ExpressionStructure.of(item)
                val name = item.name
                val isInverse = name in mathInverses
                // nerdamer log is ln
                val printed = if (name == "log") "ln" else if (name == "log10") "log" else if (isInverse) name.drop(1) else name
                if (structure != null) structure(structure, item.arguments) else notation.call(printed, isInverse, item.arguments.map { row(it) })
            }
            is CanonMathItem.LogBase -> notation.logBase(row(item.base), row(item.argument))
            is CanonMathItem.Series -> notation.series(item.product, row(item.index), row(item.from), row(item.to), body(item.body))
            is CanonMathItem.Integral -> {
                val lower = item.lower
                val upper = item.upper
                notation.integral(body(item.body), variable, if (lower != null && upper != null) row(lower) to row(upper) else null)
            }
            is CanonMathItem.Derivative -> notation.derivative(body(item.body), variable)
            is CanonMathItem.Limit -> notation.limit(variable, row(item.to), body(item.body))
            is CanonMathItem.Binomial -> notation.binomial(row(item.n), row(item.r))
            is CanonMathItem.Permutation -> notation.permutation(row(item.n), row(item.r))
        }

        private fun structure(structure: ExpressionStructure, slots: List<CanonMathRow>): String = when (structure) {
            ExpressionStructure.Lowered -> notation.lowered(notation.empty, row(slots[0]))
            is ExpressionStructure.Matrix -> notation.matrix(structure.table(slots.map { row(it) }))
            is ExpressionStructure.Accented -> notation.accent(structure.accent, row(slots[0]), wide = slots[0].items.size > 1)
            ExpressionStructure.Partial -> notation.partial(body(slots[0]), variable)
            is ExpressionStructure.Cases -> notation.cases(structure.table(slots.map { row(it) }))
            is ExpressionStructure.Integral -> notation.multiIntegral(structure.sign, row(slots[0], isSlot = false), body(slots[1]))
            // keypad types minus sign
            ExpressionStructure.Text -> notation.text(words(slots[0]).replace("−", "-"))
            is ExpressionStructure.Over -> notation.over(structure.name, row(slots[0], isSlot = false))
            is ExpressionStructure.Bracketed -> notation.fence(structure.bracket.id, row(slots[0]))
        }
    }
}

/** dt-ios ExpressionAlphabet: the Letters page, and the maths alphabets behind it. */
internal class ExpressionAlphabet private constructor(val name: String, val letters: List<String>) {
    enum class Style(first: Int, holes: Map<Char, String>) {
        // letterlike block holes
        Bb(0x1D538, mapOf('C' to "ℂ", 'H' to "ℍ", 'N' to "ℕ", 'P' to "ℙ", 'Q' to "ℚ", 'R' to "ℝ", 'Z' to "ℤ")),
        Cal(0x1D49C, mapOf('B' to "ℬ", 'E' to "ℰ", 'F' to "ℱ", 'H' to "ℋ", 'I' to "ℐ", 'L' to "ℒ", 'M' to "ℳ", 'R' to "ℛ")),
        Frak(0x1D504, mapOf('C' to "ℭ", 'H' to "ℌ", 'I' to "ℑ", 'R' to "ℜ", 'Z' to "ℨ"));

        val id get() = name.lowercase()
        val capitals = ('A'..'Z').mapIndexed { index, letter -> holes[letter] ?: scalar(first + index) }
    }

    class Styled(val style: Style, val letter: String)

    companion object {
        private fun scalar(point: Int) = String(Character.toChars(point))

        private val frakturSmall = (0 until 26).map { scalar(0x1D51E + it) }

        /** The indicator function's one. */
        private const val BLACKBOARD_ONE = "𝟙"

        /** Each styled glyph's style and plain letter: 𝔸 is bb A. */
        val styled: Map<String, Styled> = buildMap {
            put(BLACKBOARD_ONE, Styled(Style.Bb, "1"))
            for (style in Style.entries) style.capitals.forEachIndexed { index, glyph -> put(glyph, Styled(style, ('A' + index).toString())) }
            frakturSmall.forEachIndexed { index, glyph -> put(glyph, Styled(Style.Frak, ('a' + index).toString())) }
        }

        val all = listOf(
            ExpressionAlphabet("abc", ('a'..'z').map(Char::toString)),
            ExpressionAlphabet("ABC", ('A'..'Z').map(Char::toString)),
            // 24 letters, then variants
            ExpressionAlphabet("αβγ", "αβγδεζηθικλμνξοπρστυφχψωϵϑϰϖϱςϕ".scalars()),
            ExpressionAlphabet("ΑΒΓ", "ΑΒΓΔΕΖΗΘΙΚΛΜΝΞΟΠΡΣΤΥΦΧΨΩ".scalars()),
            ExpressionAlphabet("𝔸𝔹ℂ", Style.Bb.capitals + BLACKBOARD_ONE),
            ExpressionAlphabet("𝒜ℬ𝒞", Style.Cal.capitals),
            ExpressionAlphabet("𝔄𝔅ℭ", Style.Frak.capitals),
            ExpressionAlphabet("𝔞𝔟𝔠", frakturSmall),
            // hebrew, then letterlike symbols
            ExpressionAlphabet("ℵℓℏ", "ℵℶℷℸℓℏ℘ıȷð".scalars()),
        )
    }
}

private val greek = mapOf(
    "α" to "alpha", "β" to "beta", "γ" to "gamma", "δ" to "delta", "ε" to "epsilon", "ζ" to "zeta", "η" to "eta", "θ" to "theta", "ι" to "iota",
    "κ" to "kappa", "λ" to "lambda", "μ" to "mu", "ν" to "nu", "ξ" to "xi", "ο" to "omicron", "π" to "pi", "ρ" to "rho", "σ" to "sigma", "τ" to "tau",
    "υ" to "upsilon", "φ" to "phi", "χ" to "chi", "ψ" to "psi", "ω" to "omega",
    "Α" to "Alpha", "Β" to "Beta", "Γ" to "Gamma", "Δ" to "Delta", "Ε" to "Epsilon", "Ζ" to "Zeta", "Η" to "Eta", "Θ" to "Theta", "Ι" to "Iota",
    "Κ" to "Kappa", "Λ" to "Lambda", "Μ" to "Mu", "Ν" to "Nu", "Ξ" to "Xi", "Ο" to "Omicron", "Π" to "Pi", "Ρ" to "Rho", "Σ" to "Sigma", "Τ" to "Tau",
    "Υ" to "Upsilon", "Φ" to "Phi", "Χ" to "Chi", "Ψ" to "Psi", "Ω" to "Omega",
)

private val spaces = Regex(" {2,}")

internal object ExpressionLatex : ExpressionNotation {
    private val spaced = "+−×=<>≤≥≠≈≡≢∼≃≅∝≪≫∣∥⊥≔∈∉∋⊂⊆⊄⊃⊇→←↔↦⇒⇐⇔⊢⊨±∓·∘∗⊕⊗∪∩∖∧∨".scalars().toSet()
    private val signs = mapOf(
        "×" to "\\times", "−" to "-", "·" to "\\cdot", "∞" to "\\infty", "≤" to "\\le", "≥" to "\\ge", "≠" to "\\ne", "≈" to "\\approx",
        "≡" to "\\equiv", "≢" to "\\not\\equiv", "∼" to "\\sim", "≃" to "\\simeq", "≅" to "\\cong", "∝" to "\\propto", "≪" to "\\ll",
        "≫" to "\\gg", "∣" to "\\mid", "∥" to "\\parallel", "⊥" to "\\perp", "≔" to ":=", "∈" to "\\in", "∉" to "\\notin", "∋" to "\\ni",
        "⊂" to "\\subset", "⊆" to "\\subseteq", "⊄" to "\\not\\subset", "⊃" to "\\supset", "⊇" to "\\supseteq", "∪" to "\\cup", "∩" to "\\cap",
        "∖" to "\\setminus", "∅" to "\\emptyset", "∀" to "\\forall", "∃" to "\\exists", "∄" to "\\nexists", "¬" to "\\neg", "∧" to "\\land",
        "∨" to "\\lor", "⇒" to "\\Rightarrow", "⇐" to "\\Leftarrow", "⇔" to "\\Leftrightarrow", "⊢" to "\\vdash", "⊨" to "\\models",
        "∴" to "\\therefore", "∵" to "\\because", "⊤" to "\\top", "→" to "\\to", "←" to "\\leftarrow", "↔" to "\\leftrightarrow",
        "↦" to "\\mapsto", "±" to "\\pm", "∓" to "\\mp", "∘" to "\\circ", "∗" to "\\ast", "⊕" to "\\oplus", "⊗" to "\\otimes",
        "∂" to "\\partial", "∇" to "\\nabla", "′" to "'", "″" to "''", "°" to "^{\\circ}",
        // needs the dsfont package
        "𝟙" to "\\mathds{1}",
        "…" to "\\ldots", "⋯" to "\\cdots", "ε" to "\\varepsilon", "φ" to "\\varphi", "ϵ" to "\\epsilon", "ϑ" to "\\vartheta",
        "ϰ" to "\\varkappa", "ϖ" to "\\varpi", "ϱ" to "\\varrho", "ς" to "\\varsigma", "ϕ" to "\\phi",
        // latin-shaped greek letters
        "ο" to "o", "Α" to "A", "Β" to "B", "Ε" to "E", "Ζ" to "Z", "Η" to "H", "Ι" to "I", "Κ" to "K", "Μ" to "M", "Ν" to "N", "Ο" to "O", "Ρ" to "P", "Τ" to "T", "Χ" to "X",
        "ℵ" to "\\aleph", "ℶ" to "\\beth", "ℷ" to "\\gimel", "ℸ" to "\\daleth", "ℓ" to "\\ell", "ℏ" to "\\hbar", "℘" to "\\wp",
        "ı" to "\\imath", "ȷ" to "\\jmath", "ð" to "\\eth",
    )

    // others use \operatorname
    val operators = setOf(
        "sin", "cos", "tan", "sec", "csc", "cot", "sinh", "cosh", "tanh", "coth", "ln", "log", "gcd", "min", "max", "exp", "arg", "det",
        "dim", "ker", "sup", "inf",
    )
    private val overs = mapOf(
        "max" to "\\max", "min" to "\\min", "sup" to "\\sup", "inf" to "\\inf", "limsup" to "\\limsup", "liminf" to "\\liminf",
        "argmax" to "\\operatorname*{arg\\,max}", "argmin" to "\\operatorname*{arg\\,min}", "sum" to "\\sum", "prod" to "\\prod",
        "bigcup" to "\\bigcup", "bigcap" to "\\bigcap",
    )

    // ot1 prints ¡ ¿
    private val textSigns = mapOf(
        "\\" to "\\textbackslash{}", "{" to "\\{", "}" to "\\}", "<" to "\\textless{}", ">" to "\\textgreater{}",
    )

    private fun name(name: String) = if (name in operators) "\\$name" else "\\operatorname{$name}"

    override val empty = "\\square"

    override fun number(digits: String) = digits

    override fun symbol(glyph: String): String {
        val styled = ExpressionAlphabet.styled[glyph]?.let { "\\math${it.style.id}{${it.letter}}" }
        val written = signs[glyph] ?: styled ?: greek[glyph]?.let { "\\$it" } ?: glyph
        return if (glyph in spaced) " $written " else written
    }

    override fun join(pieces: List<String>): String {
        val out = StringBuilder()
        for (piece in pieces) {
            // control words swallow spaces
            if (endsInControlWord(out) && piece.firstOrNull()?.let(::isLatin) == true) out.append(' ')
            out.append(if (piece == ",") ", " else piece)
        }
        return out.replace(spaces, " ").trim()
    }

    private fun isLatin(char: Char) = char in 'a'..'z' || char in 'A'..'Z'

    private fun endsInControlWord(text: CharSequence): Boolean {
        val start = text.indexOfLast { !isLatin(it) }
        return start in 0 until text.length - 1 && text[start] == '\\'
    }

    override fun group(inner: String) = "\\left($inner\\right)"
    override fun fraction(top: String, bottom: String) = "\\frac{$top}{$bottom}"
    override fun power(base: String, exponent: String) = "$base^{$exponent}"
    override fun lowered(base: String, sub: String) = "${base}_{$sub}"
    override fun root(radicand: String, index: String?) = "\\sqrt" + (index?.let { "[$it]" } ?: "") + "{$radicand}"

    override fun fence(kind: String, inner: String) = when (kind) {
        "floor" -> "\\left\\lfloor $inner\\right\\rfloor"
        "ceil" -> "\\left\\lceil $inner\\right\\rceil"
        "norm" -> "\\left\\| $inner\\right\\|"
        "angle" -> "\\left\\langle $inner\\right\\rangle"
        else -> "\\left|$inner\\right|"
    }

    override fun call(name: String, inverse: Boolean, arguments: List<String>): String {
        if (name == "mod" && arguments.size == 2) return "${arguments[0]} \\bmod ${arguments[1]}"
        return name(name) + (if (inverse) "^{-1}" else "") + group(arguments.joinToString(", "))
    }

    override fun logBase(base: String, argument: String) = "\\log_{$base}" + group(argument)

    override fun series(product: Boolean, index: String, from: String, to: String, body: String) =
        (if (product) "\\prod" else "\\sum") + "_{$index=$from}^{$to} $body"

    override fun integral(body: String, variable: String, bounds: Pair<String, String>?) =
        "\\int" + (bounds?.let { "_{${it.first}}^{${it.second}}" } ?: "") + " $body\\,d$variable"

    override fun derivative(body: String, variable: String) = "\\frac{d}{d$variable} $body"
    override fun partial(body: String, variable: String) = "\\frac{\\partial}{\\partial $variable} $body"
    override fun limit(variable: String, to: String, body: String) = "\\lim_{$variable \\to $to} $body"
    override fun binomial(n: String, r: String) = "\\binom{$n}{$r}"
    override fun permutation(n: String, r: String) = "{}_{$n}P_{$r}"

    private fun table(cells: List<List<String>>) = cells.joinToString(" \\\\ ") { it.joinToString(" & ") }

    override fun matrix(cells: List<List<String>>) = "\\begin{pmatrix} ${table(cells)} \\end{pmatrix}"

    override fun accent(accent: Accent, inner: String, wide: Boolean): String {
        val command = when {
            !wide -> accent.id
            accent == Accent.Bar -> "overline"
            accent == Accent.Hat -> "widehat"
            accent == Accent.Vec -> "overrightarrow"
            accent == Accent.Tilde -> "widetilde"
            else -> accent.id
        }
        return "\\$command{$inner}"
    }

    override fun cases(rows: List<List<String>>) = "\\begin{cases} ${table(rows)} \\end{cases}"

    override fun multiIntegral(sign: MultiIntegral, region: String, body: String): String {
        val command = when (sign) {
            MultiIntegral.Double -> "\\iint"
            MultiIntegral.Triple -> "\\iiint"
            MultiIntegral.Contour -> "\\oint"
        }
        return command + (if (region.isEmpty()) "" else "_{$region}") + " $body"
    }

    override fun text(words: String): String {
        // no text-mode maths glyphs
        val written = words.scalars().joinToString("") {
            textSigns[it] ?: if (it.codePointAt(0) > 0x7E) "$" + symbol(it).trim() + "$" else it
        }
        return "\\text{$written}"
    }

    override fun over(name: String, below: String) = (overs[name] ?: name(name)) + (if (below.isEmpty()) "" else "_{$below}")
}

internal object ExpressionTypst : ExpressionNotation {
    private val signs = mapOf(
        "×" to "times", "−" to "-",
        // bare comma splits arguments
        "," to "\\,",
        "·" to "dot.op", "∞" to "infinity", "≤" to "<=", "≥" to ">=", "≠" to "!=", "≈" to "approx", "≡" to "equiv", "≢" to "equiv.not", "∼" to "tilde.op",
        "≃" to "tilde.eq", "≅" to "tilde.equiv", "∝" to "prop", "≪" to "<<", "≫" to ">>", "∣" to "divides", "∥" to "parallel", "⊥" to "perp", "≔" to ":=",
        "∈" to "in", "∉" to "in.not", "∋" to "in.rev", "⊂" to "subset", "⊆" to "subset.eq", "⊄" to "subset.not", "⊃" to "supset", "⊇" to "supset.eq",
        "∪" to "union", "∩" to "inter", "∖" to "without", "∅" to "emptyset", "ℕ" to "NN", "ℤ" to "ZZ", "ℚ" to "QQ", "ℝ" to "RR", "ℂ" to "CC", "ℙ" to "PP",
        "∀" to "forall", "∃" to "exists", "∄" to "exists.not", "¬" to "not", "∧" to "and", "∨" to "or", "⇒" to "=>", "⇐" to "arrow.l.double", "⇔" to "<=>",
        "⊢" to "tack.r", "⊨" to "tack.r.double", "∴" to "therefore", "∵" to "because", "⊤" to "tack.b", "→" to "->", "←" to "<-", "↔" to "<->", "↦" to "|->",
        "±" to "plus.minus", "∓" to "minus.plus", "∘" to "compose", "∗" to "ast.op", "⊕" to "plus.circle", "⊗" to "times.circle", "∂" to "partial",
        "∇" to "nabla", "′" to "'", "″" to "''", "°" to "degree", "…" to "dots.h", "⋯" to "dots.h.c", "ε" to "epsilon", "φ" to "phi", "ϵ" to "epsilon.alt",
        "ϑ" to "theta.alt", "ϰ" to "kappa.alt", "ϖ" to "pi.alt", "ϱ" to "rho.alt", "ς" to "sigma.alt", "ϕ" to "phi.alt", "ℵ" to "aleph", "ℶ" to "beth",
        "ℷ" to "gimel", "ℸ" to "daleth", "ℓ" to "ell", "ı" to "dotless.i", "ȷ" to "dotless.j",
    )
    private val operators = ExpressionLatex.operators + setOf("lcm", "mod", "sech", "csch", "tr", "limsup", "liminf")
    private val overs = mapOf(
        "argmax" to "op(\"arg max\", limits: #true)", "argmin" to "op(\"arg min\", limits: #true)", "sum" to "sum", "prod" to "product",
        "bigcup" to "union.big", "bigcap" to "inter.big",
    )

    private fun name(name: String) = if (name in operators) name else "op(\"$name\")"

    override val empty = "square"

    override fun number(digits: String) = digits

    override fun symbol(glyph: String) =
        // NN before bb(N)
        signs[glyph] ?: ExpressionAlphabet.styled[glyph]?.let { "${it.style.id}(${it.letter})" } ?: greek[glyph] ?: glyph

    // spaces split letter names
    override fun join(pieces: List<String>) = pieces.joinToString(" ").replace(" \\,", "\\,").replace(" '", "'")
    override fun group(inner: String) = "($inner)"
    override fun fraction(top: String, bottom: String) = "frac($top, $bottom)"
    override fun power(base: String, exponent: String) = "$base^($exponent)"
    override fun lowered(base: String, sub: String) = "${base}_($sub)"
    override fun root(radicand: String, index: String?) = if (index != null) "root($index, $radicand)" else "sqrt($radicand)"
    override fun fence(kind: String, inner: String) = if (kind == "angle") "lr(angle.l $inner angle.r)" else "$kind($inner)"

    override fun call(name: String, inverse: Boolean, arguments: List<String>): String {
        if (name == "mod" && arguments.size == 2) return "${arguments[0]} mod ${arguments[1]}"
        return name(name) + (if (inverse) "^(-1)" else "") + group(arguments.joinToString(", "))
    }

    override fun logBase(base: String, argument: String) = "log_($base)($argument)"

    override fun series(product: Boolean, index: String, from: String, to: String, body: String) =
        "${if (product) "product" else "sum"}_($index = $from)^($to) $body"

    override fun integral(body: String, variable: String, bounds: Pair<String, String>?) =
        "integral" + (bounds?.let { "_(${it.first})^(${it.second})" } ?: "") + " $body dif $variable"

    override fun derivative(body: String, variable: String) = "(dif)/(dif $variable) $body"
    override fun partial(body: String, variable: String) = "(partial)/(partial $variable) $body"
    override fun limit(variable: String, to: String, body: String) = "lim_($variable -> $to) $body"
    override fun binomial(n: String, r: String) = "binom($n, $r)"
    override fun permutation(n: String, r: String) = "\"\"_($n) P_($r)"
    override fun matrix(cells: List<List<String>>) = cells.joinToString("; ", "mat(", ")") { it.joinToString(", ") }

    override fun accent(accent: Accent, inner: String, wide: Boolean): String {
        val name = when (accent) {
            Accent.Bar -> if (wide) "overline" else "macron"
            Accent.Hat -> "hat"
            Accent.Dot -> "dot"
            Accent.Ddot -> "dot.double"
            Accent.Vec -> "arrow"
            Accent.Tilde -> "tilde"
        }
        return "$name($inner)"
    }

    override fun cases(rows: List<List<String>>) = rows.joinToString(", ", "cases(", ")") { it.joinToString(" & ") }

    override fun multiIntegral(sign: MultiIntegral, region: String, body: String): String {
        val name = when (sign) {
            MultiIntegral.Double -> "integral.double"
            MultiIntegral.Triple -> "integral.triple"
            MultiIntegral.Contour -> "integral.cont"
        }
        return name + (if (region.isEmpty()) "" else "_($region)") + " $body"
    }

    override fun text(words: String) = "\"" + words.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
    override fun over(name: String, below: String) = (overs[name] ?: name(name)) + (if (below.isEmpty()) "" else "_($below)")
}

internal object ExpressionMathml : ExpressionNotation {
    private val overs = mapOf("sum" to "∑", "prod" to "∏", "bigcup" to "⋃", "bigcap" to "⋂")

    private fun escaped(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    private fun mrow(inner: String) = "<mrow>$inner</mrow>"
    private fun mi(text: String) = "<mi>${escaped(text)}</mi>"
    private fun mo(text: String) = "<mo>${escaped(text)}</mo>"
    private fun upright(text: String) = """<mi mathvariant="normal">${escaped(text)}</mi>"""
    private fun fenced(open: String, inner: String, close: String) = mrow(mo(open) + inner + mo(close))
    private fun applied(name: String) = "$name<mo>&#x2061;</mo>"

    private fun table(cells: List<List<String>>, attributes: String = "") =
        cells.joinToString("", "<mtable$attributes>", "</mtable>") { row -> row.joinToString("", "<mtr>", "</mtr>") { "<mtd>$it</mtd>" } }

    override val empty get() = mi("□")

    override fun number(digits: String) = "<mn>$digits</mn>"

    override fun symbol(glyph: String) = when {
        glyph.length == 1 && glyph[0] in 'Α'..'Ω' -> upright(glyph)
        ExpressionSigns.isLetter(glyph) || glyph == "∞" -> mi(glyph)
        else -> mo(glyph)
    }

    override fun join(pieces: List<String>) = pieces.joinToString("")
    override fun group(inner: String) = fenced("(", inner, ")")
    override fun fraction(top: String, bottom: String) = "<mfrac>${mrow(top)}${mrow(bottom)}</mfrac>"
    override fun power(base: String, exponent: String) = "<msup>${mrow(base)}${mrow(exponent)}</msup>"
    override fun lowered(base: String, sub: String) = "<msub>${mrow(base)}${mrow(sub)}</msub>"

    override fun root(radicand: String, index: String?) =
        if (index != null) "<mroot>${mrow(radicand)}${mrow(index)}</mroot>" else "<msqrt>$radicand</msqrt>"

    override fun fence(kind: String, inner: String) = when (kind) {
        "floor" -> fenced("⌊", inner, "⌋")
        "ceil" -> fenced("⌈", inner, "⌉")
        "norm" -> fenced("‖", inner, "‖")
        "angle" -> fenced("⟨", inner, "⟩")
        else -> fenced("|", inner, "|")
    }

    override fun call(name: String, inverse: Boolean, arguments: List<String>): String {
        if (name == "mod" && arguments.size == 2) return arguments[0] + mo("mod") + arguments[1]
        val written = if (inverse) "<msup>${mi(name)}${mrow(mo("−") + "<mn>1</mn>")}</msup>" else mi(name)
        return applied(written) + fenced("(", arguments.joinToString(mo(",")), ")")
    }

    override fun logBase(base: String, argument: String) = applied("<msub>${mi("log")}${mrow(base)}</msub>") + fenced("(", argument, ")")

    override fun series(product: Boolean, index: String, from: String, to: String, body: String) =
        "<munderover>${mo(if (product) "∏" else "∑")}${mrow(index + mo("=") + from)}${mrow(to)}</munderover>$body"

    override fun integral(body: String, variable: String, bounds: Pair<String, String>?): String {
        val sign = bounds?.let { "<msubsup>${mo("∫")}${mrow(it.first)}${mrow(it.second)}</msubsup>" } ?: mo("∫")
        return sign + body + """<mspace width="0.167em"/>""" + upright("d") + variable
    }

    override fun derivative(body: String, variable: String) = "<mfrac>${upright("d")}${mrow(upright("d") + variable)}</mfrac>$body"
    override fun partial(body: String, variable: String) = "<mfrac>${mo("∂")}${mrow(mo("∂") + variable)}</mfrac>$body"

    override fun limit(variable: String, to: String, body: String) =
        "<munder>${mo("lim")}${mrow(variable + mo("→") + to)}</munder>$body"

    override fun binomial(n: String, r: String) = fenced("(", """<mfrac linethickness="0">${mrow(n)}${mrow(r)}</mfrac>""", ")")

    override fun permutation(n: String, r: String) =
        "<mmultiscripts>${mi("P")}${mrow(r)}<none/><mprescripts/>${mrow(n)}<none/></mmultiscripts>"

    override fun matrix(cells: List<List<String>>) = fenced("(", table(cells), ")")

    override fun accent(accent: Accent, inner: String, wide: Boolean): String {
        val mark = when (accent) {
            Accent.Bar -> "¯"
            Accent.Hat -> "^"
            Accent.Dot -> "˙"
            Accent.Ddot -> "¨"
            Accent.Vec -> "→"
            Accent.Tilde -> "~"
        }
        return """<mover accent="true">""" + mrow(inner) + mo(mark) + "</mover>"
    }

    override fun cases(rows: List<List<String>>) = mrow(mo("{") + table(rows, """ columnalign="left left""""))

    override fun multiIntegral(sign: MultiIntegral, region: String, body: String) =
        (if (region.isEmpty()) mo(sign.sign) else "<msub>${mo(sign.sign)}${mrow(region)}</msub>") + body

    override fun text(words: String) = "<mtext>${escaped(words)}</mtext>"

    override fun over(name: String, below: String): String {
        val top = mo(overs[name] ?: name.replace(Regex("^(lim|arg)"), "$1 "))
        return if (below.isEmpty()) top else "<munder>$top${mrow(below)}</munder>"
    }
}
