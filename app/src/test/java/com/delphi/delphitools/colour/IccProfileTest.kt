package com.delphi.delphitools.colour

import com.delphi.delphitools.tools.colour.ColourManagement
import com.delphi.delphitools.tools.colour.ColourManagement.Press
import com.delphi.delphitools.tools.colour.ColourManagement.Working
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.sqrt

class IccProfileTest {
    private fun bytes(press: Press) = File("src/main/assets/icc/${press.file}").readBytes()

    @Before
    fun load() = Press.entries.forEach { press -> press.load { bytes(press) } }

    /** Rows of CGColor.converted(to:intent:options:) with the same profiles on macOS: direction, space, press, from, to. */
    @Test
    fun matchesCoreGraphics() {
        val largest = HashMap<String, Double>()
        File("src/test/resources/colour/icc-reference.txt").forEachLine { line ->
            val row = line.split(' ')
            val management = ColourManagement(Working.entries.first { it.key == row[1] })
            val press = Press.entries.first { it.key == row[2] }
            val numbers = row.drop(3).map(String::toDouble)
            val (converted, expected) = if (row[0] == "out") {
                management.cmyk(Rgb(numbers[0], numbers[1], numbers[2]), press)!!.toList() to numbers.drop(3)
            } else {
                management.colourFromCmyk(numbers.take(4).toDoubleArray(), press)!!.let { listOf(it.r, it.g, it.b) } to numbers.drop(4)
            }
            val difference = converted.zip(expected).maxOf { (a, b) -> abs(a - b) }
            largest.merge("${row[0]} ${row[2]}", difference, ::maxOf)
        }
        println("largest ICC difference: $largest")
        assertEquals(4, largest.size)
        largest.forEach { (name, difference) -> assertTrue("$name $difference", difference < 0.001) }
    }

    @Test
    fun selfCheck() {
        val cyan = ColourManagement().colourFromCmyk(doubleArrayOf(1.0, 0.0, 0.0, 0.0), Press.FOGRA39)!!
        // photoshop: c100 = 0,160,227
        assertEquals(160.0, cyan.g * 255, 2.0)
        assertEquals(227.0, cyan.b * 255, 2.0)
        for (press in Press.entries) {
            val management = ColourManagement(cmykIn = press, cmykOut = press)
            val paper = management.colourFromCmyk(DoubleArray(4))!!
            assertTrue(press.title, paper.r > 0.97 && paper.g > 0.97 && paper.b > 0.97)
            assertTrue(press.title, management.cmyk(Rgb.black)!![3] > 0.6)
            val tan = parseHex("8A6F4E")!!
            val back = management.colourFromCmyk(management.cmyk(tan)!!)!!
            val distance = sqrt(management.lab(back).zip(management.lab(tan)).sumOf { (a, b) -> (a - b) * (a - b) })
            assertTrue("${press.title} $distance", distance < 3)
        }
    }

    @Test
    fun rejectsDamagedFiles() {
        val whole = bytes(Press.GRACOL2013)
        for (length in listOf(0, 40, 131, 400, 600_000, 1_800_000)) {
            assertThrows(IccFormatException::class.java) { IccProfile(whole.copyOf(length)) }
        }
        assertThrows(IccFormatException::class.java) { IccProfile(ByteArray(4096)) }
    }
}
