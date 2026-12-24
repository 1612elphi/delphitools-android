package com.delphi.delphitools.tools.calculators

import androidx.compose.ui.geometry.Rect
import com.delphi.delphitools.canon.MathAtom
import com.delphi.delphitools.canon.MathBox
import com.delphi.delphitools.canon.MathMark
import com.delphi.delphitools.canon.MathSlots
import com.delphi.delphitools.canon.MathTypesetter
import com.delphi.delphitools.canon.math.CanonMathItem
import com.delphi.delphitools.canon.math.CanonMathRow
import com.delphi.delphitools.tools.calculators.ExpressionStructure.Accent
import com.delphi.delphitools.tools.calculators.ExpressionStructure.Bracket
import com.delphi.delphitools.tools.calculators.ExpressionStructure.MultiIntegral
import kotlin.math.max

/** dt-ios CanonMath.Typesetter.set: the Canon typesetter for rows that may hold an [ExpressionStructure] at any depth. */
internal class ExpressionTypesetter(size: Float) : MathTypesetter(size) {
    override fun isItalic(shown: String) = ExpressionSigns.isItalic(shown)

    override fun isScript(item: CanonMathItem) =
        item is CanonMathItem.Power || ExpressionStructure.of(item) == ExpressionStructure.Lowered

    override fun structure(item: CanonMathItem.Function, slots: MathSlots): MathBox? {
        val structure = ExpressionStructure.of(item) ?: return null
        val rows = item.arguments
        val level = slots.level
        val s = points(level)
        val small = script(level)
        fun slot(row: CanonMathRow, level: Int) = slots.slot(row, level, false)
        fun cells() = structure.table(rows).map { line -> line.map { slot(it, max(level, 1)) } }
        return when (structure) {
            ExpressionStructure.Lowered -> slot(rows[0], small).lowered(s * 0.22f)
            is ExpressionStructure.Matrix -> parens(table(cells(), level, 0.9f, leading = false), level)
            is ExpressionStructure.Accented -> accented(structure.accent, slot(rows[0], level), level)
            ExpressionStructure.Partial ->
                partialOperator(slots.variable(level + 1), level).append(parens(slot(rows[0], level), level), s * 0.1f)
            is ExpressionStructure.Cases -> {
                val content = table(cells(), level, 1.2f, leading = true)
                bracket("{", MathMark.Brace, content, level).append(content, s * 0.12f)
            }
            is ExpressionStructure.Integral ->
                multiIntegral(structure.sign, slot(rows[0], small), level).append(slots.bodied(rows[1]), s * 0.1f)
            ExpressionStructure.Text -> slots.slot(rows[0], level, true)
            is ExpressionStructure.Over -> {
                val sign = ExpressionStructure.signs[structure.name]?.let { text(it, level = level, scale = 1.4f) }
                val top = sign?.lowered((sign.ascent - sign.descent) / 2 - s * 0.26f)
                    ?: text(ExpressionStructure.words[structure.name] ?: structure.name, level = level)
                under(top, slot(rows[0], small), level)
            }
            is ExpressionStructure.Bracketed -> {
                val content = slot(rows[0], level)
                if (structure.bracket == Bracket.Norm) return bars(bars(content, level), level)
                bracket("⟨", MathMark.Angle(true), content, level).append(content, s * 0.06f).append(bracket("⟩", MathMark.Angle(false), content, level), s * 0.06f)
            }
        }
    }

    /** ∂ over ∂ and the variable. */
    fun partialOperator(variable: MathBox, level: Int): MathBox {
        val bottom = text("∂", level = level + 1).append(variable, points(level) * 0.03f)
        return fraction(text("∂", level = level + 1), bottom, level)
    }

    /** The [glyph] around content of about one line, [mark] drawn to the height of taller content. */
    private fun bracket(glyph: String, mark: MathMark, content: MathBox, level: Int): MathBox {
        val s = points(level)
        if (content.height <= s * 1.05f) return text(glyph, level = level)
        val top = -max(content.ascent, s * 0.72f) - s * 0.08f
        val bottom = max(content.descent, s * 0.2f) + s * 0.08f
        val frame = Rect(s * 0.04f, top, s * 0.34f, bottom)
        return MathBox(s * 0.38f, -top, bottom, mutableListOf(MathAtom(mark, frame, max(1f, s * 0.06f), ink)))
    }

    /** [below] centred under [top]. */
    private fun under(top: MathBox, below: MathBox, level: Int): MathBox {
        val width = max(top.width, below.width)
        val baseline = top.descent + points(level) * 0.14f + below.ascent
        val box = MathBox(width, top.ascent, baseline + below.descent)
        box.embed(top, (width - top.width) / 2)
        box.embed(below, (width - below.width) / 2, baseline)
        return box
    }

    fun multiIntegral(sign: MultiIntegral, region: MathBox?, level: Int): MathBox {
        val s = points(level)
        val glyph = text(sign.sign, level = level, scale = 1.55f)
        val box = glyph.lowered((glyph.ascent - glyph.descent) / 2 - s * 0.26f)
        if (region == null) return box
        val x = box.width - s * 0.14f
        val baseline = box.descent - region.descent
        box.embed(region, x, baseline)
        box.width = max(box.width, x + region.width) + s * 0.04f
        box.descent = max(box.descent, baseline + region.descent)
        return box
    }

    /** A mark over [content], centred; the bar spans it. */
    private fun accented(accent: Accent, content: MathBox, level: Int): MathBox {
        val s = points(level)
        val top = -max(content.ascent, s * 0.5f)
        if (accent == Accent.Bar) {
            val weight = max(1f, s * 0.05f)
            val y = top - s * 0.1f - weight
            content.atoms += MathAtom(MathMark.Rule, Rect(s * 0.04f, y, s * 0.04f + max(content.width - s * 0.08f, s * 0.3f), y + weight), ink = ink)
            content.ascent = -y
            return content
        }
        val glyph = when (accent) {
            Accent.Hat -> "ˆ"
            Accent.Dot -> "˙"
            Accent.Ddot -> "¨"
            Accent.Vec -> "→"
            else -> "˜"
        }
        val mark = text(glyph, level = level, scale = if (accent == Accent.Vec) 0.6f else 1f)
        // spacing accents sit high
        val y = if (accent == Accent.Vec) top - s * 0.02f else top + s * 0.5f
        content.embed(mark, (content.width - mark.width) / 2, y)
        content.ascent = max(content.ascent, -y + mark.ascent)
        return content
    }

    /** Cells in rows and columns, centred on the axis; [gap] is a share of the font size. */
    private fun table(cells: List<List<MathBox>>, level: Int, gap: Float, leading: Boolean): MathBox {
        val s = points(level)
        val columns = cells[0].size
        val widths = List(columns) { column -> cells.maxOf { it[column].width } }
        val ascents = cells.map { row -> max(s * 0.72f, row.maxOf { it.ascent }) }
        val descents = cells.map { row -> max(s * 0.2f, row.maxOf { it.descent }) }
        val rowGap = s * 0.3f
        val total = ascents.sum() + descents.sum() + rowGap * (cells.size - 1)
        val top = -s * 0.26f - total / 2
        val box = MathBox(widths.sum() + s * gap * (columns - 1), -top, total + top)
        var y = top
        cells.forEachIndexed { index, row ->
            var x = 0f
            row.forEachIndexed { column, cell ->
                box.embed(cell, x + if (leading) 0f else (widths[column] - cell.width) / 2, y + ascents[index])
                x += widths[column] + s * gap
            }
            y += ascents[index] + descents[index] + rowGap
        }
        return box
    }

    override fun gap(previous: CanonMathItem?, item: CanonMathItem, row: CanonMathRow, index: Int, s: Float, level: Int): Float {
        if (previous == null) return 0f
        fun symbol(item: CanonMathItem?) = (item as? CanonMathItem.Symbol)?.symbol ?: ""
        val own = symbol(item)
        val before = symbol(previous)
        val operatorGap = if (level >= 2) s * 0.12f else s * 0.22f
        val relations = ExpressionSigns.relations
        val sums = ExpressionSigns.sums
        if (before in relations || own in relations) return if (level >= 2) s * 0.14f else s * 0.28f
        if (own in sums) return operatorGap
        if (before in sums) {
            // sign after sign: unary
            val earlier = if (index >= 2) symbol(row.items[index - 2]) else "="
            return if (earlier in sums || earlier in relations || earlier == ",") s * 0.04f else operatorGap
        }
        if (isScript(item)) return s * 0.03f
        if (before == ",") return s * 0.2f
        // sin(x) x, (a+b)(a−b)
        if (before.isEmpty()) return s * 0.1f
        fun isDigits(text: String) = text.isNotEmpty() && text.codePoints().allMatch { it == '.'.code || ExpressionSigns.isNumber(it) }
        return if (isDigits(before) && isDigits(own)) 0f else s * 0.05f
    }
}
