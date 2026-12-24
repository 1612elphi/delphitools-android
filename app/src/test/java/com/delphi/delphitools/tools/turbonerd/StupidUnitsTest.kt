package com.delphi.delphitools.tools.turbonerd

import com.delphi.delphitools.tools.turbonerd.StupidUnits.convert
import com.delphi.delphitools.tools.turbonerd.StupidUnits.format
import com.delphi.delphitools.tools.turbonerd.StupidUnits.read
import com.delphi.delphitools.tools.turbonerd.StupidUnits.step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

class StupidUnitsTest {
    private val categories = StupidUnits.parse(File("src/main/assets/stupid-units.json").readText())

    @Test
    fun table() {
        assertEquals(listOf("length", "area", "volume", "mass", "time", "speed", "energy", "power", "data", "count"), categories.map { it.key })
        for (category in categories) {
            val units = category.units
            assertEquals(category.key, units.size, units.map { it.key }.toSet().size)
            assertTrue(category.key, units.all { it.factor.isFinite() && it.factor > 0 })
            assertTrue(category.key, units.zipWithNext().all { (a, b) -> a.factor <= b.factor })
            assertTrue(units.all { category.share(it) in 0.0..1.0 })
            for (a in units) for (b in units) {
                val there = convert(1.0, a, b)
                assertTrue("${a.key} -> ${b.key}", there.isFinite() && abs(convert(there, b, a) - 1) <= 1e-12)
            }
        }
    }

    @Test
    fun formats() {
        val length = categories.first { it.key == "length" }.units
        val banana = length.first { it.key == "banana" }
        val eiffel = length.first { it.name == "Eiffel Tower" }
        assertEquals("1,833", format(convert(1.0, eiffel, banana)))
        assertEquals("1833", StupidUnits.fieldText(1.0, eiffel, banana))
        assertEquals("0.9998", format(convert(1833.0, banana, eiffel)))
        assertEquals("1,833", format(1833.33))
        assertEquals("1.00e+30", format(1e30))
        assertEquals("0", format(0.0))
        assertEquals("1.13e+12", format(1.125e12))
        assertEquals("1.00e-4", format(9.999e-5))
        assertEquals("1,235", format(1234.5))
        assertEquals("999,900,000,000", format(999_900_000_000.0))
    }

    @Test
    fun reads() {
        assertEquals(1.5, read("1,5")!!, 0.0)
        assertEquals(12.0, read("12 cats")!!, 0.0)
        assertEquals(1e30, read("1.00e+30")!!, 0.0)
        assertNull(read("abc"))
        assertNull(read("cats 12"))
        assertNull(read("1e999"))
    }

    @Test
    fun steps() {
        assertEquals("1834", step(1833.0, 1))
        assertEquals("0.2", step(0.3, -1))
        assertEquals("0", step(0.0, -1))
        assertEquals("1", step(0.9, 1))
        assertEquals(1e30, read(step(1e30, 1))!!, 0.0)
    }
}
