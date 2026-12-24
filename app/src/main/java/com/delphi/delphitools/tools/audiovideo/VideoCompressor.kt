package com.delphi.delphitools.tools.audiovideo

import android.app.Application
import android.net.Uri
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.delphi.delphitools.R
import com.delphi.delphitools.canon.CanonButton
import com.delphi.delphitools.canon.CanonCanvasBoxing
import com.delphi.delphitools.canon.CanonCanvasSize
import com.delphi.delphitools.canon.CanonCompressionScale
import com.delphi.delphitools.canon.CanonDecimalField
import com.delphi.delphitools.canon.CanonGrid
import com.delphi.delphitools.canon.CanonHeading
import com.delphi.delphitools.canon.CanonReadout
import com.delphi.delphitools.canon.CanonReadoutBand
import com.delphi.delphitools.canon.CanonReadoutRowHeight
import com.delphi.delphitools.canon.CanonRow
import com.delphi.delphitools.canon.CanonRows
import com.delphi.delphitools.canon.CanonSection
import com.delphi.delphitools.canon.CanonSegmented
import com.delphi.delphitools.canon.CanonSplit
import com.delphi.delphitools.canon.CanonStatusRow
import com.delphi.delphitools.canon.CanonTile
import com.delphi.delphitools.canon.CanonTiles
import com.delphi.delphitools.canon.CanonTone
import com.delphi.delphitools.canon.canonSmpte
import com.delphi.delphitools.canon.pencil
import com.delphi.delphitools.settings.OutputPrefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private const val THUMBNAIL_COUNT = 24
private val STRIP_HEIGHT = 56.dp

// height over width
private const val TALLEST = 1.25f
private val TALLEST_PREVIEW = 340.dp

private val TARGETS = listOf(
    // https://support.discord.com/hc/en-us/articles/25444343291031-File-Attachments-FAQ
    "Discord" to 20, "Nitro Basic" to 50, "Nitro" to 1000,
    // below Outlook.com's 20 MB and Gmail's 25 MB attachment limits
    "Email" to 15,
    // https://faq.whatsapp.com/453914586839706 (slower connections)
    "WhatsApp" to 64,
    // https://docs.github.com/en/get-started/writing-on-github/working-with-advanced-formatting/attaching-files
    "GitHub" to 10,
    // https://slack.com/help/articles/201330736-Add-files-to-Slack
    "Slack" to 1000,
    // https://telegram.org/faq
    "Telegram" to 2000,
    // https://help.x.com/en/using-x/x-videos
    "X" to 512,
)
private val TARGET_LABELS = TARGETS.map { (name, mb) -> "$name ${if (mb >= 1000) "${mb / 1000} GB" else "$mb MB"}" } + "Custom"
private val CAPS = listOf(null, 1080, 720, 480)
private val AUDIO_RATES = listOf(64_000, 96_000, 128_000, 160_000)
private val CODECS = VideoCompressPlan.Codec.entries

/** dt-ios VideoCompressorViewController: a video re-encoded to fit a file size, or at a quality level. */
class VideoCompressorModel(application: Application) : AndroidViewModel(application) {
    /** [bitrate]: the one asked for; null for quality mode and Auto. */
    data class Outcome(val bitrate: Long?, val target: Double?, val encoded: Long, val kept: Boolean, val retried: Boolean)

    val source = AVEditSource(application, viewModelScope)
    val playback = AVEditPlayback(application, viewModelScope)
    val job = AVEditJob(viewModelScope, avEditRoot(application, "video-compressor"))
    var details by mutableStateOf<List<AVEditProbeSection>>(emptyList())
        private set
    var sourceBytes by mutableLongStateOf(0)
        private set
    private var rates by mutableStateOf<VideoCompressEncoder.Rates?>(null)
    private var factsTask: Job? = null
    private var shown: File? = null

    /** Encoders found on this device. */
    var codecs by mutableStateOf(setOf(VideoCompressPlan.Codec.Avc))
        private set
    var sizeMode by mutableStateOf(true)
        private set
    var preset by mutableIntStateOf(0)
        private set
    var customMb by mutableStateOf(20.0)
        private set
    var auto by mutableStateOf(true)
        private set
    private var manualKbps by mutableStateOf<Int?>(null)
    var quality by mutableStateOf(VideoCompressPlan.Quality.Medium)
        private set
    var cap by mutableIntStateOf(0)
        private set
    var codec by mutableStateOf(VideoCompressPlan.Codec.Avc)
        private set
    private var wantsAudio by mutableStateOf(true)
    var audioRate by mutableIntStateOf(2)
        private set

    var outcome by mutableStateOf<Outcome?>(null)
        private set
    var attempt by mutableIntStateOf(1)
        private set

    /** Auto found no size that fits the target. */
    private var exhausted by mutableStateOf(false)

    init {
        viewModelScope.launch { codecs = VideoCompressEncoder.codecs() }
    }

    val silent get() = source.facts?.audioTracks == 0
    val keepsAudio get() = wantsAudio && !silent
    val audioBitrate get() = if (keepsAudio) AUDIO_RATES[audioRate] else 0
    val autoMode get() = sizeMode && auto
    val isCustom get() = preset == TARGETS.size
    private val targetBytes get() = if (sizeMode) (if (isCustom) customMb else TARGETS[preset].second.toDouble()) * VideoCompressPlan.MB else null
    private val planSource get() = source.facts?.takeIf { it.width > 0 && it.height > 0 }?.let { VideoCompressPlan.Source(it.width, it.height, it.fps) }

    val planned: VideoCompressPlan.Bitrate?
        get() {
            val target = targetBytes ?: return null
            if (source.duration <= 0) return null
            val fromSource = rates?.video ?: VideoCompressPlan.sourceVideoBitrate(sourceBytes, source.duration, rates?.audio ?: 0)
            return VideoCompressPlan.planBitrate(target, source.duration, audioBitrate, fromSource)
        }

    val size: VideoCompressPlan.Size?
        get() {
            val source = planSource ?: return null
            val planned = planned
            if (autoMode && planned != null) return VideoCompressPlan.autoSize(source, planned.bitrate, codec)
            return VideoCompressPlan.capSize(source.width, source.height, if (autoMode) null else CAPS[cap])
        }

    val isManual get() = sizeMode && !auto && manualKbps != null

    val bitrate: Long?
        get() {
            manualKbps?.takeIf { isManual }?.let { return it * 1000L }
            if (!sizeMode) return size?.let { VideoCompressPlan.qualityBitrate(quality, codec, it) }
            return planned?.bitrate
        }

    val shownKbps get() = manualKbps?.toDouble() ?: max(0.0, ((planned?.bitrate ?: 0) / 1000.0).roundToLong().toDouble())

    val unreachable: Boolean
        get() = exhausted || planned?.let { !it.capped && it.bitrate < VideoCompressPlan.MIN_VIDEO_BITRATE } ?: false

    val ready get() = !job.busy && size != null && source.duration > 0 && sourceBytes > 0 && codec in codecs && !unreachable

    private fun edit(change: () -> Unit) {
        change()
        reset()
    }

    fun selectMode(index: Int) = edit { sizeMode = index == 0 }
    fun selectPreset(index: Int) = edit {
        preset = index
        manualKbps = null
    }

    fun changeCustom(mb: Double) = edit {
        customMb = mb
        manualKbps = null
    }

    fun selectPlan(index: Int) = edit { auto = index == 0 }
    fun changeManual(kbps: Double) = edit { manualKbps = kbps.roundToInt() }
    fun selectQuality(index: Int) = edit { quality = VideoCompressPlan.Quality.entries[index] }
    fun selectCap(index: Int) = edit { cap = index }
    fun selectCodec(index: Int) = edit { codec = CODECS[index] }
    fun selectAudio(index: Int) = edit { wantsAudio = index == 0 }
    fun selectAudioRate(index: Int) = edit { audioRate = index }

    fun load(uri: Uri) {
        clear()
        factsTask = viewModelScope.launch {
            sourceBytes = VideoCompressEncoder.fileSize(getApplication(), uri)
            rates = VideoCompressEncoder.sourceRates(getApplication(), uri)
        }
        source.load(uri, THUMBNAIL_COUNT) { facts ->
            // a smaller source has fewer caps
            if (!offers(cap, facts)) cap = 0
            playback.fps = facts.fps
            playback.open(uri, 0.0..facts.duration)
        }
    }

    private fun offers(cap: Int, facts: AVEditFacts?) = CAPS[cap]?.let { it < min(facts?.width ?: 0, facts?.height ?: 0) } ?: true

    val disabledCaps get() = CAPS.indices.filterNot { offers(it, source.facts) }.toSet()

    fun clear() {
        factsTask?.cancel()
        sourceBytes = 0
        rates = null
        manualKbps = null
        playback.release()
        reset()
        source.clear()
        details = emptyList()
        shown = null
    }

    private fun reset() {
        exhausted = false
        outcome = null
        job.reset()
    }

    fun compress() {
        start(size ?: return, bitrate ?: return, retried = false)
    }

    fun retry() {
        val previous = outcome ?: return
        val bitrate = previous.bitrate ?: return
        val target = previous.target ?: return
        start(size ?: return, VideoCompressPlan.retryBitrate(bitrate, target, previous.encoded), retried = true)
    }

    private fun start(first: VideoCompressPlan.Size, bitrate: Long, retried: Boolean) {
        val uri = source.uri ?: return
        val facts = source.facts ?: return
        if (job.busy || !ready && !retried) return
        playback.pause()
        val context = getApplication<Application>()
        val target = targetBytes
        val fits = autoMode && target != null
        val codec = codec
        val audio = audioBitrate
        val sourceBytes = sourceBytes
        val extension = source.name.substringAfterLast('.', "").lowercase()
        reset()
        attempt = 1
        job.startProvisional(OutputPrefs.filename(source.baseName, "compressed", "mp4")) { output, progress ->
            val folder = checkNotNull(output.parentFile)
            val session = VideoCompressEncoder.Session(context, uri, codec, facts, folder)
            try {
                if (audio > 0) session.addSound(audio, progress)
                if (fits) {
                    // a file larger than the source is never kept: aim no higher
                    val done = session.fitStepping(output, first, bitrate, min(target, sourceBytes.toDouble()), { withContext(Dispatchers.Main) { attempt++ } }, progress)
                    if (!done) {
                        withContext(Dispatchers.Main) {
                            job.reset()
                            exhausted = true
                        }
                        throw CancellationException()
                    }
                } else {
                    session.encode(output, first, bitrate, progress)
                }
            } finally {
                session.clean()
            }
            val encoded = output.length()
            val kept = encoded > sourceBytes
            var written = output
            if (kept) {
                // the original goes back as it came, under its own extension
                output.delete()
                if (extension.isNotEmpty()) written = File(folder, "${output.nameWithoutExtension}.$extension")
                checkNotNull(context.contentResolver.openInputStream(uri)).use { from -> written.outputStream().use(from::copyTo) }
            }
            withContext(Dispatchers.Main) {
                outcome = Outcome(if (fits) null else bitrate, target, encoded, kept, retried || fits)
            }
            written
        }
    }

    /** The result plays from now, a kept original as the source; its details fill the sidebar. */
    fun show(output: File?) {
        if (output == shown) return
        shown = output
        details = emptyList()
        val uri = output?.takeIf { outcome?.kept != true }?.let(Uri::fromFile) ?: source.uri ?: return
        if (source.duration > 0) playback.open(uri, 0.0..source.duration)
        if (output == null) return
        viewModelScope.launch {
            val sections = AVEditMedia.probe(getApplication(), output)
            if (shown == output) details = sections
        }
    }

    override fun onCleared() = clear()
}

private fun kbps(bits: Number) = "${(bits.toDouble() / 1000).roundToInt()} kbps"

@Composable
fun VideoCompressor(model: VideoCompressorModel = viewModel()) {
    val source = model.source
    val playback = model.playback
    val job = model.job
    AVEditPageEffects(playback, model::clear)
    val output = job.output.takeIf { !job.busy && !job.failed }
    LaunchedEffect(output) { model.show(output) }

    val facts = source.facts
    val loaded = source.uri != null
    val busy = job.busy
    val ready = (facts?.duration ?: 0.0) > 0
    var detail = facts?.meta ?: ""
    if (detail.isNotEmpty() && model.sourceBytes > 0) detail += " · " + VideoCompressPlan.formatMb(model.sourceBytes)
    val aspect = if (facts != null && facts.height > 0) facts.width.toFloat() / facts.height else 16f / 9
    val outcome = model.outcome.takeIf { !busy }

    val scale = CanonSection.canvas(CanonCanvasSize.Fixed(176.dp), boxing = CanonCanvasBoxing.UnlessWide) {
        CanonCompressionScale(model.sourceBytes, outcome?.encoded ?: 0, "Compressed", isWorking = busy)
    }
    val sourceRows = CanonSection.of {
        CanonRows {
            if (!loaded) {
                AVEditDrop(model::load)
            } else {
                CanonHeading("Source")
                AVEditFileRow(source.name, detail, if (source.failed) "Couldn't read that file's container" else null, model::clear)
            }
        }
    }
    val canvas = CanonSection.canvas(
        CanonCanvasSize.Aspect(max(aspect, 1 / TALLEST)),
        background = Color.Black,
        maxHeight = TALLEST_PREVIEW,
        boxing = CanonCanvasBoxing.UnlessWide,
    ) { AVEditPlayerView(playback, aspect) }

    val planned = model.planned
    val qualities = listOf("Low", "Medium", "High")
    val target = CanonSection.of {
        CanonRows {
            CanonHeading("Target")
            CanonSegmented(listOf("Size", "Quality"), if (model.sizeMode) 0 else 1, enabled = !busy, onSelect = model::selectMode)
            if (model.sizeMode) {
                CanonSegmented(TARGET_LABELS, model.preset, columns = 2, enabled = !busy, onSelect = model::selectPreset)
                if (model.isCustom) {
                    CanonRow("Custom", flush = true) {
                        CanonDecimalField(model.customMb, model::changeCustom, unit = "MB", step = 1.0, decimals = 1, range = 0.1..4000.0, enabled = !busy)
                    }
                }
                CanonSegmented(listOf("Auto", "Manual"), if (model.auto) 0 else 1, enabled = !busy, onSelect = model::selectPlan)
                if (!model.auto) {
                    CanonRow("Video bitrate", flush = true) {
                        CanonDecimalField(
                            model.shownKbps, model::changeManual, unit = "kbps", step = 100.0, decimals = 0, range = 64.0..200_000.0,
                            enabled = !busy && planned != null,
                        )
                    }
                }
            } else {
                CanonSegmented(qualities, model.quality.ordinal, enabled = !busy, onSelect = model::selectQuality)
            }
            CanonTiles(
                listOf(
                    CanonTile("Size", model.size?.let { "${it.width} × ${it.height}" } ?: "—"),
                    CanonTile(
                        if (planned?.capped == true && !model.isManual) "Video (capped)" else "Video",
                        if (model.sizeMode) model.bitrate?.let { kbps(max(0, it)) } ?: "—" else qualities[model.quality.ordinal],
                    ),
                    CanonTile("Audio", if (model.audioBitrate > 0) kbps(model.audioBitrate) else "None"),
                )
            )
            if (model.unreachable) CanonStatusRow("That's not a lot of space. Raise it or maybe remove the audio track?", CanonTone.Warn)
        }
    }
    val options = CanonSection.of {
        CanonRows {
            if (!model.autoMode) {
                CanonHeading("Resolution")
                CanonSegmented(listOf("Original", "1080p", "720p", "480p"), model.cap, enabled = !busy, disabledIndices = model.disabledCaps, onSelect = model::selectCap)
            }
            CanonHeading("Codec")
            CanonSegmented(
                CODECS.map { it.label }, model.codec.ordinal, enabled = !busy,
                disabledIndices = CODECS.indices.filter { CODECS[it] !in model.codecs }.toSet(), onSelect = model::selectCodec,
            )
            CanonHeading("Audio")
            CanonSegmented(
                listOf("Keep", "Drop"), if (model.keepsAudio) 0 else 1, enabled = !busy && !model.silent, onSelect = model::selectAudio,
            )
            CanonSegmented(
                AUDIO_RATES.map { "${it / 1000} kbps" }, model.audioRate, columns = 4, enabled = !busy && model.keepsAudio, onSelect = model::selectAudioRate,
            )
            if (model.silent) CanonStatusRow("No audio detected", CanonTone.Muted)
        }
    }
    val run = CanonSection.of {
        CanonRows {
            AVEditJobPanel(
                job,
                "Compress",
                pencil(R.drawable.pencil_minimize_2),
                "Couldn't re-encode. Try H264 or a lower resolution.",
                enabled = model.ready,
                onStart = model::compress,
            )
            if (busy && model.attempt > 1) CanonStatusRow("Attempt ${model.attempt}", CanonTone.Muted)
            if (outcome == null || output == null) return@CanonRows
            if (outcome.kept) {
                CanonStatusRow("This is awkward, um, this file actually came out larger. Keep your original instead.", CanonTone.Muted)
            }
            val limit = outcome.target ?: return@CanonRows
            if ((if (outcome.kept) model.sourceBytes else outcome.encoded) <= limit) {
                CanonStatusRow("Under target", CanonTone.Ok)
            } else {
                CanonStatusRow(
                    if (outcome.retried) "Sorry chief, still over. Maybe a lower resolution?" else "Encoded over the file limit. Maybe retry at a lower bit rate?",
                    CanonTone.Warn,
                )
                if (!outcome.retried) CanonButton("Retry", icon = pencil(R.drawable.pencil_rotate_ccw), onClick = model::retry)
            }
        }
    }
    val info = CanonSection.of { CanonRows { AVEditDetails(model.details) } }
    val banner = CanonSection.canvas(CanonCanvasSize.Fixed(STRIP_HEIGHT + CanonReadoutRowHeight)) {
        CanonReadoutBand(
            playback.transport,
            Modifier.fillMaxSize(),
            readout = CanonReadout.Below,
            format = canonSmpte(max(1, (facts?.fps ?: 30.0).roundToInt())),
            idle = facts?.duration?.takeIf { it > 0 },
        ) { playhead -> AVEditFilmstrip(source.thumbnails, source.duration, playhead) { if (ready) playback.scrub(it) } }
    }

    CanonSplit(
        sidebar = listOf(scale, info),
        main = if (loaded) listOf(sourceRows, canvas, target, options, run) else listOf(sourceRows),
        banner = banner,
        bannerSticks = true,
        mainLeadsStacked = true,
        isFooterHidden = !loaded,
        footer = {
            CanonGrid {
                AVEditLoopButton(playback, ready)
                AVEditPlayButton(playback, ready)
                AVEditStopButton(playback)
            }
        },
    )
}
