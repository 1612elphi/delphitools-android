package com.delphi.delphitools.tools.audiovideo

import com.delphi.delphitools.tools.audiovideo.VideoCompressPlan.Bitrate
import com.delphi.delphitools.tools.audiovideo.VideoCompressPlan.Codec
import com.delphi.delphitools.tools.audiovideo.VideoCompressPlan.MB
import com.delphi.delphitools.tools.audiovideo.VideoCompressPlan.Quality
import com.delphi.delphitools.tools.audiovideo.VideoCompressPlan.Size
import com.delphi.delphitools.tools.audiovideo.VideoCompressPlan.Source
import com.delphi.delphitools.tools.audiovideo.VideoCompressPlan.autoSize
import com.delphi.delphitools.tools.audiovideo.VideoCompressPlan.capSize
import com.delphi.delphitools.tools.audiovideo.VideoCompressPlan.formatMb
import com.delphi.delphitools.tools.audiovideo.VideoCompressPlan.planBitrate
import com.delphi.delphitools.tools.audiovideo.VideoCompressPlan.qualityBitrate
import com.delphi.delphitools.tools.audiovideo.VideoCompressPlan.retryBitrate
import com.delphi.delphitools.tools.audiovideo.VideoCompressPlan.sourceVideoBitrate
import com.delphi.delphitools.tools.audiovideo.VideoCompressPlan.videoBitrate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoCompressPlanTest {
    private val hd = Source(1920, 1080, 30.0)

    @Test
    fun bitrates() {
        assertEquals(648_000L, videoBitrate(10 * MB, 100.0, 128_000))
        assertEquals(776_000L, videoBitrate(10 * MB, 100.0, 0))
        assertTrue((videoBitrate(8 * MB, 37.0, 96_000) + 96_000) * 37.0 / 8 < 8 * MB)
        assertTrue(videoBitrate(MB, 600.0, 160_000) < 0)
        assertEquals(0L, videoBitrate(10 * MB, 0.0, 0))
        assertEquals(760_000L, retryBitrate(1_000_000, 10 * MB, 12_500_000))
        assertTrue(retryBitrate(500_000, 8 * MB, 9_000_000) < 500_000 * (8.0 / 9))
        assertEquals(Bitrate(2_000_000, true), planBitrate(100 * MB, 10.0, 128_000, 2_000_000.0))
        assertEquals(Bitrate(648_000, false), planBitrate(MB, 10.0, 128_000, 2_000_000.0))
        assertEquals(1_872_000.0, sourceVideoBitrate(2_500_000, 10.0, 128_000), 0.0)
        assertEquals(Double.POSITIVE_INFINITY, sourceVideoBitrate(2_500_000, 0.0, 0), 0.0)
        // mediabunny medium at 1080p H.264
        assertEquals(3_227_000L, qualityBitrate(Quality.Medium, Codec.Avc, Size(1920, 1080)))
    }

    @Test
    fun sizes() {
        assertEquals(Size(1920, 1080), capSize(1920, 1080, null))
        assertEquals(Size(1280, 720), capSize(3840, 2160, 720))
        assertEquals(Size(480, 854), capSize(1080, 1920, 480))
        assertEquals(Size(1280, 720), capSize(1280, 720, 1080))
        assertEquals(Size(642, 362), capSize(641, 361, null))
        val narrow = capSize(1440, 1080, 480)
        assertTrue(narrow.height == 480 && narrow.width % 2 == 0)
    }

    @Test
    fun largestIsTestedAsStored() {
        val portrait = Source(1440, 3120, 60.0)
        val landscapeOnly = { size: Size -> size.width <= 4096 && size.height <= 2176 }
        assertEquals(Size(3120, 1440), VideoCompressPlan.stored(Size(1440, 3120), 90))
        assertEquals(Size(3120, 1440), VideoCompressPlan.stored(Size(1440, 3120), 270))
        assertEquals(Size(1440, 3120), VideoCompressPlan.stored(Size(1440, 3120), 180))
        assertEquals(Size(1440, 3120), VideoCompressPlan.largest(portrait, 90, landscapeOnly))
        assertEquals(Size(720, 1560), VideoCompressPlan.largest(portrait, 0, landscapeOnly))
        assertEquals(Size(1440, 3120), VideoCompressPlan.largest(portrait, 0) { false })
    }

    @Test
    fun renderBitrates() {
        val size = Size(1920, 1080)
        val high = qualityBitrate(Quality.High, Codec.Avc, size)
        fun rate(source: Double, mime: String?, codec: Codec = Codec.Avc, fps: Double = 30.0) = VideoCompressPlan.renderBitrate(source, mime, codec, size, fps)
        assertEquals(high, rate(1_000_000.0, "video/avc"))
        assertEquals(high * 2, rate(1_000_000.0, "video/avc", fps = 60.0))
        assertEquals(10_000_000L, rate(10_000_000.0, "video/avc"))
        assertEquals(10_000_000L, rate(6_000_000.0, "video/hevc"))
        assertEquals(6_000_000L, rate(10_000_000.0, null, Codec.Hevc))
        assertEquals(high * 4, rate(200_000_000.0, "video/apv"))
    }

    @Test
    fun labels() {
        assertEquals("8.40 MB", formatMb(8_400_000))
        assertEquals("0.59 MB", formatMb(599_700))
        assertEquals("0.29 MB", formatMb(290_000))
        assertEquals("2.01 MB", formatMb(2_010_000))
        assertEquals("24.9 MB", formatMb(24_990_000))
    }

    @Test
    fun autoSizes() {
        assertEquals(Size(1920, 1080), autoSize(hd, 5_000_000, Codec.Avc))
        assertEquals(Size(1280, 720), autoSize(hd, 2_460_000, Codec.Avc))
        assertEquals(Size(720, 1280), autoSize(Source(1080, 1920, 30.0), 2_460_000, Codec.Avc))
        assertEquals(Size(640, 360), autoSize(Source(640, 360, 30.0), 1_000_000_000, Codec.Avc))
        assertEquals(Size(1280, 720), autoSize(hd, 3_000_000, Codec.Avc))
        assertEquals(Size(1920, 1080), autoSize(hd, 3_000_000, Codec.Hevc))
        assertEquals(Size(256, 144), autoSize(hd, 50_000, Codec.Av1))
        assertEquals(Size(1280, 720), autoSize(hd, 1_000_000_000, Codec.Avc, below = 1080))
        assertEquals(Size(426, 240), autoSize(Source(641, 361, 30.0), 1_000_000_000, Codec.Avc, below = 362))
        assertEquals(Size(960, 540), autoSize(hd, 2_460_000, Codec.Avc, below = 720))
        assertEquals(Size(854, 480), autoSize(hd, 2_460_000, Codec.Avc, below = 540))
        assertEquals(Size(256, 144), autoSize(hd, 2_460_000, Codec.Avc, below = 144))
    }

    /** An encoder that writes [factor] times the bits it is asked for, at least [least] bytes. */
    private fun fit(bytes: Double, audioBytes: Long, factor: Double, least: Long = 0): Pair<Boolean, List<Long>> = runBlocking {
        val sizes = mutableListOf<Long>()
        var kept = 0L
        val fits = VideoCompressPlan.fit(
            bytes, 10.0, audioBytes,
            write = { _, bitrate -> maxOf(least, (bitrate * factor * 10 / 8).toLong() + audioBytes).also { sizes += it } },
            keep = { kept = sizes.last() },
        )
        if (fits) assertTrue(kept > 0 && kept <= bytes)
        fits to sizes
    }

    @Test
    fun fitStaysUnderTheTarget() {
        for (factor in listOf(0.3, 0.8, 1.0, 1.4, 3.0)) {
            val (fits, sizes) = fit(MB, 200_000, factor)
            assertTrue(fits)
            assertTrue(sizes.last() in (0.85 * MB).toLong()..MB.toLong())
        }
        assertFalse(fit(MB, 200_000, 1.0, least = 1_100_000).first)
        // too few bits for a picture
        assertEquals(false to emptyList<Long>(), fit(MB, 970_000, 1.0))
        // keeps the largest that fits
        assertTrue(fit(MB, 0, 0.0, least = 100_000).first)
    }

    @Test
    fun stereo() {
        val pair = shortArrayOf(1, 2, 3, 4)
        assertArrayEquals(pair, VideoCompressPlan.stereo(pair, 2))
        // centre reaches both sides, low frequency neither
        val (left, right) = VideoCompressPlan.stereo(shortArrayOf(0, 0, 10_000, 0, 0, 0), 6)
        assertTrue(left == right && left > 2000)
        assertArrayEquals(shortArrayOf(0, 0), VideoCompressPlan.stereo(shortArrayOf(0, 0, 0, 10_000, 0, 0), 6))
        val full = VideoCompressPlan.stereo(ShortArray(6) { Short.MAX_VALUE }, 6)
        assertTrue(full.all { it > 32_000 })
    }
}
