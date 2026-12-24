package com.delphi.delphitools.tools.images

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Rect
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect as GeometryRect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.delphi.delphitools.canon.CanonMetrics
import com.delphi.delphitools.canon.canonClickable
import com.delphi.delphitools.ui.theme.CanonText
import com.delphi.delphitools.ui.theme.LocalDelphiColours
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.min
import kotlin.math.roundToInt

private const val SIDE = 96
private val tileWidth = 96.dp

private object DitherPortraits {
    val rendered = mutableStateMapOf<Boolean, Map<DitherAlgorithm, ImageBitmap>>()

    private fun name(algorithm: DitherAlgorithm, colour: Boolean) = when (algorithm) {
        DitherAlgorithm.FloydSteinberg -> if (colour) "floyd-colour" else "floyd"
        DitherAlgorithm.Atkinson -> "atkinson"
        DitherAlgorithm.Jarvis -> "judice"
        DitherAlgorithm.Stucki -> "stucki"
        DitherAlgorithm.Burkes -> if (colour) "david-colour" else "david"
        DitherAlgorithm.Sierra -> "sierra"
        DitherAlgorithm.SierraLite -> "sierra-2014"
        DitherAlgorithm.Bayer2, DitherAlgorithm.Bayer4, DitherAlgorithm.Bayer8 -> "bayer"
    }

    /** The centre square at [SIDE] pixels. */
    private fun decode(context: Context, name: String): Bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.assets, name)) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val scale = SIDE.toDouble() / min(info.size.width, info.size.height)
        val width = (info.size.width * scale).roundToInt()
        val height = (info.size.height * scale).roundToInt()
        decoder.setTargetSize(width, height)
        val left = (width - SIDE) / 2
        val top = (height - SIDE) / 2
        decoder.crop = Rect(left, top, left + SIDE, top + SIDE)
    }

    suspend fun load(context: Context, colour: Boolean) {
        if (colour in rendered) return
        rendered[colour] = withContext(Dispatchers.Default) {
            DitherAlgorithm.entries.associateWith { algorithm ->
                val portrait = decode(context, "dither-${name(algorithm, colour)}.webp")
                DitherEngine.dither(portrait, DitherOptions(algorithm, colour)).asImageBitmap()
            }
        }
    }
}

/**
 * dt-ios DitherTiles: the algorithms as pressable tiles, each a portrait of its inventor dithered by it at two levels,
 * in grey or in colour, or [previews] in place of the portraits.
 */
@Composable
internal fun DitherTiles(
    selected: DitherAlgorithm,
    colour: Boolean = false,
    previews: Map<DitherAlgorithm, ImageBitmap>? = null,
    onPick: (DitherAlgorithm) -> Unit,
) {
    val context = LocalContext.current
    LaunchedEffect(colour, previews == null) { if (previews == null) DitherPortraits.load(context, colour) }
    val images = previews ?: DitherPortraits.rendered[colour] ?: emptyMap()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val hairline = CanonMetrics.hairline
        val columns = maxOf(1, ((maxWidth + hairline) / (tileWidth + hairline)).toInt())
        val side = minOf((maxWidth - hairline * (columns - 1)) / columns - 8.dp, SIDE.dp)
        Column(Modifier.background(LocalDelphiColours.current.border).selectableGroup(), verticalArrangement = Arrangement.spacedBy(hairline)) {
            DitherAlgorithm.entries.chunked(columns).forEach { row ->
                HairlineRow(row.size, columns) { index, modifier ->
                    val algorithm = row[index]
                    Tile(algorithm, images[algorithm], algorithm == selected, side, modifier) { onPick(algorithm) }
                }
            }
        }
    }
}

@Composable
private fun Tile(algorithm: DitherAlgorithm, image: ImageBitmap?, selected: Boolean, side: Dp, modifier: Modifier, onClick: () -> Unit) {
    val c = LocalDelphiColours.current
    Column(
        modifier
            .canonClickable(role = Role.RadioButton, onClick = onClick)
            .semantics(mergeDescendants = true) { this.selected = selected }
            .background(if (selected) c.primary else c.card)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Canvas(Modifier.size(side).background(c.muted)) {
            if (image != null) drawPixels(image, GeometryRect(Offset.Zero, size))
        }
        Box(Modifier.height(with(LocalDensity.current) { 30.sp.toDp() }), contentAlignment = Alignment.Center) {
            Text(
                algorithm.label,
                style = CanonText.caption,
                color = if (selected) c.primaryForeground else c.foreground,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
