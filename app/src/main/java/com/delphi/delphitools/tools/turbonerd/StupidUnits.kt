package com.delphi.delphitools.tools.turbonerd

import com.delphi.delphitools.tools.calculators.roundedAway
import org.json.JSONArray
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.log10

/** [factor] is the size in the category's base unit. */
data class StupidUnit(val key: String, val name: String, val factor: Double)

/** [units] run from smallest to largest. */
class StupidCategory(val key: String, val name: String, val symbol: String, val units: List<StupidUnit>) {
    val middle get() = units.size / 2

    /** The unit's size between the category's smallest (0) and largest (1), on a log scale. */
    fun share(unit: StupidUnit): Double {
        val low = log10(units.first().factor)
        val high = log10(units.last().factor)
        return if (high > low) (log10(unit.factor) - low) / (high - low) else 0.0
    }
}

/** dt-ios StupidUnits, from the web's `app/lib/stupid-units.ts`; `assets/stupid-units.json` is its table. */
object StupidUnits {
    fun parse(json: String): List<StupidCategory> {
        val categories = JSONArray(json)
        return List(categories.length()) { index ->
            val category = categories.getJSONObject(index)
            val units = category.getJSONArray("units")
            StupidCategory(
                category.getString("key"), category.getString("name"), category.getString("symbol"),
                List(units.length()) { units.getJSONObject(it).run { StupidUnit(getString("key"), getString("name"), getDouble("factor")) } },
            )
        }
    }

    fun convert(value: Double, from: StupidUnit, to: StupidUnit) = value * from.factor / to.factor

    /** Four significant digits, grouped; three and an exponent below 0.0001 and from 1e12. */
    fun format(value: Double): String {
        if (value == 0.0) return "0"
        if (!value.isFinite()) return "∞"
        val magnitude = abs(value)
        val text = if (magnitude < 1e-4 || magnitude >= 1e12) exponential(magnitude) else grouped(magnitude)
        return if (value < 0) "-$text" else text
    }

    private fun grouped(magnitude: Double): String {
        val plain = BigDecimal.valueOf(magnitude).round(MathContext(4, RoundingMode.HALF_UP)).stripTrailingZeros().toPlainString()
        val whole = plain.substringBefore('.').reversed().chunked(3).joinToString(",").reversed()
        return if ('.' in plain) whole + "." + plain.substringAfter('.') else whole
    }

    /** JavaScript's `toExponential(2)`, which rounds a tie up. */
    private fun exponential(magnitude: Double): String {
        val rounded = BigDecimal(magnitude).round(MathContext(3, RoundingMode.HALF_UP))
        val exponent = rounded.precision() - rounded.scale() - 1
        return rounded.movePointLeft(exponent).setScale(2).toPlainString() + "e" + (if (exponent < 0) "-" else "+") + abs(exponent)
    }

    private val leadingNumber = Regex("""\s*([+-]?(?:[0-9]+\.?[0-9]*|\.[0-9]+)(?:[eE][+-]?[0-9]+)?)""")

    /** JavaScript's `parseFloat` on a value with a decimal comma: the leading number, whatever follows it. */
    fun read(text: String): Double? {
        val typed = text.replace('−', '-').replaceFirst(',', '.')
        val match = leadingNumber.find(typed)?.takeIf { it.range.first == 0 } ?: return null
        return match.groupValues[1].toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    /** Whole steps, tenths below one, never under zero. */
    fun step(current: Double, direction: Int): String {
        val size = if (current != 0.0 && abs(current) < 1) 0.1 else 1.0
        val next = maxOf(0.0, ((current / size).roundedAway() + direction) * size)
        // digits stop at 1e15
        if (next >= 1e15) return next.toString()
        return BigDecimal(next).setScale(10, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
    }

    /** [value] in [to], as the value field holds it: rounded as it is shown, without grouping. */
    fun fieldText(value: Double, from: StupidUnit, to: StupidUnit) = format(convert(value, from, to)).replace(",", "")
}
