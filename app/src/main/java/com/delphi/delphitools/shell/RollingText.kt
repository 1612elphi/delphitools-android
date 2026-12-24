package com.delphi.delphitools.shell

import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

// dt-ios Shell/RollingText.swift
private const val LETTER_MS = 320f
private const val STAGGER_MS = 16f
private const val LONGEST_STAGGER_MS = 160f
private const val DAMPING = 0.78f
private const val SMALLEST = 0.7f
private val overhang = 6.dp

/** The part of the way a letter has moved at [share] of its time: a spring that settles at 1, past it in between when [bounces]. */
internal fun rollProgress(share: Float, bounces: Boolean): Float {
    val x = share.coerceIn(0f, 1f)
    if (x == 0f || x == 1f) return x
    if (!bounces) return 1 - (1 + 9 * x) * exp(-9 * x)
    // decays to a thousandth at the end
    val decay = 6.9f
    val swing = decay / DAMPING * sqrt(1 - DAMPING * DAMPING)
    return 1 - exp(-decay * x) * (cos(swing * x) + decay / swing * sin(swing * x))
}

private class RollLine(val text: String, style: TextStyle, room: Int, measurer: TextMeasurer) {
    private val natural = measurer.measure(text, style, softWrap = false, maxLines = 1).size.width
    val scale = (room / max(1f, natural.toFloat())).coerceIn(SMALLEST, 1f)
    private val fitted = style.copy(fontSize = style.fontSize * scale)
    val whole = measurer.measure(text, fitted, TextOverflow.Ellipsis, softWrap = false, maxLines = 1, constraints = Constraints(maxWidth = room))
    private val starts = generateSequence(0) { text.offsetByCodePoints(it, 1) }.takeWhile { it < text.length }.toList()
    val letters: List<Pair<TextLayoutResult, Float>> by lazy {
        starts.map { start ->
            measurer.measure(text.substring(start, text.offsetByCodePoints(start, 1)), fitted) to whole.getHorizontalPosition(start, true)
        }
    }
}

/** dt-ios RollingText: one line, shrunk and then cut to [room], whose letters roll one after another to each new [text]; [rises] sets the way. */
@Composable
internal fun RollingText(text: String, style: TextStyle, colour: Color, room: Dp, rises: Boolean, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val roomPx = with(density) { room.roundToPx() }
    val line = { of: String -> RollLine(of, style, roomPx, measurer) }
    val target = remember(text, style, roomPx, density) { line(text) }
    var shown by remember { mutableStateOf(text) }
    var left by remember { mutableStateOf<String?>(null) }
    val clock = remember { Animatable(0f) }
    LaunchedEffect(text) {
        if (text == shown) return@LaunchedEffect
        if (ValueAnimator.areAnimatorsEnabled()) {
            clock.snapTo(0f)
            left = shown
            shown = text
            val total = LETTER_MS + LONGEST_STAGGER_MS
            clock.animateTo(total, tween(total.toInt(), easing = LinearEasing))
        }
        shown = text
        left = null
    }
    val arriving = remember(shown, target) { if (shown == text) target else line(shown) }
    val leaving = remember(left, target) { left?.let(line) }
    val size = with(density) { target.whole.size.width.toDp() to target.whole.size.height.toDp() }
    Canvas(modifier.size(size.first, size.second)) {
        if (leaving == null) {
            drawText(arriving.whole, colour)
        } else {
            clipRect(left = -overhang.toPx(), right = max(leaving.whole.size.width, arriving.whole.size.width) + overhang.toPx()) {
                roll(leaving, arriving, clock.value, colour, rises)
            }
        }
    }
}

/** A beginning both texts share stays still, a longer text leaves at once. */
private fun DrawScope.roll(leaving: RollLine, arriving: RollLine, clock: Float, colour: Color, rises: Boolean) {
    val same = if (leaving.scale == arriving.scale) leaving.text.commonPrefixWith(arriving.text).let { it.codePointCount(0, it.length) } else 0
    val travel = size.height * if (rises) 1 else -1
    arriving.letters.take(same).forEach { (letter, x) -> drawText(letter, colour, Offset(x, 0f)) }

    val together = leaving.whole.size.width > arriving.whole.size.width + 1
    fun step(count: Int) = min(STAGGER_MS, LONGEST_STAGGER_MS / max(1, count))
    val out = leaving.letters.drop(same)
    out.forEachIndexed { index, (letter, x) ->
        val moved = rollProgress(if (together) clock / (LETTER_MS / 2) else (clock - index * step(out.size)) / LETTER_MS, bounces = false)
        drawText(letter, colour, Offset(x, -travel * moved), alpha = 1 - moved)
    }
    val into = arriving.letters.drop(same)
    into.forEachIndexed { index, (letter, x) ->
        val moved = rollProgress((clock - index * step(into.size)) / LETTER_MS, bounces = true)
        drawText(letter, colour, Offset(x, travel * (1 - moved)), alpha = moved.coerceIn(0f, 1f))
    }
}
