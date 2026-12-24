package com.delphi.delphitools.tools.audiovideo

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max

/** dt-ios SubtitleBurnRenderer and SubtitleBurnState: the cues as pictures over the video, the same in the preview and the burnt file. */
internal object SubtitleBurner {
    private fun typeface(choice: SubtitleFontChoice, bold: Boolean): Typeface {
        // ponytail: Rounded falls back to sans; Android has no system rounded face, bundle one to match iOS
        val family = when (choice) {
            SubtitleFontChoice.Serif -> Typeface.SERIF
            SubtitleFontChoice.Mono -> Typeface.MONOSPACE
            else -> Typeface.SANS_SERIF
        }
        return Typeface.create(family, if (bold) Typeface.BOLD else Typeface.NORMAL)
    }

    /** [text] in a frame of [frameWidth] by [frameHeight] pixels. */
    fun bitmap(text: String, frameWidth: Int, frameHeight: Int, style: SubtitleStyle): VideoOverlay? {
        if (frameWidth <= 0 || frameHeight <= 0) return null
        val px = SubtitleStudioEngine.fontSize(style, frameHeight.toFloat())
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = typeface(style.font, style.bold)
            textSize = px
            color = Color(style.red.toFloat(), style.green.toFloat(), style.blue.toFloat()).toArgb()
        }
        val lines = SubtitleStudioEngine.layout(text, frameWidth.toFloat(), frameHeight.toFloat(), style, fill::measureText)
        if (lines.isEmpty()) return null
        val (dx, dy) = SubtitleStudioEngine.overhang(style, px)
        // room for stroke, shadow
        val left = floor(lines.minOf { it.left } - dx).toInt()
        val top = floor(lines.minOf { it.top } - dy).toInt()
        val right = ceil(lines.maxOf { it.right } + dx).toInt()
        val bottom = ceil(lines.maxOf { it.bottom } + dy).toInt()
        if (right <= left || bottom <= top) return null
        val bitmap = Bitmap.createBitmap(right - left, bottom - top, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.translate(-left.toFloat(), -top.toFloat())
        val backing = Color(style.backingRed.toFloat(), style.backingGreen.toFloat(), style.backingBlue.toFloat())
        val shadow = if (style.text == SubtitleTextStyle.Shadow) px * 0.08f else 0f
        if (shadow > 0) fill.setShadowLayer(shadow * 2, 0f, shadow, backing.copy(alpha = 0.85f).toArgb())
        val stroke = Paint(fill).apply {
            clearShadowLayer()
            this.style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeWidth = max(2f, px / 8)
            color = backing.toArgb()
        }
        val box = Paint().apply { color = backing.copy(alpha = 0.65f).toArgb() }
        for (line in lines) {
            val x = (line.left + line.right) / 2 - line.width / 2
            when (style.text) {
                SubtitleTextStyle.Box -> canvas.drawRect(line.left, line.top, line.right, line.bottom, box)
                SubtitleTextStyle.Outline -> canvas.drawText(line.text, x, line.baseline, stroke)
                else -> Unit
            }
            canvas.drawText(line.text, x, line.baseline, fill)
        }
        return VideoOverlay(bitmap, left, top)
    }

    /** The cue on screen at each time; its picture is drawn once. */
    fun overlays(cues: List<SubtitleCue>, style: SubtitleStyle): VideoOverlays {
        var shown: Triple<String, Int, Int>? = null
        var drawn: VideoOverlay? = null
        return VideoOverlays { ptsUs, width, height ->
            val next = SubtitleStudioEngine.activeIndex(cues, ptsUs / 1000.0)?.let { Triple(cues[it].text, width, height) }
            if (next != shown) {
                shown = next
                drawn = next?.let { bitmap(it.first, width, height, style) }
            }
            drawn
        }
    }
}
