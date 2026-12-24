package com.delphi.delphitools.tools.typography

import com.delphi.delphitools.tools.typography.FontSubsetCff.dict
import com.delphi.delphitools.tools.typography.FontSubsetCff.index
import com.delphi.delphitools.tools.typography.FontSubsetCff.int5
import com.delphi.delphitools.tools.typography.FontSubsetCff.joined
import com.delphi.delphitools.tools.typography.FontSubsetCff.opBytes
import com.delphi.delphitools.tools.typography.FontSubsetCff.value

/**
 * CFF2 (the outlines of variable OpenType fonts) cut to the plan's glyphs: CharStrings and FDSelect rebuilt, subroutines
 * treated as in CFF, the variation store and every font DICT kept.
 */
internal object FontSubsetCff2 {
    fun subset(t: FontBytes, plan: FontSubsetPlan, check: () -> Unit = {}): ByteArray {
        if (t.u8(0) != 2) throw FontSubsetException.Unreadable()
        val headerSize = t.u8(2)
        val topEnd = headerSize + t.u16(3)
        val top = dict(t, ByteSpan(headerSize, topEnd))
        fun offset(op: Int) = top.value(op)?.firstOrNull()
        val global = index(t, topEnd, wide = true)
        val charStrings = index(t, offset(17) ?: throw FontSubsetException.Unreadable(), wide = true).items
        val fonts = index(t, offset(1236) ?: throw FontSubsetException.Unreadable(), wide = true).items.map { FontSubsetCff.FontDict(t, dict(t, it), wide = true) }
        if (fonts.isEmpty()) throw FontSubsetException.Unreadable()
        val fdSelect = offset(1237)?.let { fdSelect(t, it, charStrings.size) } ?: IntArray(charStrings.size)

        val regionCounts = ArrayList<Int>()
        var store = ByteArray(0)
        offset(24)?.let { at ->
            store = t.slice(at, 2 + t.u16(at))
            val s = at + 2
            for (i in 0 until t.fits(t.u16(s + 6), 4, s + 8)) regionCounts += t.u16(s + t.u32(s + 8 + i * 4) + 4)
        }

        val scan = FontSubsetCff.Scan(t, global, fonts.size, cff2 = true, regionCounts = regionCounts, check = check)
        for (old in plan.oldIds.drop(1)) {
            if (old >= charStrings.size) continue
            val fd = minOf(fdSelect[old], fonts.size - 1)
            scan.glyph(old, charStrings[old], fd, fonts[fd].subrs, fonts[fd].privateDict.value(22)?.firstOrNull() ?: 0)
        }
        val routines = FontSubsetCff.Routines(t, scan, global, fonts, wide = true)
        val charStringsOut = FontSubsetCff.writeIndex(
            plan.oldIds.mapIndexed { new, old -> if (new == 0 || old >= charStrings.size) ByteArray(0) else routines.glyph(old, charStrings[old]) },
            wide = true,
        )
        val globalSubrs = routines.global()
        val addsSelect = offset(1237) == null && fonts.size > 1
        val select = if (offset(1237) == null && !addsSelect) ByteArray(0) else FontSubsetCff.fdSelect(plan) { fdSelect.getOrElse(it) { 0 } }
        val privates = fonts.mapIndexed { fd, f -> f.privateBytes() to routines.local(fd) }

        // offsets in output order
        val offsetOps = setOf(17, 24, 1236, 1237)
        fun topDict(at: Map<Int, Int>): ByteArray {
            fun placed(op: Int) = at[op]?.let { int5(it) + opBytes(op) } ?: ByteArray(0)
            val entries = top.map { if (it.op in offsetOps) placed(it.op) else it.raw }
            return (if (addsSelect) entries + placed(1237) else entries).joined()
        }
        val offsets = HashMap<Int, Int>()
        var at = 0
        fun place(op: Int, bytes: ByteArray) {
            offsets[op] = at
            at += bytes.size
        }
        at = 5 + topDict(offsetOps.associateWith { 0 }).size + globalSubrs.size
        place(24, store)
        place(1237, select)
        place(17, charStringsOut)
        val fdArray = FontSubsetCff.fdArray(fonts, privates, at, wide = true) { it.raw }
        place(1236, fdArray)

        val topBytes = topDict(offsets)
        val header = FontWriter()
        header.u8(2)
        header.u8(t.u8(1))
        header.u8(5)
        header.u16(topBytes.size)
        return (listOf(header.toByteArray(), topBytes, globalSubrs, store, select, charStringsOut, fdArray) + privates.flatMap { it.toList() }).joined()
    }

    private fun fdSelect(t: FontBytes, at: Int, n: Int): IntArray {
        val fds = IntArray(n)
        val format = t.u8(at)
        when (format) {
            0 -> for (g in 0 until n) fds[g] = t.u8(at + 1 + g)
            3, 4 -> {
                val wide = format == 4
                val count = if (wide) t.u32(at + 1) else t.u16(at + 1)
                val size = if (wide) 6 else 3
                val first = at + if (wide) 5 else 3
                fun glyph(r: Int) = if (wide) t.u32(r) else t.u16(r)
                for (i in 0 until t.fits(count, size, first)) {
                    val r = first + i * size
                    val fd = if (wide) t.u16(r + 4) else t.u8(r + 2)
                    for (g in maxOf(glyph(r), 0) until minOf(glyph(r + size), n)) fds[g] = fd
                }
            }
            else -> throw FontSubsetException.Unsupported("CFF2 FDSelect format $format")
        }
        return fds
    }
}
