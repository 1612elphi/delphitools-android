package com.delphi.delphitools.tools.calculators

import com.delphi.delphitools.canon.math.CanonMathExpression
import com.delphi.delphitools.canon.math.CanonMathFence
import com.delphi.delphitools.canon.math.CanonMathKey
import com.delphi.delphitools.tools.calculators.ExpressionStructure.Accent
import com.delphi.delphitools.tools.calculators.ExpressionStructure.Bracket
import com.delphi.delphitools.tools.calculators.ExpressionStructure.MultiIntegral
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** dt-ios ExpressionChecks.selfCheck; its layout check needs a device's fonts. */
class ExpressionBuilderTest {
    private val right = listOf(CanonMathKey.Right)
    private val down = listOf(CanonMathKey.Down)
    private val square = listOf(CanonMathKey.Square)
    private val power = listOf(CanonMathKey.Power)
    private val lowered = listOf(ExpressionStructure.Lowered.key)
    private val text = listOf(ExpressionStructure.Text.key)
    private val integral = listOf(CanonMathKey.Integral(false))
    private val mod = listOf(CanonMathKey.Function("mod", 2))

    private fun s(text: String) = text.scalars().map { CanonMathKey.Symbol(it) }
    private fun key(structure: ExpressionStructure) = listOf(structure.key)
    private fun accent(accent: Accent) = key(ExpressionStructure.Accented(accent))
    private fun over(name: String) = key(ExpressionStructure.Over(name))
    private fun bracket(bracket: Bracket) = key(ExpressionStructure.Bracketed(bracket))
    private fun multi(sign: MultiIntegral) = key(ExpressionStructure.Integral(sign))

    private fun typed(vararg keys: List<CanonMathKey>, variable: String = "x") =
        CanonMathExpression("", variable).also { e -> keys.forEach { run -> run.forEach(e::type) } }

    private fun check(
        vararg keys: List<CanonMathKey>,
        variable: String = "x",
        latex: String? = null,
        typst: String? = null,
        mathml: String? = null,
        plain: String? = null,
    ) {
        val expression = typed(*keys, variable = variable)
        for ((format, wanted) in listOf(ExpressionFormat.Latex to latex, ExpressionFormat.Typst to typst, ExpressionFormat.Text to plain)) {
            if (wanted != null) assertEquals(format.name, wanted, format.write(expression))
        }
        if (mathml != null) {
            val written = ExpressionFormat.Mathml.write(expression)
            assertTrue("$written lacks $mathml", mathml in written)
        }
    }

    @Test
    fun canonItems() {
        check(
            listOf(CanonMathKey.Fraction), s("12"), down, s("x"), right, power, s("2"), right, s("+"), listOf(CanonMathKey.Root), s("y"),
            latex = "\\left(\\frac{12}{x}\\right)^{2} + \\sqrt{y}", typst = "(frac(12, x))^(2) + sqrt(y)", mathml = "<mfrac><mrow><mn>12</mn>",
        )
        check(
            s("θ≤"), listOf(CanonMathKey.Function("asin")),
            latex = "\\theta \\le \\sin^{-1}\\left(\\square\\right)", typst = "theta <= sin^(-1)(square)", mathml = "<mo>≤</mo>",
        )
        check(
            listOf(CanonMathKey.Integral(true)), s("0"), right, s("1"), right, s("t+1"),
            variable = "t", latex = "\\int_{0}^{1} \\left(t + 1\\right)\\,dt",
        )
        for (format in ExpressionFormat.entries) assertEquals("", format.write(typed()))
    }

    @Test
    fun structures() {
        check(s("a"), lowered, s("n"), right, power, s("2"), latex = "a_{n}^{2}", typst = "a_(n)^(2)")
        check(
            key(ExpressionStructure.Matrix(2, 2)), s("1"), right, s("2"), down, s("4"),
            latex = "\\begin{pmatrix} 1 & 2 \\\\ \\square & 4 \\end{pmatrix}", typst = "mat(1, 2; square, 4)", plain = "matrix([1,2],[,4])",
        )
        check(accent(Accent.Vec), s("v"), latex = "\\vec{v}", typst = "arrow(v)", plain = "vec(v)")
        check(accent(Accent.Bar), s("ab"), latex = "\\overline{ab}", typst = "overline(a b)")
        check(
            key(ExpressionStructure.Cases(2)), s("1"), right, text, s("if"),
            latex = "\\begin{cases} 1 & \\text{if} \\\\ \\square & \\square \\end{cases}", typst = "cases(1 & \"if\", square & square)",
        )
        check(multi(MultiIntegral.Contour), right, s("f"), latex = "\\oint f", typst = "integral.cont f")
        check(over("max"), s("x∈S"), latex = "\\max_{x \\in S}", typst = "max_(x in S)")
        check(
            bracket(Bracket.Angle), s("u,v"),
            latex = "\\left\\langle u, v\\right\\rangle", typst = "lr(angle.l u\\, v angle.r)", plain = "angle(u,v)",
        )
        check(
            key(ExpressionStructure.Partial), s("f"),
            latex = "\\frac{\\partial}{\\partial x} f", typst = "(partial)/(partial x) f", plain = "pdiff(f,x)",
        )
        check(key(ExpressionStructure.Matrix(1, 1)), s("1"), mathml = "<mtable><mtr><mtd><mn>1</mn></mtd></mtr></mtable>")
    }

    @Test
    fun alphabets() {
        check(
            s("ϑΑΓℵ𝔸ℝ𝒜ℒ𝔤𝟙ℓ"),
            latex = "\\vartheta A\\Gamma\\aleph\\mathbb{A}\\mathbb{R}\\mathcal{A}\\mathcal{L}\\mathfrak{g}\\mathds{1}\\ell",
            typst = "theta.alt Alpha Gamma aleph bb(A) RR cal(A) cal(L) frak(g) bb(1) ell",
            mathml = "<mi mathvariant=\"normal\">Γ</mi>",
        )
        for (alphabet in ExpressionAlphabet.all) assertEquals(alphabet.name, alphabet.letters.size, alphabet.letters.toSet().size)
        assertEquals(listOf(26, 26, 31, 24, 27, 26, 26, 26, 10), ExpressionAlphabet.all.map { it.letters.size })
    }

    @Test
    fun scriptsCoverTheirBase() {
        check(s("x"), square, square, latex = "\\left(x^{2}\\right)^{2}", typst = "(x^(2))^(2)")
        check(s("x"), lowered, s("n"), right, lowered, s("m"), latex = "\\left(x_{n}\\right)_{m}")
        check(s("x"), square, s("′"), latex = "\\left(x^{2}\\right)'")
        check(s("30°"), square, latex = "\\left(30^{\\circ}\\right)^{2}")
    }

    @Test
    fun variablesAndSigns() {
        check(
            integral, s("θ"), variable = "θ",
            latex = "\\int \\theta\\,d\\theta", typst = "integral theta dif theta", mathml = "<mi mathvariant=\"normal\">d</mi><mi>θ</mi></math>",
        )
        check(listOf(CanonMathKey.Limit), s("0"), right, s("xy"), variable = "xy", typst = "lim_(x y -> 0) x y")
        check(integral, s("a±b"), latex = "\\int \\left(a \\pm b\\right)\\,dx")
        check(s("⋯∩ℸ"), typst = "dots.h.c inter daleth")
        check(over("bigcap"), typst = "inter.big")
        check(s("2"), mod, s("7"), right, s("3"), latex = "2\\left(7 \\bmod 3\\right)", typst = "2 (7 mod 3)")
        check(mod, s("7"), right, s("3"), latex = "7 \\bmod 3")
        check(listOf(CanonMathKey.Fence(CanonMathFence.Abs)), s("a,b"), typst = "abs(a\\, b)")
        check(s("f′"), listOf(CanonMathKey.Open), s("x"), typst = "f' (x)")
        check(text, s("a−b<θ"), latex = "\\text{a-b\\textless{}\$\\theta\$}", typst = "\"a-b<θ\"")
    }

    @Test
    fun plainText() {
        check(s("x"), lowered, s("1"), plain = "x_1")
        check(s("a"), lowered, s("n+1"), plain = "a_(n+1)")
        check(key(ExpressionStructure.Cases(2)), s("1"), right, s("x"), down, s("0"), plain = "cases(1,x,,0)")
        check(multi(MultiIntegral.Double), s("D"), right, s("f"), plain = "iint(f,D)")
        check(bracket(Bracket.Norm), s("v"), plain = "norm(v)")
        check(text, s("if"), plain = "\"if\"")
        check(over("max"), s("x"), plain = "max_(x)")
        // stops at a relation
        check(s("a≤b"), listOf(CanonMathKey.Divide), s("2"), latex = "a \\le \\frac{b}{2}")
    }

    @Test
    fun caretEntersAndLeavesSubscripts() {
        val sub = typed(s("x"), lowered, s("1"), listOf(CanonMathKey.Up))
        assertSame("up leaves a subscript", sub.root, sub.caret.row)
        sub.type(CanonMathKey.Down)
        assertNotSame("down enters the subscript beside the caret", sub.root, sub.caret.row)
    }

    @Test
    fun structuresReadBack() {
        val structures = listOf(
            ExpressionStructure.Lowered, ExpressionStructure.Matrix(3, 1), ExpressionStructure.Partial, ExpressionStructure.Cases(3),
            ExpressionStructure.Text, ExpressionStructure.Over("bigcup"), ExpressionStructure.Over("argmax"),
        ) + Bracket.entries.map(ExpressionStructure::Bracketed) + Accent.entries.map(ExpressionStructure::Accented) +
            MultiIntegral.entries.map(ExpressionStructure::Integral)
        for (structure in structures) assertEquals(structure, ExpressionStructure.of(structure.id))
    }

    @Test
    fun keyGridsAreCoveredOnce() {
        val modules = ExpressionKeys.pages.flatten() + ExpressionKeys.cases + ExpressionAlphabet.all.indices.map(ExpressionKeys::letters)
        for (module in modules) {
            val covered = module.cells.flatMap { cell ->
                (cell.x until cell.x + cell.w).flatMap { x -> (cell.y until cell.y + cell.h).map { y -> x to y } }
            }
            assertEquals("${module.id} overlaps", covered.size, covered.toSet().size)
            assertTrue("${module.id} leaves its grid", covered.all { (x, y) -> x < module.columns && y < module.rows })
            assertEquals("${module.id} has gaps", module.columns * module.rows, covered.size)
        }
    }
}
