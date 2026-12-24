package com.delphi.delphitools.tools.colour

import com.delphi.delphitools.colour.Rgb
import com.delphi.delphitools.colour.hexText
import com.delphi.delphitools.settings.AppSettings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.util.zip.ZipInputStream

class PaletteExporterTest {
    @After
    fun reset() = AppSettings.all.forEach { it.reset() }

    @Test
    fun aseHeaderAndLength() {
        val data = PaletteExporter.ase("Hi", listOf(Rgb.black, Rgb.white)) { "x" }
        assertEquals("ASEF", String(data, 0, 4))
        assertEquals(4, ByteBuffer.wrap(data, 8, 4).int)
        // header, group, colours, end
        assertEquals(12 + 14 + 60 + 6, data.size)
    }

    @Test
    fun procreateIsAZipOfJson() {
        val zip = ZipInputStream(PaletteExporter.procreate("A \"b\"", listOf(Rgb(1.0, 0.0, 0.0))).inputStream())
        assertEquals("Swatches.json", zip.nextEntry!!.name)
        val json = zip.readBytes().decodeToString()
        assertTrue(json, json.startsWith("[{\"name\":\"A \\\"b\\\"\",\"swatches\":[{\"hue\":0.0,"))
    }

    @Test
    fun aseNamesFallBackToTheHex() {
        val data = PaletteExporter.ase("Hi", listOf(Rgb.black)) { null }
        assertTrue(String(data, Charsets.UTF_16BE).contains("#000000"))
    }

    @Test
    fun css() {
        assertEquals("/* P */\n--palette-1: #000000;", PaletteExporter.css("P", listOf(Rgb.black)))
    }

    @Test
    fun cssKeepsTheHash() {
        AppSettings.hexHash.value = false
        AppSettings.hexCase.value = "lower"
        val white = Rgb.white
        assertEquals("ffffff", white.hexText)
        assertEquals("/* P */\n--palette-1: #ffffff;", PaletteExporter.css("P", listOf(white)))
        assertEquals("--palette-1: #ffffff;", GennyState(palette = listOf(white)).css)
        assertTrue(TailwindShadesEngine.cssHex("a", listOf(white)).contains("--a-50: #ffffff;"))
        assertTrue(TailwindShadesEngine.tailwindConfig("a", listOf(white)).contains("'50': '#ffffff',"))
        val stops = listOf(GradientPaint.Stop(white, 0.0), GradientPaint.Stop(Rgb.black, 1.0))
        val linear = GradientPaint.css(GradientPaint.Shape.Linear(90.0), stops, GradientPaint.Space.Srgb)
        assertTrue(linear, linear.contains("#ffffff 0%") && linear.contains("#000000 100%"))
        assertTrue(GradientMesh.css(listOf(MeshPoint(0, 0f, 0f, white))).contains("#ffffff 0%"))
    }
}
