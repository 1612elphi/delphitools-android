package com.delphi.delphitools.tools.print

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.delphi.delphitools.colour.Rgb
import com.delphi.delphitools.tools.images.ArrayPixels
import com.delphi.delphitools.tools.images.BitmapPixels
import com.delphi.delphitools.tools.images.DitherAlgorithm
import com.delphi.delphitools.tools.images.ImageFiles
import com.delphi.delphitools.tools.ZipArchive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** Plates and composite at full size, and tiles: the composite, then each plate in its ink on the paper. */
class RisoRendered(
    val plates: List<BitmapPlane>,
    val composite: Bitmap,
    val thumbnails: List<ImageBitmap>,
    /** per plate, null unless it dithers */
    val previews: List<Map<DitherAlgorithm, ImageBitmap>?>,
)

/**
 * What a run keeps for the next, as the web's worker does: the coverages for one set of inks on one paper, each plate
 * under its settings, and each dithering plate's tiles.
 */
class RisoCache internal constructor(
    internal val inks: List<Rgb>,
    internal val paper: Rgb,
    internal val planes: List<Shrinkable>,
    internal val screened: List<Screened>,
    internal val tiles: List<Tiles?>,
) {
    internal class Shrinkable(val plane: BitmapPlane) {
        val small by lazy { ArrayPlane(RisoEngine.shrinkSquare(plane, RisoEngine.TILE), RisoEngine.TILE, RisoEngine.TILE) }
    }

    internal class Screened(val layer: RisoLayer, val dpi: Int, val plate: Shrinkable)
    internal class Tiles(val gamma: Double, val grain: Double, val previews: Map<DitherAlgorithm, ImageBitmap>)
}

/** dt-ios RisoEngine's runs and its ZIP. */
object RisoRun {
    suspend fun render(source: Bitmap, job: RisoJob, cache: RisoCache?, progress: (Double) -> Unit): Pair<RisoRendered, RisoCache> =
        withContext(Dispatchers.Default) {
            val pixels = BitmapPixels(source)
            val known = cache?.takeIf { it.inks == job.inks && it.paper == job.paper }
            val stages = (if (known == null) 2 else 0) + job.layers.size + 1
            var stage = 0
            fun within(share: Double) = progress((stage + share) / stages)
            fun next() {
                stage++
                within(0.0)
            }
            val planes = known?.planes ?: run {
                val table = RisoEngine.separationTable(job.paper, job.inks) { ensureActive() }
                next()
                val made = job.inks.map { BitmapPlane(source.width, source.height) }
                RisoEngine.separate(pixels, table, job.paper, made, ::within)
                next()
                made.map(RisoCache::Shrinkable)
            }
            val screened = job.layers.mapIndexed { k, layer ->
                val kept = known?.screened?.getOrNull(k)?.takeIf { it.layer == layer && it.dpi == job.dpi }
                val plate = kept ?: BitmapPlane(source.width, source.height).let {
                    RisoEngine.screen(planes[k].plane, it, layer, job.dpi, k, ::within)
                    RisoCache.Screened(layer, job.dpi, RisoCache.Shrinkable(it))
                }
                next()
                plate
            }
            val plates = screened.map { it.plate.plane }
            val composite = BitmapPixels.blank(source.width, source.height, opaque = true)
            RisoEngine.composite(plates, composite, job.paper, job.inks, ::within)

            val small = screened.map { async { it.plate.small } }.awaitAll()
            val thumbnails = listOf(tile(small, job.paper, job.inks)) + small.mapIndexed { k, plane -> tile(listOf(plane), job.paper, listOf(job.inks[k])) }
            val tiles = job.layers.mapIndexed { k, layer ->
                if (layer.screen != RisoScreen.Dither) return@mapIndexed null
                known?.tiles?.getOrNull(k)?.takeIf { it.gamma == layer.gamma && it.grain == layer.grain }
                    ?: RisoCache.Tiles(layer.gamma, layer.grain, previews(planes[k].small, layer, job, k))
            }
            RisoRendered(plates, composite.bitmap, thumbnails, tiles.map { it?.previews }) to RisoCache(job.inks, job.paper, planes, screened, tiles)
        }

    private suspend fun tile(plates: List<PlaneRows>, paper: Rgb, inks: List<Rgb>): ImageBitmap {
        val side = RisoEngine.TILE
        val pixels = ArrayPixels(IntArray(side * side), side, side)
        RisoEngine.composite(plates, pixels, paper, inks)
        return Bitmap.createBitmap(pixels.data, side, side, Bitmap.Config.ARGB_8888).asImageBitmap()
    }

    private suspend fun previews(shrunk: PlaneRows, layer: RisoLayer, job: RisoJob, k: Int): Map<DitherAlgorithm, ImageBitmap> = coroutineScope {
        val side = RisoEngine.TILE
        DitherAlgorithm.entries.map { algorithm ->
            async {
                val plate = ArrayPlane(ByteArray(side * side), side, side)
                RisoEngine.screen(shrunk, plate, layer.copy(algorithm = algorithm), job.dpi, k)
                algorithm to tile(listOf(plate), job.paper, listOf(job.inks[k]))
            }
        }.awaitAll().toMap()
    }

    /** Each plate as a greyscale PNG at the resolution, then `composite.png`, stored. */
    suspend fun zip(file: File, rendered: RisoRendered, names: List<String>, dpi: Int, progress: (Double) -> Unit) = coroutineScope {
        val steps = rendered.plates.size + 2.0
        ZipArchive(file.outputStream().buffered()).use { zip ->
            rendered.plates.forEachIndexed { k, plate ->
                zip.entry(names[k], RisoEngine.greyPng(plate, dpi) { ensureActive() })
                progress((k + 1) / steps)
            }
            currentCoroutineContext().ensureActive()
            zip.entry("composite.png", ImageFiles.png(rendered.composite) ?: throw IOException("composite"))
        }
        progress(1.0)
    }
}
