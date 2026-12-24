package com.delphi.delphitools.tools.typography

/** One OpenType table or subtable on its way out: its bytes, and offsets to other objects, counted from its own start. */
internal class OtNode(bytes: ByteArray = ByteArray(0)) {
    class Link(val at: Int, val wide: Boolean, val node: OtNode)

    val w = FontWriter(bytes)
    val links = ArrayList<Link>()

    fun u16(v: Int) = w.u16(v)
    fun u32(v: Int) = w.u32(v)
    fun append(bytes: ByteArray) = w.append(bytes)

    /** A 16-bit offset to [node], or 0 when there is none. */
    fun offset16(node: OtNode?) {
        if (node != null) links += Link(w.size, false, node)
        w.u16(0)
    }

    /** A 32-bit offset; the target is laid out after everything 16-bit offsets reach, so it never pushes those out of range. */
    fun offset32(node: OtNode?) {
        if (node != null) links += Link(w.size, true, node)
        w.u32(0)
    }
}

/** dt-ios OTPacker: lays an object graph out as one table, equal objects shared, every object after the ones that point at it. */
internal object OtPacker {
    private class Key(val bytes: ByteArray, val links: List<Int>) {
        private val hash = bytes.contentHashCode() * 31 + links.hashCode()

        override fun hashCode() = hash
        override fun equals(other: Any?) = other is Key && other.hash == hash && other.links == links && other.bytes.contentEquals(bytes)
    }

    private class Fixup(val at: Int, val from: Int, val target: OtNode)

    /** The nodes one space's 16-bit offsets reach, equal ones merged, parents before children, siblings in order. */
    private class Space(root: OtNode, private val wideIds: HashMap<OtNode, Int>) {
        private val canonical = HashMap<OtNode, OtNode>()
        private val byKey = HashMap<Key, OtNode>()
        private val ids = HashMap<OtNode, Int>()
        val order: List<OtNode>

        init {
            val top = canon(root)
            val seen = HashSet<OtNode>()
            val post = ArrayList<OtNode>()
            fun visit(node: OtNode) {
                if (!seen.add(node)) return
                for (link in node.links.asReversed()) if (!link.wide) visit(canonical.getValue(link.node))
                post += node
            }
            visit(top)
            order = post.asReversed()
        }

        fun of(node: OtNode) = canonical.getValue(node)

        private fun canon(node: OtNode): OtNode {
            canonical[node]?.let { return it }
            val links = ArrayList<Int>(node.links.size * 3)
            for (link in node.links) {
                links += link.at
                links += if (link.wide) 1 else 0
                links += if (link.wide) wideIds.getOrPut(link.node) { -wideIds.size - 1 } else ids.getValue(canon(link.node))
            }
            val chosen = byKey.getOrPut(Key(node.w.toByteArray(), links)) { node }
            ids.getOrPut(chosen) { ids.size }
            canonical[node] = chosen
            return chosen
        }
    }

    fun pack(root: OtNode): ByteArray {
        val out = FontWriter()
        val spaceStart = HashMap<OtNode, Int>()
        val wideIds = HashMap<OtNode, Int>()
        val wideFixups = ArrayList<Fixup>()
        val spaces = arrayListOf(root)
        val queued = hashSetOf(root)
        var next = 0
        while (next < spaces.size) {
            val root16 = spaces[next++]
            val space = Space(root16, wideIds)
            spaceStart[root16] = out.size
            val placed = HashMap<OtNode, Int>()
            val fixups = ArrayList<Fixup>()
            for (node in space.order) {
                val start = out.size
                placed[node] = start
                out.append(node.w.toByteArray())
                for (link in node.links) {
                    if (link.wide) {
                        wideFixups += Fixup(start + link.at, start, link.node)
                        if (queued.add(link.node)) spaces += link.node
                    } else {
                        fixups += Fixup(start + link.at, start, space.of(link.node))
                    }
                }
            }
            for (fix in fixups) {
                val offset = placed.getValue(fix.target) - fix.from
                if (offset !in 0..0xFFFF) throw FontSubsetException.TooLarge()
                out.set16(fix.at, offset)
            }
        }
        for (fix in wideFixups) out.set32(fix.at, spaceStart.getValue(fix.target) - fix.from)
        return out.toByteArray()
    }
}
