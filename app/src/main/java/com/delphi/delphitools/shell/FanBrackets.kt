package com.delphi.delphitools.shell

import androidx.annotation.DrawableRes
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.delphi.delphitools.ui.theme.CanonText
import com.delphi.delphitools.ui.theme.DelphiDark
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

// dt-ios Shell/FanBrackets.swift FanBracketView
internal val bracketTick = 8.dp

// room outside the ring
internal val bracketNameDepth = 26.dp
internal val bracketStyle = CanonText.body.copy(fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
private val nameGap = 14.dp
private val foldedGap = 16.dp
private val iconSlot = 22.dp
private val iconGap = 8.dp
private const val REST_SCALE = 0.8f

/** A category's run of fan entries, its blank header first. */
internal class FanGroup(val title: String, @param:DrawableRes val icon: Int, val header: Int, val last: Int) {
    val first get() = header + 1
}

/** Where one bracket is; angles are radians, up positive. */
internal class BracketPlace(
    val hub: Offset,
    val radius: Float,
    // 1 opens right, -1 mirrored
    val side: Float,
    val top: Float,
    val bottom: Float,
    // past the edge: no tick
    val topOpen: Boolean,
    val bottomOpen: Boolean,
    val nameAngle: Float,
    val nameAlpha: Float,
    val fold: Float,
    val active: Boolean,
    val held: Boolean,
    val alpha: Float,
)

/** The symbol and name of a bracket, measured once. */
internal class BracketName(val icon: Painter, val text: TextLayoutResult) {
    fun width(density: Float) = (iconSlot + iconGap).value * density + text.size.width

    /** The angle the resting name covers on a ring of [radius]. */
    fun angle(radius: Float, density: Float) = (width(density) * REST_SCALE + 12 * density) / radius
}

/**
 * dt-ios FanBracketView.place: a bracket round a category's tools with its symbol and name along it. The fold turns the
 * name from running along the ring (0) to reading inwards beside a short bracket (1).
 */
internal fun DrawScope.drawBracket(place: BracketPlace, name: BracketName) {
    val hub = place.hub
    val side = place.side
    fun point(angle: Float, radius: Float) = Offset(hub.x - side * cos(angle) * radius, hub.y - sin(angle) * radius)
    fun degrees(angle: Float) = angle * 180f / PI.toFloat()

    val tick = bracketTick.toPx()
    val arc = Path().apply {
        point(place.top, place.radius - if (place.topOpen) 0f else tick).let { moveTo(it.x, it.y) }
        arcTo(
            Rect(hub, place.radius),
            if (side > 0) 180 + degrees(place.top) else -degrees(place.top),
            side * degrees(place.bottom - place.top),
            forceMoveTo = false,
        )
        if (!place.bottomOpen) point(place.bottom, place.radius - tick).let { lineTo(it.x, it.y) }
    }
    val ink = DelphiDark.primary
    val quiet = DelphiDark.mutedForeground
    val stroke = if (place.active) ink.copy(alpha = if (place.held) 1f else 0.75f) else quiet.copy(alpha = 0.4f)
    drawPath(arc, stroke, alpha = place.alpha, style = Stroke(1.5.dp.toPx(), join = StrokeJoin.Round))

    val fold = place.fold
    val colour: Color = if (place.active) ink else quiet
    val alpha = (place.nameAlpha * place.alpha).coerceIn(0f, 1f)
    val width = name.width(density)
    val reach = (place.radius + nameGap.toPx()) * (1 - fold) + (place.radius - foldedGap.toPx() - width / 2) * fold
    val scale = REST_SCALE + (1 - REST_SCALE) * fold
    val centre = point(place.nameAngle, reach)
    withTransform({
        translate(centre.x, centre.y)
        rotate(side * (degrees(place.nameAngle) - 90 * (1 - fold)), Offset.Zero)
        scale(scale, scale, Offset.Zero)
    }) {
        // symbol nearest the ring
        val leads = side > 0
        val slot = iconSlot.toPx()
        val glyph = 20.dp.toPx()
        val iconAt = if (leads) -width / 2 + slot / 2 else width / 2 - slot / 2
        translate(iconAt, 0f) {
            rotate(side * 90 * (1 - fold), Offset.Zero) {
                translate(-glyph / 2, -glyph / 2) {
                    with(name.icon) { draw(Size(glyph, glyph), alpha, ColorFilter.tint(colour)) }
                }
            }
        }
        drawText(name.text, colour, Offset(if (leads) width / 2 - name.text.size.width else -width / 2, -name.text.size.height / 2f), alpha)
    }
}

/** dt-ios FanFoldDrag: the slide through the folded stack. Values run down the ring, 0 at the top row. */
internal class FanFoldDrag(
    // category and finger position at the start
    private var category: Int,
    private var start: Float,
    val first: Float,
    val last: Float,
    private val count: Int,
    /** Least travel per category where the finger starts near an end. */
    private val least: Float,
) {
    /** The held category stays under the finger; both ends stay in reach. */
    fun categoryAt(position: Float): Int {
        val end = count - 1
        val up = max(max(start - first, category * least), 0.0001f)
        val down = max(max(last - start, (end - category) * least), 0.0001f)
        val value = if (position < start) category - category * (start - position) / up else category + (end - category) * (position - start) / down
        return value.roundToInt().coerceIn(0, end)
    }

    /** Past an end the start follows the finger as far as that end's row, so the way back lines up with the rows. */
    fun move(position: Float): Int {
        val reached = categoryAt(position)
        if (reached == 0 && (category > 0 || position < start)) {
            category = 0
            start = max(position, first)
        } else if (reached == count - 1 && (category < count - 1 || position > start)) {
            category = count - 1
            start = min(position, last)
        }
        return reached
    }
}
