package com.delphi.delphitools.tools.images

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Expected values are what ImageIO reports for the same files on macOS. */
class ImageFileBlocksTest {
    private fun fixture(name: String) = javaClass.getResourceAsStream("/images/$name")!!.readBytes()

    private fun atlas(name: String): Map<String, List<AtlasRow>> = ImageAtlasReport.build(
        AtlasFacts(
            filename = name, byteCount = 0, sizeLabel = "", mimeType = null, width = null, height = null, colourModel = null,
            depth = null, hasAlpha = null, profile = null, tags = emptyMap(), xmp = null, blocks = ImageFileBlocks.read(fixture(name)),
        ),
    ).sections.associate { it.title to it.rows }

    @Test
    fun iptcAndJfif() {
        val blocks = ImageFileBlocks.read(fixture("iptc.jpg"))
        assertEquals(300.0, blocks.dpi!!, 1e-9)
        assertEquals(listOf("harbour", "Zürich"), blocks.iptc["Keywords"])
        assertEquals("Switzerland", blocks.iptc["Country/PrimaryLocationName"])
        assertEquals(39, blocks.iptc.size)
        assertEquals(listOf(1.0, 0.0, 1.0), blocks.jfif["JFIFVersion"])
        val tags = blocks.completing(mapOf("Copyright" to "own"))
        assertEquals("own", tags["Copyright"])
        assertEquals("2026:12:24 10:15:00", tags["DateTimeOriginal"])
        val sections = atlas("iptc.jpg")
        assertTrue(AtlasRow("Keywords", "harbour, Zürich") in sections.getValue("IPTC"))
        assertTrue(AtlasRow("Date Taken", "2026:12:24 10:15:00") in sections.getValue("Dates"))
        assertTrue(AtlasRow("Copyright", "(c) 2026") in sections.getValue("Camera"))
        assertTrue(AtlasRow("X Density", "300") in sections.getValue("Other"))
        assertTrue(AtlasRow("Resolution", "300 dpi") in sections.getValue("File"))
    }

    @Test
    fun pngText() {
        val blocks = ImageFileBlocks.read(fixture("text.png"))
        assertEquals("Nice é", blocks.png["Comment"])
        assertEquals("At dawn", blocks.iptc(emptyMap())["Caption/Abstract"])
        assertEquals(
            setOf(
                "Author", "Chromaticities", "Comment", "Copyright", "Description", "Disclaimer", "Gamma", "InterlaceType", "Software",
                "Source", "Title", "Warning", "XPixelsPerMeter", "YPixelsPerMeter", "sRGBIntent",
            ),
            blocks.png.keys,
        )
        val sections = atlas("text.png")
        assertTrue(AtlasRow("Software", "delphi") in sections.getValue("Camera"))
        assertTrue(AtlasRow("Gamma", "0.45455") in sections.getValue("Other"))
        assertTrue(AtlasRow("Chromaticities", "0.3127, 0.329, 0.64, 0.33, 0.3, 0.6, 0.15, 0.06") in sections.getValue("Other"))
        assertTrue(AtlasRow("Resolution", "300 dpi") in sections.getValue("File"))
        val other = ImageFileBlocks.read(fixture("intl.png")).png
        assertEquals(mapOf("InterlaceType" to 0.0, "Title" to "日本", "Author" to "small", "Description" to "größe", "PixelAspectRatio" to 0.5), other)
    }

    @Test
    fun exifExtras() {
        val tags = ExifExtras.read(fixture("lens.jpg"))
        assertEquals("L50", tags["LensModel"])
        assertEquals("S1", tags["BodySerialNumber"])
        assertEquals("mac", tags["HostComputer"])
        assertEquals("200", tags["RecommendedExposureIndex"])
        assertEquals("24, 70, 2.8, 4", ImageAtlasReport.prettyValue("lensspecification", ImageAtlasReport.raw("LensSpecification", tags["LensSpecification"]!!)))
        assertEquals("5/1", tags["GPSHPositioningError"])
        assertTrue(ExifExtras.read(fixture("iptc.jpg")).isEmpty())
        val report = MetadataStripEngine.report(fixture("lens.jpg"), tags, null).entries
        assertTrue(MetadataEntry("Lens", "L50") in report && MetadataEntry("Camera serial", "S1") in report && MetadataEntry("Lens serial", "S2") in report)
    }

    @Test
    fun cutShort() {
        for (name in listOf("iptc.jpg", "text.png", "lens.jpg")) {
            val data = fixture(name)
            for (size in 0 until data.size step 7) data.copyOf(size).let { ImageFileBlocks.read(it).png.size + ExifExtras.read(it).size }
        }
        assertTrue(ImageFileBlocks.read(byteArrayOf(1, 2, 3)).png.isEmpty())
    }

    @Test
    fun scanIgnoresStructuralTags() {
        val structural = mapOf("ColorSpace" to "1", "PixelXDimension" to "64", "Orientation" to "1", "ImageWidth" to "64")
        assertTrue(MetadataStripEngine.scan(ByteArray(0), structural).blocks.isEmpty())
        assertEquals(setOf(MetadataScan.Block.Exif), MetadataStripEngine.scan(ByteArray(0), mapOf("RecommendedExposureIndex" to "100")).blocks)
        assertEquals(setOf(MetadataScan.Block.Iptc), MetadataStripEngine.scan(fixture("iptc.jpg"), null).blocks - MetadataScan.Block.Icc)
    }
}
