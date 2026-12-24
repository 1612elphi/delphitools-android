package com.delphi.delphitools.tools.images

import android.content.ClipDescription
import android.net.Uri
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.mimeTypes
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.delphi.delphitools.R
import com.delphi.delphitools.canon.CanonButton
import com.delphi.delphitools.canon.CanonButtonKind
import com.delphi.delphitools.canon.CanonMetrics
import com.delphi.delphitools.canon.pencil
import com.delphi.delphitools.ui.theme.CanonText
import com.delphi.delphitools.ui.theme.LocalDelphiColours
import kotlin.math.min
import kotlin.math.roundToInt

/** Image files dropped on a picture; [onOver] follows a drag across it. */
internal fun Modifier.imageDrop(onOver: (Boolean) -> Unit = {}, onDrop: (List<Uri>) -> Unit): Modifier = composed {
    val activity = LocalActivity.current
    val over by rememberUpdatedState(onOver)
    val drop by rememberUpdatedState(onDrop)
    val target = remember(activity) {
        object : DragAndDropTarget {
            override fun onEntered(event: DragAndDropEvent) = over(true)
            override fun onExited(event: DragAndDropEvent) = over(false)
            override fun onEnded(event: DragAndDropEvent) = over(false)
            override fun onDrop(event: DragAndDropEvent): Boolean {
                over(false)
                val drag = event.toAndroidDragEvent()
                // content URIs need the grant
                activity?.requestDragAndDropPermissions(drag)
                val resolver = activity?.contentResolver ?: return false
                val clip = drag.clipData ?: return false
                val uris = (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }
                    .filter { uri -> resolver.getType(uri)?.let { ClipDescription.compareMimeTypes(it, "image/*") } == true }
                if (uris.isNotEmpty()) drop(uris)
                return uris.isNotEmpty()
            }
        }
    }
    dragAndDropTarget(
        shouldStartDragAndDrop = { event -> event.mimeTypes().any { ClipDescription.compareMimeTypes(it, "image/*") } },
        target = target,
    )
}

/** The largest centred rectangle of [width] by [height]'s shape in [area]. */
internal fun fittedRect(width: Float, height: Float, area: Rect): Rect {
    val scale = min(area.width / width, area.height / height)
    val size = Size(width * scale, height * scale)
    return Rect(area.center.x - size.width / 2, area.center.y - size.height / 2, area.center.x + size.width / 2, area.center.y + size.height / 2)
}

/** The whole of [image] over [rect]; [nearest] keeps its pixels hard when enlarged. */
internal fun DrawScope.drawPixels(image: ImageBitmap, rect: Rect, nearest: Boolean = true, colorFilter: ColorFilter? = null) {
    val left = rect.left.roundToInt()
    val top = rect.top.roundToInt()
    val size = IntSize(rect.right.roundToInt() - left, rect.bottom.roundToInt() - top)
    if (size.width <= 0 || size.height <= 0) return
    drawImage(
        image,
        dstOffset = IntOffset(left, top),
        dstSize = size,
        colorFilter = colorFilter,
        filterQuality = if (nearest && size.width > image.width) FilterQuality.None else FilterQuality.Low,
    )
}

/** What a picture shows before an image comes. */
@Composable
internal fun PictureSlot(prompt: String?, modifier: Modifier = Modifier) {
    val c = LocalDelphiColours.current
    Column(modifier.padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(pencil(R.drawable.pencil_images), contentDescription = null, tint = c.primary.copy(alpha = 0.5f), modifier = Modifier.size(32.dp))
        if (prompt != null) Text(prompt, style = CanonText.subheadline, color = c.mutedForeground, textAlign = TextAlign.Center)
    }
}

/** A title kept to one line, with its cells beside it at any width; [marked] shows the row as the current one. */
@Composable
internal fun OneLineRow(
    title: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    marked: Boolean = false,
    cells: @Composable RowScope.() -> Unit,
) {
    val c = LocalDelphiColours.current
    Row(
        modifier.fillMaxWidth().height(IntrinsicSize.Min).heightIn(min = CanonMetrics.rowHeight).background(c.border),
        horizontalArrangement = Arrangement.spacedBy(CanonMetrics.hairline),
    ) {
        Box(Modifier.weight(1f).fillMaxHeight().background(c.card)) {
            if (marked) Box(Modifier.fillMaxHeight().width(4.dp).background(c.primary))
            Column(
                Modifier.align(Alignment.CenterStart).padding(start = CanonMetrics.panelPadding, top = 10.dp, end = 12.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(title, style = CanonText.body, color = if (marked) c.primary else c.foreground, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                if (detail != null) Text(detail, style = CanonText.caption, color = c.mutedForeground, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            }
        }
        cells()
    }
}

/** dt-ios CanonRow.batchFile: Remove, and in Batch a Preview cell before it. */
@Composable
internal fun BatchFileRow(name: String, batch: Boolean, shown: Boolean, onShow: () -> Unit, onRemove: () -> Unit) {
    val cell = Modifier.width(CanonMetrics.rowHeight).fillMaxHeight()
    OneLineRow(name, marked = batch && shown) {
        if (batch) {
            CanonButton(
                "", cell, kind = CanonButtonKind.Segment, selected = shown,
                icon = pencil(R.drawable.pencil_eye), contentDescription = "Preview", onClick = onShow,
            )
        }
        CanonButton("", cell, icon = pencil(R.drawable.pencil_trash_2), contentDescription = "Remove", onClick = onRemove)
    }
}

/** dt-ios BatchPager: the shown file's place in the list between Previous and Next. */
@Composable
internal fun BatchPager(index: Int, count: Int, modifier: Modifier = Modifier, onStep: (Int) -> Unit) {
    val c = LocalDelphiColours.current
    Row(
        modifier.fillMaxWidth().height(CanonMetrics.controlHeight + CanonMetrics.hairline).background(c.border).padding(top = CanonMetrics.hairline),
        horizontalArrangement = Arrangement.spacedBy(CanonMetrics.hairline),
    ) {
        val cell = Modifier.weight(1f).fillMaxHeight()
        CanonButton("", cell, enabled = index > 0, icon = pencil(R.drawable.pencil_chevron_left), contentDescription = "Previous") { onStep(-1) }
        Box(cell.background(c.card), contentAlignment = Alignment.Center) {
            Text("${index + 1} / $count", style = CanonText.footnoteSemibold, color = c.foreground)
        }
        CanonButton("", cell, enabled = index < count - 1, icon = pencil(R.drawable.pencil_chevron_right), contentDescription = "Next") { onStep(1) }
    }
}

/** Cells of at least [minWidth] in rows divided by hairlines; the empty end of a short last row is card. */
@Composable
internal fun HairlineRow(count: Int, columns: Int, cell: @Composable (index: Int, modifier: Modifier) -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min).background(LocalDelphiColours.current.border),
        horizontalArrangement = Arrangement.spacedBy(CanonMetrics.hairline),
    ) {
        repeat(count) { cell(it, Modifier.weight(1f).fillMaxHeight()) }
        if (count < columns) {
            // spans the missing hairlines
            repeat(columns - count) { Box(Modifier.weight(1f).fillMaxHeight().background(LocalDelphiColours.current.card)) }
        }
    }
}

internal val plateInk = ColorFilter.tint(Color.Black)
