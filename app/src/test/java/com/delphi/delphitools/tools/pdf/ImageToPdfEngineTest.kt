package com.delphi.delphitools.tools.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class ImageToPdfEngineTest {
    @Test
    fun sortsLikeFinder() {
        val names = listOf("page10.png", "Page2.png", "page1.png", "cover.jpg")
        assertEquals(listOf("cover.jpg", "page1.png", "Page2.png", "page10.png"), ImageToPdfEngine.sortedByName(names, true) { it })
        assertEquals(listOf("page10.png", "Page2.png", "page1.png", "cover.jpg"), ImageToPdfEngine.sortedByName(names, false) { it })
    }

    @Test
    fun laysOutOnPaper() {
        val options = ImageToPdfEngine.Options(paperMm = PdfSize(210.0, 297.0), marginMm = 10.0)
        val layout = ImageToPdfEngine.layout(PdfSize(4000.0, 3000.0), options)!!
        assertTrue(layout.page.width > layout.page.height && layout.area.x > 28 && layout.area.contains(layout.placement))
        val matched = ImageToPdfEngine.layout(PdfSize(400.0, 300.0), ImageToPdfEngine.Options())!!
        assertEquals(PdfSize(300.0, 225.0), matched.page)
    }

    @Test
    fun writesReadablePages() {
        val out = ByteArrayOutputStream()
        val document = PdfImageDocument(out)
        val grey = PdfFilters.deflate(ByteArray(4 * 2) { 0x80.toByte() })
        document.add(PdfSize(300.0, 200.0), PdfRect(10.0, 10.0, 280.0, 180.0), PdfPicture(4, 2, grey, dct = false, grey = true, mask = grey))
        document.add(PdfSize(100.0, 100.0), PdfRect(-10.0, 0.0, 120.0, 100.0), PdfPicture(4, 2, grey, dct = false, grey = true), clip = PdfRect(0.0, 0.0, 100.0, 100.0))
        document.finish()
        val file = PdfFile(out.toByteArray())
        assertEquals(2, file.pages.size)
        assertEquals(PdfBox(0.0, 0.0, 300.0, 200.0), file.mediaBox(file.pages[0]))
        val content = String(PdfFilters.decode(file.resolve(file.pages[1].dict["Contents"]) as PdfStream)!!)
        assertTrue(content.contains("0 0 100 100 re W n"))
    }

    // dt-ios ImageToPDFEngine.selfCheck, with layouts the web's `layout()` returned
    @Test
    fun bleedsAndMatchesTheWeb() {
        val a4 = ImageToPdfEngine.Options(paperMm = PdfSize(210.0, 297.0), marginMm = 10.0)
        fun lay(width: Double, height: Double, options: ImageToPdfEngine.Options) = ImageToPdfEngine.layout(PdfSize(width, height), options)!!
        val cover = PdfPagesEngine.FitMode.Cover
        val bleed = 3 * 72 / 25.4
        val plain = lay(3000.0, 4000.0, a4)
        val bled = lay(3000.0, 4000.0, a4.copy(bleed = true))
        assertEquals(plain.page.width + bleed * 2, bled.page.width, 0.0)
        assertEquals(0.0, plain.trim.x, 0.0)
        assertEquals(PdfRect(bleed, bleed, plain.page.width, plain.page.height), bled.trim)
        assertEquals(plain.area.x, bled.area.x - bleed, 0.005)
        val over = lay(4000.0, 1000.0, a4.copy(fit = cover))
        assertTrue(over.placement.width > over.area.width)

        val match = a4.copy(paperMm = null, marginMm = 0.0, bleed = true)
        val vectors = listOf(
            lay(4000.0, 3000.0, a4.copy(fit = cover, marginMm = 0.0, bleed = true)) to
                listOf(858.8976, 612.2835, 8.5039, 8.5039, 841.8898, 595.2756, 0.0, 0.0, 858.8976, 612.2835, 0.0, -15.9449, 858.8976, 644.1732),
            lay(3000.0, 4000.0, a4.copy(marginMm = 12.0, bleed = true)) to
                listOf(612.2835, 858.8976, 8.5039, 8.5039, 595.2756, 841.8898, 42.5197, 42.5197, 527.2441, 773.8583, 42.5197, 77.9528, 527.2441, 702.9921),
            lay(400.0, 200.0, match) to
                listOf(317.0079, 167.0079, 8.5039, 8.5039, 300.0, 150.0, 0.0, 0.0, 317.0079, 167.0079, -8.5039, 0.0, 334.0157, 167.0079),
            lay(400.0, 200.0, match.copy(marginMm = 5.0)) to
                listOf(345.3543, 195.3543, 8.5039, 8.5039, 328.3465, 178.3465, 22.6772, 22.6772, 300.0, 150.0, 22.6772, 22.6772, 300.0, 150.0),
            lay(1000.0, 1000.0, a4.copy(fit = PdfPagesEngine.FitMode.Stretch, marginMm = 30.0)) to
                listOf(595.2756, 841.8898, 0.0, 0.0, 595.2756, 841.8898, 85.0394, 85.0394, 425.1969, 671.811, 85.0394, 85.0394, 425.1969, 671.811),
        )
        for ((layout, web) in vectors) {
            val ours = listOf(layout.page.width, layout.page.height) +
                listOf(layout.trim, layout.area, layout.placement).flatMap { listOf(it.x, it.y, it.width, it.height) }
            ours.zip(web).forEach { (a, b) -> assertEquals(b, a, 0.001) }
        }
    }

    @Test
    fun writesTrimAndBleedBoxes() {
        val out = ByteArrayOutputStream()
        val document = PdfImageDocument(out)
        val grey = PdfFilters.deflate(ByteArray(4 * 2))
        val whole = PdfRect(0.0, 0.0, 300.0, 200.0)
        document.add(PdfSize(300.0, 200.0), whole, PdfPicture(4, 2, grey, dct = false, grey = true), trim = PdfRect(8.5, 8.5, 283.0, 183.0))
        document.add(PdfSize(300.0, 200.0), whole, PdfPicture(4, 2, grey, dct = false, grey = true))
        document.finish()
        val file = PdfFile(out.toByteArray())
        fun box(page: Int, name: String) = (file.pages[page].dict[name] as? List<*>)?.map { (it as Number).toDouble() }
        assertEquals(listOf(8.5, 8.5, 291.5, 191.5), box(0, "TrimBox"))
        assertEquals(listOf(0.0, 0.0, 300.0, 200.0), box(0, "BleedBox"))
        assertEquals(null, box(1, "TrimBox"))
    }
}
