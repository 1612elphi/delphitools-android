package com.delphi.delphitools.tools.calculators

import android.graphics.BitmapFactory
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PaintingStyle
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.delphi.delphitools.canon.LocalCanonCanvas
import com.delphi.delphitools.ui.theme.DelphiMono
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private val cream = Color(0xFFFAF5E6)
private val yellow = Color(0xFFF6C628)
private val sky = Color(0xFF20558F)
private val shade = Color(20, 39, 15, 115)

private const val ISO = 400
private const val CLOCK_MS = 5000L
private const val ZOOM_MS = 300
private const val SENSOR_MS = 200

private val clock = DateTimeFormatter.ofPattern("HH:mm", Locale.UK)

private val credits = listOf(
    "Wolfgang Moroder" to "https://commons.wikimedia.org/wiki/File:Mont_de_S%C3%ABuc_ududa_dal_Dialer.jpg",
    "CC BY-SA 3.0" to "https://creativecommons.org/licenses/by-sa/3.0/",
)

/**
 * dt-ios CropFactorFinder, the camera's viewfinder: a photograph at the focal length in use, every sensor's frame, the
 * chosen one lit, and the settings over their full frame equivalents. It keeps its colours in every theme.
 */
@Composable
internal fun CropFactorFinder(sensor: CameraSensor, focal: Int, stop: Double) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer(32)
    val top = LocalCanonCanvas.current.top
    val windowHeight = LocalWindowInfo.current.containerSize.height
    val bar = WindowInsets.navigationBars.getBottom(density)
    var below by remember { mutableIntStateOf(0) }

    val target = focal / FinderGeometry.WIDEST
    val photos = remember { mutableStateMapOf<Int, ImageBitmap>() }
    for (n in FinderGeometry.crops) {
        if (!FinderGeometry.needs(n, target)) continue
        LaunchedEffect(n) {
            if (n in photos) return@LaunchedEffect
            photos[n] = withContext(Dispatchers.IO) {
                runCatching { context.assets.open("crop-factor-scene-$n.webp").use(BitmapFactory::decodeStream) }.getOrNull()
            }?.apply { setHasMipMap(true) }?.asImageBitmap() ?: return@LaunchedEffect
        }
    }
    var time by remember { mutableStateOf(LocalTime.now().format(clock)) }
    LaunchedEffect(Unit) {
        while (true) {
            time = LocalTime.now().format(clock)
            delay(CLOCK_MS)
        }
    }

    val isWide = sensor.width > 38
    val zoom by animateFloatAsState(target.toFloat(), tween(ZOOM_MS))
    val across by animateFloatAsState(sensor.width.toFloat(), tween(SENSOR_MS))
    val down by animateFloatAsState(sensor.height.toFloat(), tween(SENSOR_MS))
    val inside by animateFloatAsState(if (isWide) 1f else 0f, tween(SENSOR_MS))

    val same = sensor.equivalent(focal, stop, ISO)
    val name = "${sensor.name} ${sensor.cropText}"
    val now = listOf("1/250", "${focal}mm", "F${WebNumber.text(stop)}", "ISO $ISO", "${WebNumber.text(same.angle)}°")
    val full = listOf("FF", "${same.focal}mm", "F${WebNumber.text(same.aperture)}", "ISO ${same.iso}", "")

    Box(
        Modifier
            .fillMaxSize()
            .background(sky)
            .onGloballyPositioned { below = maxOf(0, (it.positionInWindow().y + it.size.height).roundToInt() - (windowHeight - bar)) },
    ) {
        Canvas(
            Modifier.fillMaxSize().semantics {
                contentDescription = "Viewfinder"
                stateDescription = "$name, ${now.drop(1).joinToString(" ")}, Full Frame ${full.drop(1).joinToString(" ").trim()}"
            },
        ) {
            val bounds = GeoBox(0.0, 0.0, size.width.toDouble(), size.height.toDouble())
            val area = bounds.copy(y = top.toPx().toDouble(), height = size.height.toDouble() - top.toPx() - below)
            if (area.height <= 0) return@Canvas
            val field = FinderGeometry.field(area, 112.dp.toPx().toDouble())
            val centre = Offset(field.midX.toFloat(), field.midY.toFloat())
            drawPhotos(photos, zoom, FinderGeometry.scene(GeoPoint(field.midX, field.midY), bounds), centre)

            val unit = (field.width / CameraSensor.FIELD_WIDTH).toFloat()
            fun frame(width: Float, height: Float) = Rect(centre - Offset(width * unit / 2, height * unit / 2), Size(width * unit, height * unit))
            for (other in CameraSensor.all) outline(frame(other.width.toFloat(), other.height.toFloat()), cream.copy(alpha = 0.45f), 1.dp.toPx())
            val chosen = frame(across, down)
            drawPath(
                Path().apply {
                    fillType = PathFillType.EvenOdd
                    addRect(Rect(Offset.Zero, size))
                    addRect(chosen)
                },
                shade,
            )
            outline(chosen, yellow, 2.dp.toPx())
            drawFocus(centre)

            val isNarrow = area.width < 480.dp.toPx()
            val face = FinderFace(measurer, density.density, if (isNarrow) 11f else 12f)
            drawStatus(face, name, time, isNarrow, chosen, area)
            drawReadouts(face, now, full, if (isNarrow) " " else "  ", chosen, area)
            // small picture: no room
            if (area.height >= 340.dp.toPx() && !(isNarrow && sensor.width < 14)) drawScale(face, chosen, inside)
        }
        Credits(Modifier.align(Alignment.BottomEnd).padding(bottom = with(density) { below.toDp() }))
    }
}

private fun DrawScope.drawPhotos(photos: Map<Int, ImageBitmap>, zoom: Float, scene: Pair<Double, Double>, centre: Offset) {
    // a crop at its own zoom covers the pane
    val first = photos.keys.filter { zoom >= it }.maxOrNull() ?: 1
    for (n in FinderGeometry.crops) {
        if (n < first || !FinderGeometry.needs(n, zoom.toDouble())) continue
        val photo = photos[n] ?: continue
        val width = (scene.first * zoom / n).toFloat()
        val height = (scene.second * zoom / n).toFloat()
        withTransform({
            translate(centre.x - width / 2, centre.y - height / 2)
            scale(width / photo.width, height / photo.height, pivot = Offset.Zero)
        }) { drawImage(photo, IntOffset.Zero, IntSize(photo.width, photo.height)) }
    }
}

/** A frame whose line stays inside [rect]. */
private fun DrawScope.outline(rect: Rect, colour: Color, line: Float) =
    drawRect(colour, rect.topLeft + Offset(line / 2, line / 2), Size(rect.width - line, rect.height - line), style = Stroke(line))

private fun DrawScope.drawFocus(centre: Offset) {
    val half = Size(27.dp.toPx(), 19.dp.toPx())
    val arm = 9.dp.toPx()
    val path = Path()
    for (x in listOf(-1, 1)) for (y in listOf(-1, 1)) {
        val corner = centre + Offset(half.width * x, half.height * y)
        path.moveTo(corner.x - arm * x, corner.y)
        path.lineTo(corner.x, corner.y)
        path.lineTo(corner.x, corner.y - arm * y)
    }
    drawPath(path, cream, style = Stroke(2.dp.toPx()))
}

/** The readouts' type and its shadow, at a size the font scale does not change. */
private class FinderFace(private val measurer: TextMeasurer, private val density: Float, private val size: Float) {
    private val blur = 2.6f * density

    fun text(text: String, colour: Color, at: Float = size): TextLayoutResult = measurer.fixed(
        text,
        TextStyle(
            fontFamily = DelphiMono, fontSize = at.sp, fontWeight = FontWeight.Bold, color = colour,
            shadow = Shadow(Color.Black.copy(alpha = 0.9f), Offset.Zero, blur),
        ),
        density,
    )

    fun rect(scope: DrawScope, rect: Rect, colour: Color, line: Float? = null) = scope.drawIntoCanvas {
        val paint = Paint().apply {
            color = colour
            if (line != null) {
                style = PaintingStyle.Stroke
                strokeWidth = line
            }
        }.asFrameworkPaint()
        paint.setShadowLayer(blur, 0f, 0f, Color.Black.copy(alpha = 0.9f).toArgb())
        it.nativeCanvas.drawRect(rect.left, rect.top, rect.right, rect.bottom, paint)
    }
}

/** A row of readouts 6 dp off the frame, scaled down where a long sensor name is wider than the pane. */
private fun DrawScope.place(size: Size, chosen: Rect, area: GeoBox, above: Boolean, draw: DrawScope.() -> Unit) {
    val fit = minOf(1f, (area.width.toFloat() - 8.dp.toPx()) / maxOf(1f, size.width))
    val gap = 6.dp.toPx()
    val top = if (above) chosen.top - gap - size.height * fit else chosen.bottom + gap
    withTransform({
        translate(chosen.center.x - size.width * fit / 2, top)
        scale(fit, fit, pivot = Offset.Zero)
    }) { draw() }
}

private fun DrawScope.drawStatus(face: FinderFace, name: String, time: String, isNarrow: Boolean, chosen: Rect, area: GeoBox) {
    class Item(val width: Float, val draw: DrawScope.(x: Float, middle: Float) -> Unit)

    fun word(text: String, colour: Color = cream): Item {
        val layout = face.text(text, colour)
        return Item(layout.size.width.toFloat()) { x, middle -> drawText(layout, topLeft = Offset(x, middle - layout.size.height / 2f)) }
    }
    val mode = face.text("A", cream)
    val tall = mode.size.height + 2.dp.toPx()
    val boxed = Item(mode.size.width + 10.dp.toPx()) { x, middle ->
        val half = 0.5.dp.toPx()
        face.rect(this, Rect(x + half, middle - tall / 2 + half, x + mode.size.width + 10.dp.toPx() - half, middle + tall / 2 - half), cream, 1.dp.toPx())
        drawText(mode, topLeft = Offset(x + 5.dp.toPx(), middle - mode.size.height / 2f))
    }
    val battery = Item(22.dp.toPx()) { x, middle ->
        val d = density
        val y = middle - 5.5f * d
        face.rect(this, Rect(x + 0.5f * d, y + 0.5f * d, x + 18.5f * d, y + 10.5f * d), cream, d)
        face.rect(this, Rect(x + 19 * d, y + 3 * d, x + 21.5f * d, y + 8 * d), cream)
        for (cell in listOf(2.5f, 7.5f, 12.5f)) face.rect(this, Rect(x + cell * d, y + 2.5f * d, x + (cell + 4) * d, y + 8.5f * d), cream)
    }
    val items = listOfNotNull(
        boxed, word("AF-C"), if (isNarrow) null else word("RAW"), word(name, yellow), word(time), battery, if (isNarrow) null else word("[999]"),
    )
    val gap = (if (isNarrow) 8 else 12).dp.toPx()
    val width = items.sumOf { it.width.toDouble() }.toFloat() + gap * (items.size - 1)
    place(Size(width, tall), chosen, area, above = true) {
        var x = 0f
        for (item in items) {
            item.draw(this, x, tall / 2)
            x += item.width + gap
        }
    }
}

/** The settings, with their full frame equivalents under them, in columns of the monospaced face. */
private fun DrawScope.drawReadouts(face: FinderFace, now: List<String>, full: List<String>, gap: String, chosen: Rect, area: GeoBox) {
    val widths = now.zip(full) { a, b -> maxOf(a.length, b.length) }
    fun row(cells: List<String>, colour: Color) = face.text(cells.zip(widths) { cell, width -> cell.padEnd(width) }.joinToString(gap), colour)
    val rows = listOf(row(now, yellow), row(full, cream))
    val line = rows[0].size.height + 2.dp.toPx()
    place(Size(rows.maxOf { it.size.width }.toFloat(), line + rows[1].size.height), chosen, area, above = false) {
        rows.forEachIndexed { index, text -> drawText(text, topLeft = Offset(0f, index * line)) }
    }
}

/** The exposure scale: +2 to -2 in half stops, zero lit; [inside] the frame where the frame fills the pane. */
private fun DrawScope.drawScale(face: FinderFace, chosen: Rect, inside: Float) {
    val plus = face.text("+2", cream, at = 10f)
    val minus = face.text("−2", cream, at = 10f)
    val gap = 5.dp.toPx()
    val ticks = List(9) { if (it == 4) Size(10f, 2f) else Size(if (it % 2 == 0) 6f else 3f, 1f) }
    val width = maxOf(plus.size.width.toFloat(), 10.dp.toPx())
    val height = plus.size.height * 2 + ticks.sumOf { it.height.toDouble() }.toFloat() * density + gap * 10
    val margin = 8.dp.toPx()
    val left = chosen.right + margin - (margin * 2 + width) * inside
    val middle = left + width / 2
    var y = chosen.center.y - height / 2
    drawText(plus, topLeft = Offset(middle - plus.size.width / 2f, y))
    y += plus.size.height + gap
    ticks.forEachIndexed { index, tick ->
        val half = tick.width * density / 2
        face.rect(this, Rect(middle - half, y, middle + half, y + tick.height * density), if (index == 4) yellow else cream)
        y += tick.height * density + gap
    }
    drawText(minus, topLeft = Offset(middle - minus.size.width / 2f, y))
}

@Composable
private fun Credits(modifier: Modifier) {
    val uris = LocalUriHandler.current
    val style = TextStyle(
        fontFamily = DelphiMono, fontSize = 10.sp, color = cream,
        shadow = Shadow(Color.Black.copy(alpha = 0.9f), Offset.Zero, with(LocalDensity.current) { 2.6.dp.toPx() }),
    )
    Row(modifier.padding(end = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        credits.forEachIndexed { index, (text, link) ->
            if (index > 0) Text("·", Modifier.padding(top = 14.dp, bottom = 4.dp), style = style)
            Text(text, Modifier.clickable { runCatching { uris.openUri(link) } }.padding(top = 14.dp, bottom = 4.dp), style = style)
        }
    }
}
