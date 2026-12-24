package com.delphi.delphitools.tools.audiovideo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLExt
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/** A picture drawn over a frame, its top left corner at [left], [top] in pixels of the upright output. */
class VideoOverlay(val image: Bitmap, val left: Int, val top: Int)

/** What goes over the frame shown at a source time, for an upright output of a size. The same object means the same picture. */
fun interface VideoOverlays {
    fun at(ptsUs: Long, width: Int, height: Int): VideoOverlay?
}

/** dt-ios VideoCompressEncoder: decode, scale on the GPU and encode at an average bitrate, over MediaCodec and MediaMuxer. */
object VideoCompressEncoder {
    /** Bits per second; [video] is null when the track does not say. */
    class Rates(val video: Double?, val audio: Int, val videoMime: String? = null)

    private const val KEY_FRAME_SECONDS = 2
    private const val TIMEOUT_US = 10_000L
    private const val AUDIO_SHARE = 0.05

    /** Frames the platform AAC encoder puts before the sound, measured on c2.android.aac.encoder; MediaMuxer does not mark them. */
    private const val AAC_DELAY = 2048L

    private const val ROUNDING_US = 100L

    // decoder warm-up after seek
    private const val WARM_UP_US = 200_000L

    suspend fun sourceRates(context: Context, uri: Uri): Rates = withContext(Dispatchers.IO) {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            val formats = extractor.formats()
            fun track(kind: String) = formats.firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith(kind) == true }
            fun rate(kind: String) = track(kind)?.int(MediaFormat.KEY_BIT_RATE) ?: 0
            Rates(rate("video/").takeIf { it > 0 }?.toDouble(), rate("audio/"), track("video/")?.getString(MediaFormat.KEY_MIME))
        } catch (_: Exception) {
            Rates(null, 0)
        } finally {
            extractor.release()
        }
    }

    suspend fun fileSize(context: Context, uri: Uri): Long = withContext(Dispatchers.IO) {
        runCatching { context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } }.getOrNull()?.takeIf { it > 0 } ?: 0
    }

    /** The codecs this device encodes and MediaMuxer writes into an MP4. */
    suspend fun codecs(): Set<VideoCompressPlan.Codec> = withContext(Dispatchers.IO) {
        VideoCompressPlan.Codec.entries.filter { codec ->
            // muxer takes av1 from 34
            (codec != VideoCompressPlan.Codec.Av1 || Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) && encoders(codec.mimeType).isNotEmpty()
        }.toSet()
    }

    /** Of [codecs], the ones that take this video at its own size, or all of them when none does. */
    suspend fun codecs(facts: AVEditFacts): Set<VideoCompressPlan.Codec> {
        val all = codecs()
        val size = VideoCompressPlan.capSize(facts.width, facts.height, null)
        return withContext(Dispatchers.IO) { all.filter { encodes(it, size, facts.fps, false) } }.toSet().ifEmpty { all }
    }

    private fun coders(mime: String, encodes: Boolean, software: Boolean): List<MediaCodecInfo> {
        val found = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { info ->
            info.isEncoder == encodes && info.supportedTypes.any { it.equals(mime, ignoreCase = true) }
        }
        return if (software) found.sortedByDescending { it.isSoftwareOnly } else found
    }

    private fun encoders(mime: String, software: Boolean = false): List<MediaCodecInfo> = coders(mime, encodes = true, software).filter {
        MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface in it.getCapabilitiesForType(mime).colorFormats
    }

    private class Encoder(val name: String, val format: MediaFormat, val width: Int, val height: Int)

    /** The first encoder that takes the size, the size rounded to its alignment. */
    private fun encoder(codec: VideoCompressPlan.Codec, width: Int, height: Int, fps: Double, bitrate: Long, software: Boolean): Encoder {
        for (info in encoders(codec.mimeType, software)) {
            val capabilities = info.getCapabilitiesForType(codec.mimeType)
            val video = capabilities.videoCapabilities ?: continue
            fun aligned(side: Int, to: Int) = max(to, (side.toDouble() / to).roundToInt() * to)
            val w = aligned(width, video.widthAlignment)
            val h = aligned(height, video.heightAlignment)
            if (!video.isSizeSupported(w, h)) continue
            val format = MediaFormat.createVideoFormat(codec.mimeType, w, h)
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            format.setInteger(MediaFormat.KEY_BIT_RATE, video.bitrateRange.clamp(bitrate.coerceIn(1, Int.MAX_VALUE.toLong()).toInt()))
            format.setInteger(MediaFormat.KEY_FRAME_RATE, max(1, fps.roundToInt()))
            format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, KEY_FRAME_SECONDS)
            format.setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
            format.setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
            format.setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            val modes = capabilities.encoderCapabilities
            if (modes?.isBitrateModeSupported(MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR) == true) {
                format.setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)
            }
            val high = MediaCodecInfo.CodecProfileLevel.AVCProfileHigh
            if (codec == VideoCompressPlan.Codec.Avc && capabilities.profileLevels.any { it.profile == high }) format.setInteger(MediaFormat.KEY_PROFILE, high)
            return Encoder(info.name, format, w, h)
        }
        error("no ${codec.label} encoder for $width x $height")
    }

    private fun encodes(codec: VideoCompressPlan.Codec, size: VideoCompressPlan.Size, fps: Double, software: Boolean) =
        runCatching { encoder(codec, size.width, size.height, fps, 1, software) }.isSuccess ||
            runCatching { encoder(codec, size.height, size.width, fps, 1, software) }.isSuccess

    /**
     * The sound of [spanUs] of [uri] as AAC, at most stereo, in [output]: when it starts, counted from the span's start,
     * or null when there is none. [cut]: the span is part of the file.
     */
    private suspend fun sound(context: Context, uri: Uri, output: File, bitrate: Int?, spanUs: LongRange, cut: Boolean, progress: AVEditProgress): Long? {
        var sink: AacSink? = null
        var startUs = 0L
        var next = 0L
        val decoded = if (cut) max(0, spanUs.first - WARM_UP_US)..spanUs.last else null
        try {
            AVEditMedia.decode(context, uri, decoded) { pcm, rate, channels, ptsUs ->
                val count = pcm.size / channels
                var from = 0
                var to = count
                var firstUs = ptsUs
                if (cut) {
                    fun frame(us: Long) = Math.round(us * rate / 1e6)
                    val stamped = frame(ptsUs)
                    // packet times round to microseconds
                    val at = if (sink != null || abs(stamped - next) <= 2) next else stamped
                    next = at + count
                    from = (frame(spanUs.first) - at).coerceIn(0, count.toLong()).toInt()
                    to = (frame(spanUs.last) - at).coerceIn(from.toLong(), count.toLong()).toInt()
                    firstUs = AVEditAudioEngine.micros(at + from, rate)
                }
                if (to <= from) return@decode
                val out = sink ?: channels.coerceAtMost(2).let { AacSink(output, rate, it, bitrate ?: (128_000 * it)) }.also {
                    sink = it
                    startUs = max(0, firstUs - spanUs.first)
                }
                val kept = if (to - from == count) pcm else pcm.copyOfRange(from * channels, to * channels)
                out.write(VideoCompressPlan.stereo(kept, channels))
                progress(AVEditEngine.fraction(ptsUs, spanUs.first, spanUs.last))
            }
            (sink ?: return null).finish()
        } finally {
            sink?.release()
        }
        return startUs
    }

    /**
     * dt-ios AVAssetExportPresetHighestQuality: one encode with the sound, at the source's size or the largest this device takes.
     * [range] in seconds cuts it to the frame; [overlays] go over the frames.
     */
    suspend fun render(
        context: Context,
        uri: Uri,
        output: File,
        codec: VideoCompressPlan.Codec,
        facts: AVEditFacts,
        range: ClosedFloatingPointRange<Double>? = null,
        overlays: VideoOverlays? = null,
        progress: AVEditProgress,
    ) {
        val rates = sourceRates(context, uri)
        val source = rates.video ?: VideoCompressPlan.sourceVideoBitrate(fileSize(context, uri), facts.duration, rates.audio)
        val cut = range?.let { AVEditEngine.micros(it.start)..AVEditEngine.micros(it.endInclusive) }
        val session = Session(context, uri, codec, facts, checkNotNull(output.parentFile), cut, overlays)
        try {
            if (facts.audioTracks > 0) session.addSound(null, progress)
            val size = withContext(Dispatchers.IO) { session.largest() }
            session.encode(output, size, VideoCompressPlan.renderBitrate(source, rates.videoMime, codec, size, facts.fps), progress)
        } finally {
            session.clean()
        }
    }

    /** One source's encodes: its sound is made once, then every try copies it. [cut] in microseconds; null is the whole file. */
    class Session(
        private val context: Context,
        private val uri: Uri,
        private val codec: VideoCompressPlan.Codec,
        private val facts: AVEditFacts,
        folder: File,
        private val cut: LongRange? = null,
        private val overlays: VideoOverlays? = null,
    ) {
        private val soundFile = File(folder, "sound.m4a")
        private val attempt = File(folder, "attempt.mp4")
        private val best = File(folder, "best.mp4")
        private var soundStartUs: Long? = null
        private var share = 0.0
        private var software = false

        /** Encodes the sound at [bitrate], or 128 kb/s a channel when null; without a call the result has none. */
        suspend fun addSound(bitrate: Int?, progress: AVEditProgress) {
            soundStartUs = sound(context, uri, soundFile, bitrate, cut ?: 0..AVEditEngine.micros(facts.duration), cut != null) { progress(it * AUDIO_SHARE) }
            share = AUDIO_SHARE
        }

        /**
         * One encode at a fixed average bitrate; [progress] goes on from the sound's share.
         * Hardware coders fail when other apps hold them, so a failure is tried once more on software ones.
         */
        suspend fun encode(output: File, size: VideoCompressPlan.Size, bitrate: Long, progress: AVEditProgress) {
            suspend fun pass() = transcode(context, uri, output, codec, facts, size, bitrate, soundStartUs?.let { soundFile to it }, software, cut, overlays) {
                progress(share + (1 - share) * it)
            }
            try {
                pass()
            } catch (e: Exception) {
                if (e is CancellationException || software) throw e
                Log.w("AVEdit", "software coders next", e)
                software = true
                pass()
            }
        }

        private fun encodes(size: VideoCompressPlan.Size) = encodes(codec, size, facts.fps, software)

        fun largest(): VideoCompressPlan.Size =
            VideoCompressPlan.sizes(VideoCompressPlan.Source(facts.width, facts.height, facts.fps)).let { sizes -> sizes.firstOrNull(::encodes) ?: sizes.first() }

        /** Auto: a fit at [first], a rung smaller each time nothing fits; false when not even the smallest does. */
        suspend fun fitStepping(output: File, first: VideoCompressPlan.Size, bitrate: Long, bytes: Double, onStep: suspend () -> Unit, progress: AVEditProgress): Boolean {
            val source = VideoCompressPlan.Source(facts.width, facts.height, facts.fps)
            var size = first
            while (!encodes(size) || !fit(output, size, bytes, progress)) {
                val next = VideoCompressPlan.autoSize(source, bitrate, codec, below = size.short)
                if (next.short >= size.short) return false
                size = next
                progress(0.0)
                onStep()
            }
            return true
        }

        private suspend fun fit(output: File, size: VideoCompressPlan.Size, bytes: Double, progress: AVEditProgress): Boolean {
            best.delete()
            val fits = VideoCompressPlan.fit(
                bytes, facts.duration, if (soundStartUs == null) 0 else soundFile.length(),
                write = { index, bitrate ->
                    encode(attempt, size, bitrate) { progress((index + it) / VideoCompressPlan.FIT_TRIES) }
                    attempt.length()
                },
                keep = { check(attempt.renameTo(best)) },
            )
            if (fits) check(best.renameTo(output))
            return fits
        }

        fun clean() = listOf(soundFile, attempt, best).forEach(File::delete)
    }

    private fun isHdr(format: MediaFormat): Boolean =
        format.int(MediaFormat.KEY_COLOR_TRANSFER) in setOf(MediaFormat.COLOR_TRANSFER_HLG, MediaFormat.COLOR_TRANSFER_ST2084)

    /** The first video track this device decodes: a Dolby Vision file also has a plain HEVC track. */
    private fun videoTrack(formats: List<MediaFormat>, software: Boolean): Pair<Int, String> {
        for ((index, format) in formats.withIndex()) {
            val mime = format.getString(MediaFormat.KEY_MIME)?.takeIf { it.startsWith("video/") } ?: continue
            val query = MediaFormat(format)
            // unsupported rates hide decoders
            query.removeKey(MediaFormat.KEY_FRAME_RATE)
            coders(mime, encodes = false, software).firstOrNull { it.getCapabilitiesForType(mime).isFormatSupported(query) }?.let { return index to it.name }
        }
        error("no decodable video")
    }

    /** The frames an exact cut keeps, by presentation time. */
    private fun CoroutineScope.frames(extractor: MediaExtractor, cut: LongRange): LongRange {
        extractor.seekTo(cut.first, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        val times = mutableListOf<Long>()
        while (extractor.sampleTrackIndex >= 0) {
            ensureActive()
            val sync = extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
            if (times.isNotEmpty() && sync && extractor.sampleTime >= cut.last) break
            times += extractor.sampleTime
            extractor.advance()
        }
        extractor.seekTo(cut.first, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        return AVEditEngine.exactFrames(times, cut.first, cut.last)
    }

    private suspend fun transcode(
        context: Context,
        uri: Uri,
        output: File,
        codec: VideoCompressPlan.Codec,
        facts: AVEditFacts,
        size: VideoCompressPlan.Size,
        bitrate: Long,
        sound: Pair<File, Long>?,
        software: Boolean,
        cut: LongRange?,
        overlays: VideoOverlays?,
        progress: AVEditProgress,
    ) = withContext(Dispatchers.IO) {
        val extractor = MediaExtractor()
        var encoder: MediaCodec? = null
        var decoder: MediaCodec? = null
        var gpu: VideoCompressScaler? = null
        var writer: Writer? = null
        output.delete()
        try {
            extractor.setDataSource(context, uri, null)
            val (track, decoderName) = videoTrack(extractor.formats(), software)
            val source = extractor.getTrackFormat(track)
            extractor.selectTrack(track)
            val kept = cut?.let { frames(extractor, it) }
            // the planned size is upright; the file keeps the stored orientation and its rotation
            val rotation = ((source.int(MediaFormat.KEY_ROTATION) ?: 0) % 360 + 360) % 360
            source.setInteger(MediaFormat.KEY_ROTATION, 0)
            source.setInteger(MediaFormat.KEY_ALLOW_FRAME_DROP, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && isHdr(source)) {
                source.setInteger(MediaFormat.KEY_COLOR_TRANSFER_REQUEST, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            }
            val turned = rotation % 180 != 0
            val chosen = encoder(codec, if (turned) size.height else size.width, if (turned) size.width else size.height, facts.fps, bitrate, software)
            val coder = MediaCodec.createByCodecName(chosen.name).also { encoder = it }
            coder.configure(chosen.format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val storedWidth = if (turned) facts.height else facts.width
            val storedHeight = if (turned) facts.width else facts.height
            val scaler = VideoCompressScaler(coder.createInputSurface(), chosen.width, chosen.height, storedWidth, storedHeight, rotation).also { gpu = it }
            val uprightWidth = if (turned) chosen.height else chosen.width
            val uprightHeight = if (turned) chosen.width else chosen.height
            coder.start()
            val reader = MediaCodec.createByCodecName(decoderName).also { decoder = it }
            reader.configure(source, scaler.input, null, 0)
            reader.start()
            val out = Writer(output, rotation, sound).also { writer = it }

            val span = cut ?: 0..AVEditEngine.micros(facts.duration)
            val info = MediaCodec.BufferInfo()
            var fed = false
            var decoded = false
            var reported = 0.0
            while (true) {
                ensureActive()
                if (!fed) {
                    val index = reader.dequeueInputBuffer(0)
                    if (index >= 0) {
                        val count = extractor.readSampleData(reader.getInputBuffer(index)!!, 0)
                        if (count < 0) {
                            reader.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            fed = true
                        } else {
                            reader.queueInputBuffer(index, 0, count, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                if (out.drain(coder, if (decoded) TIMEOUT_US else 0)) break
                if (decoded) continue
                val index = reader.dequeueOutputBuffer(info, TIMEOUT_US)
                if (index < 0) continue
                val pts = info.presentationTimeUs
                // edit lists hide early frames
                val shows = info.size > 0 && pts >= 0 && (kept == null || pts in kept)
                reader.releaseOutputBuffer(index, shows)
                if (shows) {
                    scaler.draw(if (cut == null) pts else AVEditEngine.exactTime(pts, cut.first), overlays?.at(pts, uprightWidth, uprightHeight))
                    val fraction = AVEditEngine.fraction(pts, span.first, span.last)
                    if (fraction - reported >= 0.005) {
                        reported = fraction
                        progress(fraction)
                    }
                }
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0 || kept != null && pts >= kept.last) {
                    coder.signalEndOfInputStream()
                    fed = true
                    decoded = true
                }
            }
            out.finish()
            progress(1.0)
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            gpu?.release()
            writer?.release()
            extractor.release()
        }
    }

    /** The MP4: encoded video from the codec, with [sound]'s packets written in between up to the same time. */
    private class Writer(output: File, rotation: Int, private val sound: Pair<File, Long>?) {
        private val muxer = MediaMuxer(output.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).apply { setOrientationHint(rotation) }
        private val packets = sound?.let { MediaExtractor() }
        private val info = MediaCodec.BufferInfo()
        private val packet = MediaCodec.BufferInfo()
        private var buffer = ByteBuffer.allocateDirect(1 shl 16)
        private var video = -1
        private var audio = -1
        private var shiftUs = 0L

        /** Writes what the encoder has ready, waiting up to [timeoutUs] for the first; true at the end of the stream. */
        fun drain(coder: MediaCodec, timeoutUs: Long): Boolean {
            var wait = timeoutUs
            while (true) {
                val index = coder.dequeueOutputBuffer(info, wait)
                wait = 0
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    video = muxer.addTrack(coder.outputFormat)
                    if (packets != null && sound != null) {
                        packets.setDataSource(sound.first.path)
                        packets.selectTrack(0)
                        val format = packets.getTrackFormat(0)
                        audio = muxer.addTrack(format)
                        shiftUs = sound.second - AVEditAudioEngine.micros(AAC_DELAY, format.getInteger(MediaFormat.KEY_SAMPLE_RATE))
                    }
                    muxer.start()
                } else if (index >= 0) {
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0) {
                        writeSound(info.presentationTimeUs)
                        val data = coder.getOutputBuffer(index)!!
                        data.position(info.offset)
                        data.limit(info.offset + info.size)
                        muxer.writeSampleData(video, data, info)
                    }
                    coder.releaseOutputBuffer(index, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return true
                } else if (index == MediaCodec.INFO_TRY_AGAIN_LATER) {
                    return false
                }
            }
        }

        private fun writeSound(untilUs: Long) {
            val packets = packets ?: return
            while (packets.sampleTime >= 0) {
                // rounding puts the first below zero
                val pts = (packets.sampleTime + shiftUs).let { if (it in -ROUNDING_US..0) 0 else it }
                if (pts > untilUs) return
                if (pts < 0) {
                    packets.advance()
                    continue
                }
                if (packets.sampleSize > buffer.capacity()) buffer = ByteBuffer.allocateDirect(packets.sampleSize.toInt())
                packet.set(0, packets.readSampleData(buffer, 0), pts, MediaCodec.BUFFER_FLAG_KEY_FRAME)
                muxer.writeSampleData(audio, buffer, packet)
                packets.advance()
            }
        }

        fun finish() {
            writeSound(Long.MAX_VALUE)
            muxer.stop()
        }

        fun release() {
            packets?.release()
            runCatching { muxer.release() }
        }
    }
}

private fun glProgram(vertex: String, fragment: String): Int {
    val program = GLES20.glCreateProgram()
    for ((type, code) in listOf(GLES20.GL_VERTEX_SHADER to vertex, GLES20.GL_FRAGMENT_SHADER to fragment)) {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, code)
        GLES20.glCompileShader(shader)
        GLES20.glAttachShader(program, shader)
    }
    GLES20.glLinkProgram(program)
    val linked = IntArray(1)
    GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linked, 0)
    check(linked[0] == GLES20.GL_TRUE) { GLES20.glGetProgramInfoLog(program) }
    return program
}

private fun glTexture(target: Int): Int {
    val names = IntArray(1)
    GLES20.glGenTextures(1, names, 0)
    GLES20.glBindTexture(target, names[0])
    for ((key, value) in listOf(
        GLES20.GL_TEXTURE_MIN_FILTER to GLES20.GL_LINEAR, GLES20.GL_TEXTURE_MAG_FILTER to GLES20.GL_LINEAR,
        GLES20.GL_TEXTURE_WRAP_S to GLES20.GL_CLAMP_TO_EDGE, GLES20.GL_TEXTURE_WRAP_T to GLES20.GL_CLAMP_TO_EDGE,
    )) GLES20.glTexParameteri(target, key, value)
    return names[0]
}

private fun floats(vararg values: Float): FloatBuffer =
    ByteBuffer.allocateDirect(values.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(values).apply { position(0) }

/** Draws a [VideoOverlay] over a stored frame of [width] by [height] that players turn [rotation] degrees clockwise. */
private class VideoOverlayPainter(private val width: Int, private val height: Int, private val rotation: Int) {
    private val program = glProgram(VERTEX, FRAGMENT)
    private val place = GLES20.glGetAttribLocation(program, "place")
    private val corner = GLES20.glGetAttribLocation(program, "corner")
    private val corners = floats(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)
    private val texture = glTexture(GLES20.GL_TEXTURE_2D)
    private var loaded: VideoOverlay? = null
    private var places = floats()

    fun draw(overlay: VideoOverlay) {
        GLES20.glUseProgram(program)
        if (overlay !== loaded) {
            loaded = overlay
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, overlay.image, 0)
            places = places(overlay)
        }
        GLES20.glEnableVertexAttribArray(place)
        GLES20.glVertexAttribPointer(place, 2, GLES20.GL_FLOAT, false, 0, places)
        GLES20.glEnableVertexAttribArray(corner)
        GLES20.glVertexAttribPointer(corner, 2, GLES20.GL_FLOAT, false, 0, corners)
        // bitmaps are premultiplied
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glDisableVertexAttribArray(place)
        GLES20.glDisableVertexAttribArray(corner)
    }

    private fun places(overlay: VideoOverlay): FloatBuffer {
        val turned = rotation % 180 != 0
        val across = (if (turned) height else width).toFloat()
        val down = (if (turned) width else height).toFloat()
        val points = listOf(0 to 0, 1 to 0, 0 to 1, 1 to 1).flatMap { (x, y) ->
            val (u, v) = AVEditEngine.stored((overlay.left + x * overlay.image.width) / across, (overlay.top + y * overlay.image.height) / down, rotation)
            listOf(u * 2 - 1, 1 - v * 2)
        }
        return floats(*points.toFloatArray())
    }

    private companion object {
        const val VERTEX = """
            attribute vec2 place;
            attribute vec2 corner;
            varying vec2 at;
            void main() {
                at = corner;
                gl_Position = vec4(place, 0.0, 1.0);
            }
        """
        const val FRAGMENT = """
            precision highp float;
            varying vec2 at;
            uniform sampler2D picture;
            void main() {
                gl_FragColor = texture2D(picture, at);
            }
        """
    }
}

/** Decoded frames drawn onto the encoder's input [surface] at another size, under an overlay. Every call from one thread. */
private class VideoCompressScaler(
    private val surface: Surface,
    private val width: Int,
    private val height: Int,
    sourceWidth: Int,
    sourceHeight: Int,
    rotation: Int,
) {
    private val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    private val callbacks = HandlerThread("video-compress").apply { start() }
    private val arrived = Semaphore(0)
    private val matrix = FloatArray(16)
    private val context: android.opengl.EGLContext
    private val window: android.opengl.EGLSurface
    private val texture: SurfaceTexture
    private val program: Int
    private val transform: Int
    private val position: Int
    private val corners = floats(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)
    private val painter by lazy(LazyThreadSafetyMode.NONE) { VideoOverlayPainter(width, height, rotation) }

    /** The decoder's output. */
    val input: Surface

    init {
        check(EGL14.eglInitialize(display, IntArray(2), 0, IntArray(2), 1))
        val configs = arrayOfNulls<EGLConfig>(1)
        val wanted = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGLExt.EGL_RECORDABLE_ANDROID, 1, EGL14.EGL_NONE,
        )
        check(EGL14.eglChooseConfig(display, wanted, 0, configs, 0, 1, IntArray(1), 0) && configs[0] != null)
        context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        window = EGL14.eglCreateWindowSurface(display, configs[0], surface, intArrayOf(EGL14.EGL_NONE), 0)
        check(EGL14.eglMakeCurrent(display, window, window, context))

        // bilinear reads two pixels a side
        val across = taps(sourceWidth, width)
        val down = taps(sourceHeight, height)
        program = glProgram(VERTEX, fragment(across, down))
        GLES20.glUseProgram(program)
        position = GLES20.glGetAttribLocation(program, "corner")
        GLES20.glUniform2f(GLES20.glGetUniformLocation(program, "spacing"), 1f / width / across, 1f / height / down)
        transform = GLES20.glGetUniformLocation(program, "transform")
        GLES20.glViewport(0, 0, width, height)
        texture = SurfaceTexture(glTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES))
        texture.setOnFrameAvailableListener({ arrived.release() }, Handler(callbacks.looper))
        input = Surface(texture)
    }

    private fun taps(from: Int, to: Int) = ceil(from / (2.0 * to)).toInt().coerceIn(1, 8)

    /** The next decoded frame, once it arrives, under [overlay], at [ptsUs]. */
    fun draw(ptsUs: Long, overlay: VideoOverlay?) {
        check(arrived.tryAcquire(5, TimeUnit.SECONDS)) { "no frame" }
        texture.updateTexImage()
        texture.getTransformMatrix(matrix)
        GLES20.glUseProgram(program)
        GLES20.glUniformMatrix4fv(transform, 1, false, matrix, 0)
        GLES20.glEnableVertexAttribArray(position)
        GLES20.glVertexAttribPointer(position, 2, GLES20.GL_FLOAT, false, 0, corners)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        overlay?.let(painter::draw)
        EGLExt.eglPresentationTimeANDROID(display, window, ptsUs * 1000)
        check(EGL14.eglSwapBuffers(display, window)) { "swap ${EGL14.eglGetError()}" }
    }

    fun release() {
        input.release()
        texture.release()
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(display, window)
        EGL14.eglDestroyContext(display, context)
        EGL14.eglReleaseThread()
        surface.release()
        callbacks.quitSafely()
    }

    private companion object {
        const val VERTEX = """
            attribute vec2 corner;
            varying vec2 at;
            void main() {
                at = corner;
                gl_Position = vec4(corner * 2.0 - 1.0, 0.0, 1.0);
            }
        """

        /** The mean of [across] by [down] samples spread over each output pixel. */
        fun fragment(across: Int, down: Int) = """
            #extension GL_OES_EGL_image_external : require
            precision highp float;
            varying vec2 at;
            uniform samplerExternalOES frame;
            uniform mat4 transform;
            uniform vec2 spacing;
            void main() {
                vec4 sum = vec4(0.0);
                for (int x = 0; x < $across; x++) {
                    for (int y = 0; y < $down; y++) {
                        vec2 offset = (vec2(float(x), float(y)) - vec2(${across - 1}.0, ${down - 1}.0) * 0.5) * spacing;
                        sum += texture2D(frame, (transform * vec4(at + offset, 0.0, 1.0)).xy);
                    }
                }
                gl_FragColor = sum / ${across * down}.0;
            }
        """
    }
}
