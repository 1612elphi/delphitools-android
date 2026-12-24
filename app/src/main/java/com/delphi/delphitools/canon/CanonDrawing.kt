package com.delphi.delphitools.canon

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import com.delphi.delphitools.ui.theme.DelphiMono

@Composable
internal fun rememberMonoAdvance(): Dp {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    return remember(density) {
        with(density) { measurer.measure("0".repeat(10), TextStyle(fontFamily = DelphiMono, fontSize = 100.sp)).size.width.toDp() / 1000 }
    }
}

internal fun DrawScope.dashedBox(origin: Offset, size: Size, colour: Color, dash: Dp, gap: Dp) {
    val hair = CanonMetrics.hairline.toPx()
    drawRect(
        colour,
        origin + Offset(hair / 2, hair / 2),
        Size(size.width - hair, size.height - hair),
        style = Stroke(hair, pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash.toPx(), gap.toPx()))),
    )
}
