package com.delphi.delphitools.tools.pdf

import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import androidx.compose.ui.graphics.PathIterator
import androidx.compose.ui.graphics.PathSegment
import androidx.compose.ui.graphics.asComposePath

/** Outlines from the system fonts, shaped and laid out as the platform draws text. */
object PdfTextOutlines {
    // charstring numbers are 16-bit
    private const val WIDEST = 30_000.0

    fun font(family: PdfStampEngine.FontFamily): PdfOutlineFont {
        val typeface = when (family) {
            PdfStampEngine.FontFamily.Sans -> Typeface.SANS_SERIF
            PdfStampEngine.FontFamily.Serif -> Typeface.SERIF
            PdfStampEngine.FontFamily.Mono -> Typeface.MONOSPACE
        }
        return PdfOutlineFont { text ->
            val paint = Paint().apply {
                this.typeface = typeface
                textSize = PdfGlyph.UNITS.toFloat()
                hinting = Paint.HINTING_OFF
                isLinearText = true
            }
            val natural = paint.measureText(text)
            val scale = PdfGlyph.UNITS * minOf(1.0, WIDEST / maxOf(natural, 1f))
            paint.textSize = scale.toFloat()
            // colour glyphs have no outline
            val path = outline(paint, text).ifEmpty { if (text.isBlank()) emptyList() else return@PdfOutlineFont PdfGlyph(text, paint.measureText("?").toDouble(), outline(paint, "?"), scale) }
            PdfGlyph(text, paint.measureText(text).toDouble(), path, scale)
        }
    }

    private fun outline(paint: Paint, text: String): List<PdfPathOp> {
        val path = Path().also { paint.getTextPath(text, 0, text.length, 0f, 0f, it) }.asComposePath()
        val ops = mutableListOf<PdfPathOp>()
        val segments = path.iterator(PathIterator.ConicEvaluation.AsQuadratics)
        while (segments.hasNext()) {
            val segment = segments.next()
            val p = segment.points
            fun x(i: Int) = p[i * 2].toDouble()
            fun y(i: Int) = -p[i * 2 + 1].toDouble()
            when (segment.type) {
                PathSegment.Type.Move -> ops.add(PdfPathOp('M', doubleArrayOf(x(0), y(0))))
                PathSegment.Type.Line -> ops.add(PdfPathOp('L', doubleArrayOf(x(1), y(1))))
                PathSegment.Type.Quadratic -> ops.add(
                    PdfPathOp(
                        'C',
                        doubleArrayOf(
                            x(0) + (x(1) - x(0)) * 2 / 3, y(0) + (y(1) - y(0)) * 2 / 3,
                            x(2) + (x(1) - x(2)) * 2 / 3, y(2) + (y(1) - y(2)) * 2 / 3, x(2), y(2),
                        ),
                    ),
                )
                PathSegment.Type.Cubic -> ops.add(PdfPathOp('C', doubleArrayOf(x(1), y(1), x(2), y(2), x(3), y(3))))
                else -> Unit
            }
        }
        return ops
    }
}
