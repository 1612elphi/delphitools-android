package com.delphi.delphitools.tools.turbonerd

import kotlin.math.abs
import kotlin.math.floor

enum class RecipeSystem { Metric, Imperial }

enum class RecipeDisplay(val system: RecipeSystem?) {
    Written(null), Metric(RecipeSystem.Metric), Imperial(RecipeSystem.Imperial)
}

/** dt-ios RecipeScale: quantities, parsed, scaled, converted and added. */
object RecipeScale {
    private enum class Kind { Volume, Mass, Length }

    /** [factor] is in ml, g or cm. */
    private class Measure(val kind: Kind, val system: RecipeSystem, val factor: Double, val label: String, val plural: String = label)

    data class Quantity(val amount: Double, val upper: Double? = null, val unit: String? = null, val rest: String)

    private val units = mapOf(
        "tsp" to Measure(Kind.Volume, RecipeSystem.Imperial, 5.0, "tsp"),
        "tbsp" to Measure(Kind.Volume, RecipeSystem.Imperial, 15.0, "Tbsp"),
        "cup" to Measure(Kind.Volume, RecipeSystem.Imperial, 240.0, "cup", "cups"),
        "floz" to Measure(Kind.Volume, RecipeSystem.Imperial, 30.0, "fl oz"),
        "pint" to Measure(Kind.Volume, RecipeSystem.Imperial, 473.0, "pint", "pints"),
        "quart" to Measure(Kind.Volume, RecipeSystem.Imperial, 946.0, "quart", "quarts"),
        "gallon" to Measure(Kind.Volume, RecipeSystem.Imperial, 3785.0, "gallon", "gallons"),
        "ml" to Measure(Kind.Volume, RecipeSystem.Metric, 1.0, "ml"),
        "dl" to Measure(Kind.Volume, RecipeSystem.Metric, 100.0, "dl"),
        "l" to Measure(Kind.Volume, RecipeSystem.Metric, 1000.0, "l"),
        "oz" to Measure(Kind.Mass, RecipeSystem.Imperial, 28.35, "oz"),
        "lb" to Measure(Kind.Mass, RecipeSystem.Imperial, 453.6, "lb"),
        "g" to Measure(Kind.Mass, RecipeSystem.Metric, 1.0, "g"),
        "kg" to Measure(Kind.Mass, RecipeSystem.Metric, 1000.0, "kg"),
        "in" to Measure(Kind.Length, RecipeSystem.Imperial, 2.54, "in"),
        "cm" to Measure(Kind.Length, RecipeSystem.Metric, 1.0, "cm"),
        "mm" to Measure(Kind.Length, RecipeSystem.Metric, 0.1, "mm"),
    )

    private val aliases = buildMap {
        fun add(key: String, vararg names: String) = names.forEach { put(it, key) }
        add("tsp", "teaspoon", "teaspoons", "tsp")
        add("tbsp", "tablespoon", "tablespoons", "tbsp", "tbs", "tb")
        add("cup", "cup", "cups")
        add("floz", "fl oz", "fl. oz", "fluid ounce", "fluid ounces")
        add("pint", "pint", "pints", "pt")
        add("quart", "quart", "quarts", "qt")
        add("gallon", "gallon", "gallons", "gal")
        add("ml", "ml", "millilitre", "millilitres", "milliliter", "milliliters")
        add("dl", "dl")
        add("l", "l", "litre", "litres", "liter", "liters")
        add("oz", "oz", "ounce", "ounces")
        add("lb", "lb", "lbs", "pound", "pounds")
        add("g", "g", "gram", "grams", "gramme", "grammes")
        add("kg", "kg", "kilo", "kilos", "kilogram", "kilograms")
        add("in", "in", "inch", "inches", "\"")
        add("cm", "cm", "centimetre", "centimetres", "centimeter", "centimeters")
        add("mm", "mm", "millimetre", "millimetres")
    }
    private val cased = mapOf("T" to "tbsp", "t" to "tsp", "gr" to "g")

    private const val VULGAR = "½⅓⅔¼¾⅛⅜⅝⅞⅕⅖⅗⅘⅙⅚"
    private val vulgar = VULGAR.toList().zip(
        listOf(1 / 2.0, 1 / 3.0, 2 / 3.0, 1 / 4.0, 3 / 4.0, 1 / 8.0, 3 / 8.0, 5 / 8.0, 7 / 8.0, 1 / 5.0, 2 / 5.0, 3 / 5.0, 4 / 5.0, 1 / 6.0, 5 / 6.0),
    ).toMap()
    private const val NUMBER =
        "(?:[0-9]+\\s+[$VULGAR]|[0-9]+\\s+[0-9]+/[0-9]+|[0-9]+/[0-9]+|[0-9]+(?:[.,][0-9]+)?[$VULGAR]?|[$VULGAR])"
    private const val UNIT = "(?:fl\\.? oz|fluid ounces?|[a-zA-Z]+\\.?|\")"
    private val quantity = Regex("^\\s*($NUMBER)(?:\\s*(?:-|–|to)\\s*($NUMBER))?\\s*($UNIT)?(?=\\s|$)(.*)$")
    private val thousands = Regex("^([0-9]{1,3})(,[0-9]{3})+$")
    private val spaced = Regex("^([0-9]+)\\s+(.)$")
    private val mixed = Regex("^([0-9]+)\\s+([0-9]+)/([0-9]+)$")
    private val fraction = Regex("^([0-9]+)/([0-9]+)$")
    private val glued = Regex("^([0-9]*)(?:[.,]([0-9]+))?(.)?$")

    private fun MatchResult.group(index: Int) = groups[index]?.value

    fun parseNumber(token: String): Double {
        val trimmed = token.trim()
        val t = if (thousands.matches(trimmed)) trimmed.replace(",", "") else trimmed
        spaced.find(t)?.let { m -> vulgar[m.groupValues[2][0]]?.let { return m.groupValues[1].toDouble() + it } }
        mixed.find(t)?.let { m -> return m.groupValues[1].toDouble() + m.groupValues[2].toDouble() / m.groupValues[3].toDouble() }
        fraction.find(t)?.let { m -> return m.groupValues[1].toDouble() / m.groupValues[2].toDouble() }
        glued.find(t)?.let { m -> m.group(3)?.let { vulgar[it[0]] }?.let { return (m.groupValues[1].toDoubleOrNull() ?: 0.0) + it } }
        return t.replaceFirst(',', '.').toDoubleOrNull() ?: Double.NaN
    }

    private fun unitKey(token: String?): String? {
        val bare = token?.removeSuffix(".") ?: return null
        return cased[bare] ?: aliases[bare.lowercase()]
    }

    fun parseQuantity(text: String): Quantity? {
        val m = quantity.find(text) ?: return null
        val token = m.group(3)
        val unit = unitKey(token)
        val rest = m.group(4).orEmpty()
        return Quantity(
            parseNumber(m.groupValues[1]), m.group(2)?.let(::parseNumber), unit,
            (if (unit != null) rest else token.orEmpty() + rest).trim(),
        )
    }

    private val fractions = listOf(
        1 / 8.0 to "⅛", 1 / 4.0 to "¼", 1 / 3.0 to "⅓", 3 / 8.0 to "⅜", 1 / 2.0 to "½", 5 / 8.0 to "⅝", 2 / 3.0 to "⅔", 3 / 4.0 to "¾", 7 / 8.0 to "⅞",
    )

    private fun rounded(value: Double) = Math.round(value).toDouble()

    /** JavaScript's `String(number)` for the values recipes produce. */
    private fun number(value: Double) =
        if (value == rounded(value) && abs(value) < 1e15) value.toLong().toString() else value.toString()

    fun formatAmount(value: Double): String {
        if (!value.isFinite() || value <= 0) return "0"
        val whole = floor(value)
        val part = value - whole
        if (part < 0.02) return number(whole)
        fractions.firstOrNull { abs(part - it.first) < 0.02 }?.let { return if (whole > 0) number(whole) + it.second else it.second }
        val grain = if (value < 10) 100.0 else 10.0
        return number(rounded(value * grain) / grain)
    }

    private fun roundTo(value: Double, step: Double): Double {
        var grain = step
        var result = rounded(value / grain) * grain
        // never round to zero
        while (result == 0.0 && value > 0 && grain > 1e-6) {
            grain /= 2
            result = rounded(value / grain) * grain
        }
        return result
    }

    /** Customary unit and rounding for [base] ml, g or cm. */
    private fun present(base: Double, kind: Kind, system: RecipeSystem): Pair<Double, String> {
        val metric = system == RecipeSystem.Metric
        return when (kind) {
            Kind.Volume -> when {
                metric && base >= 1000 -> roundTo(base / 1000, 0.1) to "l"
                metric -> roundTo(base, if (base < 10) 0.25 else if (base < 100) 1.0 else 5.0) to "ml"
                base < 15 -> roundTo(base / 5, 0.125) to "tsp"
                base < 60 -> roundTo(base / 15, 0.5) to "tbsp"
                base < 946 -> roundTo(base / 240, 0.125) to "cup"
                base < 3785 -> roundTo(base / 946, 0.25) to "quart"
                else -> roundTo(base / 3785, 0.25) to "gallon"
            }
            Kind.Mass -> when {
                metric && base >= 1000 -> roundTo(base / 1000, 0.05) to "kg"
                metric -> roundTo(base, if (base < 100) 1.0 else 5.0) to "g"
                base < 454 -> roundTo(base / 28.35, 0.25) to "oz"
                else -> roundTo(base / 453.6, 0.125) to "lb"
            }
            Kind.Length -> if (metric) roundTo(base, 0.5) to "cm" else roundTo(base / 2.54, 0.25) to "in"
        }
    }

    private fun unitLabel(key: String, amount: Double) = units.getValue(key).let { if (amount > 1) it.plural else it.label }

    // counts snap to halves
    private fun countable(value: Double) = if (value >= 1) roundTo(value, 0.5) else value

    private fun scaleTerm(text: String, factor: Double, display: RecipeDisplay): String {
        val q = parseQuantity(text) ?: return text
        var amount = q.amount * factor
        var upper = q.upper?.let { it * factor }
        var unit = q.unit
        val def = unit?.let(units::getValue)
        val system = display.system
        if (def != null && system != null && def.system != system) {
            val low = amount * def.factor
            val high = upper
            // upper bound picks unit
            val (presented, picked) = present((high ?: amount) * def.factor, def.kind, system)
            unit = picked
            if (high != null) {
                upper = presented
                amount = low / units.getValue(picked).factor
            } else {
                amount = presented
            }
        } else if (def == null) {
            amount = countable(amount)
            upper = upper?.let(::countable)
        }
        val range = formatAmount(amount) + (upper?.let { "–" + formatAmount(it) } ?: "")
        val label = unit?.let { " " + unitLabel(it, upper ?: amount) } ?: ""
        return "$range$label ${q.rest}".trim()
    }

    fun scaleIngredient(text: String, factor: Double, display: RecipeDisplay) =
        text.split(" + ").joinToString(" + ") { scaleTerm(it, factor, display) }

    private class Bucket(val kind: Kind?, val unit: String?, val rest: String) {
        var base = 0.0
        var upper = 0.0
        var ranged = false
        var count = 0
    }

    /** Sums the quantities of one ingredient; terms that do not parse pass through. */
    fun addQuantities(terms: List<String>, factor: Double, display: RecipeDisplay): String {
        val buckets = LinkedHashMap<Pair<Kind?, String>, Bucket>()
        val loose = mutableListOf<String>()
        for (term in terms.flatMap { it.split(" + ") }) {
            val q = parseQuantity(term)
            if (q == null) {
                term.trim().takeIf(String::isNotEmpty)?.let(loose::add)
                continue
            }
            val def = q.unit?.let(units::getValue)
            val per = def?.factor ?: 1.0
            val bucket = buckets.getOrPut(def?.kind to q.rest) { Bucket(def?.kind, q.unit, q.rest) }
            bucket.base += q.amount * per
            bucket.upper += (q.upper ?: q.amount) * per
            bucket.ranged = bucket.ranged || q.upper != null
            bucket.count++
        }
        return (buckets.values.map { summed(it, factor, display) } + loose).joinToString(" + ")
    }

    private fun summed(bucket: Bucket, factor: Double, display: RecipeDisplay): String {
        fun span(low: Double, high: Double) = if (bucket.ranged) "${formatAmount(low)}–${formatAmount(high)}" else formatAmount(low)
        val kind = bucket.kind
        var unit = bucket.unit
        if (kind == null || unit == null) {
            return "${span(countable(bucket.base * factor), countable(bucket.upper * factor))} ${bucket.rest}".trim()
        }
        var high = bucket.upper / units.getValue(unit).factor * factor
        // single term keeps unit
        if (display != RecipeDisplay.Written || bucket.count > 1) {
            val presented = present(bucket.upper * factor, kind, display.system ?: units.getValue(unit).system)
            high = presented.first
            unit = presented.second
        }
        val low = if (bucket.ranged) bucket.base / units.getValue(unit).factor * factor else high
        return "${span(low, high)} ${unitLabel(unit, high)} ${bucket.rest}".trim()
    }

    private val temperature = Regex("([0-9]{2,3})\\s*°?\\s*([CF])\\b")
    private const val SIZE = "(?:[0-9]+\\s+[0-9]+/[0-9]+|[0-9]+/[0-9]+|[0-9]+(?:\\.[0-9]+)?[$VULGAR]?|[$VULGAR])"
    private val inches = Regex("($SIZE)(?:\\s*[x×]\\s*($SIZE))?[\\s-]*(?:inch(?:es)?|in\\.|\")(?=\\s|$|[,.;)])")
    private val metricLength = Regex("($SIZE)(?:\\s*[x×]\\s*($SIZE))?\\s*(cm|mm)\\b")
    private val fahrenheit = Regex("°\\s*F")
    private val celsius = Regex("°\\s*C")

    /** Converts temperatures and pan sizes in prose. */
    fun convertProse(text: String, display: RecipeDisplay): String {
        if (display == RecipeDisplay.Written) return text
        val metric = display == RecipeDisplay.Metric
        // dual-scale text left alone
        val both = fahrenheit.containsMatchIn(text) && celsius.containsMatchIn(text)
        val out = if (both) text else temperature.replace(text) { m ->
            val degrees = m.groupValues[1].toDouble()
            when {
                m.groupValues[2] == "F" && metric -> number(roundTo((degrees - 32) * 5 / 9, 5.0)) + "°C"
                m.groupValues[2] == "C" && !metric -> number(roundTo(degrees * 9 / 5 + 32, 5.0)) + "°F"
                else -> m.value
            }
        }
        fun sized(m: MatchResult, unit: String, size: (Double) -> String) =
            size(parseNumber(m.groupValues[1])) + (m.group(2)?.let { "×" + size(parseNumber(it)) } ?: "") + " $unit"
        if (metric) {
            return inches.replace(out) { m ->
                sized(m, "cm") { (it * 2.54).let { cm -> if (cm < 2) formatAmount(roundTo(cm, 0.5)) else number(rounded(cm)) } }
            }
        }
        return metricLength.replace(out) { m ->
            val scale = if (m.groupValues[3] == "mm") 0.1 else 1.0
            sized(m, "in") { formatAmount(roundTo(it * scale / 2.54, 0.25)) }
        }
    }
}
