package com.delphi.delphitools.tools.images

import android.animation.ValueAnimator
import android.net.Uri
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.delphi.delphitools.R
import com.delphi.delphitools.canon.CanonMetrics
import com.delphi.delphitools.canon.LocalCanonCanvas
import com.delphi.delphitools.canon.canonSidewaysPan
import com.delphi.delphitools.canon.pencil
import com.delphi.delphitools.ui.theme.CanonText
import com.delphi.delphitools.ui.theme.DelphiColours
import com.delphi.delphitools.ui.theme.LocalDelphiColours
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.roundToInt

enum class DiffMode(val label: String) {
    Swipe("Swipe"), Onion("Onion skin"), Difference("Difference"), Side("Side by side")
}

private val promptWidth = 420.dp
private val grip = 44.dp

/**
 * dt-ios ImageDiffPicture: both images in their shared frame as a swipe, an onion skin, the heatmap or side by side,
 * the changed box over each; before both are in, a slot per image that takes a drop.
 */
@Composable
internal fun ImageDiffPicture(
    a: ImageBitmap?,
    b: ImageBitmap?,
    frame: DiffFrame?,
    mode: DiffMode,
    opacity: Float,
    heatmap: ImageBitmap?,
    box: DiffRect?,
    busy: Boolean,
    onFile: (Int, Uri) -> Unit,
) {
    val density = LocalDensity.current
    // A's share, from the leading edge
    val split = remember { Animatable(0.5f) }
    BoxWithConstraints(Modifier.fillMaxSize().padding(top = LocalCanonCanvas.current.top)) {
        if (a == null || b == null || frame == null) {
            Row(Modifier.fillMaxSize().padding(CanonMetrics.panelPadding), horizontalArrangement = Arrangement.spacedBy(CanonMetrics.panelPadding)) {
                val prompt = "Drop an image here".takeIf { this@BoxWithConstraints.maxWidth >= promptWidth }
                Slot("A", a, prompt, Modifier.weight(1f)) { onFile(0, it) }
                Slot("B", b, prompt, Modifier.weight(1f)) { onFile(1, it) }
            }
        } else {
            Crossfade(mode, animationSpec = if (ValueAnimator.areAnimatorsEnabled()) tween(200) else snap(), label = "mode") { shown ->
                Box(Modifier.fillMaxSize().padding(CanonMetrics.panelPadding), contentAlignment = Alignment.Center) {
                    BoxWithConstraints(contentAlignment = Alignment.Center) {
                        val aspect = if (shown == DiffMode.Side) ImageDiffEngine.sideAspect(frame.width, frame.height) else frame.aspect
                        val stage = fittedRect(aspect.toFloat(), 1f, Rect(0f, 0f, constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat()))
                        val size = with(density) { Modifier.size(stage.width.toDp(), stage.height.toDp()) }
                        Stage(a, b, frame, shown, opacity, heatmap, box, split, size)
                    }
                }
            }
        }
        LateLoader(busy, Modifier.align(Alignment.BottomEnd))
    }
}

@Composable
private fun Stage(
    a: ImageBitmap,
    b: ImageBitmap,
    frame: DiffFrame,
    mode: DiffMode,
    opacity: Float,
    heatmap: ImageBitmap?,
    box: DiffRect?,
    share: Animatable<Float, AnimationVector1D>,
    modifier: Modifier,
) {
    val c = LocalDelphiColours.current
    val flipped = LocalLayoutDirection.current == LayoutDirection.Rtl
    val scope = rememberCoroutineScope()
    var width by remember { mutableIntStateOf(1) }
    val gestures = if (mode != DiffMode.Swipe) {
        Modifier.semantics {
            contentDescription = if (mode == DiffMode.Difference) "Difference" else "A, B"
            role = Role.Image
        }
    } else {
        fun at(x: Float) = (x / width.coerceAtLeast(1)).let { if (flipped) 1 - it else it }.coerceIn(0f, 1f)
        Modifier
            .onSizeChanged { width = it.width }
            .pointerInput(flipped) { detectTapGestures { scope.launch { share.animateTo(at(it.x), spring(0.7f, 160f)) } } }
            .canonSidewaysPan { change, _ -> scope.launch { share.snapTo(at(change.position.x)) } }
            .semantics {
                contentDescription = "A, B"
                stateDescription = "${(share.value * 100).roundToInt()}%"
                progressBarRangeInfo = ProgressBarRangeInfo(share.value, 0f..1f, steps = 19)
                setProgress { scope.launch { share.snapTo(it.coerceIn(0f, 1f)) }; true }
            }
    }
    BoxWithConstraints(modifier.clipToBounds().background(if (mode == DiffMode.Side) c.border else c.card).then(gestures)) {
        Canvas(Modifier.fillMaxSize()) {
            val whole = Rect(Offset.Zero, size)
            when (mode) {
                DiffMode.Side -> panes(frame, whole, flipped).forEachIndexed { index, pane ->
                    clipRect(pane.left, pane.top, pane.right, pane.bottom) {
                        drawRect(c.card, pane.topLeft, pane.size)
                        drawPixels(if (index == 0) a else b, mapped(if (index == 0) frame.a else frame.b, frame, pane), nearest = false)
                    }
                    if (box != null) changedBox(mapped(box, frame, pane), c)
                }
                DiffMode.Difference -> if (heatmap != null) drawPixels(heatmap, whole)
                DiffMode.Swipe -> {
                    drawPixels(a, mapped(frame.a, frame, whole), nearest = false)
                    val x = size.width * if (flipped) 1 - share.value else share.value
                    clipRect(left = if (flipped) 0f else x, right = if (flipped) x else size.width) {
                        drawRect(c.card)
                        drawPixels(b, mapped(frame.b, frame, whole), nearest = false)
                    }
                }
                DiffMode.Onion -> {
                    drawPixels(a, mapped(frame.a, frame, whole), nearest = false)
                    drawIntoCanvas { canvas ->
                        canvas.saveLayer(whole, Paint().apply { alpha = opacity })
                        drawRect(c.card)
                        drawPixels(b, mapped(frame.b, frame, whole), nearest = false)
                        canvas.restore()
                    }
                }
            }
            if (box != null && mode != DiffMode.Side) changedBox(mapped(box, frame, whole), c)
        }
        if (mode == DiffMode.Swipe) {
            val x = maxWidth * if (flipped) 1 - share.value else share.value
            Box(Modifier.absoluteOffset(x = x - 1.dp).width(2.dp).fillMaxHeight().background(c.foreground))
            Box(
                Modifier
                    .align(AbsoluteAlignment.CenterLeft)
                    .absoluteOffset(x = x - grip / 2)
                    .size(grip)
                    .background(c.card)
                    .border(CanonMetrics.frame, c.foreground),
                contentAlignment = Alignment.Center,
            ) {
                Icon(pencil(R.drawable.pencil_arrow_left_right), contentDescription = null, tint = c.foreground, modifier = Modifier.size(18.dp))
            }
            Tag("A", Modifier.align(Alignment.TopStart))
            Tag("B", Modifier.align(Alignment.TopEnd))
        }
        if (mode == DiffMode.Side) {
            Tag("A", Modifier.align(Alignment.TopStart))
            val stacked = ImageDiffEngine.stacks(frame.width, frame.height)
            Tag("B", if (stacked) Modifier.padding(top = maxHeight / 2) else Modifier.padding(start = maxWidth / 2))
        }
    }
}

/** A's half and B's half of a side by side stage. */
private fun DrawScope.panes(frame: DiffFrame, whole: Rect, flipped: Boolean): List<Rect> {
    val gap = CanonMetrics.hairline.toPx()
    if (ImageDiffEngine.stacks(frame.width, frame.height)) {
        val half = Size(whole.width, (whole.height - gap) / 2)
        return listOf(Rect(Offset.Zero, half), Rect(Offset(0f, half.height + gap), half))
    }
    val half = Size((whole.width - gap) / 2, whole.height)
    val panes = listOf(Rect(Offset.Zero, half), Rect(Offset(half.width + gap, 0f), half))
    return if (flipped) panes.reversed() else panes
}

/** [rect] of the frame drawn in [content]. */
private fun mapped(rect: DiffRect, frame: DiffFrame, content: Rect): Rect {
    val sx = content.width / frame.width
    val sy = content.height / frame.height
    return Rect(Offset(content.left + rect.x * sx, content.top + rect.y * sy), Size(rect.width * sx, rect.height * sy))
}

/** The changed box: a frame in the primary colour with a card hairline round it, never under 4 dp. */
private fun DrawScope.changedBox(rect: Rect, c: DelphiColours) {
    val least = 4.dp.toPx()
    val size = Size(max(rect.width, least), max(rect.height, least))
    val shown = Rect(Offset(rect.center.x - size.width / 2, rect.center.y - size.height / 2), size)
    val hairline = CanonMetrics.hairline.toPx()
    val line = CanonMetrics.frame.toPx()
    val outer = shown.inflate(hairline / 2)
    drawRect(c.card, outer.topLeft, outer.size, style = Stroke(hairline))
    val inner = shown.deflate(line / 2)
    drawRect(c.primary, inner.topLeft, inner.size, style = Stroke(line))
}

@Composable
private fun Tag(text: String, modifier: Modifier) {
    val c = LocalDelphiColours.current
    Text(
        text,
        style = CanonText.footnoteSemibold,
        color = c.mutedForeground,
        maxLines = 1,
        modifier = modifier.padding(6.dp).background(c.card).padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

/** One image's place before both are in: dashed and prompting while empty, the image once loaded. */
@Composable
private fun Slot(letter: String, image: ImageBitmap?, prompt: String?, modifier: Modifier, onDrop: (Uri) -> Unit) {
    val c = LocalDelphiColours.current
    var over by remember { mutableStateOf(false) }
    Box(
        modifier
            .fillMaxHeight()
            .imageDrop({ over = it }) { onDrop(it.first()) }
            .then(if (over) Modifier.background(c.accentBg) else Modifier)
            .semantics(mergeDescendants = true) { contentDescription = letter },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            if (image != null) {
                drawPixels(image, fittedRect(image.width.toFloat(), image.height.toFloat(), Rect(Offset.Zero, size)), nearest = false)
            } else {
                val dash = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))
                drawRect(c.mutedForeground, style = Stroke(CanonMetrics.hairline.toPx(), pathEffect = dash))
            }
        }
        if (image == null) PictureSlot(prompt)
        Tag(letter, Modifier.align(Alignment.TopStart))
    }
}
