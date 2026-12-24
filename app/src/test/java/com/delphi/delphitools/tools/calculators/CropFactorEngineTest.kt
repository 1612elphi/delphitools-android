package com.delphi.delphitools.tools.calculators

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class CropFactorEngineTest {
    @Test
    fun webNumbers() {
        assertEquals(0.13, WebNumber.fixed(0.125, 2), 0.0)
        assertEquals(-0.13, WebNumber.fixed(-0.125, 2), 0.0)
        assertEquals(1.0, WebNumber.fixed(1.005, 2), 0.0)
        assertEquals(8.35, WebNumber.fixed(8.345, 2), 0.0)
        assertEquals(3.0, WebNumber.fixed(2.5, 0), 0.0)
        assertEquals("2.8", WebNumber.text(2.8))
        assertEquals("22", WebNumber.text(22.0))
    }

    @Test
    fun optics() {
        assertEquals(listOf("0.79×", "1.00×", "1.29×", "1.53×", "1.61×", "2.00×", "2.73×", "3.54×"), CameraSensor.all.map { it.cropText })
        assertEquals(CameraEquivalent(50, 2.8, 1600, 38.0), CameraSensor.named("mft")!!.equivalent(25, 1.4, 400))
        assertEquals(CameraEquivalent(400, 0.95, 400, 5.2), CameraSensor.named("full")!!.equivalent(400, 0.95, 400))
    }

    @Test
    fun state() {
        val state = CropFactorState(CameraSensor.named("aps-c")!!, "zoom", 200, 4.0, 1.4)
        assertEquals(280, state.usedFocal)
        assertEquals(428, state.sensor.equivalent(280, 4.0, 400).focal)
        // primes ignore teleconverter
        val prime = state.copy(lens = "nifty")
        assertEquals(50, prime.usedFocal)
        assertEquals(1.0, prime.lensTc, 0.0)
    }

    @Test
    fun finder() {
        val phone = GeoBox(0.0, 59.0, 390.0, 390.0)
        val field = FinderGeometry.field(phone, 112.0)
        assertEquals(1112.0 / 3, field.width, 0.001)
        assertEquals(phone.midY, field.midY, 0.001)
        assertEquals(4.0 / 3, field.width / field.height, 0.001)
        val (width, height) = FinderGeometry.scene(GeoPoint(field.midX, field.midY), GeoBox(0.0, 0.0, 390.0, 449.0))
        assertTrue(field.midY - height / 2 <= 0.001 && field.midY + height / 2 >= 448.999 && width >= 390)
    }

    @Test
    fun lens() {
        for (focal in listOf(18, 19, 50, 200, 399, 400)) assertEquals(focal, LensGeometry.zoomFocal(LensGeometry.zoomPosition(focal)))
        for (input in inputs) assertEquals(input.stop == LensGeometry.NOCT, LensGeometry.draw(input).lettering != null)
        val regular = OutlinePath.parse(NoctLettering.REGULAR)
        val thin = OutlinePath.parse(NoctLettering.THIN)
        assertEquals(regular.commands, thin.commands)
        for (path in CameraBrand.entries.map { OutlinePath.parse(it.path) } + regular + thin) {
            assertEquals(path.points.size, path.commands.sumOf { OutlinePath.count(it) } * 2)
        }
    }

    /** The digest dt-ios checks against what the web's `lens-geometry.ts` draws for the same inputs. */
    @Test
    fun drawsAsTheWebDoes() {
        val text = inputs.joinToString("\n") { webText(LensGeometry.draw(it)) }
        val digest = text.toByteArray().fold(-0x340d631b7bdddcdbL) { hash, byte -> (hash xor (byte.toLong() and 0xFF)) * 0x100000001b3L }
        assertEquals("0e5d11c2de3ea12a", digest.toULong().toString(16).padStart(16, '0'))
    }

    private val inputs = buildList {
        for ((id, focal) in LensGeometry.lenses) {
            for (stop in LensGeometry.stops) add(LensInput(id, focal ?: 35, stop, width = 540.0, height = 300.0))
            for (step in 0..20) add(LensInput(id, focal ?: 35, 4.0, width = 354.0, height = 219.48, ringPosition = step / 2.0))
        }
        for (focal in LensGeometry.zoomRange) {
            add(LensInput(LensGeometry.ZOOM_ID, focal, 4.0, LensGeometry.teleconverters[focal % 3], 390.0, 241.8))
        }
    }

    private fun webText(drawing: LensDrawing): String {
        fun n(value: Double) = WebNumber.text(value)
        fun p(point: GeoPoint) = "${n(point.x)} ${n(point.y)}"
        fun box(box: GeoBox) = listOf(box.x, box.y, box.width, box.height).joinToString(" ") { n(WebNumber.fixed(it, 6)) }
        fun text(mark: LensMark): String = when (mark) {
            is LensMark.Line -> "M${p(mark.a)}L${p(mark.b)}"
            is LensMark.Rect -> "M${p(mark.a)}H${n(mark.b.x)}V${n(mark.b.y)}H${n(mark.a.x)}Z"
            is LensMark.Open -> "M" + mark.points.joinToString("L", transform = ::p)
            is LensMark.Curve -> "M${p(mark.a)}Q${p(mark.control)} ${p(mark.b)}"
            is LensMark.Slot -> {
                val r = WebNumber.places(mark.radius, 2)
                val (bottom, top) = mark.bottom to mark.top
                "M${n(bottom.x)} ${n(top.y)}V${n(bottom.y)}A$r $r 0 0 1 ${p(GeoPoint(top.x, bottom.y))}V${n(top.y)}A$r $r 0 0 1 ${p(GeoPoint(bottom.x, top.y))}Z"
            }
            is LensMark.Circle -> {
                val r = WebNumber.places(WebNumber.fixed(mark.radius, 2), 2)
                val across = WebNumber.places(WebNumber.fixed(mark.radius * 2, 2), 2)
                "M${p(mark.centre)}m-$r 0a$r $r 0 1 0 $across 0a$r $r 0 1 0 -$across 0"
            }
        }
        fun outline(path: OutlinePath): String {
            var at = 0
            return path.commands.map { command ->
                val points = List(OutlinePath.count(command)) { GeoPoint(path.points[at++], path.points[at++]) }
                command + points.joinToString(" ", transform = ::p)
            }.joinToString("")
        }
        fun marks(marks: List<LensMark>) = marks.joinToString("", transform = ::text)
        val lines = mutableListOf(drawing.name, marks(drawing.ink), marks(drawing.thin), marks(drawing.accent), marks(drawing.shade))
        lines += drawing.engravings.map {
            "${it.id} ${it.text} ${p(it.centre)} ${WebNumber.places(it.squash, 3)} ${it.upright} ${n(it.size)} ${n(it.opacity)} ${n(it.spacing)} ${it.style.name.lowercase()}"
        }
        lines += drawing.presses.map {
            when (val target = it.target) {
                is LensTarget.Focal -> "focal ${target.value} ${box(it.box)}"
                is LensTarget.Tc -> "tc ${n(target.value)} ${box(it.box)}"
            }
        }
        lines += "ring ${box(drawing.ring.box)} ${n(WebNumber.fixed(drawing.ring.step, 6))}"
        lines += drawing.ring.labels.map { "${it.first} ${n(it.second)}" }
        drawing.lettering?.let { lines += listOf(outline(it.regular), outline(it.thin), box(it.box)) }
        return lines.joinToString("\n")
    }

    @Test
    fun barrelStaysCentred() {
        for (focal in listOf(18, 70, 400)) {
            val drawing = LensGeometry.draw(LensInput(LensGeometry.ZOOM_ID, focal, 4.0, width = 540.0, height = 300.0))
            val xs = drawing.ink.filterIsInstance<LensMark.Rect>().flatMap { listOf(it.a.x, it.b.x) }
            assertTrue(abs((xs.min() + xs.max()) / 2 - 270) < 4)
            assertTrue(drawing.ring.box.x > 0 && drawing.presses.size >= 3)
        }
    }
}
