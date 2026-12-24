package com.delphi.delphitools.tools.typography

/** VariationIndex tables in GPOS and GDEF, renumbered once the GDEF variation store has been cut to the rows they use. */
internal class VariationIndexes {
    private val pending = ArrayList<Pair<OtNode, Int>>()
    val used = HashSet<Int>()

    /** Old (outer << 16 | inner) to new; set once the store is built. */
    var map: Map<Int, Int>? = null
        set(value) {
            field = value
            for ((node, key) in pending) patch(node, key)
        }

    fun node(key: Int): OtNode {
        used += key
        val node = OtNode(byteArrayOf(0, 0, 0, 0, 0x80.toByte(), 0))
        pending += node to key
        patch(node, key)
        return node
    }

    private fun patch(node: OtNode, key: Int) {
        node.w.set32(0, (map ?: return)[key] ?: key)
    }
}

/**
 * dt-ios LayoutSubsetter: GSUB, GPOS and GDEF cut to the plan's glyphs. Each subtable keeps only the retained glyphs,
 * renumbered; lookups left with nothing and features left with no lookup are dropped, as HarfBuzz drops them; scripts and
 * language systems all stay.
 */
internal class LayoutSubsetter(
    private val t: FontBytes,
    private val plan: FontSubsetPlan,
    private val gsub: Boolean,
    private val variations: VariationIndexes? = null,
    private val check: () -> Unit = {},
) {
    private val r = LayoutReader(t, check)

    /** Old lookup index to new, -1 for a lookup with nothing left; null until the first pass has found out which. */
    private var lookupMap: IntArray? = null

    /** Old feature index to new, -1 for a dropped feature. */
    private val featureMap = ArrayList<Int>()

    /** GSUB or GPOS from a built root; lookups move into extension subtables when the plain layout overflows a 16-bit offset. */
    fun layoutTable(root: OtNode = layoutRoot(extensions = false)): ByteArray = try {
        OtPacker.pack(root)
    } catch (_: FontSubsetException.TooLarge) {
        OtPacker.pack(layoutRoot(extensions = true))
    }

    fun layoutRoot(extensions: Boolean): OtNode {
        if (t.u16(0) != 1) throw FontSubsetException.Unreadable()
        val minor = minOf(t.u16(2), 1)
        val lookups = r.lookupOffsets()
        val map = lookupMap ?: run {
            var next = 0
            lookups.map { at ->
                check()
                val lookup = r.lookup(at, gsub)
                if (lookup.subtables.any { subtable(lookup.type, it) != null }) next++ else -1
            }.toIntArray().also { lookupMap = it }
        }
        val features = featureList(t.u16(6))
        val root = OtNode()
        root.u16(1)
        root.u16(minor)
        root.offset16(scriptList(t.u16(4)))
        root.offset16(features)
        val list = OtNode()
        list.u16(map.count { it >= 0 })
        lookups.forEachIndexed { i, at -> if (map[i] >= 0) list.offset16(lookupNode(at, extensions)) }
        root.offset16(list)
        if (minor >= 1) root.offset32(optional(t.u32(10), ::featureVariations))
        return root
    }

    /** A lookup index after pruning, null for a dropped one. */
    private fun newLookup(old: Int): Int? {
        val map = lookupMap ?: return old
        return map.getOrNull(old)?.takeIf { it >= 0 }
    }

    private class LookupRecords(val count: Int, val bytes: ByteArray)

    /** SequenceLookupRecords with their lookup indices renumbered, records of dropped lookups left out. */
    private fun lookupRecords(at: Int, count: Int): LookupRecords {
        val out = FontWriter()
        for (i in 0 until t.fits(count, 4, at)) {
            val lookup = newLookup(t.u16(at + i * 4 + 2)) ?: continue
            out.u16(t.u16(at + i * 4))
            out.u16(lookup)
        }
        return LookupRecords(out.size / 4, out.toByteArray())
    }

    /** GDEF; [store] builds the variation store at the given offset after every other part, so it sees all the rows in use. */
    fun gdefRoot(store: (Int) -> OtNode): OtNode {
        if (t.u16(0) != 1) throw FontSubsetException.Unreadable()
        val minor = minOf(t.u16(2), 3)
        val root = OtNode()
        root.u16(1)
        root.u16(minor)
        root.offset16(optional(t.u16(4)) { classDefNode(it) })
        root.offset16(optional(t.u16(6), ::attachList))
        root.offset16(optional(t.u16(8), ::ligCaretList))
        root.offset16(optional(t.u16(10)) { classDefNode(it) })
        if (minor >= 2) root.offset16(optional(t.u16(12), ::markGlyphSets))
        if (minor >= 3) root.offset32(optional(t.u32(14), store))
        return root
    }

    private fun optional(offset: Int, make: (Int) -> OtNode?): OtNode? = if (offset == 0) null else make(offset)

    /** A retained coverage entry: its coverage index, old and new glyph id. */
    private class Kept(val index: Int, val old: Int, val glyph: Int)

    private fun kept(coverage: Int, count: Int = Int.MAX_VALUE): List<Kept> {
        val glyphs = r.coverage(coverage)
        val out = ArrayList<Kept>()
        for (i in 0 until minOf(glyphs.size, count)) plan.new(glyphs[i])?.let { out += Kept(i, glyphs[i], it) }
        return out
    }

    private fun List<Kept>.coverage() = coverageNode(map { it.glyph })

    private fun mapped(glyphs: IntArray): IntArray? {
        val out = IntArray(glyphs.size)
        for (i in glyphs.indices) out[i] = plan.new(glyphs[i]) ?: return null
        return out
    }

    /** The class definition for the retained glyphs; [remap] renumbers classes and leaves out the glyphs whose class it lacks. */
    private fun classDefNode(at: Int, remap: Map<Int, Int>? = null): OtNode {
        val pairs = ArrayList<Pair<Int, Int>>()
        for ((g, c) in r.classDef(at)) {
            val glyph = plan.new(g) ?: continue
            val value = if (remap == null) c else remap[c] ?: continue
            if (value != 0) pairs += glyph to value
        }
        return classDefNode(pairs.sortedBy { it.first })
    }

    private fun device(at: Int): OtNode {
        val format = t.u16(at + 4)
        if (format == 0x8000 && variations != null && t.u16(at) != 0xFFFF) return variations.node(t.u32(at))
        var size = 6
        if (format in 1..3) {
            val bits = maxOf(0, t.u16(at + 2) - t.u16(at) + 1) * (1 shl format)
            size += (bits + 15) / 16 * 2
        }
        return OtNode(t.slice(at, size))
    }

    private fun anchor(at: Int): OtNode {
        val format = t.u16(at)
        val node = OtNode(t.slice(at, if (format == 2) 8 else 6))
        if (format == 3) for (field in listOf(6, 8)) node.offset16(optional(t.u16(at + field)) { device(at + it) })
        return node
    }

    private fun anchorOrNull(base: Int, offset: Int) = optional(offset) { anchor(base + it) }

    private fun valueSize(format: Int) = Integer.bitCount(format and 0xFF) * 2

    /** A ValueRecord with its device tables, which count from [base]. */
    private fun copyValue(format: Int, at: Int, base: Int, into: OtNode) {
        var p = at
        for (bit in 0 until 8) {
            if (format and (1 shl bit) == 0) continue
            if (bit < 4) into.u16(t.u16(p)) else into.offset16(optional(t.u16(p)) { device(base + it) })
            p += 2
        }
    }

    /** A count, then tagged records whose offsets count from [base]. */
    private fun tagged(node: OtNode, at: Int, base: Int, make: (Int) -> OtNode) {
        val records = r.records(at, 6)
        node.u16(records.size)
        for (record in records) {
            node.append(t.slice(record, 4))
            node.offset16(make(base + t.u16(record + 4)))
        }
    }

    private fun scriptList(at: Int) = OtNode().also { tagged(it, at, at, ::script) }

    private fun script(at: Int): OtNode {
        val node = OtNode()
        node.offset16(optional(t.u16(at)) { langSys(at + it) })
        tagged(node, at + 2, at, ::langSys)
        return node
    }

    private fun langSys(at: Int): OtNode {
        val required = t.u16(at + 2)
        val indices = r.records(at + 4, 2).mapNotNull { newFeature(t.u16(it)) }
        val node = OtNode()
        node.u16(0)
        node.u16(newFeature(required) ?: 0xFFFF)
        node.u16(indices.size)
        for (i in indices) node.u16(i)
        return node
    }

    private fun newFeature(old: Int): Int? = featureMap.getOrNull(old)?.takeIf { it >= 0 }

    /** The lookups a feature table lists, renumbered. */
    private fun featureLookups(at: Int): List<Int> = r.records(at + 2, 2).mapNotNull { newLookup(t.u16(it)) }

    /** Kept: a feature with a lookup left, with parameters, or with a FeatureVariations alternate that has a lookup left. */
    private fun featureList(at: Int): OtNode {
        val varied = r.substitutions().filter {
            check()
            featureLookups(it.table).isNotEmpty()
        }.mapTo(HashSet()) { it.feature }
        val kept = ArrayList<Pair<ByteArray, OtNode>>()
        featureMap.clear()
        r.records(at, 6).forEachIndexed { i, record ->
            val feature = at + t.u16(record + 4)
            if (featureLookups(feature).isEmpty() && t.u16(feature) == 0 && i !in varied) {
                featureMap += -1
            } else {
                featureMap += kept.size
                kept += t.slice(record, 4) to feature(feature, t.tag(record))
            }
        }
        val node = OtNode()
        node.u16(kept.size)
        for ((tag, feature) in kept) {
            node.append(tag)
            node.offset16(feature)
        }
        return node
    }

    private fun feature(at: Int, tag: String): OtNode {
        val node = OtNode()
        node.offset16(optional(t.u16(at)) { featureParams(at + it, tag) })
        val lookups = featureLookups(at)
        node.u16(lookups.size)
        for (l in lookups) node.u16(l)
        return node
    }

    private fun featureParams(at: Int, tag: String): OtNode? = when {
        tag == "size" -> OtNode(t.slice(at, 10))
        tag.drop(2).toIntOrNull() == null -> null
        tag.startsWith("ss") -> OtNode(t.slice(at, 4))
        tag.startsWith("cv") -> OtNode(t.slice(at, 14 + t.u16(at + 12) * 3))
        else -> null
    }

    private fun featureVariations(at: Int): OtNode {
        val node = OtNode()
        val count = t.fits(t.u32(at + 4), 8, at + 8)
        node.u32(t.u32(at))
        node.u32(count)
        for (i in 0 until count) {
            val record = at + 8 + i * 8
            node.offset32(optional(t.u32(record)) { conditionSet(at + it) })
            node.offset32(optional(t.u32(record + 4)) { featureSubstitution(at + it) })
        }
        return node
    }

    private fun conditionSet(at: Int): OtNode {
        val node = OtNode()
        val records = r.records(at, 4)
        node.u16(records.size)
        for (record in records) {
            val condition = at + t.u32(record)
            if (t.u16(condition) != 1) throw FontSubsetException.Unsupported("FeatureVariations condition format ${t.u16(condition)}")
            node.offset32(OtNode(t.slice(condition, 8)))
        }
        return node
    }

    private fun featureSubstitution(at: Int): OtNode {
        val node = OtNode()
        val records = r.records(at + 4, 6).mapNotNull { record -> newFeature(t.u16(record))?.let { it to at + t.u32(record + 2) } }
        node.u32(t.u32(at))
        node.u16(records.size)
        for ((index, feature) in records) {
            node.u16(index)
            node.offset32(feature(feature, ""))
        }
        return node
    }

    private fun lookupNode(at: Int, extensions: Boolean): OtNode {
        check()
        val lookup = r.lookup(at, gsub)
        val subtables = lookup.subtables.mapNotNull { subtable(lookup.type, it) }
        val wrap = extensions || lookup.wasExtension
        val node = OtNode()
        node.u16(if (!wrap) lookup.type else if (gsub) 7 else 9)
        node.u16(lookup.flag)
        node.u16(subtables.size)
        for (sub in subtables) {
            if (!wrap) {
                node.offset16(sub)
                continue
            }
            val extension = OtNode()
            extension.u16(1)
            extension.u16(lookup.type)
            extension.offset32(sub)
            node.offset16(extension)
        }
        lookup.markFilteringSet?.let(node::u16)
        return node
    }

    private fun subtable(type: Int, at: Int): OtNode? {
        val format = t.u16(at)
        val first = format == 1
        return if (gsub) when (type) {
            1 -> singleSubst(at, format)
            2, 3 -> if (first) sequenceSubst(at, alternates = type == 3) else null
            4 -> if (first) ligatureSubst(at) else null
            5 -> context(at, format)
            6 -> chainContext(at, format)
            8 -> if (first) reverseChain(at) else null
            else -> null
        } else when (type) {
            1 -> singlePos(at, format)
            2 -> if (first) pairPos1(at) else if (format == 2) pairPos2(at) else null
            3 -> if (first) cursivePos(at) else null
            4, 6 -> if (first) markPos(at) else null
            5 -> if (first) markLigPos(at) else null
            7 -> context(at, format)
            8 -> chainContext(at, format)
            else -> null
        }
    }

    private fun singleSubst(at: Int, format: Int): OtNode? {
        val pairs = kept(at + t.u16(at + 2), if (format == 2) t.u16(at + 4) else Int.MAX_VALUE).mapNotNull {
            val out = when (format) {
                1 -> (it.old + t.u16(at + 4)) and 0xFFFF
                2 -> t.u16(at + 6 + it.index * 2)
                else -> return null
            }
            plan.new(out)?.let { new -> it.glyph to new }
        }
        if (pairs.isEmpty()) return null
        val delta = pairs[0].second - pairs[0].first
        val sameDelta = pairs.all { it.second - it.first == delta }
        val node = OtNode()
        node.u16(if (sameDelta) 1 else 2)
        node.offset16(coverageNode(pairs.map { it.first }))
        if (sameDelta) {
            node.u16(delta)
        } else {
            node.u16(pairs.size)
            for (p in pairs) node.u16(p.second)
        }
        return node
    }

    /** Format 1: a coverage and one set per covered glyph; glyphs without a set leave the coverage. */
    private fun sets(at: Int, make: (set: Int) -> OtNode?): OtNode? {
        val sets = kept(at + t.u16(at + 2), t.u16(at + 4)).mapNotNull { entry ->
            optional(t.u16(at + 6 + entry.index * 2)) { make(at + it) }?.let { entry.glyph to it }
        }
        if (sets.isEmpty()) return null
        val node = OtNode()
        node.u16(1)
        node.offset16(coverageNode(sets.map { it.first }))
        node.u16(sets.size)
        for ((_, set) in sets) node.offset16(set)
        return node
    }

    /** A count and 16-bit offsets, or null for none. */
    private fun offsetList(nodes: List<OtNode>): OtNode? {
        if (nodes.isEmpty()) return null
        val node = OtNode()
        node.u16(nodes.size)
        for (n in nodes) node.offset16(n)
        return node
    }

    private fun sequenceSubst(at: Int, alternates: Boolean): OtNode? = sets(at) { set ->
        val glyphs = r.values(set + 2, t.u16(set))
        val out = if (alternates) glyphs.toList().mapNotNull(plan::new).ifEmpty { return@sets null } else mapped(glyphs)?.toList() ?: return@sets null
        val node = OtNode()
        node.u16(out.size)
        for (o in out) node.u16(o)
        node
    }

    private fun ligatureSubst(at: Int): OtNode? = sets(at) { set ->
        offsetList(
            r.offsets(set).mapNotNull { ligature ->
                val components = t.u16(ligature + 2)
                val glyph = plan.new(t.u16(ligature)) ?: return@mapNotNull null
                val rest = mapped(r.values(ligature + 4, components - 1)) ?: return@mapNotNull null
                val node = OtNode()
                node.u16(glyph)
                node.u16(components)
                for (c in rest) node.u16(c)
                node
            },
        )
    }

    private fun reverseChain(at: Int): OtNode? {
        val aheadAt = at + 6 + t.u16(at + 4) * 2
        val subAt = aheadAt + 2 + t.u16(aheadAt) * 2
        val pairs = kept(at + t.u16(at + 2), t.u16(subAt)).mapNotNull { entry -> plan.new(t.u16(subAt + 2 + entry.index * 2))?.let { entry.glyph to it } }
        val around = listOf(at + 4, aheadAt).map { part -> r.offsets(part, base = at).map(::kept) }
        if (pairs.isEmpty() || around.flatten().any { it.isEmpty() }) return null
        val node = OtNode()
        node.u16(1)
        node.offset16(coverageNode(pairs.map { it.first }))
        for (part in around) {
            node.u16(part.size)
            for (entries in part) node.offset16(entries.coverage())
        }
        node.u16(pairs.size)
        for (p in pairs) node.u16(p.second)
        return node
    }

    /** Rule sets of a class-based context; classes no retained coverage glyph has get no rule set. */
    private fun classRuleSets(base: Int, countAt: Int, classes: Set<Int>, into: OtNode, rule: (Int) -> OtNode?) {
        val offsets = r.values(countAt + 2, t.u16(countAt))
        into.u16(offsets.size)
        offsets.forEachIndexed { k, offset -> into.offset16(if (k in classes) optional(offset) { offsetList(r.offsets(base + it).mapNotNull(rule)) } else null) }
    }

    /** A (Class)SequenceRule with [map] applied to its input (null drops the rule) and its lookup records renumbered. */
    private fun contextRule(rule: Int, map: (IntArray) -> IntArray?): OtNode? {
        val inputCount = t.u16(rule)
        if (inputCount == 0) return null
        val input = map(r.values(rule + 4, inputCount - 1)) ?: return null
        val records = lookupRecords(rule + 4 + (inputCount - 1) * 2, t.u16(rule + 2))
        val node = OtNode()
        node.u16(inputCount)
        node.u16(records.count)
        for (g in input) node.u16(g)
        node.append(records.bytes)
        return node
    }

    /** A Chained(Class)SequenceRule, likewise. */
    private fun chainRule(rule: Int, map: (IntArray) -> IntArray?): OtNode? {
        val parts = r.chainRule(rule)
        val back = map(parts.back) ?: return null
        val input = map(parts.input) ?: return null
        val ahead = map(parts.ahead) ?: return null
        val records = lookupRecords(parts.records, parts.recordCount)
        val node = OtNode()
        node.u16(back.size)
        for (g in back) node.u16(g)
        node.u16(input.size + 1)
        for (g in input) node.u16(g)
        node.u16(ahead.size)
        for (g in ahead) node.u16(g)
        node.u16(records.count)
        node.append(records.bytes)
        return node
    }

    private fun context(at: Int, format: Int): OtNode? {
        when (format) {
            1 -> return sets(at) { set -> offsetList(r.offsets(set).mapNotNull { contextRule(it, ::mapped) }) }
            2 -> {
                val def = at + t.u16(at + 4)
                val covered = kept(at + t.u16(at + 2)).ifEmpty { return null }
                val node = OtNode()
                node.u16(2)
                node.offset16(covered.coverage())
                node.offset16(classDefNode(def))
                classRuleSets(at, at + 6, covered.mapTo(HashSet()) { r.classDef(def)[it.old] ?: 0 }, node) { rule -> contextRule(rule) { it } }
                return node
            }
            3 -> {
                val coverages = r.values(at + 6, t.u16(at + 2)).map { kept(at + it) }
                if (coverages.isEmpty() || coverages.any { it.isEmpty() }) return null
                val records = lookupRecords(at + 6 + coverages.size * 2, t.u16(at + 4))
                val node = OtNode()
                node.u16(3)
                node.u16(coverages.size)
                node.u16(records.count)
                for (c in coverages) node.offset16(c.coverage())
                node.append(records.bytes)
                return node
            }
            else -> return null
        }
    }

    private fun chainContext(at: Int, format: Int): OtNode? {
        when (format) {
            1 -> return sets(at) { set -> offsetList(r.offsets(set).mapNotNull { chainRule(it, ::mapped) }) }
            2 -> {
                val def = at + t.u16(at + 6)
                val covered = kept(at + t.u16(at + 2)).ifEmpty { return null }
                val node = OtNode()
                node.u16(2)
                node.offset16(covered.coverage())
                for (field in listOf(4, 6, 8)) node.offset16(optional(t.u16(at + field)) { classDefNode(at + it) })
                classRuleSets(at, at + 10, covered.mapTo(HashSet()) { r.classDef(def)[it.old] ?: 0 }, node) { rule -> chainRule(rule) { it } }
                return node
            }
            3 -> {
                var p = at + 2
                val groups = List(3) { r.offsets(p, base = at).map(::kept).also { p += 2 + it.size * 2 } }
                if (groups[1].isEmpty() || groups.flatten().any { it.isEmpty() }) return null
                val records = lookupRecords(p + 2, t.u16(p))
                val node = OtNode()
                node.u16(3)
                for (group in groups) {
                    node.u16(group.size)
                    for (c in group) node.offset16(c.coverage())
                }
                node.u16(records.count)
                node.append(records.bytes)
                return node
            }
            else -> return null
        }
    }

    private fun singlePos(at: Int, format: Int): OtNode? {
        if (format != 1 && format != 2) return null
        val valueFormat = t.u16(at + 4)
        val entries = kept(at + t.u16(at + 2), if (format == 2) t.u16(at + 6) else Int.MAX_VALUE).ifEmpty { return null }
        val node = OtNode()
        node.u16(format)
        node.offset16(entries.coverage())
        node.u16(valueFormat)
        if (format == 1) {
            copyValue(valueFormat, at + 6, at, node)
        } else {
            node.u16(entries.size)
            for (e in entries) copyValue(valueFormat, at + 8 + e.index * valueSize(valueFormat), at, node)
        }
        return node
    }

    private fun pairPos1(at: Int): OtNode? {
        val format1 = t.u16(at + 4)
        val format2 = t.u16(at + 6)
        val size1 = valueSize(format1)
        val size = 2 + size1 + valueSize(format2)
        val sets = kept(at + t.u16(at + 2), t.u16(at + 8)).mapNotNull { entry ->
            val set = at + t.u16(at + 10 + entry.index * 2)
            val node = OtNode()
            var records = 0
            node.u16(0)
            for (record in r.records(set, size)) {
                val second = plan.new(t.u16(record)) ?: continue
                node.u16(second)
                copyValue(format1, record + 2, set, node)
                copyValue(format2, record + 2 + size1, set, node)
                records++
            }
            node.w.set16(0, records)
            if (records == 0) null else entry.glyph to node
        }
        if (sets.isEmpty()) return null
        val node = OtNode()
        node.u16(1)
        node.offset16(coverageNode(sets.map { it.first }))
        node.u16(format1)
        node.u16(format2)
        node.u16(sets.size)
        for ((_, set) in sets) node.offset16(set)
        return node
    }

    /** Class pair kerning with the class matrix cut to the classes retained glyphs still use. */
    private fun pairPos2(at: Int): OtNode? {
        val format1 = t.u16(at + 4)
        val format2 = t.u16(at + 6)
        val size1 = valueSize(format1)
        val size = size1 + valueSize(format2)
        val def1 = at + t.u16(at + 8)
        val def2 = at + t.u16(at + 10)
        val count1 = t.u16(at + 12)
        val count2 = t.u16(at + 14)
        val covered = kept(at + t.u16(at + 2)).ifEmpty { return null }
        val used1 = (covered.map { r.classDef(def1)[it.old] ?: 0 } + 0).filter { it < count1 }.toSortedSet().toList()
        val used2 = (r.classDef(def2).filterKeys(plan::has).values + 0).filter { it < count2 }.toSortedSet().toList()
        fun List<Int>.renumbered() = withIndex().associate { it.value to it.index }
        val node = OtNode()
        node.u16(2)
        node.offset16(covered.coverage())
        node.u16(format1)
        node.u16(format2)
        node.offset16(classDefNode(def1, used1.renumbered()))
        node.offset16(classDefNode(def2, used2.renumbered()))
        node.u16(used1.size)
        node.u16(used2.size)
        for (c1 in used1) {
            for (c2 in used2) {
                val record = at + 16 + (c1 * count2 + c2) * size
                copyValue(format1, record, at, node)
                copyValue(format2, record + size1, at, node)
            }
        }
        return node
    }

    private fun cursivePos(at: Int): OtNode? {
        val entries = kept(at + t.u16(at + 2), t.u16(at + 4)).ifEmpty { return null }
        val node = OtNode()
        node.u16(1)
        node.offset16(entries.coverage())
        node.u16(entries.size)
        for (e in entries) for (field in 0..1) node.offset16(anchorOrNull(at, t.u16(at + 6 + e.index * 4 + field * 2)))
        return node
    }

    private fun markArray(at: Int, entries: List<Kept>): OtNode {
        val node = OtNode()
        node.u16(entries.size)
        for (e in entries) {
            val record = at + 2 + e.index * 4
            node.u16(t.u16(record))
            node.offset16(anchorOrNull(at, t.u16(record + 2)))
        }
        return node
    }

    /** What the three mark attachments share: marks, then [attached] for the glyphs they attach to. */
    private fun markAttachment(at: Int, attached: (array: Int, classes: Int, entries: List<Kept>) -> OtNode): OtNode? {
        val classes = t.u16(at + 6)
        val marksAt = at + t.u16(at + 8)
        val basesAt = at + t.u16(at + 10)
        val marks = kept(at + t.u16(at + 2), t.u16(marksAt)).ifEmpty { return null }
        val bases = kept(at + t.u16(at + 4), t.u16(basesAt)).ifEmpty { return null }
        val node = OtNode()
        node.u16(1)
        node.offset16(marks.coverage())
        node.offset16(bases.coverage())
        node.u16(classes)
        node.offset16(markArray(marksAt, marks))
        node.offset16(attached(basesAt, classes, bases))
        return node
    }

    /** MarkBase and MarkMark: the bases or second marks with one anchor per mark class. */
    private fun markPos(at: Int) = markAttachment(at) { array, classes, bases ->
        val node = OtNode()
        node.u16(bases.size)
        for (b in bases) for (c in 0 until classes) node.offset16(anchorOrNull(array, t.u16(array + 2 + (b.index * classes + c) * 2)))
        node
    }

    private fun markLigPos(at: Int) = markAttachment(at) { array, classes, ligatures ->
        val node = OtNode()
        node.u16(ligatures.size)
        for (l in ligatures) {
            val attach = array + t.u16(array + 2 + l.index * 2)
            val components = t.u16(attach)
            val anchors = OtNode()
            anchors.u16(components)
            for (offset in r.values(attach + 2, components * classes)) anchors.offset16(anchorOrNull(attach, offset))
            node.offset16(anchors)
        }
        node
    }

    /** BASE copied, its one glyph reference (BaseCoord format 2) renumbered, or turned into a plain coordinate when that glyph leaves. */
    fun baseRoot(): OtNode {
        if (t.u16(0) != 1) throw FontSubsetException.Unreadable()
        val minor = minOf(t.u16(2), 1)
        val root = OtNode()
        root.u16(1)
        root.u16(minor)
        for (field in listOf(4, 6)) root.offset16(optional(t.u16(field), ::baseAxis))
        if (minor >= 1) root.offset32(optional(t.u32(8)) { itemVariationStore(t, it, null).node })
        return root
    }

    private fun baseAxis(at: Int): OtNode {
        val node = OtNode()
        node.offset16(optional(t.u16(at)) { OtNode(t.slice(at + it, 2 + t.u16(at + it) * 4)) })
        node.offset16(optional(t.u16(at + 2)) { list -> OtNode().also { tagged(it, at + list, at + list, ::baseScript) } })
        return node
    }

    private fun baseScript(at: Int): OtNode {
        val node = OtNode()
        node.offset16(
            optional(t.u16(at)) { offset ->
                val values = at + offset
                val coords = r.values(values + 4, t.u16(values + 2))
                val out = OtNode()
                out.u16(t.u16(values))
                out.u16(coords.size)
                for (coord in coords) out.offset16(optional(coord) { baseCoord(values + it) })
                out
            },
        )
        node.offset16(optional(t.u16(at + 2)) { minMax(at + it) })
        tagged(node, at + 4, at, ::minMax)
        return node
    }

    private fun minMax(at: Int): OtNode {
        val node = OtNode()
        fun coord(field: Int) = node.offset16(optional(t.u16(field)) { baseCoord(at + it) })
        coord(at)
        coord(at + 2)
        val records = r.records(at + 4, 8)
        node.u16(records.size)
        for (record in records) {
            node.append(t.slice(record, 4))
            coord(record + 4)
            coord(record + 6)
        }
        return node
    }

    private fun baseCoord(at: Int): OtNode {
        val format = t.u16(at)
        val glyph = if (format == 2) plan.new(t.u16(at + 4)) else null
        val node = OtNode()
        node.u16(if (format == 2 && glyph == null) 1 else format)
        node.u16(t.u16(at + 2))
        if (glyph != null) {
            node.u16(glyph)
            node.u16(t.u16(at + 6))
        }
        if (format == 3) node.offset16(optional(t.u16(at + 4)) { device(at + it) })
        return node
    }

    /** A coverage and one offset per covered glyph. */
    private fun coveredList(at: Int, make: (Int) -> OtNode): OtNode {
        val entries = kept(at + t.u16(at), t.u16(at + 2))
        val node = OtNode()
        node.offset16(entries.coverage())
        node.u16(entries.size)
        for (e in entries) node.offset16(make(at + t.u16(at + 4 + e.index * 2)))
        return node
    }

    private fun attachList(at: Int) = coveredList(at) { OtNode(t.slice(it, 2 + t.u16(it) * 2)) }

    private fun ligCaretList(at: Int) = coveredList(at) { ligature ->
        val carets = r.offsets(ligature)
        val node = OtNode()
        node.u16(carets.size)
        for (caret in carets) {
            val value = OtNode(t.slice(caret, 4))
            if (t.u16(caret) == 3) value.offset16(optional(t.u16(caret + 4)) { device(caret + it) })
            node.offset16(value)
        }
        node
    }

    private fun markGlyphSets(at: Int): OtNode {
        val node = OtNode()
        val records = r.records(at + 2, 4)
        node.u16(1)
        node.u16(records.size)
        for (record in records) node.offset32(kept(at + t.u32(record)).coverage())
        return node
    }

    class VariationStore(val node: OtNode, val map: Map<Int, Int>)

    companion object {
        private class Run(val first: Int, var last: Int, val value: Int)

        private fun OtNode.ranges(runs: List<Run>) {
            u16(2)
            u16(runs.size)
            for (run in runs) {
                u16(run.first)
                u16(run.last)
                u16(run.value)
            }
        }

        private fun coverageNode(glyphs: List<Int>): OtNode {
            val runs = ArrayList<Run>()
            glyphs.forEachIndexed { i, g ->
                val last = runs.lastOrNull()
                if (last != null && last.last + 1 == g) last.last = g else runs += Run(g, g, i)
            }
            val node = OtNode()
            if (glyphs.size * 2 > runs.size * 6) return node.apply { ranges(runs) }
            node.u16(1)
            node.u16(glyphs.size)
            for (g in glyphs) node.u16(g)
            return node
        }

        /** (glyph, class) pairs sorted by glyph, class 0 left out. */
        private fun classDefNode(pairs: List<Pair<Int, Int>>): OtNode {
            val runs = ArrayList<Run>()
            for ((glyph, value) in pairs) {
                val last = runs.lastOrNull()
                if (last != null && last.last + 1 == glyph && last.value == value) last.last = glyph else runs += Run(glyph, glyph, value)
            }
            val node = OtNode()
            val first = pairs.firstOrNull()?.first ?: 0
            val span = pairs.lastOrNull()?.let { it.first - first + 1 } ?: 0
            if (span == 0 || 6 + span * 2 > 4 + runs.size * 6) return node.apply { ranges(runs) }
            val values = IntArray(span)
            for ((glyph, value) in pairs) values[glyph - first] = value
            node.u16(1)
            node.u16(first)
            node.u16(span)
            for (v in values) node.u16(v)
            return node
        }

        /**
         * An ItemVariationStore holding only the rows in [used] (outer << 16 | inner), renumbered; null keeps every row.
         * The region list stays whole. The map goes from old rows to new.
         */
        fun itemVariationStore(t: FontBytes, at: Int, used: Set<Int>?): VariationStore {
            val node = OtNode()
            val map = HashMap<Int, Int>()
            val regions = at + t.u32(at + 2)
            node.u16(t.u16(at))
            node.offset32(OtNode(t.slice(regions, 4 + t.u16(regions) * t.u16(regions + 2) * 6)))
            val datas = ArrayList<OtNode>()
            val wanted = used?.groupBy({ it ushr 16 }, { it and 0xFFFF })
            for (outer in 0 until t.fits(t.u16(at + 6), 4, at + 8)) {
                val offset = t.u32(at + 8 + outer * 4)
                if (offset == 0) continue
                val data = at + offset
                val items = t.u16(data)
                val wordDeltas = t.u16(data + 2)
                val regionCount = t.u16(data + 4)
                val words = wordDeltas and 0x7FFF
                val row = (2 * words + maxOf(0, regionCount - words)) * if (wordDeltas and 0x8000 != 0) 2 else 1
                val rows = if (wanted == null) (0 until items).toList() else wanted[outer].orEmpty().filter { it < items }.sorted()
                if (rows.isEmpty()) continue
                val out = OtNode()
                out.u16(rows.size)
                out.u16(wordDeltas)
                out.u16(regionCount)
                out.append(t.slice(data + 6, regionCount * 2))
                val first = data + 6 + regionCount * 2
                rows.forEachIndexed { inner, old ->
                    out.append(t.slice(first + old * row, row))
                    map[(outer shl 16) or old] = (datas.size shl 16) or inner
                }
                datas += out
            }
            node.u16(datas.size)
            for (data in datas) node.offset32(data)
            return VariationStore(node, map)
        }
    }
}
