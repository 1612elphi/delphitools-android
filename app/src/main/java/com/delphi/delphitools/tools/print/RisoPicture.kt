package com.delphi.delphitools.tools.print

import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.delphi.delphitools.R
import com.delphi.delphitools.canon.CanonButton
import com.delphi.delphitools.canon.CanonLoader
import com.delphi.delphitools.canon.CanonMetrics
import com.delphi.delphitools.canon.LocalCanonCanvas
import com.delphi.delphitools.canon.canonClickable
import com.delphi.delphitools.canon.pencil
import com.delphi.delphitools.tools.images.PictureSlot
import com.delphi.delphitools.tools.images.PictureState
import com.delphi.delphitools.tools.images.drawPixels
import com.delphi.delphitools.tools.images.fittedRect
import com.delphi.delphitools.tools.images.imageDrop
import com.delphi.delphitools.tools.images.plateInk
import com.delphi.delphitools.ui.theme.CanonText
import com.delphi.delphitools.ui.theme.LocalDelphiColours
import kotlin.math.max
import kotlin.math.roundToInt

private val stripHeight = 76.dp
private val stripLabel = 22.dp

internal class RisoView(val name: String, val ink: Color?, val thumbnail: ImageBitmap)

/** The shown pixels; [plate]: an alpha-only plane, drawn as its file looks. */
internal class RisoShown(val image: ImageBitmap, val label: String, val plate: Boolean)

/**
 * dt-ios RisoPicture: the print as the plates overprint on the paper, or one plate as its file looks; under it a strip
 * of views, the composite first, then each plate alone in its ink on the paper.
 */
@Composable
internal fun RisoPicture(
    shown: RisoShown?,
    state: PictureState,
    progress: Float?,
    views: List<RisoView>,
    selected: Int,
    onView: (Int) -> Unit,
    onCancel: () -> Unit,
    onDrop: (Uri) -> Unit,
) {
    val c = LocalDelphiColours.current
    Column(Modifier.fillMaxSize().imageDrop { onDrop(it.first()) }.padding(top = LocalCanonCanvas.current.top)) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            when (state) {
                PictureState.Empty -> PictureSlot("Drop an image here")
                PictureState.Loading -> CanonLoader(colour = c.primary)
                PictureState.Failed -> Text("Failed", style = CanonText.subheadline, color = c.mutedForeground)
                PictureState.Shown -> if (shown != null) {
                    Canvas(Modifier.fillMaxSize().padding(12.dp).semantics { contentDescription = shown.label; role = Role.Image }) {
                        val rect = fittedRect(shown.image.width.toFloat(), shown.image.height.toFloat(), Rect(Offset.Zero, size))
                        if (shown.plate) drawRect(Color.White, rect.topLeft, rect.size)
                        drawPixels(shown.image, rect, colorFilter = plateInk.takeIf { shown.plate })
                    }
                }
            }
            // before a result: centred
            if (progress != null) Progress(progress, onCancel, Modifier.align(if (shown == null) Alignment.Center else Alignment.BottomEnd))
        }
        if (views.isEmpty()) return@Column
        Row(
            Modifier
                .fillMaxWidth()
                .height(stripHeight + CanonMetrics.hairline)
                .background(c.border)
                .padding(top = CanonMetrics.hairline)
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(CanonMetrics.hairline),
        ) {
            views.forEachIndexed { index, view -> ViewTile(view, index == selected, Modifier.weight(1f).fillMaxHeight()) { onView(index) } }
        }
    }
}

@Composable
private fun Progress(share: Float, onCancel: () -> Unit, modifier: Modifier) {
    val c = LocalDelphiColours.current
    Row(
        modifier.padding(12.dp).height(CanonMetrics.controlHeight).background(c.card).padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        CanonLoader(cell = 5.dp, gap = 1.dp, colour = c.mutedForeground)
        Text(
            "${(share * 100).roundToInt()}%", style = CanonText.footnoteSemibold, color = c.mutedForeground,
            textAlign = TextAlign.Center, modifier = Modifier.widthIn(min = 32.dp),
        )
        CanonButton("", Modifier.width(CanonMetrics.controlHeight).fillMaxHeight(), icon = pencil(R.drawable.pencil_x), contentDescription = "Cancel", onClick = onCancel)
    }
}

/** A thumbnail over its name. */
@Composable
private fun ViewTile(view: RisoView, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = LocalDelphiColours.current
    Column(
        modifier
            .canonClickable(role = Role.Tab, onClick = onClick)
            .semantics(mergeDescendants = true) { this.selected = selected }
            .background(c.card)
            .then(if (selected) Modifier.border(CanonMetrics.frame, c.primary) else Modifier),
    ) {
        Canvas(Modifier.fillMaxWidth().weight(1f).padding(if (selected) CanonMetrics.frame else 0.dp).clipToBounds()) {
            val side = max(size.width, size.height)
            drawPixels(view.thumbnail, Rect(Offset((size.width - side) / 2, (size.height - side) / 2), Size(side, side)), nearest = false)
        }
        Row(
            Modifier.fillMaxWidth().height(stripLabel).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        ) {
            if (view.ink != null) Box(Modifier.size(8.dp).background(view.ink))
            Text(
                view.name, Modifier.weight(1f, fill = false), style = CanonText.captionSemibold,
                color = if (selected) c.primary else c.foreground, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
