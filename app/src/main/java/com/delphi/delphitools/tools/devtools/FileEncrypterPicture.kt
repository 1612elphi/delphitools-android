package com.delphi.delphitools.tools.devtools

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.delphi.delphitools.canon.CanonFigure
import com.delphi.delphitools.canon.CanonMetrics
import com.delphi.delphitools.canon.LocalCanonCanvas
import com.delphi.delphitools.ui.theme.CanonText
import com.delphi.delphitools.ui.theme.DelphiMono
import com.delphi.delphitools.ui.theme.LocalDelphiColours
import java.text.NumberFormat

private val lane = 24.dp
private val footer = 34.dp

// 64 characters, plus room
private const val COLUMNS = 66

/**
 * dt-ios FileEncrypterPicture: the age file as it is written or read: the header lines in the format's own text (the
 * random parts still to come muted), the armour lines round it when armoured, then the payload as one cell per 64 KiB
 * chunk, lit up to [progress], the last one flagged as the format flags it. [size] is the output's size and unit;
 * null before there is input.
 */
@Composable
internal fun FileEncrypterPicture(plan: FileEncrypterEngine.Plan, progress: Float, size: Pair<String, String>?) {
    val c = LocalDelphiColours.current
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val pad = CanonMetrics.panelPadding
    val advance = remember(density) { with(density) { measurer.measure("0".repeat(10), TextStyle(fontFamily = DelphiMono, fontSize = 100.sp)).size.width.toDp() / 1000 } }

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val fontSize = ((maxWidth - pad * 2) / advance / COLUMNS).coerceIn(7f, 13f)
        val style = TextStyle(fontFamily = DelphiMono, fontSize = fontSize.sp)
        val frame = listOf(FileEncrypterEngine.Run(AgeFormat.ARMOUR_BEGIN, FileEncrypterEngine.Ink.Muted)) to
            listOf(FileEncrypterEngine.Run(AgeFormat.ARMOUR_END, FileEncrypterEngine.Ink.Muted))
        val lines = if (plan.armour) listOf(frame.first) + plan.lines + listOf(frame.second) else plan.lines
        Column(Modifier.padding(start = pad, end = pad, top = LocalCanonCanvas.current.top + 12.dp, bottom = 8.dp)) {
            for (line in lines) {
                val text = buildAnnotatedString {
                    for (run in line) {
                        val ink = when (run.ink) {
                            FileEncrypterEngine.Ink.Plain -> c.foreground
                            FileEncrypterEngine.Ink.Muted -> c.mutedForeground
                            FileEncrypterEngine.Ink.Accent -> c.primary
                        }
                        withStyle(SpanStyle(ink)) { append(run.text) }
                    }
                }
                Text(text, style = style, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
            Canvas(Modifier.padding(top = 12.dp).fillMaxWidth().height(lane)) {
                if (size == null) {
                    dashedBox(Offset.Zero, this.size, c.mutedForeground, 4.dp, 3.dp)
                    val label = measurer.measure("Input", CanonText.footnoteSemibold.copy(color = c.mutedForeground))
                    drawText(label, topLeft = Offset((this.size.width - label.size.width) / 2, (this.size.height - label.size.height) / 2))
                    return@Canvas
                }
                val width = this.size.width
                val height = this.size.height
                val lit = (progress * plan.chunks).toInt()
                val gap = if (plan.chunks <= 96) 2.dp.toPx() else 0f
                val cell = (width - gap * (plan.chunks - 1)) / plan.chunks
                if (cell < 2.dp.toPx()) {
                    // chunks too narrow apart
                    drawRect(c.muted, Offset.Zero, this.size)
                    drawRect(c.primary, Offset.Zero, Size(width * progress, height))
                } else {
                    for (index in 0 until plan.chunks) drawRect(if (index < lit) c.primary else c.muted, Offset(index * (cell + gap), 0f), Size(cell, height))
                }
                val side = 9.dp.toPx()
                drawPath(
                    Path().apply {
                        moveTo(width - side, 0f)
                        lineTo(width, 0f)
                        lineTo(width, side)
                        close()
                    },
                    c.foreground,
                )
            }
            Row(
                Modifier.padding(top = 8.dp).fillMaxWidth().height(footer),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (size == null) return@Row
                Text("${NumberFormat.getIntegerInstance().format(plan.chunks)} × 64 KiB", style = CanonText.footnoteSemibold, color = c.mutedForeground)
                CanonFigure(size.first, unit = size.second, size = 24.sp, halo = c.card)
            }
        }
    }
}
