package com.delphi.delphitools.colour

import com.delphi.delphitools.colour.Apca.Use
import org.junit.Assert.assertEquals
import org.junit.Test

/** dt-ios Apca.selfCheck: vectors from the web's `colour-maths-test.ts` and `contrast-checker-test.ts`. */
class ApcaTest {
    private fun grey(level: Int) = Rgb(level / 255.0, level / 255.0, level / 255.0)
    private val navy = parseHex("112233")!!
    private val ice = parseHex("DDEEFF")!!

    @Test
    fun contrastVectors() {
        val pairs = listOf(
            Triple(grey(136), Rgb.white, 63.056469930209424), Triple(Rgb.white, grey(136), -68.54146436644962),
            Triple(Rgb.black, grey(170), 58.146262578561334), Triple(grey(170), Rgb.black, -56.24113336839742),
            Triple(navy, ice, 91.66830811481631), Triple(ice, navy, -93.06770049484275),
            Triple(navy, grey(68), 8.32326136957393), Triple(grey(68), navy, -7.526878460278154),
        )
        for ((text, ground, lc) in pairs) assertEquals("${text.hex} on ${ground.hex}", lc, Apca.contrast(text, ground), 1e-9)
        assertEquals(0.0, Apca.contrast(grey(120), grey(120)), 0.0)
    }

    @Test
    fun usesAndGrades() {
        fun lit(lc: Double) = Use.entries.filter { it.isMet(lc) }
        for (sign in listOf(1, -1)) {
            assertEquals(listOf(Use.Body, Use.Large, Use.Controls, Use.Decoration), lit(75.0 * sign))
            assertEquals(listOf(Use.Large, Use.Controls, Use.Decoration), lit(74.9 * sign))
            assertEquals(emptyList<Use>(), lit(15.0 * sign))
            assertEquals(listOf(Use.Hidden), lit(14.9 * sign))
        }
        assertEquals(
            listOf(Use.Body, Use.Body, Use.Large, Use.Large, Use.Controls, Use.Decoration, null, null),
            listOf(106.0, -75.0, 74.9, 60.0, -45.0, 30.0, 29.9, 14.9).map(Apca::grade),
        )
    }

    @Test
    fun figures() {
        assertEquals(listOf("74.9", "\u221274.9", "75.0", "0.0", "0.0"), listOf(74.96, -74.96, 75.0, -0.05, 0.0).map(Apca::figure))
        val blue = parseHex("3B82F6")!!
        assertEquals("Lc 63.8", Apca.text(Apca.contrast(blue, Rgb.white)))
        assertEquals("Lc \u221237.7", Apca.text(Apca.contrast(blue, Rgb.black)))
        assertEquals("Lc \u2212107.8", Apca.text(Apca.contrast(Rgb.white, Rgb.black)))
        assertEquals("Lc \u221272.3", Apca.text(Apca.contrast(Rgb.white, grey(128))))
        assertEquals("Lc 37.1", Apca.text(Apca.contrast(Rgb.black, grey(128))))
    }
}
