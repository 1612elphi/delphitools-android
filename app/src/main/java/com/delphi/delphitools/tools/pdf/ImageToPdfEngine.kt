package com.delphi.delphitools.tools.pdf

/** dt-ios ImageToPDFEngine: where each image lands on its page. */
object ImageToPdfEngine {
    data class Options(
        /** Null matches each image. */
        val paperMm: PdfSize? = null,
        val orientation: PdfPagesEngine.PageOrientation = PdfPagesEngine.PageOrientation.Auto,
        val fit: PdfPagesEngine.FitMode = PdfPagesEngine.FitMode.Contain,
        val marginMm: Double = 0.0,
        val bleed: Boolean = false,
    )

    const val BLEED_MM = 3.0

    /** [page] is the [trim] plus the bleed on each side. */
    data class Layout(val page: PdfSize, val trim: PdfRect, val area: PdfRect, val placement: PdfRect)

    /**
     * PDF points, bottom-left origin; for the preview and the build. The margin counts from the trim; with no margin the
     * area is the whole page, bleed included.
     */
    fun layout(image: PdfSize, options: Options): Layout? {
        if (image.width <= 0 || image.height <= 0) return null
        val margin = options.marginMm * PdfPagesEngine.MM_TO_POINTS
        val bleed = if (options.bleed) BLEED_MM * PdfPagesEngine.MM_TO_POINTS else 0.0
        val trim = PdfPagesEngine.pageSetup(options.paperMm, options.orientation, image, margin)
        val page = PdfSize(trim.width + bleed * 2, trim.height + bleed * 2)
        val inset = if (margin > 0) bleed + margin else 0.0
        val inner = PdfSize(maxOf(page.width - inset * 2, 1.0), maxOf(page.height - inset * 2, 1.0))
        // matched page fills bleed
        val matched = if (inset == 0.0 && bleed > 0) PdfPagesEngine.FitMode.Cover else PdfPagesEngine.FitMode.Contain
        val placement = PdfPagesEngine.fitPlacement(image, inner, if (options.paperMm == null) matched else options.fit)
        return Layout(
            page,
            PdfRect(bleed, bleed, trim.width, trim.height),
            PdfRect(inset, inset, inner.width, inner.height),
            placement.offset(inset, inset),
        )
    }

    /** Finder order: case ignored, digit runs compared as numbers. */
    val nameOrder: Comparator<String> = Comparator { a, b ->
        val x = a.lowercase()
        val y = b.lowercase()
        var i = 0
        var j = 0
        while (i < x.length && j < y.length) {
            if (x[i].isDigit() && y[j].isDigit()) {
                val si = i
                val sj = j
                while (i < x.length && x[i].isDigit()) i++
                while (j < y.length && y[j].isDigit()) j++
                val n = x.substring(si, i).trimStart('0')
                val m = y.substring(sj, j).trimStart('0')
                if (n.length != m.length) return@Comparator n.length - m.length
                val order = n.compareTo(m)
                if (order != 0) return@Comparator order
            } else {
                if (x[i] != y[j]) return@Comparator x[i] - y[j]
                i++
                j++
            }
        }
        (x.length - i) - (y.length - j)
    }

    fun <T> sortedByName(items: List<T>, ascending: Boolean, name: (T) -> String): List<T> =
        items.sortedWith(compareBy(if (ascending) nameOrder else nameOrder.reversed(), name))
}
