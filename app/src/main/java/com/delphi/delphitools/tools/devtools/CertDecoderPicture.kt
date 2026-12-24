package com.delphi.delphitools.tools.devtools

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.delphi.delphitools.canon.CanonFigure
import com.delphi.delphitools.canon.CanonMetrics
import com.delphi.delphitools.canon.CanonStatus
import com.delphi.delphitools.canon.CanonTone
import com.delphi.delphitools.canon.LocalCanonCanvas
import com.delphi.delphitools.ui.theme.CanonText
import com.delphi.delphitools.ui.theme.DelphiColours
import com.delphi.delphitools.ui.theme.DelphiMono
import com.delphi.delphitools.ui.theme.LocalDelphiColours
import kotlin.math.floor

private val headerHeight = 44.dp
private val topGap = 6.dp
private val blankHeight = 96.dp
private val widest = 736.dp

// 64 pem characters, plus room
private const val COLUMNS = 68

internal val certPictureEmptyHeight = topGap + headerHeight + blankHeight + CanonMetrics.panelPadding + CanonMetrics.frame * 2

private val chainText = CanonText.captionSemibold
private val chainBar = 10.dp
private val linkPad = 8.dp

// lines keep their height where one text ends
private val wholeLines = LineHeightStyle(LineHeightStyle.Alignment.Proportional, LineHeightStyle.Trim.None)

private fun DelphiColours.of(state: CertValidity) = when (state) {
    CertValidity.Valid -> primary
    CertValidity.Expired -> destructive
    CertValidity.Early -> mutedForeground
}

/**
 * dt-ios CertDecoderPicture: the time left on the first certificate as a figure, the chain as one bar per block (the
 * share of its validity used) with the issuer links between them, then the PEM text with its frames muted, alternate
 * blocks in the primary colour and failed blocks underlined with a wavy rule.
 */
@Composable
fun CertDecoderPicture(pieces: List<List<CertRun>>, cards: List<CertCard>) {
    val c = LocalDelphiColours.current
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val top = LocalCanonCanvas.current.top + topGap
    val pad = CanonMetrics.panelPadding
    // every block failed: no chain
    val error = cards.firstOrNull()?.error?.takeIf { cards.all { it.error != null } }
    val timing = cards.firstNotNullOfOrNull { it.timing }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        BoxWithConstraints(Modifier.widthIn(max = widest).fillMaxSize()) {
            val room = maxWidth - pad * 2
            Column(Modifier.padding(top = top)) {
                Row(
                    Modifier.fillMaxWidth().height(headerHeight).padding(horizontal = pad),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (error != null) CanonStatus(error, CanonTone.Warn)
                    if (timing != null) {
                        val (number, unit) = CertificateCards.remaining(timing.seconds)
                        CanonFigure(number, unit = unit, size = 26.sp, colour = c.of(timing.state), halo = c.card)
                        Text(timing.state.label, Modifier.padding(top = 6.dp), style = CanonText.footnoteSemibold, color = c.of(timing.state))
                    }
                }
                if (pieces.isEmpty()) {
                    Box(
                        Modifier.fillMaxWidth().padding(horizontal = pad).height(blankHeight).drawBehind { dashedBox(Offset.Zero, size, c.mutedForeground, 4.dp, 3.dp) },
                        contentAlignment = Alignment.Center,
                    ) { Text("Certificate", style = CanonText.subheadline.copy(fontWeight = FontWeight.SemiBold), color = c.mutedForeground) }
                    return@Column
                }
                val advance = remember(density) { with(density) { measurer.measure("0".repeat(10), TextStyle(fontFamily = DelphiMono, fontSize = 100.sp)).size.width.toDp() / 1000 } }
                val size = floor((room / advance / COLUMNS).coerceIn(11f, 15f))
                val style = remember(size) { TextStyle(fontFamily = DelphiMono, fontSize = size.sp, lineHeight = (size * 1.5f).sp, lineBreak = LineBreak.Simple, lineHeightStyle = wholeLines) }
                SelectionContainer {
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = pad, end = pad, top = 4.dp, bottom = pad)) {
                        if (error == null && cards.isNotEmpty()) {
                            itemsIndexed(cards) { index, card -> DisableSelection { ChainLink(card, last = index == cards.lastIndex) } }
                            item { Spacer(Modifier.height(18.dp)) }
                        }
                        items(pieces) { PemText(it, style) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PemText(runs: List<CertRun>, style: TextStyle) {
    val c = LocalDelphiColours.current
    val measurer = rememberTextMeasurer()
    val line = remember(style) { measurer.measure("0", style.copy(lineHeight = style.fontSize)) }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val styled = remember(runs, c) {
        buildAnnotatedString {
            for (run in runs) {
                val span = when (run.ink) {
                    CertInk.Frame -> SpanStyle(c.mutedForeground, fontWeight = FontWeight.Bold)
                    CertInk.Alt -> SpanStyle(c.primary)
                    CertInk.Failed -> SpanStyle(c.destructive)
                    CertInk.Body, null -> SpanStyle(c.foreground)
                }
                withStyle(span) { append(run.text) }
            }
        }
    }
    val marks = remember(runs, c) {
        var at = 0
        TextMarks(
            squiggles = runs.mapNotNull { run ->
                val start = at
                at += run.text.length
                if (run.ink == CertInk.Failed) TextMark(TextSpan(start, at), c.destructive) else null
            },
        )
    }
    Text(
        styled,
        Modifier.fillMaxWidth().drawBehind {
            val result = layout?.takeIf { it.layoutInput.text.text == styled.text } ?: return@drawBehind
            drawSpans(result, marks, styled.text, line.firstBaseline, line.size.height - line.firstBaseline)
        },
        style = style,
        onTextLayout = { layout = it },
    )
}

/** A row of dt-ios CertChainView: one bar per block, its name and role under it, then the issuer link to the next certificate. */
@Composable
private fun ChainLink(card: CertCard, last: Boolean) {
    val c = LocalDelphiColours.current
    val left = card.timing?.let { CertificateCards.remaining(it.seconds) }
    val detail = listOfNotNull(card.role?.label, left?.let { "${it.first} ${it.second}" }).joinToString(" · ")
    Column(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "${card.error ?: card.name}, $detail" }) {
        Canvas(Modifier.fillMaxWidth().height(chainBar)) {
            val timing = card.timing
            if (timing == null) {
                dashedBox(Offset.Zero, size, if (card.error != null) c.destructive else c.mutedForeground, 3.dp, 2.dp)
                return@Canvas
            }
            val colour = c.of(timing.state)
            val hair = CanonMetrics.hairline.toPx()
            drawRect(colour, size = Size(size.width * timing.used.toFloat(), size.height))
            drawRect(colour, Offset(hair / 2, hair / 2), Size(size.width - hair, size.height - hair), style = Stroke(hair))
        }
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ChainText(card.error ?: card.name, if (card.error != null) c.destructive else c.foreground, Modifier.weight(1f))
            ChainText(detail, c.mutedForeground)
        }
        val link = card.link
        if (link == null) {
            if (!last) Spacer(Modifier.height(linkPad))
            return@Column
        }
        val colour = if (link) c.primary else c.destructive
        ChainText(
            CertificateCards.linkText(link),
            colour,
            Modifier
                .fillMaxWidth()
                .drawBehind {
                    val x = 7.dp.toPx()
                    val dash = 3.dp.toPx()
                    val effect = if (link) null else PathEffect.dashPathEffect(floatArrayOf(dash, dash))
                    drawLine(colour, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx(), pathEffect = effect)
                }
                .padding(start = 18.dp, top = linkPad, bottom = linkPad),
        )
    }
}

@Composable
private fun ChainText(text: String, colour: Color, modifier: Modifier = Modifier) =
    BasicText(text, modifier, style = chainText.copy(color = colour), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)

internal fun DrawScope.dashedBox(origin: Offset, size: Size, colour: Color, dash: Dp, gap: Dp) {
    val hair = CanonMetrics.hairline.toPx()
    drawRect(
        colour,
        origin + Offset(hair / 2, hair / 2),
        Size(size.width - hair, size.height - hair),
        style = Stroke(hair, pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash.toPx(), gap.toPx()))),
    )
}
