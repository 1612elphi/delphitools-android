package com.delphi.delphitools.settings

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageDecoder
import android.graphics.SurfaceTexture
import android.net.Uri
import android.text.format.Formatter
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import com.delphi.delphitools.R
import com.delphi.delphitools.canon.CanonButton
import com.delphi.delphitools.canon.CanonGrid
import com.delphi.delphitools.canon.CanonHeading
import com.delphi.delphitools.canon.CanonLoader
import com.delphi.delphitools.canon.CanonMetrics
import com.delphi.delphitools.canon.canonClickable
import com.delphi.delphitools.canon.pencil
import com.delphi.delphitools.shell.LocalShellStores
import com.delphi.delphitools.tools.FileExport
import com.delphi.delphitools.tools.audiovideo.WhisperModelStore
import com.delphi.delphitools.tools.colour.ColourCameraDevice
import com.delphi.delphitools.ui.theme.CanonText
import com.delphi.delphitools.ui.theme.DelphiMono
import com.delphi.delphitools.ui.theme.LocalDelphiColours
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.InputStream
import kotlin.math.max

// px, longest side
private const val SEARCH_EDGE = 2400

// exceeds any settings file
private const val MAX_FILE_BYTES = 4_000_000

/** What the page asks about before it acts; the messages are web copy. */
private sealed class Question(val title: String, val verb: String, val message: String?) {
    data object Models : Question("Clear models", "Clear", "All ML models will be deleted, but can be redownloaded at any time.")
    data object Favourites : Question("Clear favourites", "Clear", "All favourited tools will no longer be favourited")
    data object Reset : Question("Reset settings", "Reset", "Reset all settings to default")
    data object Everything : Question("Nuclear option", "Clear", "Delete all settings, inputs and documents")
    data class Replace(val json: String) : Question("Import settings", "Import", null)
}

/** dt-ios DataSettingsPage. [scanned]: settings read from a code, taken once with [onTaken]. */
@Composable
internal fun DataSettings(scanned: String?, onTaken: () -> Unit, open: (SettingsSub) -> Unit) {
    val c = LocalDelphiColours.current
    val context = LocalContext.current
    val stores = LocalShellStores.current
    val scope = rememberCoroutineScope()
    var question by remember { mutableStateOf<Question?>(null) }
    var outcome by remember { mutableStateOf<SettingsTransfer.Outcome?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    val areas by produceState(emptyList<StoredData.Area>(), revision) {
        WhisperModelStore.refresh(context)
        value = StoredData.usage(context)
    }

    fun take(json: String?) {
        val transfer = SettingsTransfer(context)
        if (json != null && transfer.values(json) != null) question = Question.Replace(json) else outcome = SettingsTransfer.Outcome(false, emptyList())
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { take(withContext(Dispatchers.IO) { readText(context, uri) }) }
    }
    LaunchedEffect(scanned) {
        if (scanned != null) {
            take(scanned)
            onTaken()
        }
    }

    SettingsPage {
        SettingSwitch("Remember inputs", "Remember inputs in tools between visits", AppSettings.rememberInputs.value) { on ->
            AppSettings.rememberInputs.value = on
            if (!on) RememberedInput.forgetAll(context)
        }
        CanonHeading("Storage used")
        for (area in areas) SettingInfo(area.name, Formatter.formatFileSize(context, area.bytes))
        SettingAction("Export settings", "Export settings as a file") {
            val json = SettingsTransfer(context).exportJson()
            scope.launch { FileExport.share(context, json.toByteArray(), SettingsTransfer.FILENAME, "application/json") }
        }
        // providers mislabel json
        SettingAction("Import settings", "Import settings from a file") { pick.launch(arrayOf("application/json", "text/*", "application/octet-stream")) }
        outcome?.let { ImportResult(it) }
        SettingAction("Settings QR", "Show settings as a QR code to be scanned on another device") { open(SettingsSub.Code) }
        SettingAction("Scan settings", "Scan a settings QR code from another device") { open(SettingsSub.Scan) }
        if (WhisperModelStore.installed.isNotEmpty()) SettingAction("Clear models") { question = Question.Models }
        SettingAction("Clear favourites", "Remove all starred tools", destructive = true, enabled = stores.favourites.isNotEmpty()) {
            question = Question.Favourites
        }
        SettingAction("Reset settings", "Reset all settings to default", destructive = true) { question = Question.Reset }
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = CanonMetrics.rowHeight)
                .canonClickable { question = Question.Everything }
                .background(c.destructive),
            contentAlignment = Alignment.Center,
        ) { Text("Nuclear option", style = CanonText.bodySemibold, color = c.background) }
    }

    question?.let { asked ->
        ConfirmDialog(asked.title, asked.message, asked.verb, { question = null }) {
            when (asked) {
                Question.Favourites -> stores.clearFavourites()
                Question.Reset -> SettingsTransfer(context).reset()
                is Question.Replace -> outcome = SettingsTransfer(context).importJson(asked.json)
                Question.Models -> scope.launch {
                    StoredData.removeModels(context)
                    revision++
                }
                Question.Everything -> scope.launch { StoredData.clearEverything(context) }
            }
            if (asked != Question.Everything) revision++
        }
    }
}

@Composable
private fun ImportResult(outcome: SettingsTransfer.Outcome) = SettingRow {
    val c = LocalDelphiColours.current
    if (!outcome.ok) {
        Text("This file contains no settings, so nothing was changed.", style = CanonText.body, color = c.destructive)
        return@SettingRow
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Imported", style = CanonText.body, color = c.foreground)
        if (outcome.dropped.isNotEmpty()) {
            Text("Dropped", style = CanonText.caption, color = c.mutedForeground)
            Text(outcome.dropped.joinToString("\n"), style = CanonText.caption.copy(fontFamily = DelphiMono), color = c.mutedForeground)
        }
    }
}

/** Null when the file cannot be read or is too large for settings. */
private fun readText(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.openInputStream(uri)?.use { it.readAtMost(MAX_FILE_BYTES) }?.decodeToString()
}.getOrNull()

private fun InputStream.readAtMost(limit: Int): ByteArray? {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(64 * 1024)
    while (true) {
        val count = read(buffer)
        if (count < 0) return out.toByteArray()
        out.write(buffer, 0, count)
        if (out.size() > limit) return null
    }
}

/** dt-ios SettingsCodeSheet: the settings as a code, black on white in every theme. */
@Composable
internal fun SettingsCodePage() {
    val c = LocalDelphiColours.current
    val context = LocalContext.current
    val json = remember { SettingsTransfer(context).exportJson(pretty = false) }
    val code by produceState<Pair<Boolean, List<BooleanArray>?>>(false to null) {
        value = withContext(Dispatchers.Default) { true to SettingsCode.modules(json) }
    }
    Box(Modifier.fillMaxSize().background(c.background).navigationBarsPadding().padding(20.dp), contentAlignment = Alignment.Center) {
        val (ready, modules) = code
        when {
            !ready -> CanonLoader()
            modules == null -> Text(
                "Settings are too large for a QR code. Please use Export settings instead.",
                style = CanonText.body, color = c.foreground, textAlign = TextAlign.Center,
            )
            else -> Canvas(Modifier.widthIn(max = 560.dp).fillMaxWidth().aspectRatio(1f, matchHeightConstraintsFirst = true).semantics { contentDescription = "Settings QR" }) {
                drawRect(Color.White)
                // whole pixels, even modules
                val module = (size.minDimension / (modules.size + 8)).toInt().toFloat()
                val origin = ((size.minDimension - module * modules.size) / 2).toInt().toFloat()
                modules.forEachIndexed { y, row ->
                    row.forEachIndexed { x, dark ->
                        if (dark) drawRect(Color.Black, Offset(origin + x * module, origin + y * module), Size(module, module))
                    }
                }
            }
        }
    }
}

/** dt-ios SettingsScanSheet: the camera where there is one, a picture, or the clipboard. */
@Composable
internal fun SettingsScanPage(onFound: (String) -> Unit) {
    val c = LocalDelphiColours.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var failed by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var granted by remember { mutableStateOf(context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    val device by produceState<ColourCameraDevice?>(null) {
        value = withContext(Dispatchers.IO) { runCatching { ColourCameraDevice.backCamera(context.applicationContext) }.getOrNull() }
        if (value != null && !granted) ask.launch(Manifest.permission.CAMERA)
    }

    fun look(uri: Uri) {
        searching = true
        scope.launch {
            val found = withContext(Dispatchers.Default) { codeIn(context, uri) }
            searching = false
            if (found != null) onFound(found) else failed = true
        }
    }

    fun paste() {
        val item = runCatching { context.getSystemService(ClipboardManager::class.java)?.primaryClip?.getItemAt(0) }.getOrNull()
        val text = item?.text?.toString()?.let(SettingsQrPayload::decode)
        val uri = item?.uri
        when {
            text != null -> onFound(text)
            uri != null -> look(uri)
            else -> failed = true
        }
    }

    val photo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { if (it != null) look(it) }

    Column(Modifier.fillMaxSize().background(c.background).navigationBarsPadding()) {
        val camera = device
        Box(Modifier.weight(1f).fillMaxWidth().background(c.muted), contentAlignment = Alignment.Center) {
            if (camera != null && granted) {
                CodeCamera(camera, onFound)
            } else {
                Icon(pencil(R.drawable.pencil_qr_code), null, tint = c.mutedForeground, modifier = Modifier.size(34.dp))
            }
            if (searching) CanonLoader()
        }
        if (failed) {
            Text("No settings QR code found.", style = CanonText.body, color = c.destructive, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(12.dp))
        }
        CanonGrid(Modifier.background(c.border).padding(vertical = CanonMetrics.hairline)) {
            val cell = Modifier.weight(1f).fillMaxHeight().heightIn(min = CanonMetrics.secondaryHeight)
            CanonButton("Photo", cell, enabled = !searching, icon = pencil(R.drawable.pencil_image)) {
                failed = false
                photo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
            CanonButton("Paste", cell, enabled = !searching, icon = pencil(R.drawable.pencil_clipboard_paste)) {
                failed = false
                paste()
            }
        }
    }
}

private fun codeIn(context: Context, uri: Uri): String? = runCatching {
    val image = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val scale = max(info.size.width, info.size.height) / SEARCH_EDGE.toFloat()
        if (scale > 1) decoder.setTargetSize((info.size.width / scale).toInt().coerceAtLeast(1), (info.size.height / scale).toInt().coerceAtLeast(1))
    }
    val pixels = IntArray(image.width * image.height)
    image.getPixels(pixels, 0, image.width, 0, 0, image.width, image.height)
    SettingsCode.inPicture(pixels, image.width, image.height)
}.getOrNull()

/** The back camera, filled edge to edge, until a settings code is in view. */
@Composable
private fun CodeCamera(device: ColourCameraDevice, onFound: (String) -> Unit) {
    val view = LocalView.current
    val found by rememberUpdatedState(onFound)
    var texture by remember { mutableStateOf<SurfaceTexture?>(null) }
    var started by remember { mutableStateOf(false) }
    val rotation = view.display?.rotation ?: Surface.ROTATION_0
    LifecycleStartEffect(Unit) {
        started = true
        onStopOrDispose { started = false }
    }
    DisposableEffect(texture, started, rotation) {
        val surface = texture
        var done = false
        if (surface != null && started) {
            device.open(surface, rotation * 90) { frame ->
                val json = if (done) null else SettingsCode.inFrame(frame.y, frame.yRowStride, frame.sensorWidth, frame.sensorHeight)
                if (json != null) {
                    done = true
                    view.post { found(json) }
                }
            }
        }
        onDispose { device.close() }
    }
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds().semantics { contentDescription = "Camera" }, contentAlignment = Alignment.Center) {
        val upright = device.uprightFrame(rotation * 90)
        val scale = max(constraints.maxWidth / upright.width.toFloat(), constraints.maxHeight / upright.height.toFloat())
        val width = upright.width * scale
        val height = upright.height * scale
        val density = LocalDensity.current
        AndroidView(
            factory = { context ->
                TextureView(context).apply {
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                            texture = surface
                        }

                        override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = Unit

                        override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                            texture = null
                            return true
                        }

                        override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
                    }
                }
            },
            modifier = with(density) { Modifier.requiredSize(width.toDp(), height.toDp()) },
            update = { it.setTransform(ColourCameraDevice.transform(width, height, device.previewSize, rotation)) },
        )
    }
}
