package com.delphi.delphitools.tools.images

import android.animation.ValueAnimator
import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.delphi.delphitools.canon.CanonBatchPager
import com.delphi.delphitools.canon.CanonLoader
import com.delphi.delphitools.canon.LocalCanonCanvas
import com.delphi.delphitools.ui.theme.CanonText
import com.delphi.delphitools.ui.theme.LocalDelphiColours
import kotlin.math.ceil
import kotlinx.coroutines.delay

internal enum class PictureState { Empty, Loading, Failed, Shown }

private const val BUSY_DELAY_MS = 400L

/**
 * dt-ios DitherPicture: the dithered image at its own pixels; before an image comes, a slot that takes a drop. In Batch
 * a pager runs along the bottom, and the picture sits above it.
 */
@Composable
internal fun DitherPicture(
    image: ImageBitmap?,
    state: PictureState,
    busy: Boolean,
    index: Int,
    count: Int?,
    onStep: (Int) -> Unit,
    onDrop: (List<Uri>) -> Unit,
) {
    val c = LocalDelphiColours.current
    Column(Modifier.fillMaxSize().imageDrop(onDrop = onDrop).padding(top = LocalCanonCanvas.current.top)) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            when (state) {
                PictureState.Empty -> PictureSlot("Drop images here")
                PictureState.Loading -> CanonLoader(colour = c.primary)
                PictureState.Failed -> Text("Failed", style = CanonText.subheadline, color = c.mutedForeground)
                PictureState.Shown -> SweptPicture(image, "Dithered image")
            }
            LateLoader(busy, Modifier.align(Alignment.BottomEnd))
        }
        if (count != null) CanonBatchPager(index, count, onStep = onStep)
    }
}

/** A loader in the corner, only for work past 400 ms. */
@Composable
internal fun LateLoader(busy: Boolean, modifier: Modifier = Modifier) {
    var late by remember { mutableStateOf(false) }
    LaunchedEffect(busy) {
        if (busy) delay(BUSY_DELAY_MS)
        late = busy
    }
    if (!late) return
    val c = LocalDelphiColours.current
    Box(modifier.padding(12.dp).background(c.card).padding(12.dp)) { CanonLoader(colour = c.primary) }
}

private const val CELL_DP = 8
private const val STEPS = 24

// dt-ios CodeSheetPicture: spread plus flip
private const val SWEEP_MS = 540

private val bayer = DitherEngine.bayerMatrix(8)

/** Whether a cell has turned at [progress]: from the top down, behind a dithered edge. */
internal fun sweepTurned(column: Int, row: Int, rows: Int, progress: Double): Boolean {
    val threshold = (bayer[row % 8][column % 8] + 1) / 64.0
    return row.toDouble() / rows * 0.6 + threshold * 0.4 <= progress
}

private class Sweep(before: ImageBitmap?) {
    var before by mutableStateOf(before)
    val progress = Animatable(0f)
}

private class Last(var image: ImageBitmap? = null)

/** The new picture replaces the old one from the top down, behind an edge that is itself dithered. */
@Composable
private fun SweptPicture(image: ImageBitmap?, description: String) {
    val last = remember { Last() }
    val sweep = remember(image) {
        Sweep(last.image.takeIf { image != null && ValueAnimator.areAnimatorsEnabled() }).also { last.image = image }
    }
    LaunchedEffect(sweep) {
        if (sweep.before == null) return@LaunchedEffect
        sweep.progress.animateTo(1f, tween(SWEEP_MS, easing = LinearEasing))
        sweep.before = null
    }
    if (image == null) return
    Canvas(Modifier.fillMaxSize().clipToBounds().semantics { contentDescription = description; role = Role.Image }) {
        val rect = fittedRect(image.width.toFloat(), image.height.toFloat(), Rect(Offset.Zero, size))
        val before = sweep.before
        if (before == null) return@Canvas drawPixels(image, rect)
        val step = (sweep.progress.value * STEPS).toInt().coerceAtMost(STEPS - 1)
        val mask = sweepMask(rect, CELL_DP * density, step / (STEPS - 1.0))
        masked(image, rect, mask, BlendMode.DstIn)
        masked(before, rect, mask, BlendMode.DstOut)
    }
}

/** One pixel per cell, opaque where the cell has turned. */
private fun sweepMask(rect: Rect, cell: Float, progress: Double): ImageBitmap {
    val columns = ceil(rect.width / cell).toInt().coerceAtLeast(1)
    val rows = ceil(rect.height / cell).toInt().coerceAtLeast(1)
    val pixels = IntArray(columns * rows) { if (sweepTurned(it % columns, it / columns, rows, progress)) -1 else 0 }
    return android.graphics.Bitmap.createBitmap(pixels, columns, rows, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
}

private fun DrawScope.masked(image: ImageBitmap, rect: Rect, mask: ImageBitmap, mode: BlendMode) = drawIntoCanvas { canvas ->
    canvas.saveLayer(rect, Paint())
    drawPixels(image, rect)
    drawImage(
        mask,
        dstOffset = IntOffset(rect.left.toInt(), rect.top.toInt()),
        dstSize = IntSize(ceil(rect.width).toInt() + 1, ceil(rect.height).toInt() + 1),
        filterQuality = FilterQuality.None,
        blendMode = mode,
    )
    canvas.restore()
}
