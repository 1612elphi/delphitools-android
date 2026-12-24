package com.delphi.delphitools.tools.audiovideo

import android.content.Context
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
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/** dt-ios VideoCompressEncoder: decode, scale on the GPU and encode at an average bitrate, over MediaCodec and MediaMuxer. */
object VideoCompressEncoder {
    /** Bits per second; [video] is null when the track does not say. */
    class Rates(val video: Double?, val audio: Int)

    private const val KEY_FRAME_SECONDS = 2
    private const val TIMEOUT_US = 10_000L
    private const val AUDIO_SHARE = 0.05

    /** Frames the platform AAC encoder puts before the sound, measured on c2.android.aac.encoder; MediaMuxer does not mark them. */
    private const val AAC_DELAY = 2048L

    suspend fun sourceRates(context: Context, uri: Uri): Rates = withContext(Dispatchers.IO) {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            val formats = extractor.formats()
            fun rate(kind: String) = formats.firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith(kind) == true }?.int(MediaFormat.KEY_BIT_RATE) ?: 0
            Rates(rate("video/").takeIf { it > 0 }?.toDouble(), rate("audio/"))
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

    /** The sound of [uri] as AAC at [bitrate], at most stereo, in [output]; false when the file has none. */
    private suspend fun sound(context: Context, uri: Uri, output: File, bitrate: Int, durationUs: Long, progress: AVEditProgress): Long? {
        var sink: AacSink? = null
        var startUs = 0L
        try {
            AVEditMedia.decode(context, uri) { pcm, rate, channels, ptsUs ->
                val out = sink ?: AacSink(output, rate, channels.coerceAtMost(2), bitrate).also {
                    sink = it
                    startUs = max(0, ptsUs)
                }
                out.write(VideoCompressPlan.stereo(pcm, channels))
                progress(AVEditEngine.fraction(ptsUs, 0, durationUs))
            }
            (sink ?: return null).finish()
        } finally {
            sink?.release()
        }
        return startUs
    }

    /** One source's encodes: its sound is made once, then every try copies it. */
    class Session(private val context: Context, private val uri: Uri, private val codec: VideoCompressPlan.Codec, private val facts: AVEditFacts, folder: File) {
        private val soundFile = File(folder, "sound.m4a")
        private val attempt = File(folder, "attempt.mp4")
        private val best = File(folder, "best.mp4")
        private var soundStartUs: Long? = null
        private var share = 0.0
        private var software = false
        private val durationUs = AVEditEngine.micros(facts.duration)

        /** Encodes the sound at [bitrate]; without a call the result has none. */
        suspend fun addSound(bitrate: Int, progress: AVEditProgress) {
            soundStartUs = sound(context, uri, soundFile, bitrate, durationUs) { progress(it * AUDIO_SHARE) }
            share = AUDIO_SHARE
        }

        /**
         * One encode at a fixed average bitrate; [progress] goes on from the sound's share.
         * Hardware coders fail when other apps hold them, so a failure is tried once more on software ones.
         */
        suspend fun encode(output: File, size: VideoCompressPlan.Size, bitrate: Long, progress: AVEditProgress) {
            suspend fun pass() = transcode(context, uri, output, codec, facts, size, bitrate, soundStartUs?.let { soundFile to it }, software) {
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

        private fun encodes(size: VideoCompressPlan.Size) =
            runCatching { encoder(codec, size.width, size.height, facts.fps, 1, software) }.isSuccess ||
                runCatching { encoder(codec, size.height, size.width, facts.fps, 1, software) }.isSuccess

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
            val scaler = VideoCompressScaler(coder.createInputSurface(), chosen.width, chosen.height, storedWidth, storedHeight).also { gpu = it }
            coder.start()
            val reader = MediaCodec.createByCodecName(decoderName).also { decoder = it }
            reader.configure(source, scaler.input, null, 0)
            reader.start()
            val out = Writer(output, rotation, sound).also { writer = it }

            val durationUs = AVEditEngine.micros(facts.duration)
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
                val shows = info.size > 0 && pts >= 0
                reader.releaseOutputBuffer(index, shows)
                if (shows) {
                    scaler.draw(pts)
                    val fraction = AVEditEngine.fraction(pts, 0, durationUs)
                    if (fraction - reported >= 0.005) {
                        reported = fraction
                        progress(fraction)
                    }
                }
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                    coder.signalEndOfInputStream()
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
                val pts = packets.sampleTime + shiftUs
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

/** Decoded frames drawn onto the encoder's input [surface] at another size. Every call from one thread. */
private class VideoCompressScaler(private val surface: Surface, private val width: Int, private val height: Int, sourceWidth: Int, sourceHeight: Int) {
    private val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    private val callbacks = HandlerThread("video-compress").apply { start() }
    private val arrived = Semaphore(0)
    private val matrix = FloatArray(16)
    private val context: android.opengl.EGLContext
    private val window: android.opengl.EGLSurface
    private val texture: SurfaceTexture
    private val transform: Int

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

        val program = GLES20.glCreateProgram()
        // bilinear reads two pixels a side
        val across = taps(sourceWidth, width)
        val down = taps(sourceHeight, height)
        for ((type, code) in listOf(GLES20.GL_VERTEX_SHADER to VERTEX, GLES20.GL_FRAGMENT_SHADER to fragment(across, down))) {
            val shader = GLES20.glCreateShader(type)
            GLES20.glShaderSource(shader, code)
            GLES20.glCompileShader(shader)
            GLES20.glAttachShader(program, shader)
        }
        GLES20.glLinkProgram(program)
        val linked = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linked, 0)
        check(linked[0] == GLES20.GL_TRUE) { GLES20.glGetProgramInfoLog(program) }
        GLES20.glUseProgram(program)
        val corners = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer().put(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f))
        corners.position(0)
        val position = GLES20.glGetAttribLocation(program, "corner")
        GLES20.glEnableVertexAttribArray(position)
        GLES20.glVertexAttribPointer(position, 2, GLES20.GL_FLOAT, false, 0, corners)
        GLES20.glUniform2f(GLES20.glGetUniformLocation(program, "spacing"), 1f / width / across, 1f / height / down)
        transform = GLES20.glGetUniformLocation(program, "transform")
        GLES20.glViewport(0, 0, width, height)

        val names = IntArray(1)
        GLES20.glGenTextures(1, names, 0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, names[0])
        for ((key, value) in listOf(
            GLES20.GL_TEXTURE_MIN_FILTER to GLES20.GL_LINEAR, GLES20.GL_TEXTURE_MAG_FILTER to GLES20.GL_LINEAR,
            GLES20.GL_TEXTURE_WRAP_S to GLES20.GL_CLAMP_TO_EDGE, GLES20.GL_TEXTURE_WRAP_T to GLES20.GL_CLAMP_TO_EDGE,
        )) GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, key, value)
        texture = SurfaceTexture(names[0])
        texture.setOnFrameAvailableListener({ arrived.release() }, Handler(callbacks.looper))
        input = Surface(texture)
    }

    private fun taps(from: Int, to: Int) = ceil(from / (2.0 * to)).toInt().coerceIn(1, 8)

    /** The next decoded frame, once it arrives, at [ptsUs]. */
    fun draw(ptsUs: Long) {
        check(arrived.tryAcquire(5, TimeUnit.SECONDS)) { "no frame" }
        texture.updateTexImage()
        texture.getTransformMatrix(matrix)
        GLES20.glUniformMatrix4fv(transform, 1, false, matrix, 0)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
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
