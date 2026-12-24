package com.delphi.delphitools.tools.audiovideo

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** dt-ios VideoCompressPlan, from the web's `video-compressor/plan.ts`: bitrates and sizes for a target file size. */
object VideoCompressPlan {
    /**
     * [minBpp]: bits per pixel per frame below which the picture falls apart.
     * [efficiency]: mediabunny's codec efficiency against H.264, for quality levels.
     */
    enum class Codec(val label: String, val mimeType: String, val minBpp: Double, val efficiency: Double) {
        Avc("H.264", "video/avc", 0.06, 1.0),
        Hevc("HEVC", "video/hevc", 0.04, 0.6),
        Av1("AV1", "video/av01", 0.03, 0.4),
    }

    enum class Quality {
        Low, Medium, High;

        /** mediabunny: `0.3 * e^(2.5538 q)` with low 0.25, medium 0.5, high 0.75 */
        val factor get() = 0.3 * exp(2.5538 * (ordinal + 1) * 0.25)
    }

    data class Source(val width: Int, val height: Int, val fps: Double)

    data class Size(val width: Int, val height: Int) {
        val short get() = min(width, height)
    }

    data class Bitrate(val bitrate: Long, val capped: Boolean)

    /** Decimal megabytes: a target holds under both MB and MiB limits. */
    const val MB = 1_000_000.0
    private const val OVERHEAD = 0.03
    const val MIN_VIDEO_BITRATE = 64_000

    // retry aims under overshoot
    private const val RETRY_MARGIN = 0.95

    /** Short sides Auto steps down through. */
    private val rungs = listOf(2160, 1440, 1080, 720, 540, 480, 360, 240, 144)

    // fit: mp4 index and headers, tries, and the lowest share of the target worth keeping
    private const val FIT_OVERHEAD = 0.98
    const val FIT_TRIES = 4
    private const val FIT_LOW = 0.85
    private const val FIT_FLOOR = 50_000

    /** Floored so a result under its target never reads as at or over it. */
    fun formatMb(bytes: Long): String =
        BigDecimal(bytes).movePointLeft(6).setScale(if (bytes < 10 * MB) 2 else 1, RoundingMode.DOWN).toPlainString() + " MB"

    /** Fallback when the track's own rate is missing: the whole file's rate less its audio. */
    fun sourceVideoBitrate(fileBytes: Long, seconds: Double, audioBitrate: Int): Double =
        if (seconds > 0) floor(fileBytes * 8 / seconds - audioBitrate) else Double.POSITIVE_INFINITY

    fun videoBitrate(targetBytes: Double, seconds: Double, audioBitrate: Int): Long =
        if (seconds > 0) floor(targetBytes * 8 * (1 - OVERHEAD) / seconds - audioBitrate).toLong() else 0

    /** The target's video bitrate, never above the source's own. */
    fun planBitrate(targetBytes: Double, seconds: Double, audioBitrate: Int, sourceBitrate: Double): Bitrate {
        val fromTarget = videoBitrate(targetBytes, seconds, audioBitrate)
        return if (fromTarget > sourceBitrate) Bitrate(floor(sourceBitrate).toLong(), true) else Bitrate(fromTarget, false)
    }

    fun retryBitrate(bitrate: Long, targetBytes: Double, actualBytes: Long): Long =
        floor(bitrate * (targetBytes / actualBytes) * RETRY_MARGIN).toLong()

    private fun even(n: Double) = max(2, floor(n / 2 + 0.5).toInt() * 2)

    /** Short side at most [cap] (null keeps the size), aspect kept, both sides even. */
    fun capSize(width: Int, height: Int, cap: Int?): Size {
        val short = min(width, height)
        val scale = if (cap != null && short > cap) cap.toDouble() / short else 1.0
        return Size(even(width * scale), even(height * scale))
    }

    // near rungs equal the source
    private fun ladder(short: Int) = listOf(short) + rungs.filter { it < short * 0.95 }

    /** The source's size, then each rung below it. */
    fun sizes(source: Source): List<Size> = ladder(min(source.width, source.height)).map { capSize(source.width, source.height, it) }

    fun stored(size: Size, rotation: Int): Size = if (rotation % 180 != 0) Size(size.height, size.width) else size

    fun largest(source: Source, rotation: Int, takes: (Size) -> Boolean): Size =
        sizes(source).let { sizes -> sizes.firstOrNull { takes(stored(it, rotation)) } ?: sizes.first() }

    /** The largest size with a short side under [below] whose share of the bitrate meets the codec's floor; else the smallest. */
    fun autoSize(source: Source, bitrate: Long, codec: Codec, below: Int = Int.MAX_VALUE): Size {
        val sizes = sizes(source)
        val open = sizes.filter { it.short < below }
        return open.firstOrNull { bitrate / (it.width.toDouble() * it.height * source.fps) >= codec.minBpp } ?: open.lastOrNull() ?: sizes.last()
    }

    /** mediabunny's bitrate for a quality level at a size. */
    fun qualityBitrate(quality: Quality, codec: Codec, size: Size): Long {
        val base = 3e6 * (size.width.toDouble() * size.height / (1920 * 1080)).pow(0.95)
        return ceil(base * codec.efficiency * quality.factor / 1000).toLong() * 1000
    }

    /**
     * For a re-encode at the source's size: High quality, or the source's own rate carried over to [codec] when that is more,
     * up to [RENDER_CEILING] times High.
     */
    fun renderBitrate(source: Double, sourceMime: String?, codec: Codec, size: Size, fps: Double): Long {
        val high = qualityBitrate(Quality.High, codec, size) * max(1.0, fps / 30)
        val from = Codec.entries.firstOrNull { it.mimeType == sourceMime }?.efficiency ?: 1.0
        return (source * codec.efficiency / from).coerceIn(high, high * RENDER_CEILING).toLong()
    }

    // intra-frame sources run far higher
    private const val RENDER_CEILING = 4

    /**
     * dt-ios VideoCompressEncoder.fit: up to [FIT_TRIES] encodes searching the average bitrate for a file between [FIT_LOW] of [bytes]
     * and [bytes]. [write] encodes at a bitrate and returns the file's size; [keep] keeps that file, the largest that fits so far.
     * [audioBytes] of every file are sound. False when nothing fits.
     */
    suspend fun fit(
        bytes: Double,
        seconds: Double,
        audioBytes: Long,
        write: suspend (index: Int, bitrate: Long) -> Long,
        keep: () -> Unit,
    ): Boolean {
        if (seconds <= 0) return false
        var bitrate = Math.round((bytes * FIT_OVERHEAD - audioBytes) * 8 / seconds)
        if (bitrate < FIT_FLOOR) return false
        val aim = bytes * (1 + FIT_LOW) / 2
        var under = 0L
        var over = Long.MAX_VALUE
        var best = 0L
        for (index in 0 until FIT_TRIES) {
            val written = write(index, bitrate)
            if (written <= bytes) {
                if (written >= bytes * FIT_LOW) {
                    keep()
                    return true
                }
                under = max(under, bitrate)
                if (written > best) keep()
                best = max(best, written)
            } else {
                over = min(over, bitrate)
            }
            // size runs close to linear
            val scale = max(aim - audioBytes, 1.0) / max(written - audioBytes, 1L)
            val next = min(max((bitrate * scale).toLong(), under + 1), over - 1)
            if (next <= under || next >= over || next == bitrate) break
            bitrate = next
        }
        return best > 0
    }

    /**
     * Interleaved 16-bit PCM of more than two channels down to stereo, scaled to stay in range. Android's channel order:
     * left, right, centre, then from six channels low frequency (dropped), then left and right pairs.
     */
    fun stereo(pcm: ShortArray, channels: Int): ShortArray {
        if (channels <= 2) return pcm
        val centre = if (channels == 4) -1 else 2
        val low = if (channels >= 6) 3 else -1
        val sides = (2 until channels).filter { it != centre && it != low }
        val left = FloatArray(channels)
        val right = FloatArray(channels)
        left[0] = 1f
        right[1] = 1f
        if (centre > 0) {
            left[centre] = HALF_POWER
            right[centre] = HALF_POWER
        }
        sides.forEachIndexed { index, channel -> (if (index % 2 == 0) left else right)[channel] = HALF_POWER }
        val scale = 1 / max(left.sum(), right.sum())
        val out = ShortArray(pcm.size / channels * 2)
        for (frame in 0 until pcm.size / channels) {
            var l = 0f
            var r = 0f
            for (channel in 0 until channels) {
                val sample = pcm[frame * channels + channel] * scale
                l += sample * left[channel]
                r += sample * right[channel]
            }
            out[frame * 2] = l.toInt().toShort()
            out[frame * 2 + 1] = r.toInt().toShort()
        }
        return out
    }

    // minus 3 db
    private const val HALF_POWER = 0.7071f
}
