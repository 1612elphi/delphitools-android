package com.delphi.delphitools.tools.calculators

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin

/** Numbers rounded and written as the web's JavaScript does it. */
object WebNumber {
    /** `Number(value.toFixed(places))`: ties go away from zero, judged on the exact value. */
    fun fixed(value: Double, places: Int): Double {
        val power = 10.0.pow(places)
        val scaled = abs(value) * power
        val whole = floor(scaled)
        val part = scaled - whole
        val rounded = if (abs(part - 0.5) < 1e-6) {
            BigDecimal(abs(value)).setScale(places, RoundingMode.HALF_UP).toDouble()
        } else {
            (if (part > 0.5) whole + 1 else whole) / power
        }
        return if (value < 0) -rounded else rounded
    }

    /** `Math.round` */
    fun round(value: Double): Int = floor(value + 0.5).toInt()

    /** `String(value)`, never with an exponent. */
    fun text(value: Double): String =
        if (value == Math.rint(value) && abs(value) < 1e15) value.toLong().toString() else BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()

    fun places(value: Double, places: Int): String = String.format(Locale.ROOT, "%.${places}f", value)
}

data class GeoPoint(val x: Double, val y: Double)

data class GeoBox(val x: Double, val y: Double, val width: Double, val height: Double) {
    val midX get() = x + width / 2
    val midY get() = y + height / 2
    val maxX get() = x + width
    val maxY get() = y + height

    fun contains(px: Double, py: Double) = px >= x && px < maxX && py >= y && py < maxY

    /** Negative amounts widen. */
    fun inset(dx: Double, dy: Double) = GeoBox(x + dx, y + dy, width - dx * 2, height - dy * 2)
}

data class CameraSystem(val brand: CameraBrand, val code: String) {
    val name get() = "${brand.title} $code"
}

/** [angle] is horizontal, in degrees. */
data class CameraEquivalent(val focal: Int, val aperture: Double, val iso: Int, val angle: Double)

/** The web's `crop-factor/optics.ts`; [width] and [height] in mm. */
class CameraSensor private constructor(val id: String, val name: String, val width: Double, val height: Double, val systems: List<CameraSystem>) {
    /** Against the diagonal of 36 x 24 mm, as shown, so the readouts agree with it. */
    val crop = WebNumber.fixed(hypot(36.0, 24.0) / hypot(width, height), 2)
    val cropText = WebNumber.places(crop, 2) + "×"

    /** What gives the same picture on full frame. */
    fun equivalent(focal: Int, aperture: Double, iso: Int) = CameraEquivalent(
        focal = WebNumber.round(focal * crop),
        aperture = short(aperture * crop),
        iso = WebNumber.round(iso * (crop * crop) / 10) * 10,
        angle = short(2 * atan(width / (2.0 * focal)) * 180 / PI),
    )

    companion object {
        /** The finder's full field, mm. */
        const val FIELD_WIDTH = 44.0
        const val FIELD_HEIGHT = 33.0

        private fun sensor(id: String, name: String, width: Double, height: Double, vararg systems: Pair<CameraBrand, String>) =
            CameraSensor(id, name, width, height, systems.map { CameraSystem(it.first, it.second) })

        val all = listOf(
            sensor("medium", "Medium Format", 43.8, 32.9, CameraBrand.Hasselblad to "X", CameraBrand.Fujifilm to "GFX"),
            sensor(
                "full", "Full Frame", 36.0, 24.0,
                CameraBrand.Nikon to "FX", CameraBrand.Sony to "FE", CameraBrand.Canon to "RF", CameraBrand.Leica to "M", CameraBrand.Panasonic to "L",
            ),
            sensor("aps-h", "APS-H", 27.9, 18.6, CameraBrand.Canon to "EF"),
            sensor("aps-c", "APS-C", 23.5, 15.6, CameraBrand.Nikon to "DX", CameraBrand.Fujifilm to "X", CameraBrand.Sony to "E"),
            sensor("aps-c-canon", "Canon-style APS-C", 22.3, 14.9, CameraBrand.Canon to "RF-S"),
            sensor("mft", "Micro Four Thirds", 17.3, 13.0, CameraBrand.Om to "MFT", CameraBrand.Panasonic to "MFT"),
            sensor("one-inch", "1\"", 13.2, 8.8, CameraBrand.Nikon to "CX", CameraBrand.Sony to "RX"),
            sensor("phone", "1/1.28\"", 9.8, 7.3, CameraBrand.Apple to "Main"),
        )

        fun named(id: String): CameraSensor? = all.firstOrNull { it.id == id }

        /** One place under 10, two under 1. */
        private fun short(value: Double) = WebNumber.fixed(value, if (value >= 10) 0 else if (value >= 1) 1 else 2)
    }
}

/** dt-ios CropFactorState: [focal] and [tc] are the zoom's own. */
data class CropFactorState(
    val sensor: CameraSensor = CameraSensor.named("mft")!!,
    val lens: String = "gon",
    val focal: Int = 35,
    val stop: Double = 2.8,
    val tc: Double = 1.0,
) {
    val isZoom get() = lens == LensGeometry.ZOOM_ID

    /** Of the lens itself, without the teleconverter. */
    val lensFocal get() = LensGeometry.lenses.first { it.first == lens }.second ?: focal
    val lensTc get() = if (isZoom) tc else 1.0
    val usedFocal get() = WebNumber.round(lensFocal * lensTc)
}

/** An outline written in absolute `M`, `L`, `C` and `Z`; [points] holds the x, y pairs of all [commands] in order. */
class OutlinePath private constructor(val commands: String, val points: DoubleArray) {
    fun mapped(place: (Double, Double) -> GeoPoint): OutlinePath {
        val next = DoubleArray(points.size)
        for (i in points.indices step 2) place(points[i], points[i + 1]).let { next[i] = it.x; next[i + 1] = it.y }
        return OutlinePath(commands, next)
    }

    companion object {
        private val token = Regex("[MLCZ]|[^MLCZ ]+")

        fun parse(text: String): OutlinePath {
            val commands = StringBuilder()
            val numbers = ArrayList<Double>()
            for (match in token.findAll(text)) {
                val word = match.value
                if (word[0] in "MLCZ") commands.append(word) else numbers += word.toDouble()
            }
            return OutlinePath(commands.toString(), numbers.toDoubleArray())
        }

        /** How many points a command takes. */
        fun count(command: Char) = when (command) {
            'M', 'L' -> 1
            'C' -> 3
            else -> 0
        }
    }
}

data class LensInput(
    val lens: String,
    /** Of the lens itself, without the teleconverter. */
    val focal: Int,
    val stop: Double,
    val tc: Double = 1.0,
    val width: Double,
    val height: Double,
    /** Between two stops while the ring is dragged. */
    val ringPosition: Double? = null,
)

sealed interface LensMark {
    data class Line(val a: GeoPoint, val b: GeoPoint) : LensMark
    data class Rect(val a: GeoPoint, val b: GeoPoint) : LensMark
    data class Open(val points: List<GeoPoint>) : LensMark
    data class Curve(val a: GeoPoint, val control: GeoPoint, val b: GeoPoint) : LensMark

    /** A vertical slot from its bottom left corner to its top right one, with half-round ends. */
    data class Slot(val bottom: GeoPoint, val top: GeoPoint, val radius: Double) : LensMark
    data class Circle(val centre: GeoPoint, val radius: Double) : LensMark
}

enum class EngravingStyle { Plain, Selected, Bold, Name, Spec, Noct }

/** [squash] is the height of the text on the barrel's curve; [upright] text reads upwards. */
data class LensEngraving(
    val id: String,
    val text: String,
    val centre: GeoPoint,
    val squash: Double,
    val upright: Boolean,
    val size: Double,
    val opacity: Double,
    val spacing: Double,
    val style: EngravingStyle,
)

sealed interface LensTarget {
    data class Focal(val value: Int) : LensTarget
    data class Tc(val value: Double) : LensTarget
}

data class LensPress(val target: LensTarget, val box: GeoBox)

/** The aperture ring: [step] is the travel from one stop to the next, [labels] the index and y of each number in view. */
data class LensRing(val box: GeoBox = GeoBox(0.0, 0.0, 0.0, 0.0), val step: Double = 1.0, val labels: List<Pair<Int, Double>> = emptyList())

class LensLettering(val regular: OutlinePath, val thin: OutlinePath, val box: GeoBox)

class LensDrawing(val name: String) {
    val ink = mutableListOf<LensMark>()
    val thin = mutableListOf<LensMark>()
    val accent = mutableListOf<LensMark>()
    val shade = mutableListOf<LensMark>()
    val engravings = mutableListOf<LensEngraving>()
    val presses = mutableListOf<LensPress>()
    var ring = LensRing()
    var lettering: LensLettering? = null
}

/** The web's `crop-factor/lens-geometry.ts`: a side view of the lens, mount on the left, in the drawing's dp. */
object LensGeometry {
    const val NOCT = 0.95
    const val ZOOM_ID = "zoom"
    val stops = listOf(NOCT, 1.2, 1.4, 2.0, 2.8, 4.0, 5.6, 8.0, 11.0, 16.0, 22.0)
    val teleconverters = listOf(1.0, 1.4, 2.0)
    val zoomRange = 18..400
    private val zoomMarks = listOf(18, 24, 35, 50, 70, 100, 135, 200, 300, 400)

    /** In mm: length, body radius, front ring radius. */
    private class Prime(val id: String, val name: String, val focal: Int, val length: Double, val radius: Double, val front: Double, val hood: Boolean = false)

    private val primes = listOf(
        Prime("gon", "DELPHIGON", 16, 88.0, 37.0, 37.0, hood = true),
        Prime("flex", "DELPHIFLEX", 24, 96.0, 39.0, 41.0),
        Prime("street", "DELPHISTREET", 35, 62.0, 33.0, 33.0),
        Prime("nifty", "DELPHINIFTY", 50, 56.0, 34.0, 34.0),
        Prime("bokeh", "DELPHIBOKEH", 85, 110.0, 46.0, 48.0),
    )

    private const val ZOOM_RADIUS = 38.0
    private const val ZOOM_LENGTH = 112.0
    private const val ZOOM_TRAVEL = 70.0

    /** Id and focal length; null for the zoom. */
    val lenses: List<Pair<String, Int?>> = primes.map { it.id to it.focal } + (ZOOM_ID to null)

    // logarithmic focal spacing
    private val zoomRatio = zoomRange.last.toDouble() / zoomRange.first

    fun zoomPosition(focal: Int): Double = ln(focal.toDouble() / zoomRange.first) / ln(zoomRatio)

    fun zoomFocal(position: Double): Int = WebNumber.round(zoomRange.first * zoomRatio.pow(position))

    private enum class Kind { Front, Inner, Zoom, Distance, Focus, Name, Aperture, Tc, Mount }

    /** [a]..[b] along the axis from the front, [r] the radius. */
    private class Section(val kind: Kind, val a: Double, val b: Double, val r: Double)

    private fun zoomSections(e: Double): List<Section> {
        val r = ZOOM_RADIUS
        return listOfNotNull(
            Section(Kind.Front, 0.0, 10.0, r),
            if (e > 0.5) Section(Kind.Inner, 10.0, 10 + e, r - 4) else null,
            Section(Kind.Zoom, 10 + e, 34 + e, r),
            Section(Kind.Distance, 34 + e, 42 + e, r - 1),
            Section(Kind.Focus, 42 + e, 58 + e, r - 1),
            Section(Kind.Name, 58 + e, 76 + e, r),
            Section(Kind.Aperture, 76 + e, 90 + e, r - 2),
            Section(Kind.Tc, 90 + e, 104 + e, r),
            Section(Kind.Mount, 104 + e, ZOOM_LENGTH + e, 27.0),
        )
    }

    private fun primeSections(prime: Prime): List<Section> {
        val body = prime.length - 8
        val r = prime.radius
        fun at(share: Double) = WebNumber.round(body * share * 10) / 10.0
        return listOfNotNull(
            if (prime.hood) null else Section(Kind.Front, 0.0, at(0.12), prime.front),
            Section(Kind.Distance, if (prime.hood) 10.0 else at(0.12), at(0.24), r),
            Section(Kind.Focus, at(0.24), at(0.5), r),
            Section(Kind.Name, at(0.5), at(0.76), r - 1),
            Section(Kind.Aperture, at(0.76), body, r - 2),
            Section(Kind.Mount, body, prime.length, 27.0),
        )
    }

    /** dp; labels never get smaller than this. */
    private const val MIN_TEXT = 10.0

    private val regular by lazy { OutlinePath.parse(NoctLettering.REGULAR) }
    private val thin by lazy { OutlinePath.parse(NoctLettering.THIN) }

    /** The scale fits the lens fully extended. */
    fun draw(input: LensInput): LensDrawing = Pen(input).apply { run() }.out

    private class RingMark(val index: Int, val squash: Double, val y: Double)

    /** `lens-geometry.ts`'s closures over one drawing. */
    private class Pen(val input: LensInput) {
        val prime = primes.firstOrNull { it.id == input.lens }
        val hood = prime?.hood ?: false
        val sections: List<Section>
        val spec = "${prime?.focal?.toString() ?: "${zoomRange.first}-${zoomRange.last}"}mm 1:$NOCT"
        val k: Double
        val middle: Double
        val out = LensDrawing(prime?.name ?: "DELPHIZOOM")

        init {
            val extended = if (prime == null) ZOOM_TRAVEL * zoomPosition(input.focal) else 0.0
            sections = prime?.let(::primeSections) ?: zoomSections(extended)
            val length = prime?.length ?: (ZOOM_LENGTH + extended)
            val longest = prime?.length ?: (ZOOM_LENGTH + ZOOM_TRAVEL)
            val start = if (hood) -8.0 else -2.0
            val widest = maxOf(sections.maxOf { it.r }, if (hood) 44.0 else 0.0)
            k = minOf(input.width / (longest + 3 - start), input.height / (2 * (widest + 3))) * 0.96
            middle = (start + length + 3) / 2
        }

        fun x(d: Double) = WebNumber.fixed(input.width / 2 - (d - middle) * k, 2)
        fun y(y: Double) = WebNumber.fixed(input.height / 2 - y * k, 2)
        fun at(d: Double, r: Double) = GeoPoint(x(d), y(r))

        fun line(d1: Double, y1: Double, d2: Double, y2: Double) = LensMark.Line(at(d1, y1), at(d2, y2))
        fun rect(d1: Double, y1: Double, d2: Double, y2: Double) = LensMark.Rect(at(d1, y1), at(d2, y2))

        fun engrave(
            id: String, text: String, d: Double, y: Double, size: Double, squash: Double = 1.0, upright: Boolean = false,
            opacity: Double = 1.0, spacing: Double = 0.0, minimum: Double = MIN_TEXT, style: EngravingStyle = EngravingStyle.Plain,
        ) {
            out.engravings += LensEngraving(
                id, text, at(d, y), WebNumber.fixed(squash, 3), upright,
                WebNumber.fixed(maxOf(size * k, minimum), 2), WebNumber.fixed(opacity, 3), WebNumber.fixed(spacing * k, 2), style,
            )
        }

        fun band(a: Double, b: Double, top: Double, tall: Double) = GeoBox(x(b), top, x(a) - x(b), tall)

        /** Marks on a cylinder: equal arcs, foreshortened towards the edges. */
        fun around(s: Section, count: Int, position: Double, step: Double) = (0 until count).mapNotNull { index ->
            val angle = (index - position) * step / s.r
            val squash = cos(angle)
            if (abs(angle) < PI / 2 && squash >= 0.22) RingMark(index, squash, s.r * sin(angle)) else null
        }

        fun engraveMark(id: String, text: String, mark: RingMark, d: Double, size: Double, selected: Boolean) = engrave(
            id + text, text, d, mark.y, size, squash = mark.squash,
            opacity = if (selected) 1.0 else 0.55 + 0.45 * mark.squash, style = if (selected) EngravingStyle.Selected else EngravingStyle.Plain,
        )

        fun ribs(s: Section, from: Double, to: Double, pitch: Double) {
            val turn = pitch / s.r
            var angle = -PI / 2 + turn / 2
            while (angle < PI / 2) {
                val y = s.r * sin(angle)
                out.thin += line(from, y, to, y)
                angle += turn
            }
        }

        fun run() {
            if (hood) {
                out.ink += LensMark.Open(listOf(at(10.0, 38.0), at(-6.0, 44.0), at(-6.0, -44.0), at(10.0, -38.0)))
                out.thin += LensMark.Curve(at(-6.0, 30.0), at(6.0, 0.0), at(-6.0, -30.0))
                out.thin += line(-6.0, 41.0, 8.0, 37.4)
                out.thin += line(-6.0, -41.0, 8.0, -37.4)
            }
            for (s in sections) {
                out.ink += rect(s.a, s.r, s.b, -s.r)
                when (s.kind) {
                    Kind.Front -> for (d in listOf(s.a + 0.7, s.a + 1.4, s.a + 2.1, s.b - 1.2)) out.thin += line(d, s.r, d, -s.r)
                    Kind.Inner -> {
                        out.thin += line(s.a + 1.5, s.r, s.a + 1.5, -s.r)
                        out.thin += line(s.a, s.r - 1.2, s.b, s.r - 1.2)
                        out.thin += line(s.a, -s.r + 1.2, s.b, -s.r + 1.2)
                    }
                    Kind.Zoom -> zoom(s)
                    Kind.Distance -> {}
                    Kind.Focus -> ribs(s, s.a + 1, s.b - 1, 1.6)
                    Kind.Name -> name(s)
                    Kind.Aperture -> aperture(s)
                    Kind.Tc -> teleconverter(s)
                    Kind.Mount -> mount(s)
                }
            }
        }

        private fun zoom(s: Section) {
            val split = s.a + (s.b - s.a) * 0.55
            ribs(s, s.a + 1, split - 0.8, 2.2)
            out.ink += line(split, s.r, split, -s.r)
            val size = maxOf(2.6, MIN_TEXT / k)
            for (mark in around(s, zoomMarks.size, zoomPosition(input.focal) * (zoomMarks.size - 1), maxOf(5.2, size * 1.25))) {
                val focal = zoomMarks[mark.index]
                engraveMark("focal-", focal.toString(), mark, (split + s.b) / 2, size, focal == input.focal)
                if (mark.squash <= 0.45) continue
                val tall = size * k * mark.squash + 4
                out.presses += LensPress(LensTarget.Focal(focal), band(split, s.b, y(mark.y) - tall / 2, tall))
            }
        }

        private fun name(s: Section) {
            val band = s.b - s.a
            val noct = input.stop == NOCT
            val size = minOf(band * 0.34, s.r * 1.5 / (out.name.length * 0.66), 4.6)
            val specSize = minOf(size * 0.62, s.r * 1.4 / (spec.length * 0.6))
            val plain = if (noct) 0.0 else 1.0
            engrave("name", out.name, s.a + band * 0.3, 0.0, size, upright = true, opacity = plain, spacing = size * 0.12, style = EngravingStyle.Name)
            engrave("spec", spec, s.a + band * 0.64, 0.0, specSize, upright = true, opacity = plain, minimum = MIN_TEXT * 0.85, style = EngravingStyle.Spec)
            engrave("noct", "f/$NOCT", s.a + band * 0.78, 0.0, maxOf(specSize, size * 0.7), upright = true, opacity = 1 - plain, style = EngravingStyle.Noct)
            if (noct) {
                out.lettering = lettering(
                    s.a + band * 0.38,
                    minOf(band * 0.36, s.r * 1.3 / (NoctLettering.WIDTH / 100), maxOf(4.2, MIN_TEXT * 1.7 / k)),
                )
            }
            for (y in listOf(s.r - 2.4, -s.r + 2.4)) out.thin += line(s.a + 1, y, s.b - 1, y)
        }

        private fun aperture(s: Section) {
            val size = maxOf(2.5, MIN_TEXT / k)
            val step = maxOf(4.6, size * 1.25)
            val marks = around(s, stops.size, input.ringPosition ?: stops.indexOf(input.stop).toDouble(), step)
            for (mark in marks) {
                engraveMark("stop-", WebNumber.text(stops[mark.index]), mark, (s.a + s.b) / 2, size, stops[mark.index] == input.stop)
            }
            out.ring = LensRing(band(s.a, s.b, y(s.r), y(-s.r) - y(s.r)), step * k, marks.map { it.index to y(it.y) })
            var angle = -1.3
            while (angle <= 1.3) {
                val y = s.r * sin(angle)
                out.thin += line(s.b - 1.4, y, s.b - 0.4, y)
                angle += 0.26
            }
        }

        private fun teleconverter(s: Section) {
            val size = maxOf(2.2, MIN_TEXT * 0.85 / k)
            val pitch = maxOf(5.5, size * 1.5)
            val centre = (s.a + s.b) / 2
            val from = centre - 2
            val to = centre + 2
            val half = pitch + 3
            val slot = LensMark.Slot(at(from, 2 - half), at(to, half - 2), WebNumber.fixed(2 * k, 2))
            out.ink += slot
            out.shade += slot
            fun place(value: Double) = (1 - teleconverters.indexOf(value)) * pitch
            val thumb = place(input.tc)
            out.ink += rect(from + 0.5, thumb + 2.2, to - 0.5, thumb - 2.2)
            for (offset in listOf(-0.9, 0.0, 0.9)) out.accent += line(from + 1.1, thumb + offset, to - 1.1, thumb + offset)
            val minimum = MIN_TEXT * 0.85
            engrave("tc", "TC", centre, half + size * 1.7, size, minimum = minimum, style = EngravingStyle.Bold)
            engrave("tc-value", tcText(input.tc), centre, -half - size * 1.7, size, minimum = minimum, style = EngravingStyle.Selected)
            for (value in teleconverters) out.presses += LensPress(LensTarget.Tc(value), band(s.a, s.b, y(place(value)) - pitch * k / 2, pitch * k))
        }

        private fun mount(s: Section) {
            out.thin += line(s.a + 2, s.r, s.a + 2, -s.r)
            out.ink += rect(s.b - 2.5, s.r, s.b, s.r - 5)
            out.ink += rect(s.b - 2.5, 5 - s.r, s.b, -s.r)
            out.ink += rect(s.b, 22.0, s.b + 1.2, -22.0)
            out.accent += LensMark.Circle(at(s.a + 4.4, s.r - 3), k)
        }

        /** Reads upwards, like the engraved name. */
        private fun lettering(d: Double, tall: Double): LensLettering {
            val scale = tall / 100
            fun place(path: OutlinePath) = path.mapped { px, py -> GeoPoint(x(d + py * scale), y(px * scale)) }
            val regular = place(LensGeometry.regular)
            val thin = place(LensGeometry.thin)
            val all = regular.points + thin.points
            val xs = all.filterIndexed { i, _ -> i % 2 == 0 }
            val ys = all.filterIndexed { i, _ -> i % 2 == 1 }
            val left = xs.min() - 2
            val top = ys.min() - 2
            return LensLettering(regular, thin, GeoBox(left, top, xs.max() + 2 - left, ys.max() + 2 - top))
        }
    }

    fun tcText(value: Double) = WebNumber.places(value, 1) + "×"
}

/** dt-ios CropFactorFinder's layout, in any one unit. */
object FinderGeometry {
    /** The photograph fills the field at this focal length. */
    const val WIDEST = 16.0

    /** Each crop is the centre 1/n of the photograph, up to 2048 px wide. */
    val crops = listOf(1, 2, 4, 8)
    private const val PHOTO_ASPECT = 2048.0 / 1957

    /** 44 x 33 mm, with [readouts] in all kept free above and below. */
    fun field(area: GeoBox, readouts: Double): GeoBox {
        val width = maxOf(0.0, minOf(area.width, (area.height - readouts) * 4 / 3))
        return GeoBox(area.midX - width / 2, area.midY - width * 3 / 8, width, width * 3 / 4)
    }

    /** The photograph's shape, centred on [centre] and covering [bounds]: width and height. */
    fun scene(centre: GeoPoint, bounds: GeoBox): Pair<Double, Double> {
        val across = 2 * maxOf(centre.x - bounds.x, bounds.maxX - centre.x)
        val down = 2 * maxOf(centre.y - bounds.y, bounds.maxY - centre.y)
        val width = maxOf(across, down * PHOTO_ASPECT)
        return width to width / PHOTO_ASPECT
    }

    /** Whether a zoom needs crop [n] for its sharpness. */
    fun needs(n: Int, zoom: Double) = n == 1 || zoom > n / 2.0
}
