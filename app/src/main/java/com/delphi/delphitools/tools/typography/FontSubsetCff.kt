package com.delphi.delphitools.tools.typography

import java.util.TreeMap
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * dt-ios FontSubsetCFF: CFF cut to the plan's glyphs. CharStrings, charset, FDSelect, Encoding and strings are rebuilt; the
 * subroutines kept glyphs call are renumbered (or, when a call's number is computed, all kept and the uncalled ones emptied).
 */
internal object FontSubsetCff {
    class Index(val items: List<ByteSpan>, val start: Int, val end: Int)

    /** A CFF INDEX; [wide] reads the CFF2 form with a 32-bit count. */
    fun index(t: FontBytes, at: Int, wide: Boolean = false): Index {
        val countSize = if (wide) 4 else 2
        val count = if (wide) t.u32(at) else t.u16(at)
        val size = t.u8(at + countSize)
        if (count <= 0 || size !in 1..4) return Index(emptyList(), at, at + countSize)
        val offsets = at + countSize + 1
        fun offset(i: Int): Int {
            var v = 0
            for (k in 0 until size) v = (v shl 8) or t.u8(offsets + i * size + k)
            return v
        }
        val fitting = t.fits(count, size, offsets)
        val base = offsets + (count + 1) * size - 1
        val items = List(fitting) { i ->
            val start = base + offset(i)
            if (start < 0) ByteSpan(0, 0) else ByteSpan(start, maxOf(start, minOf(base + offset(i + 1), t.size)))
        }
        return Index(items, at, base + offset(fitting))
    }

    fun writeIndex(items: List<ByteArray>, wide: Boolean = false): ByteArray {
        val out = FontWriter()
        if (wide) out.u32(items.size) else out.u16(items.size)
        if (items.isEmpty()) return out.toByteArray()
        val total = items.sumOf { it.size } + 1
        val size = if (total <= 0xFF) 1 else if (total <= 0xFFFF) 2 else if (total <= 0xFFFFFF) 3 else 4
        out.u8(size)
        var offset = 1
        fun put(v: Int) {
            for (k in size - 1 downTo 0) out.u8(v shr (k * 8))
        }
        put(offset)
        for (item in items) {
            offset += item.size
            put(offset)
        }
        for (item in items) out.append(item)
        return out.toByteArray()
    }

    /** Two-byte operators are 1200 plus the second byte. */
    class Entry(val op: Int, val operands: List<Int>, val raw: ByteArray)

    fun dict(t: FontBytes, range: ByteSpan): List<Entry> {
        val entries = ArrayList<Entry>()
        var operands = ArrayList<Int>()
        val end = minOf(range.end, t.size)
        var start = range.start
        var p = range.start
        while (p < end) {
            when (val b = t.u8(p)) {
                28 -> {
                    operands += t.i16(p + 1)
                    p += 3
                }
                29 -> {
                    operands += t.u32(p + 1)
                    p += 5
                }
                30 -> {
                    p++
                    while (p < end) {
                        val byte = t.u8(p++)
                        if (byte and 0xF == 0xF || byte shr 4 == 0xF) break
                    }
                    operands += 0
                }
                in 32..246 -> {
                    operands += b - 139
                    p++
                }
                in 247..250 -> {
                    operands += (b - 247) * 256 + t.u8(p + 1) + 108
                    p += 2
                }
                in 251..254 -> {
                    operands += -(b - 251) * 256 - t.u8(p + 1) - 108
                    p += 2
                }
                else -> {
                    p++
                    val op = if (b == 12) 1200 + t.u8(p++) else b
                    entries += Entry(op, operands, t.slice(start, p - start))
                    operands = ArrayList()
                    start = p
                }
            }
        }
        return entries
    }

    fun List<Entry>.value(op: Int): List<Int>? = firstOrNull { it.op == op }?.operands

    /** A fixed five-byte integer, so a DICT's size does not depend on the offsets it holds. */
    fun int5(v: Int) = byteArrayOf(29, (v shr 24).toByte(), (v shr 16).toByte(), (v shr 8).toByte(), v.toByte())

    fun opBytes(op: Int) = if (op >= 1200) byteArrayOf(12, (op - 1200).toByte()) else byteArrayOf(op.toByte())

    fun List<ByteArray>.joined(): ByteArray = FontWriter().also { out -> forEach(out::append) }.toByteArray()

    /** A font DICT or a non-CID font's Top DICT, with its private DICT and local subroutines. */
    class FontDict(t: FontBytes, val dict: List<Entry>, wide: Boolean) {
        val privateDict: List<Entry>
        val subrs: Index?

        init {
            val at = dict.value(18)?.takeIf { it.size >= 2 && it[0] >= 0 && it[1] >= 0 }
            privateDict = at?.let { (size, start) -> dict(t, ByteSpan(start, (start.toLong() + size).coerceAtMost(t.size.toLong()).toInt())) }.orEmpty()
            subrs = privateDict.value(19)?.firstOrNull()?.let { index(t, at!![1] + it, wide) }
        }

        /** The private DICT with its local subroutines straight after it. */
        fun privateBytes(): ByteArray {
            val size = privateDict.sumOf { if (it.op == 19) 6 else it.raw.size }
            return privateDict.map { if (it.op == 19) int5(size) + 19 else it.raw }.joined()
        }
    }

    private class Font(val t: FontBytes) {
        val names = index(t, t.u8(2))
        val top: List<Entry>
        val strings: Index
        val global: Index
        val charStrings: Index
        val isCid: Boolean
        val fonts: List<FontDict>
        val fdSelect: IntArray

        init {
            val tops = index(t, names.end)
            top = dict(t, tops.items.firstOrNull() ?: throw FontSubsetException.Unreadable())
            strings = index(t, tops.end)
            global = index(t, strings.end)
            val charStringsAt = top.value(17)?.firstOrNull()
            if (charStringsAt == null || top.value(1206)?.let { it.firstOrNull() != 2 } == true) {
                throw FontSubsetException.Unsupported("CFF charstrings other than Type 2")
            }
            charStrings = index(t, charStringsAt)
            val n = charStrings.items.size
            isCid = top.value(1230) != null
            fdSelect = IntArray(n)
            if (isCid) {
                val fdArray = top.value(1236)?.firstOrNull() ?: throw FontSubsetException.Unreadable()
                fonts = index(t, fdArray).items.map { FontDict(t, dict(t, it), wide = false) }
                if (fonts.isEmpty()) throw FontSubsetException.Unreadable()
                top.value(1237)?.firstOrNull()?.let { at -> readFdSelect(at, n) }
            } else {
                fonts = listOf(FontDict(t, top, wide = false))
            }
        }

        private fun readFdSelect(at: Int, n: Int) {
            when (t.u8(at)) {
                0 -> for (g in 0 until n) fdSelect[g] = t.u8(at + 1 + g)
                3 -> for (i in 0 until t.fits(t.u16(at + 1), 3, at + 3)) {
                    // last range: sentinel
                    val r = at + 3 + i * 3
                    for (g in t.u16(r) until minOf(t.u16(r + 3), n)) fdSelect[g] = t.u8(r + 2)
                }
                else -> throw FontSubsetException.Unsupported("CFF FDSelect format ${t.u8(at)}")
            }
        }

        /** SID (or CID) per glyph. */
        fun charset(): IntArray {
            val n = charStrings.items.size
            val at = top.value(15)?.firstOrNull() ?: 0
            if (at == 0) return IntArray(n) { it }
            if (at == 1 || at == 2) throw FontSubsetException.Unsupported("CFF expert charsets")
            val ids = IntArray(n)
            when (val format = t.u8(at)) {
                0 -> for (g in 1 until n) ids[g] = t.u16(at + 1 + (g - 1) * 2)
                1, 2 -> {
                    var g = 1
                    var p = at + 1
                    while (g < n && p >= 0 && p < t.size) {
                        val first = t.u16(p)
                        val left = if (format == 2) t.u16(p + 2) else t.u8(p + 2)
                        p += if (format == 2) 4 else 3
                        for (k in 0..left) if (g < n) ids[g++] = first + k
                    }
                }
                else -> throw FontSubsetException.Unreadable()
            }
            return ids
        }
    }

    fun bias(count: Int) = if (count < 1240) 107 else if (count < 33900) 1131 else 32768

    enum class Kind { Glyph, Local, Global }

    /** A charstring or subroutine; [fd] is the font DICT of a local subroutine. */
    data class Routine(val kind: Kind, val fd: Int, val index: Int)

    /** A call's number in the bytes before [end], and what it calls. */
    class Patch(val end: Int, val target: Routine)

    /**
     * Runs Type 2 (or CFF2) charstrings far enough to learn which subroutines they call, where each call's number is written,
     * and whether they end in a seac. [regionCounts]: CFF2's regions per ItemVariationData, for blend.
     */
    class Scan(
        private val t: FontBytes,
        private val global: Index,
        fonts: Int,
        private val cff2: Boolean = false,
        private val regionCounts: List<Int> = emptyList(),
        private val check: () -> Unit = {},
    ) {
        val usedGlobal = HashSet<Int>()
        val usedLocal = List(fonts) { HashSet<Int>() }
        var failed = false
            private set

        /** False once a subroutine number is computed rather than written straight before its call. */
        var renumberable = true
            private set
        val patches = HashMap<Routine, TreeMap<Int, Patch>>()
        val seac = ArrayList<Int>()

        // cff2 allows 513 operands
        private val stack = DoubleArray(1024)
        private val sourceStart = IntArray(1024)
        private val sourceEnd = IntArray(1024)
        private var depth = 0
        private var stems = 0
        private val transient = DoubleArray(32)
        private var ended = false
        private var vsindex = 0
        private var steps = 0

        fun glyph(g: Int, range: ByteSpan, fd: Int, local: Index?, vsindex: Int = 0) {
            depth = 0
            stems = 0
            ended = false
            steps = 0
            this.vsindex = vsindex
            run(range, Routine(Kind.Glyph, 0, g), fd, local, 0)
        }

        private fun push(value: Double, start: Int = -1, end: Int = -1) {
            if (depth == stack.size) {
                failed = true
                return
            }
            stack[depth] = value
            sourceStart[depth] = start
            sourceEnd[depth++] = end
        }

        private fun pop(): Double {
            if (depth == 0) {
                failed = true
                return 0.0
            }
            return stack[--depth]
        }

        private fun forgetSources() = sourceStart.fill(-1, 0, depth)

        private fun run(range: ByteSpan, routine: Routine, fd: Int, local: Index?, nesting: Int) {
            if (nesting > 10) {
                failed = true
                return
            }
            var p = range.start
            while (p < range.end && !ended && !failed) {
                if (++steps % CHECK_STEPS == 0) check()
                if (steps > MAX_STEPS) {
                    failed = true
                    return
                }
                val at = p
                val b = t.u8(p++)
                when (b) {
                    28 -> {
                        p += 2
                        push(t.i16(at + 1).toDouble(), at, p)
                    }
                    in 32..246 -> push(b - 139.0, at, p)
                    in 247..250 -> push((b - 247) * 256 + t.u8(p++) + 108.0, at, p)
                    in 251..254 -> push(-(b - 251) * 256 - t.u8(p++) - 108.0, at, p)
                    255 -> {
                        p += 4
                        push(t.u32(at + 1) / 65536.0, at, p)
                    }
                    1, 3, 18, 23 -> {
                        stems += depth / 2
                        depth = 0
                    }
                    19, 20 -> {
                        stems += depth / 2
                        depth = 0
                        p += (stems + 7) / 8
                    }
                    4, 5, 6, 7, 8, 21, 22, 24, 25, 26, 27, 30, 31 -> depth = 0
                    10, 29 -> {
                        val index = if (b == 10) local else global
                        if (index == null || depth == 0) {
                            failed = true
                            return
                        }
                        val number = pop().toInt() + bias(index.items.size)
                        if (number !in index.items.indices) {
                            failed = true
                            return
                        }
                        val target = if (b == 10) Routine(Kind.Local, fd, number) else Routine(Kind.Global, 0, number)
                        if (sourceStart[depth] >= 0 && sourceEnd[depth] == at) {
                            val known = patches.getOrPut(routine) { TreeMap() }.put(sourceStart[depth], Patch(at, target))
                            if (known != null && known.target != target) renumberable = false
                        } else {
                            renumberable = false
                        }
                        if (b == 10) usedLocal[fd] += number else usedGlobal += number
                        run(index.items[number], target, fd, local, nesting + 1)
                    }
                    11 -> {
                        if (cff2) failed = true
                        return
                    }
                    15 -> if (cff2) {
                        vsindex = pop().toInt()
                        forgetSources()
                    } else {
                        failed = true
                    }
                    16 -> if (cff2) {
                        val n = pop().toInt()
                        val regions = regionCounts.getOrElse(vsindex) { 0 }
                        if (n < 0 || n.toLong() * (regions + 1) > depth) {
                            failed = true
                            return
                        }
                        depth -= n * regions
                        forgetSources()
                    } else {
                        failed = true
                    }
                    14 -> {
                        if (depth >= 4) {
                            seac += stack[depth - 2].toInt()
                            seac += stack[depth - 1].toInt()
                        }
                        ended = true
                    }
                    12 -> {
                        escape(t.u8(p++))
                        // results have no source
                        forgetSources()
                    }
                    else -> failed = true
                }
            }
        }

        private fun binary(value: (Double, Double) -> Double) {
            val b = pop()
            val a = pop()
            push(value(a, b))
        }

        private fun escape(op: Int) {
            fun flag(on: Boolean) = if (on) 1.0 else 0.0
            when (op) {
                3 -> binary { a, b -> flag(a != 0.0 && b != 0.0) }
                4 -> binary { a, b -> flag(a != 0.0 || b != 0.0) }
                5 -> push(flag(pop() == 0.0))
                9 -> push(abs(pop()))
                10 -> binary { a, b -> a + b }
                11 -> binary { a, b -> a - b }
                12 -> binary { a, b -> if (b == 0.0) 0.0 else a / b }
                14 -> push(-pop())
                15 -> binary { a, b -> flag(a == b) }
                18 -> pop()
                20 -> {
                    val i = pop().toInt()
                    val v = pop()
                    if (i in transient.indices) transient[i] = v else failed = true
                }
                21 -> {
                    val i = pop().toInt()
                    if (i in transient.indices) push(transient[i]) else failed = true
                }
                22 -> {
                    val v2 = pop()
                    val v1 = pop()
                    val s2 = pop()
                    val s1 = pop()
                    push(if (v1 <= v2) s1 else s2)
                }
                24 -> binary { a, b -> a * b }
                26 -> push(sqrt(pop()))
                27 -> {
                    val v = pop()
                    push(v)
                    push(v)
                }
                28 -> {
                    val b = pop()
                    val a = pop()
                    push(b)
                    push(a)
                }
                29 -> {
                    val i = pop().toInt()
                    val at = depth - 1 - maxOf(i, 0)
                    if (at >= 0) push(stack[at]) else failed = true
                }
                30 -> {
                    val j = pop().toInt()
                    val n = pop().toInt()
                    if (n <= 0 || n > depth) {
                        failed = n != 0
                        return
                    }
                    val part = stack.copyOfRange(depth - n, depth)
                    for (i in 0 until n) stack[depth - n + Math.floorMod(i + j, n)] = part[i]
                }
                0, 34, 35, 36, 37 -> depth = 0
                else -> failed = true
            }
        }
    }

    private const val CHECK_STEPS = 4096

    /** Operands and operators one glyph may run. */
    private const val MAX_STEPS = 10_000_000

    /** Standard Encoding: code to SID. */
    private fun standardSid(code: Int) = when (code) {
        in 32..126 -> code - 31
        in 161..175 -> code - 65
        in 177..180 -> code - 66
        in 182..189 -> code - 67
        191 -> 123
        in 193..200 -> code - 69
        202, 203 -> code - 70
        in 205..208 -> code - 71
        225 -> 138
        227 -> 139
        in 232..235 -> code - 92
        241 -> 144
        245 -> 145
        in 248..251 -> code - 102
        else -> 0
    }

    /** The glyphs a seac endchar in the given glyphs builds from: base and accent, found by their standard names in the charset. */
    fun seacComponents(table: FontBytes, glyphs: List<Int>, check: () -> Unit = {}): List<Int> {
        val font: Font
        val ids: IntArray
        try {
            font = Font(table)
            if (font.isCid) return emptyList()
            ids = font.charset()
        } catch (_: FontSubsetException) {
            return emptyList()
        }
        val scan = Scan(table, font.global, fonts = 1, check = check)
        for (g in glyphs) font.charStrings.items.getOrNull(g)?.let { scan.glyph(g, it, 0, font.fonts[0].subrs) }
        if (scan.seac.isEmpty()) return emptyList()
        return scan.seac.mapNotNull { code -> ids.indexOf(standardSid(code)).takeIf { it >= 0 } }
    }

    /** A Type 2 charstring number in its shortest form. */
    fun charstringNumber(v: Int): ByteArray = when (v) {
        in -107..107 -> byteArrayOf((v + 139).toByte())
        in 108..1131 -> byteArrayOf(((v - 108) / 256 + 247).toByte(), ((v - 108) % 256).toByte())
        in -1131..-108 -> byteArrayOf(((-v - 108) / 256 + 251).toByte(), ((-v - 108) % 256).toByte())
        else -> byteArrayOf(28, (v shr 8).toByte(), v.toByte())
    }

    /** The called subroutines renumbered when every call's number is written out; otherwise all kept, the uncalled ones emptied. */
    class Routines(private val t: FontBytes, private val scan: Scan, private val global: Index, private val fonts: List<FontDict>, private val wide: Boolean) {
        private val renumber = !scan.failed && scan.renumberable
        private val globalKept = scan.usedGlobal.sorted()
        private val localKept = scan.usedLocal.map { it.sorted() }
        private val globalNew = globalKept.withIndex().associate { it.value to it.index }
        private val localNew = localKept.map { kept -> kept.withIndex().associate { it.value to it.index } }

        /** A charstring or subroutine with its calls' numbers rewritten. */
        private fun code(routine: Routine, range: ByteSpan): ByteArray {
            val patches = scan.patches[routine]
            if (!renumber || patches == null) return t.slice(range.start, range.size)
            val out = FontWriter()
            var p = range.start
            for ((start, patch) in patches) {
                out.append(t.slice(p, start - p))
                val target = patch.target
                val number = if (target.kind == Kind.Local) {
                    localNew[target.fd].getValue(target.index) - bias(localKept[target.fd].size)
                } else {
                    globalNew.getValue(target.index) - bias(globalKept.size)
                }
                out.append(charstringNumber(number))
                p = patch.end
            }
            out.append(t.slice(p, range.end - p))
            return out.toByteArray()
        }

        fun glyph(g: Int, range: ByteSpan) = code(Routine(Kind.Glyph, 0, g), range)

        /** The global subroutine INDEX. */
        fun global() = subrs(global, Kind.Global, 0, globalKept, scan.usedGlobal)

        /** The local subroutine INDEX of font DICT [fd]; empty when it has none. */
        fun local(fd: Int) = fonts[fd].subrs?.let { subrs(it, Kind.Local, fd, localKept[fd], scan.usedLocal[fd]) } ?: ByteArray(0)

        private fun subrs(index: Index, kind: Kind, fd: Int, kept: List<Int>, used: Set<Int>): ByteArray {
            if (renumber) return writeIndex(kept.map { code(Routine(kind, fd, it), index.items[it]) }, wide)
            // cff2 has no return
            val empty = if (wide) ByteArray(0) else byteArrayOf(11)
            return writeIndex(index.items.mapIndexed { i, range -> if (scan.failed || i in used) t.slice(range.start, range.size) else empty }, wide)
        }
    }

    /** DICT operators whose first operand is a string id. */
    private val sidOperators = setOf(0, 1, 1200, 2, 3, 4, 1221, 1222, 1238)

    fun subset(t: FontBytes, plan: FontSubsetPlan, check: () -> Unit = {}): ByteArray {
        val font = Font(t)
        val ids = font.charset()
        val glyphs = font.charStrings.items
        val scan = Scan(t, font.global, font.fonts.size, check = check)
        for (old in plan.oldIds.drop(1)) {
            if (old >= glyphs.size) continue
            val fd = minOf(font.fdSelect[old], font.fonts.size - 1)
            scan.glyph(old, glyphs[old], fd, font.fonts[fd].subrs)
        }
        val routines = Routines(t, scan, font.global, font.fonts, wide = false)
        val charStrings = writeIndex(plan.oldIds.mapIndexed { new, old -> if (new == 0 || old >= glyphs.size) byteArrayOf(14) else routines.glyph(old, glyphs[old]) })
        val globalSubrs = routines.global()

        val usedSids = HashSet<Int>()
        for (dict in listOf(font.top) + if (font.isCid) font.fonts.map { it.dict } else emptyList()) {
            for (e in dict) if (e.op in sidOperators) usedSids += e.operands.take(1) else if (e.op == 1230) usedSids += e.operands.take(2)
        }
        val glyphIds = plan.oldIds.drop(1).map { ids.getOrElse(it) { 0 } }
        if (!font.isCid) usedSids += glyphIds
        val customSids = usedSids.filter { it >= 391 && it - 391 < font.strings.items.size }.sorted()
        val sidMap = customSids.withIndex().associate { it.value to 391 + it.index }
        fun sid(old: Int) = if (old < 391) old else sidMap[old] ?: 0
        val stringIndex = writeIndex(customSids.map { sid -> font.strings.items[sid - 391].let { t.slice(it.start, it.size) } })
        fun entry(e: Entry): ByteArray {
            val sids = if (e.op in sidOperators) 1 else if (e.op == 1230 && e.operands.size == 3) 2 else 0
            if (sids == 0 || e.operands.isEmpty()) return e.raw
            return (e.operands.mapIndexed { i, v -> int5(if (i < sids) sid(v) else v) } + opBytes(e.op)).joined()
        }

        val charset = charset(if (font.isCid) glyphIds else glyphIds.map(::sid))
        val fdSelect = if (font.isCid) fdSelect(plan) { font.fdSelect.getOrElse(it) { 0 } } else ByteArray(0)
        val encoding = customEncoding(font, ids, plan, ::sid)
        val privates = font.fonts.mapIndexed { fd, f -> f.privateBytes() to routines.local(fd) }

        // offsets in output order
        val header = t.slice(0, t.u8(2))
        val nameIndex = t.slice(font.names.start, font.names.end - font.names.start)
        val offsetOps = setOf(15, 17, 18, 1236, 1237) + if (encoding == null) emptySet() else setOf(16)
        fun topDict(at: Map<Int, Int>, privateAt: Int, privateSize: Int): ByteArray {
            val out = ArrayList<ByteArray>()
            for (e in font.top) {
                val offset = at[e.op]
                if (e.op == 18 && !font.isCid) out += int5(privateSize) + int5(privateAt) + 18
                else if (e.op !in offsetOps) out += entry(e)
                else if (offset != null) out += int5(offset) + opBytes(e.op)
            }
            if (font.top.value(15) == null) out += int5(at[15] ?: 0) + 15
            return out.joined()
        }
        val topSize = writeIndex(listOf(topDict(offsetOps.associateWith { 0 } - 18, 0, 0))).size
        var at = header.size + nameIndex.size + topSize + stringIndex.size + globalSubrs.size
        val offsets = HashMap<Int, Int>()
        fun place(op: Int, bytes: ByteArray) {
            offsets[op] = at
            at += bytes.size
        }
        if (encoding != null) place(16, encoding)
        place(15, charset)
        if (font.isCid) place(1237, fdSelect)
        place(17, charStrings)
        var fdArray = ByteArray(0)
        if (font.isCid) {
            fdArray = fdArray(font.fonts, privates, at, wide = false, entry = ::entry)
            place(1236, fdArray)
        }
        val out = arrayListOf(
            header, nameIndex, writeIndex(listOf(topDict(offsets, at, privates.first().first.size))), stringIndex, globalSubrs,
            encoding ?: ByteArray(0), charset, fdSelect, charStrings, fdArray,
        )
        for ((dict, subrs) in privates) {
            out += dict
            out += subrs
        }
        return out.joined()
    }

    /** The font DICT INDEX at [at], its private DICTs following it. */
    fun fdArray(fonts: List<FontDict>, privates: List<Pair<ByteArray, ByteArray>>, at: Int, wide: Boolean, entry: (Entry) -> ByteArray): ByteArray {
        fun index(places: List<Int>) = writeIndex(
            fonts.mapIndexed { fd, f -> f.dict.map { if (it.op == 18) int5(privates[fd].first.size) + int5(places[fd]) + 18 else entry(it) }.joined() },
            wide,
        )
        var privateAt = at + index(fonts.map { 0 }).size
        return index(privates.map { (dict, subrs) -> privateAt.also { privateAt += dict.size + subrs.size } })
    }

    /** FDSelect format 3. */
    fun fdSelect(plan: FontSubsetPlan, fdOf: (Int) -> Int): ByteArray {
        val ranges = ArrayList<Pair<Int, Int>>()
        plan.oldIds.forEachIndexed { new, old ->
            val fd = fdOf(old)
            if (ranges.lastOrNull()?.second != fd) ranges += new to fd
        }
        val out = FontWriter()
        out.u8(3)
        out.u16(ranges.size)
        for ((first, fd) in ranges) {
            out.u16(first)
            out.u8(fd)
        }
        out.u16(plan.count)
        return out.toByteArray()
    }

    /** Charset format 0 or 2, whichever is smaller. */
    private fun charset(ids: List<Int>): ByteArray {
        class Run(val first: Int, var more: Int)
        val runs = ArrayList<Run>()
        for (id in ids) {
            val last = runs.lastOrNull()
            if (last != null && last.first + last.more + 1 == id) last.more++ else runs += Run(id, 0)
        }
        val out = FontWriter()
        if (runs.size * 4 < ids.size * 2) {
            out.u8(2)
            for (r in runs) {
                out.u16(r.first)
                out.u16(r.more)
            }
        } else {
            out.u8(0)
            for (id in ids) out.u16(id)
        }
        return out.toByteArray()
    }

    /**
     * A custom Encoding, cut as HarfBuzz cuts it: codes for the leading glyphs that have one, supplements whose glyph stays.
     * Null for none or a predefined one.
     */
    private fun customEncoding(font: Font, ids: IntArray, plan: FontSubsetPlan, sid: (Int) -> Int): ByteArray? {
        val t = font.t
        val at = font.top.value(16)?.firstOrNull() ?: 0
        if (font.isCid || at <= 1) return null
        val format = t.u8(at)
        val codeOf = HashMap<Int, Int>()
        var p = at + 1
        val count = t.u8(p)
        when (format and 0x7F) {
            0 -> {
                for (i in 0 until count) codeOf[i + 1] = t.u8(p + 1 + i)
                p += 1 + count
            }
            1 -> {
                var g = 1
                for (i in 0 until count) {
                    val first = t.u8(p + 1 + i * 2)
                    for (k in 0..t.u8(p + 2 + i * 2)) codeOf[g++] = first + k
                }
                p += 1 + count * 2
            }
            else -> throw FontSubsetException.Unsupported("CFF encoding format ${format and 0x7F}")
        }
        val supplements = ArrayList<Pair<Int, Int>>()
        if (format and 0x80 != 0) {
            val retained = plan.oldIds.filter { it < ids.size }.mapTo(HashSet()) { ids[it] }
            for (i in 0 until t.u8(p)) {
                val name = t.u16(p + 2 + i * 3)
                if (name in retained) supplements += t.u8(p + 1 + i * 3) to name
            }
        }
        val codes = plan.oldIds.drop(1).map { codeOf[it] }.takeWhile { it != null }.filterNotNull()
        val out = FontWriter()
        out.u8(if (supplements.isEmpty()) 0 else 0x80)
        out.u8(codes.size)
        for (c in codes) out.u8(c)
        if (supplements.isNotEmpty()) {
            out.u8(supplements.size)
            for ((code, name) in supplements) {
                out.u8(code)
                out.u16(sid(name))
            }
        }
        return out.toByteArray()
    }
}
