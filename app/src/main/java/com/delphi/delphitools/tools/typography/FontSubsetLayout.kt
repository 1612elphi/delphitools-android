package com.delphi.delphitools.tools.typography

/** Shared reads of OpenType layout structures: coverage, class definitions, lookups. */
internal class LayoutReader(val t: FontBytes, private val check: () -> Unit = {}) {
    private val coverages = HashMap<Int, IntArray>()
    private val classDefs = HashMap<Int, Map<Int, Int>>()

    /** Glyphs in coverage index order. */
    fun coverage(at: Int): IntArray = coverages.getOrPut(at) {
        when (t.u16(at)) {
            1 -> IntArray(t.fits(t.u16(at + 2), 2, at + 4)) { t.u16(at + 4 + it * 2) }
            2 -> {
                val glyphs = ArrayList<Int>()
                for (i in 0 until t.fits(t.u16(at + 2), 6, at + 4)) {
                    if (glyphs.size == MAX_GLYPHS) break
                    val r = at + 4 + i * 6
                    for (g in t.u16(r)..t.u16(r + 2)) if (glyphs.size < MAX_GLYPHS) glyphs += g
                }
                glyphs.toIntArray()
            }
            else -> IntArray(0)
        }
    }

    /** Glyph to class, class 0 left out. */
    fun classDef(at: Int): Map<Int, Int> = classDefs.getOrPut(at) {
        val map = HashMap<Int, Int>()
        when (t.u16(at)) {
            1 -> {
                val start = t.u16(at + 2)
                for (i in 0 until t.fits(t.u16(at + 4), 2, at + 6)) {
                    val value = t.u16(at + 6 + i * 2)
                    if (value != 0) map[start + i] = value
                }
            }
            2 -> {
                var budget = MAX_GLYPHS
                for (i in 0 until t.fits(t.u16(at + 2), 6, at + 4)) {
                    val r = at + 4 + i * 6
                    val value = t.u16(r + 4)
                    for (g in t.u16(r)..t.u16(r + 2)) if (budget-- > 0 && value != 0) map[g] = value
                    if (budget <= 0) break
                }
            }
        }
        map
    }

    /** The offset of each record of a count and [size]-byte records at [at]. */
    fun records(at: Int, size: Int): List<Int> = List(t.fits(t.u16(at), size, at + 2)) { at + 2 + it * size }

    /** A count and 16-bit offsets at [at], each added to [base]. */
    fun offsets(at: Int, base: Int = at): List<Int> = records(at, 2).map { base + t.u16(it) }

    /** [count] 16-bit values from [at]. */
    fun values(at: Int, count: Int): IntArray = IntArray(t.fits(count, 2, at)) { t.u16(at + it * 2) }

    class Lookup(val type: Int, val flag: Int, val subtables: List<Int>, val wasExtension: Boolean, val markFilteringSet: Int?)

    fun lookupOffsets(): List<Int> = offsets(t.u16(8))

    /** A lookup with extension subtables unwrapped to the subtables they point at. */
    fun lookup(at: Int, gsub: Boolean): Lookup {
        val flag = t.u16(at + 2)
        val subtables = offsets(at + 4, base = at)
        val filtering = if (flag and 0x10 != 0) t.u16(at + 6 + subtables.size * 2) else null
        val type = t.u16(at)
        if (type != if (gsub) 7 else 9) return Lookup(type, flag, subtables, false, filtering)
        val inner = subtables.firstOrNull()?.let { t.u16(it + 2) } ?: type
        return Lookup(inner, flag, subtables.filter { t.u16(it) == 1 }.map { it + t.u32(it + 4) }, true, filtering)
    }

    class Substitution(val feature: Int, val table: Int)

    /** The alternate feature tables of FeatureVariations. */
    fun substitutions(): List<Substitution> {
        if (t.u16(0) != 1 || t.u16(2) < 1 || t.u32(10) == 0) return emptyList()
        val variations = t.u32(10)
        val found = ArrayList<Substitution>()
        for (i in 0 until t.fits(t.u32(variations + 4), 8, variations + 8)) {
            val substitution = t.u32(variations + 8 + i * 8 + 4)
            if (substitution == 0) continue
            val s = variations + substitution
            for (record in records(s + 4, 6)) {
                if (found.size == MAX_SUBSTITUTIONS) return found
                found += Substitution(t.u16(record), s + t.u32(record + 2))
            }
        }
        return found
    }

    /** The lookups the features reach: features named by a script's language systems, and their FeatureVariations alternates. */
    fun featureLookups(): List<Int> {
        val scripts = t.u16(4)
        val features = t.u16(6)
        val indices = HashSet<Int>()
        fun langSys(at: Int) {
            val required = t.u16(at + 2)
            if (required != 0xFFFF) indices += required
            for (i in records(at + 4, 2)) indices += t.u16(i)
        }
        for (record in records(scripts, 6)) {
            val script = scripts + t.u16(record + 4)
            if (t.u16(script) != 0) langSys(script + t.u16(script))
            for (language in records(script + 2, 6)) langSys(script + t.u16(language + 4))
        }
        val lookups = java.util.TreeSet<Int>()
        fun feature(at: Int) {
            check()
            for (i in records(at + 2, 2)) lookups += t.u16(i)
        }
        for (index in indices) if (index < t.u16(features)) feature(features + t.u16(features + 2 + index * 6 + 4))
        for (s in substitutions()) if (s.feature in indices) feature(s.table)
        return lookups.toList()
    }

    /** A chained rule's parts; glyphs, classes or coverage offsets by the rule's format. */
    class ChainRule(val back: IntArray, val input: IntArray, val ahead: IntArray, val recordCount: Int, val records: Int)

    /** A ChainedSequenceRule or ChainedClassSequenceRule; its input leaves out the first position. */
    fun chainRule(rule: Int): ChainRule {
        var p = rule
        fun part(less: Int): IntArray {
            val count = maxOf(0, t.u16(p) - less)
            return values(p + 2, count).also { p += 2 + count * 2 }
        }
        return ChainRule(part(0), part(1), part(0), t.u16(p), p + 2)
    }

    private companion object {
        // glyph ids are 16-bit
        const val MAX_GLYPHS = 0x10000
        const val MAX_SUBSTITUTIONS = 0x10000
    }
}

/**
 * dt-ios LayoutClosure: HarfBuzz's GSUB glyph closure, the glyphs substitutions can reach from the ones already kept.
 */
internal class LayoutClosure private constructor(table: FontBytes, private val glyphs: BooleanArray, private val check: () -> Unit) {
    private val r = LayoutReader(table, check)
    private val t = table
    private val lookups = r.lookupOffsets().map { r.lookup(it, gsub = true) }
    private var kept: Set<Int> = emptySet()
    private val output = HashSet<Int>()

    /** The active glyph sets of nested contexts; null stands for the whole glyph set. */
    private val active = ArrayList<Set<Int>?>()
    private var nesting = 64
    private var visits = 0
    private val classGlyphs = HashMap<Int, Map<Int, Set<Int>>>()

    companion object {
        fun close(table: FontBytes, glyphs: BooleanArray, check: () -> Unit = {}) {
            if (table.u16(0) != 1) return
            LayoutClosure(table, glyphs, check).run()
        }
    }

    private fun run() {
        val roots = r.featureLookups().filter { it < lookups.size }
        refreshKept()
        for (round in 0..12) {
            visits = 0
            val before = kept.size
            for (index in roots) {
                check()
                visitLookup(index)
                flush()
            }
            if (kept.size == before) return
        }
    }

    private fun refreshKept() {
        kept = glyphs.indices.filterTo(HashSet()) { glyphs[it] }
        classGlyphs.clear()
    }

    private fun flush() {
        var changed = false
        for (g in output) {
            if (g >= glyphs.size || glyphs[g]) continue
            glyphs[g] = true
            changed = true
        }
        output.clear()
        active.clear()
        if (changed) refreshKept()
    }

    private fun has(g: Int) = g in glyphs.indices && glyphs[g]

    private val parentSet get() = active.lastOrNull() ?: kept

    private fun previousParentHas(g: Int) = active.getOrNull(active.size - 2)?.contains(g) ?: has(g)

    private fun visitLookup(index: Int) {
        if (index >= lookups.size || visits >= 35000) return
        visits++
        if (visits % 64 == 0) check()
        val lookup = lookups[index]
        for (at in lookup.subtables) subtable(lookup.type, at)
    }

    private fun recurse(index: Int, covered: MutableSet<Int>, seq: Int, end: Int) {
        if (nesting <= 0 || index >= lookups.size) return
        nesting--
        if (lookups[index].type in replacesRun) covered += seq..maxOf(seq, end)
        visitLookup(index)
        nesting++
    }

    private val replacesRun = setOf(2, 4, 5, 6)

    private fun classOf(def: Int, g: Int) = r.classDef(def)[g] ?: 0

    /** Kept glyphs in class [k]. */
    private fun classGlyphs(def: Int, k: Int): Set<Int> =
        classGlyphs.getOrPut(def) { kept.groupBy { classOf(def, it) }.mapValues { it.value.toSet() } }[k].orEmpty()

    private fun meetsCoverage(at: Int) = r.coverage(at).any(::has)

    private fun subtable(type: Int, at: Int) {
        val format = t.u16(at)
        when (type) {
            1, 2, 3, 4 -> {
                val parent = parentSet
                val count = t.u16(at + 4)
                r.coverage(at + t.u16(at + 2)).forEachIndexed { i, g ->
                    if (g !in parent) return@forEachIndexed
                    if (type == 1 && format == 1) output += (g + t.u16(at + 4)) and 0xFFFF
                    if (i >= count) return@forEachIndexed
                    if (type == 1 && format == 2) output += t.u16(at + 6 + i * 2)
                    if (type == 1 || format != 1) return@forEachIndexed
                    val set = at + t.u16(at + 6 + i * 2)
                    if (type != 4) {
                        for (out in records(set)) output += out
                        return@forEachIndexed
                    }
                    for (ligature in r.offsets(set)) {
                        if (r.values(ligature + 4, t.u16(ligature + 2) - 1).all(::has)) output += t.u16(ligature)
                    }
                }
            }
            5 -> context(at, format)
            6 -> chainContext(at, format)
            8 -> if (format == 1) {
                val coverage = r.coverage(at + t.u16(at + 2))
                val aheadAt = at + 6 + t.u16(at + 4) * 2
                val around = r.offsets(at + 4, base = at) + r.offsets(aheadAt, base = at)
                if (!coverage.any(::has) || !around.all(::meetsCoverage)) return
                val subAt = aheadAt + 2 + t.u16(aheadAt) * 2
                val count = t.u16(subAt)
                val parent = parentSet
                coverage.forEachIndexed { i, g -> if (i < count && g in parent) output += t.u16(subAt + 2 + i * 2) }
            }
        }
    }

    private fun records(at: Int) = r.values(at + 2, t.u16(at))

    private enum class Context { Glyphs, Classes, Coverages }

    /** Runs [visit] with the coverage glyphs the active set has as the new active set: a rule's first position. */
    private fun withCoverage(coverage: Int, visit: () -> Unit) {
        val parent = parentSet
        active.add(r.coverage(coverage).filterTo(HashSet()) { it in parent })
        visit()
        active.removeAt(active.lastIndex)
    }

    /** Each rule of the rule sets at [at], with the coverage glyph its set belongs to. */
    private fun glyphRules(at: Int, visit: (rule: Int, glyph: Int) -> Unit) {
        val coverage = at + t.u16(at + 2)
        withCoverage(coverage) {
            val sets = r.values(at + 6, t.u16(at + 4))
            r.coverage(coverage).forEachIndexed { i, g ->
                if (i < sets.size && sets[i] != 0 && previousParentHas(g)) for (rule in r.offsets(at + sets[i])) visit(rule, g)
            }
        }
    }

    /** Each rule of the class rule sets counted at [countAt], with the class its set belongs to. */
    private fun classRules(at: Int, countAt: Int, def: Int, visit: (rule: Int, k: Int) -> Unit) {
        val coverage = at + t.u16(at + 2)
        if (!meetsCoverage(coverage)) return
        withCoverage(coverage) {
            val classes = parentSet.mapTo(HashSet()) { classOf(def, it) }
            records(countAt).forEachIndexed { k, offset ->
                if (offset != 0 && k in classes) for (rule in r.offsets(at + offset)) visit(rule, k)
            }
        }
    }

    private fun context(at: Int, format: Int) {
        when (format) {
            1 -> glyphRules(at) { rule, g ->
                val input = r.values(rule + 4, t.u16(rule) - 1)
                if (input.all(::has)) recurseRule(input, rule + 4 + input.size * 2, t.u16(rule + 2), g, Context.Glyphs)
            }
            2 -> {
                val def = at + t.u16(at + 4)
                classRules(at, at + 6, def) { rule, k ->
                    val input = r.values(rule + 4, t.u16(rule) - 1)
                    if (input.all { classGlyphs(def, it).isNotEmpty() }) recurseRule(input, rule + 4 + input.size * 2, t.u16(rule + 2), k, Context.Classes, def)
                }
            }
            3 -> {
                val coverages = r.values(at + 6, t.u16(at + 2)).map { at + it }
                if (coverages.isEmpty() || !coverages.all(::meetsCoverage)) return
                withCoverage(coverages.first()) {
                    recurseRule(coverages.drop(1).toIntArray(), at + 6 + coverages.size * 2, t.u16(at + 4), 0, Context.Coverages)
                }
            }
        }
    }

    private fun chainContext(at: Int, format: Int) {
        when (format) {
            1 -> glyphRules(at) { rule, g ->
                val parts = r.chainRule(rule)
                if (parts.back.all(::has) && parts.input.all(::has) && parts.ahead.all(::has)) {
                    recurseRule(parts.input, parts.records, parts.recordCount, g, Context.Glyphs)
                }
            }
            2 -> {
                val back = at + t.u16(at + 4)
                val def = at + t.u16(at + 6)
                val ahead = at + t.u16(at + 8)
                classRules(at, at + 10, def) { rule, k ->
                    val parts = r.chainRule(rule)
                    fun meets(def: Int, classes: IntArray) = classes.all { classGlyphs(def, it).isNotEmpty() }
                    if (meets(back, parts.back) && meets(def, parts.input) && meets(ahead, parts.ahead)) {
                        recurseRule(parts.input, parts.records, parts.recordCount, k, Context.Classes, def)
                    }
                }
            }
            3 -> {
                var p = at + 2
                fun part() = r.offsets(p, base = at).also { p += 2 + t.u16(p) * 2 }
                val back = part()
                val input = part()
                val ahead = part()
                if (input.isEmpty() || !(back + input + ahead).all(::meetsCoverage)) return
                withCoverage(input.first()) { recurseRule(input.drop(1).toIntArray(), p + 2, t.u16(p), 0, Context.Coverages) }
            }
        }
    }

    /**
     * HarfBuzz's context_closure_recurse_lookups: each nested lookup sees the glyphs that can stand at its position.
     * [first] is the glyph or class at the first position, [input] the glyphs, classes or coverages after it.
     */
    private fun recurseRule(input: IntArray, records: Int, recordCount: Int, first: Int, kind: Context, def: Int = 0) {
        val covered = HashSet<Int>()
        for (i in 0 until t.fits(recordCount, 4, records)) {
            val seq = t.u16(records + i * 4)
            if (seq > input.size) continue
            val here = when {
                !covered.add(seq) -> null
                seq > 0 -> when (kind) {
                    Context.Glyphs -> setOf(input[seq - 1])
                    Context.Classes -> classGlyphs(def, input[seq - 1])
                    Context.Coverages -> r.coverage(input[seq - 1]).filterTo(HashSet(), ::has)
                }
                kind == Context.Glyphs -> setOf(first)
                kind == Context.Classes -> parentSet.filterTo(HashSet()) { classOf(def, it) == first }
                else -> parentSet
            }
            active.add(here)
            recurse(t.u16(records + i * 4 + 2), covered, seq, input.size + if (kind == Context.Coverages) 2 else 1)
            active.removeAt(active.lastIndex)
        }
    }
}
