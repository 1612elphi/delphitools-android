package com.delphi.delphitools.tools.calculators

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.delphi.delphitools.canon.CanonMetrics
import com.delphi.delphitools.canon.canonMathInks
import com.delphi.delphitools.ui.theme.DelphiFont
import com.delphi.delphitools.ui.theme.DelphiMono
import com.delphi.delphitools.ui.theme.LocalDelphiColours
import kotlin.math.abs

private const val FADE_MS = 450

// the wait, the rise, the thickening
private const val WRITE_DELAY = 300f
private const val WRITE_RISE = 1300f
private const val WRITE_THICKEN = 1700f
private val writing = CubicBezierEasing(0.45f, 0f, 0.2f, 1f)

/** Drawn text at a fixed size: the drawing's sizes already fit the lens, so the font scale stays out. */
internal fun TextMeasurer.fixed(text: String, style: TextStyle, density: Float): TextLayoutResult =
    measure(text, style, softWrap = false, maxLines = 1, layoutDirection = LayoutDirection.Ltr, density = Density(density, 1f))

/**
 * dt-ios CropFactorLensView: the lens, drawn from the side. The aperture ring turns under a vertical drag, a tap on
 * a number sets it, and the zoom ring's numbers and the teleconverter's switch take taps.
 */
@Composable
internal fun CropFactorLens(state: CropFactorState, onStop: (Double) -> Unit, onPress: (LensTarget) -> Unit) {
    val c = LocalDelphiColours.current
    val clay = canonMathInks().clay
    val view = LocalView.current
    val measurer = rememberTextMeasurer(64)
    var ringPosition by remember { mutableStateOf<Double?>(null) }
    val isNoct = state.stop == LensGeometry.NOCT
    val named by animateFloatAsState(if (isNoct) 0f else 1f, tween(FADE_MS))
    val written = remember { Animatable(0f) }
    LaunchedEffect(isNoct) {
        written.snapTo(0f)
        if (isNoct) written.animateTo(WRITE_DELAY + WRITE_THICKEN, tween((WRITE_DELAY + WRITE_THICKEN).toInt(), easing = LinearEasing))
    }

    val stops = LensGeometry.stops
    val current by rememberUpdatedState(state)
    val pick by rememberUpdatedState(onStop)
    val press by rememberUpdatedState(onPress)
    fun tick() = view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    fun turn(position: Double) {
        val stop = stops[WebNumber.round(position.coerceIn(0.0, stops.lastIndex.toDouble()))]
        if (stop == current.stop) return
        tick()
        pick(stop)
    }

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val height = (maxWidth * 0.62f).coerceIn(180.dp, 300.dp)
        val drawing = remember(state, ringPosition, maxWidth) {
            LensGeometry.draw(
                LensInput(state.lens, state.lensFocal, state.stop, state.lensTc, maxWidth.value.toDouble(), height.value.toDouble(), ringPosition),
            )
        }
        val shown by rememberUpdatedState(drawing)
        val paths = remember(drawing) { LensPaths(drawing) }

        fun reach(): GeoBox = shown.ring.box.let { it.inset(minOf(0.0, (it.width - CanonMetrics.controlHeight.value) / 2), 0.0) }
        fun tapRing(y: Double) = shown.ring.labels.minByOrNull { abs(it.second - y) }?.let { turn(it.first.toDouble()) }
        fun tap(x: Double, y: Double) {
            if (shown.ring.box.contains(x, y)) {
                tapRing(y)
                return
            }
            val near = shown.presses.filter { it.box.inset(-8.0, -8.0).contains(x, y) }.minByOrNull { abs(it.box.midY - y) }
            if (near != null) {
                tick()
                press(near.target)
            } else if (reach().contains(x, y)) {
                tapRing(y)
            }
        }

        Canvas(
            Modifier
                .fillMaxWidth()
                .height(height)
                .background(c.card)
                .semantics {
                    contentDescription = "${drawing.name}, Aperture"
                    stateDescription = "f/${WebNumber.text(state.stop)}"
                    progressBarRangeInfo = ProgressBarRangeInfo(stops.indexOf(state.stop).toFloat(), 0f..stops.lastIndex.toFloat(), stops.size - 2)
                    setProgress { turn(it.toDouble()); true }
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val x = down.position.x.toDouble() / density
                        val y = down.position.y.toDouble() / density
                        if (!reach().contains(x, y)) {
                            if (waitForUpOrCancellation() != null) tap(x, y)
                            return@awaitEachGesture
                        }
                        // keeps the page still
                        down.consume()
                        val from = stops.indexOf(current.stop)
                        var turning = false
                        var origin = down.position.y
                        try {
                            while (true) {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                val travel = change.position.y - down.position.y
                                if (!turning && abs(travel) > viewConfiguration.touchSlop) {
                                    turning = true
                                    origin = change.position.y
                                }
                                if (turning) {
                                    val position = from + (change.position.y - origin) / density / shown.ring.step
                                    val held = position.coerceIn(0.0, stops.lastIndex.toDouble())
                                    ringPosition = held
                                    turn(held)
                                }
                                val lifted = !change.pressed
                                if (lifted && !turning && !change.isConsumed) tap(x, y)
                                change.consume()
                                if (lifted) break
                            }
                        } finally {
                            ringPosition = null
                        }
                    }
                },
        ) {
            scale(density, pivot = Offset.Zero) {
                drawPath(paths.shade, c.foreground.copy(alpha = 0.09f))
                drawPath(paths.thin, c.foreground.copy(alpha = 0.55f), style = Stroke(1f))
                drawPath(paths.ink, c.foreground, style = Stroke(1f))
                drawPath(paths.accent, c.primary, style = Stroke(1f))
            }
            for (mark in drawing.engravings) {
                when (mark.style) {
                    EngravingStyle.Name, EngravingStyle.Spec -> engrave(mark, measurer, c.foreground, c.card, named)
                    EngravingStyle.Noct -> engrave(mark, measurer, c.foreground, c.card, 1 - named)
                    EngravingStyle.Selected -> engrave(mark, measurer, c.primary, c.card, 1f)
                    else -> engrave(mark, measurer, c.foreground, c.card, mark.opacity.toFloat())
                }
            }
            drawing.lettering?.let { drawWriting(it, written.value, clay) }
        }
    }
}

private class LensPaths(drawing: LensDrawing) {
    val ink = path(drawing.ink)
    val thin = path(drawing.thin)
    val accent = path(drawing.accent)
    val shade = path(drawing.shade)

    private fun path(marks: List<LensMark>) = Path().also { path -> marks.forEach { path.add(it) } }

    private fun Path.move(point: GeoPoint) = moveTo(point.x.toFloat(), point.y.toFloat())

    private fun Path.line(point: GeoPoint) = lineTo(point.x.toFloat(), point.y.toFloat())

    private fun box(a: GeoPoint, b: GeoPoint) =
        Rect(minOf(a.x, b.x).toFloat(), minOf(a.y, b.y).toFloat(), maxOf(a.x, b.x).toFloat(), maxOf(a.y, b.y).toFloat())

    private fun Path.add(mark: LensMark) = when (mark) {
        is LensMark.Line -> {
            move(mark.a)
            line(mark.b)
        }
        is LensMark.Rect -> addRect(box(mark.a, mark.b))
        is LensMark.Open -> mark.points.forEachIndexed { index, point -> if (index == 0) move(point) else line(point) }
        is LensMark.Curve -> {
            move(mark.a)
            quadraticTo(mark.control.x.toFloat(), mark.control.y.toFloat(), mark.b.x.toFloat(), mark.b.y.toFloat())
        }
        is LensMark.Slot -> {
            val radius = mark.radius.toFloat()
            val body = box(mark.bottom, mark.top)
            addRoundRect(RoundRect(body.left, body.top - radius, body.right, body.bottom + radius, CornerRadius(body.width / 2, radius)))
        }
        is LensMark.Circle -> addOval(Rect(Offset(mark.centre.x.toFloat(), mark.centre.y.toFloat()), mark.radius.toFloat()))
    }
}

private fun DrawScope.engrave(mark: LensEngraving, measurer: TextMeasurer, ink: Color, card: Color, alpha: Float) {
    if (alpha <= 0f) return
    val style = TextStyle(
        fontFamily = if (mark.style == EngravingStyle.Name || mark.style == EngravingStyle.Noct) DelphiFont else DelphiMono,
        fontSize = mark.size.sp,
        letterSpacing = mark.spacing.sp,
        fontWeight = when (mark.style) {
            EngravingStyle.Selected, EngravingStyle.Bold, EngravingStyle.Name -> FontWeight.Bold
            else -> FontWeight.Normal
        },
    )
    val text = measurer.fixed(mark.text, style, density)
    val origin = Offset(-text.size.width / 2f, -text.size.height / 2f)
    val centre = Offset(mark.centre.x.toFloat(), mark.centre.y.toFloat()) * density
    withTransform({
        translate(centre.x, centre.y)
        if (mark.upright) rotate(-90f, pivot = Offset.Zero)
        scale(1f, mark.squash.toFloat(), pivot = Offset.Zero)
    }) {
        // knockout behind the number
        if (mark.style == EngravingStyle.Selected) drawText(text, card, origin, drawStyle = Stroke(3.dp.toPx()))
        drawText(text, ink, origin, alpha = alpha, drawStyle = Fill)
    }
}

/** Strokes the word upwards while it thickens from thin to regular; [time] in ms. */
private fun DrawScope.drawWriting(word: LensLettering, time: Float, colour: Color) {
    fun part(length: Float) = writing.transform(((time - WRITE_DELAY) / length).coerceIn(0f, 1f))
    val risen = part(WRITE_RISE)
    if (risen <= 0f) return
    val box = word.box
    scale(density, pivot = Offset.Zero) {
        clipRect(box.x.toFloat(), (box.maxY - box.height * risen).toFloat(), box.maxX.toFloat(), box.maxY.toFloat()) {
            drawPath(word.thin.toPath(word.regular, part(WRITE_THICKEN)), colour)
        }
    }
}
