package com.delphi.delphitools.tools.typography

/** dt-ios FontSubsetPlan: the glyphs a subset keeps, old ids ascending; new ids follow that order, as HarfBuzz numbers them. */
class FontSubsetPlan(
    val glyphCount: Int,
    val oldIds: IntArray,
    private val newIds: IntArray,
    /** Retained code points with their old glyph ids, ascending by code point. */
    val unicodes: List<CodeGlyph>,
) {
    val count get() = oldIds.size

    fun has(old: Int) = old in 0 until glyphCount && newIds[old] >= 0

    fun new(old: Int): Int? = if (has(old)) newIds[old] else null
}

data class CodeGlyph(val code: Int, val glyph: Int)

/**
 * dt-ios FontSubsetEngine: a font subsetter with HarfBuzz's default behaviour, as the web runs it: every layout feature,
 * Unicode name and variation axis kept, the notdef outline emptied, glyph names dropped (post 3), hinting kept, tables it
 * does not know dropped. The `check` arguments run often during long work; one that throws stops it.
 */
object FontSubsetEngine {
    /** Tables HarfBuzz copies as they are. */
    private val passthrough = setOf("cvt ", "fpgm", "prep", "gasp", "VDMX", "STAT", "fvar", "avar", "cvar", "MVAR")

    /** Tables this subsetter rewrites. */
    private val rewritten = setOf(
        "glyf", "loca", "head", "hhea", "hmtx", "vhea", "vmtx", "maxp", "cmap", "OS/2", "post", "name",
        "hdmx", "VORG", "gvar", "HVAR", "VVAR", "GSUB", "GPOS", "GDEF", "BASE", "CFF ", "CFF2",
    )

    fun plan(font: SfntFont, codes: List<Int>, check: () -> Unit = {}): FontSubsetPlan {
        val n = font.glyphCount
        val keep = BooleanArray(n)
        if (n > 0) keep[0] = true
        val cmap = font.table("cmap")
        val map = font.cmap
        val unicodes = codes.toSortedSet().mapNotNull { code -> map[code]?.takeIf { it in 1 until n }?.let { CodeGlyph(code, it) } }
        for (pair in unicodes) keep[pair.glyph] = true
        if (cmap != null) {
            val retained = unicodes.mapTo(HashSet()) { it.code }
            for (selector in variationSelectors(cmap, retained)) {
                for (mapping in selector.nonDefault) if (mapping.glyph < n) keep[mapping.glyph] = true
            }
        }
        font.table("GSUB")?.let { LayoutClosure.close(it, keep, check) }
        val glyf = font.table("glyf")
        val loca = font.table("loca")
        if (glyf != null && loca != null) {
            val long = font.table("head")?.i16(50) == 1
            var stack = keep.indices.filter { keep[it] }
            var depth = 0
            while (stack.isNotEmpty() && depth < 64) {
                check()
                val next = ArrayList<Int>()
                for (g in stack) {
                    for (field in componentFields(glyf, glyphRange(loca, long, g))) {
                        if (field.glyph < n && !keep[field.glyph]) {
                            keep[field.glyph] = true
                            next += field.glyph
                        }
                    }
                }
                stack = next
                depth++
            }
        }
        font.table("CFF ")?.let { cff ->
            for (g in FontSubsetCff.seacComponents(cff, keep.indices.filter { keep[it] }, check)) if (g < n) keep[g] = true
        }
        val newIds = IntArray(n) { -1 }
        val oldIds = keep.indices.filter { keep[it] }.toIntArray()
        oldIds.forEachIndexed { new, old -> newIds[old] = new }
        return FontSubsetPlan(n, oldIds, newIds, unicodes)
    }

    /** The font cut to [codes] and whatever its layout reaches from them. */
    fun subset(font: SfntFont, codes: List<Int>, check: () -> Unit = {}): SfntFont {
        val plan = plan(font, codes, check)
        val out = HashMap<String, ByteArray>()
        var longLoca = false
        for (tag in font.tags) {
            if (tag !in passthrough && tag !in rewritten) continue
            check()
            val table = font.table(tag) ?: continue
            when (tag) {
                "glyf" -> {
                    val loca = font.table("loca") ?: continue
                    longLoca = glyf(table, loca, font.table("head")?.i16(50) == 1, plan, out)
                }
                "loca", "hhea", "vhea", "GPOS", "GDEF" -> continue
                "hmtx", "vmtx" -> {
                    val header = if (tag == "hmtx") "hhea" else "vhea"
                    val head = font.tables[header]?.takeIf { it.size >= 36 }?.copyOf() ?: continue
                    val (written, longCount) = metrics(table, FontBytes(head).u16(34), plan)
                    out[tag] = written
                    head[34] = (longCount shr 8).toByte()
                    head[35] = longCount.toByte()
                    out[header] = head
                }
                "maxp" -> out[tag] = table.bytes.copyOf().also {
                    if (it.size >= 6) {
                        it[4] = (plan.count shr 8).toByte()
                        it[5] = plan.count.toByte()
                    }
                }
                "cmap" -> out[tag] = cmapTable(table, plan)
                "name" -> out[tag] = name(table)
                "OS/2" -> out[tag] = os2(table, plan)
                "post" -> out[tag] = table.slice(0, 32).copyOf(32).also {
                    it[0] = 0
                    it[1] = 3
                    it[2] = 0
                    it[3] = 0
                }
                "hdmx" -> out[tag] = hdmx(table, plan)
                "VORG" -> out[tag] = vorg(table, plan)
                "gvar" -> out[tag] = gvar(table, plan)
                "HVAR", "VVAR" -> out[tag] = metricsVariations(table, plan, vertical = tag == "VVAR")
                "GSUB" -> out[tag] = LayoutSubsetter(table, plan, gsub = true, check = check).layoutTable()
                "BASE" -> out[tag] = OtPacker.pack(LayoutSubsetter(table, plan, gsub = false).baseRoot())
                "CFF " -> out[tag] = FontSubsetCff.subset(table, plan, check)
                "CFF2" -> out[tag] = FontSubsetCff2.subset(table, plan, check)
                else -> out[tag] = table.bytes
            }
        }
        positioning(font, plan, out, check)
        out["head"]?.takeIf { it.size >= 52 && "glyf" in out }?.let { head ->
            out["head"] = head.copyOf().also {
                it[50] = 0
                it[51] = if (longLoca) 1 else 0
            }
        }
        return SfntFont(font.version, out)
    }

    private fun glyphRange(loca: FontBytes, long: Boolean, g: Int): ByteSpan {
        val start = if (long) loca.u32(g * 4) else loca.u16(g * 2) * 2
        val end = if (long) loca.u32(g * 4 + 4) else loca.u16(g * 2 + 2) * 2
        return if (start < 0) ByteSpan(0, 0) else ByteSpan(start, maxOf(start, end))
    }

    private class ComponentField(val at: Int, val glyph: Int)

    /** The component glyph ids of a composite glyph, with the byte offset of each id. */
    private fun componentFields(glyf: FontBytes, range: ByteSpan): List<ComponentField> {
        if (range.size < 10 || glyf.i16(range.start) >= 0) return emptyList()
        val fields = ArrayList<ComponentField>()
        var at = range.start + 10
        while (at + 4 <= range.end) {
            val flags = glyf.u16(at)
            fields += ComponentField(at + 2, glyf.u16(at + 2))
            at += 4 + if (flags and 0x1 != 0) 4 else 2
            at += if (flags and 0x8 != 0) 2 else if (flags and 0x40 != 0) 4 else if (flags and 0x80 != 0) 8 else 0
            if (flags and 0x20 == 0) break
        }
        return fields
    }

    /** Writes glyf and loca; true when loca has 32-bit offsets. */
    private fun glyf(glyf: FontBytes, loca: FontBytes, long: Boolean, plan: FontSubsetPlan, out: MutableMap<String, ByteArray>): Boolean {
        val glyphs = plan.oldIds.mapIndexed { new, old ->
            val range = glyphRange(loca, long, old)
            if (new == 0 || range.end > glyf.size) return@mapIndexed ByteArray(0)
            val bytes = glyf.slice(range.start, range.size)
            for (field in componentFields(glyf, range)) {
                val mapped = plan.new(field.glyph) ?: 0
                bytes[field.at - range.start] = (mapped shr 8).toByte()
                bytes[field.at - range.start + 1] = mapped.toByte()
            }
            bytes
        }
        val short = glyphs.sumOf { (it.size + 1) and 1.inv() } / 2 <= 0xFFFF
        val data = FontWriter()
        val offsets = FontWriter()
        for (glyph in glyphs) {
            if (short) offsets.u16(data.size / 2) else offsets.u32(data.size)
            data.append(glyph)
            if (short) data.pad(2)
        }
        if (short) offsets.u16(data.size / 2) else offsets.u32(data.size)
        out["glyf"] = data.toByteArray()
        out["loca"] = offsets.toByteArray()
        return !short
    }

    /** hmtx or vmtx for the new glyphs, trailing equal advances folded into the last long metric. */
    private fun metrics(mtx: FontBytes, longCount: Int, plan: FontSubsetPlan): Pair<ByteArray, Int> {
        val long = maxOf(1, minOf(longCount, plan.glyphCount))
        val advances = plan.oldIds.map { mtx.u16(minOf(it, long - 1) * 4) }
        var count = advances.size
        while (count > 1 && advances[count - 2] == advances[count - 1]) count--
        val out = FontWriter()
        plan.oldIds.forEachIndexed { new, old ->
            if (new < count) out.u16(advances[new])
            out.u16(if (old < long) mtx.u16(old * 4 + 2) else mtx.u16(long * 4 + (old - long) * 2))
        }
        return out.toByteArray() to count
    }

    private fun hdmx(t: FontBytes, plan: FontSubsetPlan): ByteArray {
        val size = t.u32(4)
        val records = if (size > 0) t.fits(t.u16(2), size, 8) else 0
        val out = FontWriter()
        out.u16(t.u16(0))
        out.u16(records)
        out.u32((2 + plan.count + 3) and 3.inv())
        for (i in 0 until records) {
            val record = 8 + i * size
            val widths = plan.oldIds.map { t.u8(record + 2 + it) }
            out.u8(t.u8(record))
            out.u8(widths.maxOrNull() ?: 0)
            for (w in widths) out.u8(w)
            out.pad(4)
        }
        return out.toByteArray()
    }

    private fun vorg(t: FontBytes, plan: FontSubsetPlan): ByteArray {
        val records = (0 until t.fits(t.u16(6), 4, 8)).mapNotNull { i -> plan.new(t.u16(8 + i * 4))?.let { it to t.u16(8 + i * 4 + 2) } }.sortedBy { it.first }
        val out = FontWriter()
        out.append(t.slice(0, 6))
        out.u16(records.size)
        for ((glyph, origin) in records) {
            out.u16(glyph)
            out.u16(origin)
        }
        return out.toByteArray()
    }

    private fun gvar(t: FontBytes, plan: FontSubsetPlan): ByteArray {
        val axes = t.u16(4)
        val shared = t.u16(6)
        val count = t.u16(12)
        val flags = t.u16(14)
        val dataAt = t.u32(16)
        fun offset(i: Int) = if (flags and 1 != 0) t.u32(20 + i * 4) else t.u16(20 + i * 2) * 2
        val glyphs = plan.oldIds.mapIndexed { new, old ->
            if (new == 0 || old >= count) return@mapIndexed ByteArray(0)
            val start = offset(old)
            val data = t.slice(dataAt + start, offset(old + 1) - start)
            if (data.size % 2 == 1) data.copyOf(data.size + 1) else data
        }
        val long = glyphs.sumOf { it.size } / 2 > 0xFFFF
        val tuples = t.slice(t.u32(8), shared * axes * 2)
        val offsetsSize = (plan.count + 1) * if (long) 4 else 2
        val out = FontWriter()
        out.u16(1)
        out.u16(0)
        out.u16(axes)
        out.u16(shared)
        out.u32(20 + offsetsSize)
        out.u16(plan.count)
        out.u16((flags and 1.inv()) or if (long) 1 else 0)
        out.u32(20 + offsetsSize + tuples.size)
        var at = 0
        for (glyph in glyphs) {
            if (long) out.u32(at) else out.u16(at / 2)
            at += glyph.size
        }
        if (long) out.u32(at) else out.u16(at / 2)
        out.append(tuples)
        for (glyph in glyphs) out.append(glyph)
        return out.toByteArray()
    }

    /** A DeltaSetIndexMap entry as outer << 16 | inner. */
    private fun deltaSetEntry(t: FontBytes, at: Int, g: Int): Int {
        val wide = t.u8(at) != 0
        val entryFormat = t.u8(at + 1)
        val count = if (wide) t.u32(at + 2) else t.u16(at + 2)
        if (count <= 0) return g
        val data = at + if (wide) 6 else 4
        val size = (entryFormat shr 4 and 3) + 1
        val innerBits = (entryFormat and 0xF) + 1
        val index = minOf(g, count - 1)
        var entry = 0L
        for (k in 0 until size) entry = entry shl 8 or t.u8(data + index * size + k).toLong()
        return ((entry shr innerBits).toInt() shl 16) or (entry and ((1L shl innerBits) - 1)).toInt()
    }

    private fun bitsNeeded(value: Int) = 32 - Integer.numberOfLeadingZeros(value)

    /** [rows] are outer << 16 | inner. */
    internal fun deltaSetIndexMap(rows: List<Int>): OtNode {
        val last = rows.lastOrNull()
        val entries = rows.dropLastWhile { it == last }.let { if (last != null) it + last else it }
        val innerBits = maxOf(1, bitsNeeded(entries.maxOfOrNull { it and 0xFFFF } ?: 0))
        val outerBits = bitsNeeded(entries.maxOfOrNull { it ushr 16 } ?: 0)
        val size = maxOf(1, (innerBits + outerBits + 7) / 8)
        val node = OtNode()
        val wide = entries.size > 0xFFFF
        node.w.u8(if (wide) 1 else 0)
        node.w.u8(((size - 1) shl 4) or (innerBits - 1))
        if (wide) node.u32(entries.size) else node.u16(entries.size)
        for (row in entries) {
            val entry = ((row ushr 16).toLong() shl innerBits) or (row and 0xFFFF).toLong()
            for (k in size - 1 downTo 0) node.w.u8((entry shr (k * 8)).toInt())
        }
        return node
    }

    /**
     * HVAR or VVAR: every mapping rebuilt for the new glyph ids (an implicit advance mapping becomes explicit), the variation
     * store cut to the rows they use.
     */
    private fun metricsVariations(t: FontBytes, plan: FontSubsetPlan, vertical: Boolean): ByteArray {
        val maps = (if (vertical) listOf(8, 12, 16, 20) else listOf(8, 12, 16)).mapIndexed { i, field ->
            val at = t.u32(field)
            if (at == 0 && i != 0) null else plan.oldIds.map { if (at == 0) it else deltaSetEntry(t, at, it) }
        }
        val store = LayoutSubsetter.itemVariationStore(t, t.u32(4), maps.filterNotNull().flatten().toSet())
        val root = OtNode()
        root.append(t.slice(0, 4))
        root.offset32(store.node)
        for (rows in maps) root.offset32(rows?.let { row -> deltaSetIndexMap(row.map { store.map[it] ?: -1 }) })
        return OtPacker.pack(root)
    }

    /** GPOS and GDEF together: GDEF's variation store keeps the rows both tables' VariationIndex tables use, renumbered in both. */
    private fun positioning(font: SfntFont, plan: FontSubsetPlan, out: MutableMap<String, ByteArray>, check: () -> Unit) {
        val gdef = font.table("GDEF")
        val indexes = gdef?.takeIf { it.u16(2) >= 3 && it.u32(14) != 0 }?.let { VariationIndexes() }
        val gpos = font.table("GPOS")?.let { LayoutSubsetter(it, plan, gsub = false, variations = indexes, check = check) }
        val gposRoot = gpos?.layoutRoot(extensions = false)
        if (gdef != null) {
            val root = LayoutSubsetter(gdef, plan, gsub = false, variations = indexes).gdefRoot { at ->
                val store = LayoutSubsetter.itemVariationStore(gdef, at, indexes?.used)
                indexes?.map = store.map
                store.node
            }
            out["GDEF"] = OtPacker.pack(root)
        }
        if (gposRoot != null) out["GPOS"] = gpos.layoutTable(gposRoot)
    }

    private class VariationSelector(val selector: Int, val defaults: List<Int>, val nonDefault: List<CodeGlyph>)

    /** The format 14 subtable's selectors with their mappings of [retained] code points, default ranges expanded. */
    private fun variationSelectors(cmap: FontBytes, retained: Set<Int>): List<VariationSelector> {
        val sub = (0 until cmap.fits(cmap.u16(2), 8, 4)).map { cmap.u32(4 + it * 8 + 4) }.firstOrNull { cmap.u16(it) == 14 } ?: return emptyList()
        // bounds overlapping mappings
        var budget = 0x110000
        return List(cmap.fits(cmap.u32(sub + 6), 11, sub + 10)) { k ->
            val record = sub + 10 + k * 11
            val defaults = ArrayList<Int>()
            val nonDefault = ArrayList<CodeGlyph>()
            val defaultsAt = cmap.u32(record + 3)
            if (defaultsAt != 0) {
                val d = sub + defaultsAt
                for (r in 0 until cmap.fits(cmap.u32(d), 4, d + 4)) {
                    val start = cmap.u24(d + 4 + r * 4)
                    val more = cmap.u8(d + 4 + r * 4 + 3)
                    budget -= more + 1
                    if (budget < 0) break
                    for (code in start..start + more) if (code in retained) defaults += code
                }
            }
            val nonDefaultAt = cmap.u32(record + 7)
            if (nonDefaultAt != 0) {
                val m = sub + nonDefaultAt
                for (r in 0 until cmap.fits(cmap.u32(m), 5, m + 4)) {
                    if (--budget < 0) break
                    val code = cmap.u24(m + 4 + r * 5)
                    if (code in retained) nonDefault += CodeGlyph(code, cmap.u16(m + 4 + r * 5 + 3))
                }
            }
            VariationSelector(cmap.u24(record), defaults, nonDefault)
        }
    }

    private class CmapRecord(val platform: Int, val encoding: Int, val data: ByteArray)

    private class CmapSource(val platform: Int, val encoding: Int, val format: Int, val pairs: List<CodeGlyph>) {
        val id get() = platform shl 16 or encoding
    }

    /**
     * HarfBuzz's cmap: the source's (0,3), (0,4), (3,1) and (3,10) records in their own formats (4 or 12), each with the
     * retained code points it mapped, a format 12 left out where its format 4 sibling maps the same code points; format 14
     * cut to the retained code points.
     */
    private fun cmapTable(cmap: FontBytes, plan: FontSubsetPlan): ByteArray {
        val pairs = plan.unicodes.mapNotNull { u -> plan.new(u.glyph)?.let { CodeGlyph(u.code, it) } }
        val sources = ArrayList<CmapSource>()
        var selectorsSeen = false
        for (i in 0 until cmap.fits(cmap.u16(2), 8, 4)) {
            val platform = cmap.u16(4 + i * 8)
            val encoding = cmap.u16(4 + i * 8 + 2)
            val sub = cmap.u32(4 + i * 8 + 4)
            val format = cmap.u16(sub)
            if (format == 14) {
                selectorsSeen = true
                continue
            }
            if (platform shl 16 or encoding !in unicodeRecords || format != 4 && format != 12) continue
            if (sources.any { it.platform == platform && it.encoding == encoding }) continue
            val covered = FontSubsetSelection.subtableMap(cmap, sub)
            sources += CmapSource(platform, encoding, format, pairs.filter { it.code in covered && (format == 12 || it.code <= 0xFFFF) })
        }
        if (sources.isEmpty()) {
            sources += CmapSource(3, 1, 4, pairs.filter { it.code <= 0xFFFF })
            if (pairs.any { it.code > 0xFFFF }) sources += CmapSource(3, 10, 12, pairs)
        }
        val records = ArrayList<CmapRecord>()
        for (s in sources) {
            if (s.format == 4) {
                records += CmapRecord(s.platform, s.encoding, format4(s.pairs.filter { it.code < 0xFFFF }))
                continue
            }
            val sibling = if (s.platform == 0) 0x00003 else 0x30001
            val droppable = s.id != 0x00003 && s.id != 0x30001 && s.pairs.all { it.code < 0x10000 } &&
                sources.any { other -> other.id == sibling && other.pairs.map { it.code } == s.pairs.map { it.code } }
            if (!droppable) records += CmapRecord(s.platform, s.encoding, format12(s.pairs))
        }
        if (selectorsSeen) format14(variationSelectors(cmap, plan.unicodes.mapTo(HashSet()) { it.code }), plan)?.let { records += CmapRecord(0, 5, it) }
        records.sortWith(compareBy({ it.platform }, { it.encoding }))
        val out = FontWriter()
        out.u16(0)
        out.u16(records.size)
        var at = 4 + records.size * 8
        val bodies = ArrayList<Pair<ByteArray, Int>>()
        for (r in records) {
            out.u16(r.platform)
            out.u16(r.encoding)
            val known = bodies.firstOrNull { it.first.contentEquals(r.data) }?.second
            out.u32(known ?: at)
            if (known == null) {
                bodies += r.data to at
                at += r.data.size
            }
        }
        for ((body) in bodies) out.append(body)
        return out.toByteArray()
    }

    private val unicodeRecords = setOf(0x00003, 0x00004, 0x30001, 0x3000A)

    /** A segment's glyphs by delta, or by array when [array] is set. */
    private class Segment(val start: Int, val end: Int, val delta: Int, val array: List<CodeGlyph>?)

    private fun format4(pairs: List<CodeGlyph>): ByteArray {
        val segments = ArrayList<Segment>()
        var i = 0
        while (i < pairs.size) {
            var j = i
            while (j + 1 < pairs.size && pairs[j + 1].code == pairs[j].code + 1) j++
            val run = pairs.subList(i, j + 1)
            val runs = ArrayList<List<CodeGlyph>>()
            var k = 0
            while (k < run.size) {
                var m = k
                while (m + 1 < run.size && run[m + 1].glyph - run[m + 1].code == run[k].glyph - run[k].code) m++
                runs += run.subList(k, m + 1)
                k = m + 1
            }
            if (runs.size * 8 <= 8 + run.size * 2) {
                for (r in runs) segments += Segment(r.first().code, r.last().code, (r.first().glyph - r.first().code) and 0xFFFF, null)
            } else {
                segments += Segment(run.first().code, run.last().code, 0, run)
            }
            i = j + 1
        }
        segments += Segment(0xFFFF, 0xFFFF, 1, null)
        val count = segments.size
        val power = Integer.highestOneBit(count)
        val out = FontWriter()
        out.u16(4)
        out.u16(0)
        out.u16(0)
        out.u16(count * 2)
        out.u16(power * 2)
        out.u16(Integer.numberOfTrailingZeros(power))
        out.u16(count * 2 - power * 2)
        for (s in segments) out.u16(s.end)
        out.u16(0)
        for (s in segments) out.u16(s.start)
        for (s in segments) out.u16(s.delta)
        var arrayAt = 0
        segments.forEachIndexed { index, s ->
            out.u16(if (s.array == null) 0 else (count - index + arrayAt) * 2)
            arrayAt += s.array?.size ?: 0
        }
        for (s in segments) s.array?.forEach { out.u16(it.glyph) }
        out.set16(2, minOf(out.size, 0xFFFF))
        return out.toByteArray()
    }

    private fun format12(pairs: List<CodeGlyph>): ByteArray {
        class Group(val first: Int, var last: Int, val glyph: Int)
        val groups = ArrayList<Group>()
        for (p in pairs) {
            val last = groups.lastOrNull()
            if (last != null && last.last + 1 == p.code && last.glyph + (p.code - last.first) == p.glyph) last.last = p.code
            else groups += Group(p.code, p.code, p.glyph)
        }
        val out = FontWriter()
        out.u16(12)
        out.u16(0)
        out.u32(16 + groups.size * 12)
        out.u32(0)
        out.u32(groups.size)
        for (g in groups) {
            out.u32(g.first)
            out.u32(g.last)
            out.u32(g.glyph)
        }
        return out.toByteArray()
    }

    private fun format14(selectors: List<VariationSelector>, plan: FontSubsetPlan): ByteArray? {
        class Run(val first: Int, var more: Int)
        class Kept(val selector: Int, val defaults: List<Run>, val nonDefault: List<CodeGlyph>)
        val kept = selectors.mapNotNull { s ->
            val runs = ArrayList<Run>()
            for (code in s.defaults.sorted()) {
                val last = runs.lastOrNull()
                if (last != null && last.first + last.more + 1 == code && last.more < 255) last.more++ else runs += Run(code, 0)
            }
            val mappings = s.nonDefault.mapNotNull { m -> plan.new(m.glyph)?.let { CodeGlyph(m.code, it) } }
            if (runs.isEmpty() && mappings.isEmpty()) null else Kept(s.selector, runs, mappings)
        }
        if (kept.isEmpty()) return null
        val out = FontWriter()
        out.u16(14)
        out.u32(0)
        out.u32(kept.size)
        val at = 10 + kept.size * 11
        val bodies = FontWriter()
        for (k in kept) {
            out.u24(k.selector)
            out.u32(if (k.defaults.isEmpty()) 0 else at + bodies.size)
            if (k.defaults.isNotEmpty()) {
                bodies.u32(k.defaults.size)
                for (r in k.defaults) {
                    bodies.u24(r.first)
                    bodies.u8(r.more)
                }
            }
            out.u32(if (k.nonDefault.isEmpty()) 0 else at + bodies.size)
            if (k.nonDefault.isNotEmpty()) {
                bodies.u32(k.nonDefault.size)
                for (m in k.nonDefault) {
                    bodies.u24(m.code)
                    bodies.u16(m.glyph)
                }
            }
        }
        out.append(bodies.toByteArray())
        out.set32(2, out.size)
        return out.toByteArray()
    }

    /** Every name ID and language, Unicode records only (platform 0, Windows encodings 0, 1, 10), as HarfBuzz keeps them without its legacy flag. */
    private fun name(t: FontBytes): ByteArray {
        val tagged = t.u16(0) == 1
        val storage = t.u16(4)
        val count = t.fits(t.u16(2), 12, 6)
        val records = List(count) { 6 + it * 12 }.filter { t.u16(it) == 0 || t.u16(it) == 3 && t.u16(it + 2) in listOf(0, 1, 10) }
        val tagsAt = 6 + count * 12
        val tags = if (tagged) List(t.fits(t.u16(tagsAt), 4, tagsAt + 2)) { tagsAt + 2 + it * 4 } else emptyList()
        val strings = FontWriter()
        val placed = HashMap<List<Byte>, Int>()
        fun place(bytes: ByteArray) = placed.getOrPut(bytes.asList()) { strings.size.also { strings.append(bytes) } }
        val out = FontWriter()
        out.u16(if (tagged) 1 else 0)
        out.u16(records.size)
        out.u16(6 + records.size * 12 + if (tagged) 2 + tags.size * 4 else 0)
        for (at in records) {
            val length = t.u16(at + 8)
            out.append(t.slice(at, 8))
            out.u16(length)
            out.u16(place(t.slice(storage + t.u16(at + 10), length)))
        }
        if (tagged) {
            out.u16(tags.size)
            for (at in tags) {
                val length = t.u16(at)
                out.u16(length)
                out.u16(place(t.slice(storage + t.u16(at + 2), length)))
            }
        }
        out.append(strings.toByteArray())
        return out.toByteArray()
    }

    /** usFirstCharIndex, usLastCharIndex, and the Unicode range bits still backed by a code point (set only where the source set them). */
    private fun os2(t: FontBytes, plan: FontSubsetPlan): ByteArray {
        if (t.size < 68) return t.bytes
        val w = FontWriter(t.bytes)
        val bits = IntArray(4)
        for ((code) in plan.unicodes) {
            unicodeRangeBit(code)?.let { bits[it / 32] = bits[it / 32] or (1 shl it % 32) }
            if (code >= 0x10000) bits[1] = bits[1] or (1 shl 25)
        }
        for (i in 0 until 4) w.set32(42 + i * 4, t.u32(42 + i * 4) and bits[i])
        w.set16(64, minOf(plan.unicodes.firstOrNull()?.code ?: 0xFFFF, 0xFFFF))
        w.set16(66, minOf(plan.unicodes.lastOrNull()?.code ?: 0xFFFF, 0xFFFF))
        return w.toByteArray()
    }

    private fun unicodeRangeBit(code: Int): Int? {
        var low = 0
        var high = os2Ranges.size / 3 - 1
        var found = -1
        while (low <= high) {
            val middle = (low + high) / 2
            if (os2Ranges[middle * 3] <= code) {
                found = middle
                low = middle + 1
            } else {
                high = middle - 1
            }
        }
        return if (found >= 0 && code <= os2Ranges[found * 3 + 1]) os2Ranges[found * 3 + 2] else null
    }

    /** OS/2 Unicode ranges as first, last, bit; sorted by first code point (fontTools' OS2_UNICODE_RANGES, the table HarfBuzz uses). */
    private val os2Ranges = intArrayOf(
        0x0, 0x7F, 0, 0x80, 0xFF, 1, 0x100, 0x17F, 2, 0x180, 0x24F, 3,
        0x250, 0x2AF, 4, 0x2B0, 0x2FF, 5, 0x300, 0x36F, 6, 0x370, 0x3FF, 7,
        0x400, 0x4FF, 9, 0x500, 0x52F, 9, 0x530, 0x58F, 10, 0x590, 0x5FF, 11,
        0x600, 0x6FF, 13, 0x700, 0x74F, 71, 0x750, 0x77F, 13, 0x780, 0x7BF, 72,
        0x7C0, 0x7FF, 14, 0x900, 0x97F, 15, 0x980, 0x9FF, 16, 0xA00, 0xA7F, 17,
        0xA80, 0xAFF, 18, 0xB00, 0xB7F, 19, 0xB80, 0xBFF, 20, 0xC00, 0xC7F, 21,
        0xC80, 0xCFF, 22, 0xD00, 0xD7F, 23, 0xD80, 0xDFF, 73, 0xE00, 0xE7F, 24,
        0xE80, 0xEFF, 25, 0xF00, 0xFFF, 70, 0x1000, 0x109F, 74, 0x10A0, 0x10FF, 26,
        0x1100, 0x11FF, 28, 0x1200, 0x137F, 75, 0x1380, 0x139F, 75, 0x13A0, 0x13FF, 76,
        0x1400, 0x167F, 77, 0x1680, 0x169F, 78, 0x16A0, 0x16FF, 79, 0x1700, 0x171F, 84,
        0x1720, 0x173F, 84, 0x1740, 0x175F, 84, 0x1760, 0x177F, 84, 0x1780, 0x17FF, 80,
        0x1800, 0x18AF, 81, 0x1900, 0x194F, 93, 0x1950, 0x197F, 94, 0x1980, 0x19DF, 95,
        0x19E0, 0x19FF, 80, 0x1A00, 0x1A1F, 96, 0x1B00, 0x1B7F, 27, 0x1B80, 0x1BBF, 112,
        0x1C00, 0x1C4F, 113, 0x1C50, 0x1C7F, 114, 0x1D00, 0x1D7F, 4, 0x1D80, 0x1DBF, 4,
        0x1DC0, 0x1DFF, 6, 0x1E00, 0x1EFF, 29, 0x1F00, 0x1FFF, 30, 0x2000, 0x206F, 31,
        0x2070, 0x209F, 32, 0x20A0, 0x20CF, 33, 0x20D0, 0x20FF, 34, 0x2100, 0x214F, 35,
        0x2150, 0x218F, 36, 0x2190, 0x21FF, 37, 0x2200, 0x22FF, 38, 0x2300, 0x23FF, 39,
        0x2400, 0x243F, 40, 0x2440, 0x245F, 41, 0x2460, 0x24FF, 42, 0x2500, 0x257F, 43,
        0x2580, 0x259F, 44, 0x25A0, 0x25FF, 45, 0x2600, 0x26FF, 46, 0x2700, 0x27BF, 47,
        0x27C0, 0x27EF, 38, 0x27F0, 0x27FF, 37, 0x2800, 0x28FF, 82, 0x2900, 0x297F, 37,
        0x2980, 0x29FF, 38, 0x2A00, 0x2AFF, 38, 0x2B00, 0x2BFF, 37, 0x2C00, 0x2C5F, 97,
        0x2C60, 0x2C7F, 29, 0x2C80, 0x2CFF, 8, 0x2D00, 0x2D2F, 26, 0x2D30, 0x2D7F, 98,
        0x2D80, 0x2DDF, 75, 0x2DE0, 0x2DFF, 9, 0x2E00, 0x2E7F, 31, 0x2E80, 0x2EFF, 59,
        0x2F00, 0x2FDF, 59, 0x2FF0, 0x2FFF, 59, 0x3000, 0x303F, 48, 0x3040, 0x309F, 49,
        0x30A0, 0x30FF, 50, 0x3100, 0x312F, 51, 0x3130, 0x318F, 52, 0x3190, 0x319F, 59,
        0x31A0, 0x31BF, 51, 0x31C0, 0x31EF, 61, 0x31F0, 0x31FF, 50, 0x3200, 0x32FF, 54,
        0x3300, 0x33FF, 55, 0x3400, 0x4DBF, 59, 0x4DC0, 0x4DFF, 99, 0x4E00, 0x9FFF, 59,
        0xA000, 0xA48F, 83, 0xA490, 0xA4CF, 83, 0xA500, 0xA63F, 12, 0xA640, 0xA69F, 9,
        0xA700, 0xA71F, 5, 0xA720, 0xA7FF, 29, 0xA800, 0xA82F, 100, 0xA840, 0xA87F, 53,
        0xA880, 0xA8DF, 115, 0xA900, 0xA92F, 116, 0xA930, 0xA95F, 117, 0xAA00, 0xAA5F, 118,
        0xAC00, 0xD7AF, 56, 0xD800, 0xDFFF, 57, 0xE000, 0xF8FF, 60, 0xF900, 0xFAFF, 61,
        0xFB00, 0xFB4F, 62, 0xFB50, 0xFDFF, 63, 0xFE00, 0xFE0F, 91, 0xFE10, 0xFE1F, 65,
        0xFE20, 0xFE2F, 64, 0xFE30, 0xFE4F, 65, 0xFE50, 0xFE6F, 66, 0xFE70, 0xFEFF, 67,
        0xFF00, 0xFFEF, 68, 0xFFF0, 0xFFFF, 69, 0x10000, 0x1007F, 101, 0x10080, 0x100FF, 101,
        0x10100, 0x1013F, 101, 0x10140, 0x1018F, 102, 0x10190, 0x101CF, 119, 0x101D0, 0x101FF, 120,
        0x10280, 0x1029F, 121, 0x102A0, 0x102DF, 121, 0x10300, 0x1032F, 85, 0x10330, 0x1034F, 86,
        0x10380, 0x1039F, 103, 0x103A0, 0x103DF, 104, 0x10400, 0x1044F, 87, 0x10450, 0x1047F, 105,
        0x10480, 0x104AF, 106, 0x10800, 0x1083F, 107, 0x10900, 0x1091F, 58, 0x10920, 0x1093F, 121,
        0x10A00, 0x10A5F, 108, 0x12000, 0x123FF, 110, 0x12400, 0x1247F, 110, 0x1D000, 0x1D0FF, 88,
        0x1D100, 0x1D1FF, 88, 0x1D200, 0x1D24F, 88, 0x1D300, 0x1D35F, 109, 0x1D360, 0x1D37F, 111,
        0x1D400, 0x1D7FF, 89, 0x1F000, 0x1F02F, 122, 0x1F030, 0x1F09F, 122, 0x20000, 0x2A6DF, 59,
        0x2F800, 0x2FA1F, 61, 0xE0000, 0xE007F, 92, 0xE0100, 0xE01EF, 91, 0xF0000, 0xFFFFD, 90,
        0x100000, 0x10FFFD, 90,
    )
}

/** Bytes [start] until [end]. */
internal class ByteSpan(val start: Int, val end: Int) {
    val size get() = end - start
}
