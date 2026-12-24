package com.delphi.delphitools.canon

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.delphi.delphitools.R
import com.delphi.delphitools.ui.theme.CanonText
import com.delphi.delphitools.ui.theme.LocalDelphiColours

private val batchMark = 4.dp

/** dt-ios BatchPager, the web's `media/pager`: previous, "n / count", next, for stepping through a batch; a hairline above. */
@Composable
fun CanonBatchPager(index: Int, count: Int, modifier: Modifier = Modifier, onStep: (Int) -> Unit) {
    val c = LocalDelphiColours.current
    CanonGrid(modifier.background(c.border).padding(top = CanonMetrics.hairline)) {
        val cell = Modifier.weight(1f).fillMaxHeight()
        CanonButton("", cell, enabled = index > 0, icon = pencil(R.drawable.pencil_chevron_left), contentDescription = "Previous") { onStep(-1) }
        Box(cell.background(c.card), contentAlignment = Alignment.Center) {
            Text("${index + 1} / $count", style = CanonText.footnoteSemibold, color = c.foreground)
        }
        CanonButton("", cell, enabled = index < count - 1, icon = pencil(R.drawable.pencil_chevron_right), contentDescription = "Next") { onStep(1) }
    }
}

/** dt-ios CanonRow.batchFile: a source file of a batch with Preview and Remove cells; the shown one has a primary bar and title. */
@Composable
fun CanonBatchFileRow(name: String, shown: Boolean, onShow: () -> Unit, onRemove: () -> Unit) {
    val c = LocalDelphiColours.current
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min).heightIn(min = CanonMetrics.controlHeight),
        horizontalArrangement = Arrangement.spacedBy(CanonMetrics.hairline),
    ) {
        Box(Modifier.weight(1f).fillMaxHeight().background(c.card), contentAlignment = Alignment.CenterStart) {
            if (shown) CanonBatchMark()
            Text(
                name,
                Modifier.padding(start = CanonMetrics.panelPadding, end = 12.dp),
                style = CanonText.body,
                color = if (shown) c.primary else c.foreground,
                maxLines = 1,
                overflow = TextOverflow.MiddleEllipsis,
            )
        }
        val cell = Modifier.width(52.dp).fillMaxHeight()
        CanonButton(
            "", cell, kind = CanonButtonKind.Segment, selected = shown, icon = pencil(R.drawable.pencil_eye), contentDescription = "Preview", onClick = onShow,
        )
        CanonButton("", cell, icon = pencil(R.drawable.pencil_trash_2), contentDescription = "Remove", onClick = onRemove)
    }
}

/** The bar on the leading edge of a batch's shown row; the row sets the height. */
@Composable
fun CanonBatchMark() {
    Box(Modifier.width(batchMark).fillMaxHeight().background(LocalDelphiColours.current.primary))
}
