package com.delphi.delphitools.tools.devtools

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.SharedMemory
import android.system.ErrnoException
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.delphi.delphitools.R
import com.delphi.delphitools.canon.CanonButton
import com.delphi.delphitools.canon.CanonCanvasSize
import com.delphi.delphitools.canon.CanonCodeBlock
import com.delphi.delphitools.canon.CanonCopyFeedback
import com.delphi.delphitools.canon.CanonDropZone
import com.delphi.delphitools.canon.CanonGrid
import com.delphi.delphitools.canon.CanonHeading
import com.delphi.delphitools.canon.CanonMetrics
import com.delphi.delphitools.canon.CanonRow
import com.delphi.delphitools.canon.CanonRows
import com.delphi.delphitools.canon.CanonRule
import com.delphi.delphitools.canon.CanonSection
import com.delphi.delphitools.canon.CanonSegmented
import com.delphi.delphitools.canon.CanonSplit
import com.delphi.delphitools.canon.CanonStatusRow
import com.delphi.delphitools.canon.CanonSwitch
import com.delphi.delphitools.canon.CanonTextArea
import com.delphi.delphitools.canon.CanonTextCell
import com.delphi.delphitools.canon.CanonTone
import com.delphi.delphitools.canon.MenuCellPopup
import com.delphi.delphitools.canon.canonClickable
import com.delphi.delphitools.canon.canonDisplayName
import com.delphi.delphitools.canon.pencil
import com.delphi.delphitools.tools.FileExport
import com.delphi.delphitools.tools.audiovideo.AVEditFileRow
import com.delphi.delphitools.tools.audiovideo.AVEditJob
import com.delphi.delphitools.tools.audiovideo.AVEditJobPanel
import com.delphi.delphitools.tools.audiovideo.avEditRoot
import com.delphi.delphitools.ui.theme.CanonText
import com.delphi.delphitools.ui.theme.DelphiMono
import com.delphi.delphitools.ui.theme.LocalDelphiColours
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.time.Instant
import kotlin.math.roundToInt

// key files are short
private const val KEY_LIMIT = 1L shl 16
private const val HEAD_LIMIT = 1024
private const val TEXT_NAME = "message.txt"

// clipboard stays under binder limit
private const val TEXT_LIMIT = 1L shl 18

private const val SHOWN_TEXT = 1 shl 14
private const val BULLETS = 40

private val fieldMono = TextStyle(fontFamily = DelphiMono, fontSize = 15.sp)

private class SharedScryptMemory(size: Int) : ScryptMemory {
    private val memory = SharedMemory.create("scrypt", size)
    override val buffer: ByteBuffer = memory.mapReadWrite()

    override fun close() {
        SharedMemory.unmap(buffer)
        memory.close()
    }
}

private fun scryptMemory(context: Context, size: Int): ScryptMemory {
    val free = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
    if (free.availMem - free.threshold < size) throw AgeFailure(AgeFailure.Reason.Memory)
    return try {
        SharedScryptMemory(size)
    } catch (_: ErrnoException) {
        throw AgeFailure(AgeFailure.Reason.Memory)
    }
}

private fun message(problem: AgeProblem) = when (problem) {
    AgeProblem.Passphrase -> "Wrong passphrase. Try again?"
    AgeProblem.Recipients -> "This file was encrypted with a key, not a passphrase"
    AgeProblem.Key -> "Wrong key. Try another?"
    AgeProblem.Scrypt -> "This file was encrypted with a passphrase, not a key"
    AgeProblem.Unreadable -> "This is not a readable agefile"
    AgeProblem.Read -> "Couldn't read this file."
    // ∑CG: file encrypter error, scrypt needs more memory than the device has free
    //   spec: one line, says the device has too little free memory for passphrase encryption or decryption, max 80 chars
    //   sample: "Not enough free memory for a passphrase. Close some apps and try again?"
    AgeProblem.Memory -> "∑CG"
}

/** dt-ios FileEncrypterViewController's state: a file or typed text in, age v1 out, by passphrase or X25519 keys. */
class FileEncrypterModel(private val application: Application) : AndroidViewModel(application) {
    class Source(val uri: Uri, val name: String, val size: Long)

    var mode by mutableStateOf(AgeMode.Encrypt)
        private set
    var method by mutableStateOf(AgeMethod.Passphrase)
        private set
    var file by mutableStateOf<Source?>(null)
        private set
    var text by mutableStateOf("")
        private set
    var passphrase by mutableStateOf("")
        private set
    var reveal by mutableStateOf(false)
    var recipients by mutableStateOf("")
        private set
    var identities by mutableStateOf("")
        private set
    var revealKeys by mutableStateOf(false)

    /** The key file of the last new key. */
    var newKey by mutableStateOf<String?>(null)
        private set
    var armour by mutableStateOf(true)
        private set
    var outputText by mutableStateOf<String?>(null)
        private set
    var readFailed by mutableStateOf(false)
        private set
    var failure by mutableStateOf("")
        private set

    val job = AVEditJob(viewModelScope, avEditRoot(application, "file-encrypter"))

    private var detected: AgeMode? = null
    private var detectedMethod: AgeMethod? = null
    private var textSize by mutableStateOf(0L)

    /** The input's first bytes, armour decoded, for the picture. */
    private var head by mutableStateOf(ByteArray(0))
    private var headArmoured by mutableStateOf(false)
    private var written by mutableStateOf<ByteArray?>(null)
    private var loading: Job? = null

    val encrypting get() = mode == AgeMode.Encrypt
    val keying get() = method == AgeMethod.Key
    val isEmpty get() = file == null && text.isEmpty()

    val keys by derivedStateOf {
        if (encrypting) FileEncrypterEngine.parseRecipients(recipients) else FileEncrypterEngine.parseIdentities(identities)
    }

    val ready get() = !isEmpty && if (keying) keys.keys.isNotEmpty() && keys.invalid.isEmpty() else passphrase.isNotEmpty()

    internal val plan by derivedStateOf {
        val size = file?.size ?: textSize
        if (encrypting) {
            FileEncrypterEngine.encryptPlan(size, if (keying) keys.keys.size else null, armour && file == null, written)
        } else {
            FileEncrypterEngine.decryptPlan(size, head, headArmoured)
        }
    }

    /** Any edit voids the last result, as on the web. */
    private fun changed(failed: Boolean = false) {
        job.reset()
        outputText = null
        written = null
        readFailed = failed
    }

    fun chooseMode(value: AgeMode) {
        mode = value
        changed()
    }

    fun chooseMethod(value: AgeMethod) {
        method = value
        changed()
    }

    fun changePassphrase(value: String) {
        passphrase = value
        changed()
    }

    fun changeRecipients(value: String) {
        recipients = value
        changed()
    }

    fun changeIdentities(value: String) {
        identities = value
        changed()
    }

    fun changeArmour(value: Boolean) {
        armour = value
        changed()
    }

    fun generate() {
        changePassphrase(PasswordEngine.password(PasswordEngine.PasswordSpec()))
        reveal = true
    }

    fun makeKey() {
        val (identity, recipient) = AgeFormat.generateIdentity()
        val made = FileEncrypterEngine.keyFile(identity, recipient, Instant.now())
        newKey = made
        recipients = listOf(recipients.trimEnd(), recipient).filter { it.isNotEmpty() }.joinToString("\n")
        // decrypts what it encrypts
        identities = made
        changed()
    }

    // manual switch survives same detection
    private fun detect(bytes: ByteArray) {
        val found = FileEncrypterEngine.detectMode(bytes)
        if (found != detected) {
            detected = found
            mode = found
        }
        val by = FileEncrypterEngine.encryptedWith(bytes)
        if (by != null && by != detectedMethod) {
            detectedMethod = by
            method = by
        }
    }

    private fun take(bytes: ByteArray) {
        headArmoured = FileEncrypterEngine.isArmoured(bytes)
        head = FileEncrypterEngine.binaryHead(bytes)
        detect(bytes)
    }

    fun type(value: String) {
        text = value
        textSize = value.toByteArray().size.toLong()
        take(value.take(HEAD_LIMIT).toByteArray())
        changed()
    }

    fun load(uri: Uri) {
        loading?.cancel()
        loading = viewModelScope.launch {
            val resolver = application.contentResolver
            val read = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = resolver.openInputStream(uri)!!.use { it.readAtMost(HEAD_LIMIT.toLong()) }
                    val size = resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: 0
                    bytes to Source(uri, resolver.canonDisplayName(uri) ?: "file", maxOf(0, size))
                }.getOrNull()
            }
            if (read == null) {
                file = null
                return@launch changed(failed = true)
            }
            val (bytes, source) = read
            if (keying && !encrypting && FileEncrypterEngine.isIdentityFile(bytes)) return@launch loadKey(uri)
            file = source
            detected = null
            detectedMethod = null
            take(bytes)
            changed()
        }
    }

    fun loadKey(uri: Uri) {
        viewModelScope.launch {
            val read = withContext(Dispatchers.IO) {
                runCatching { application.contentResolver.openInputStream(uri)?.use { String(it.readAtMost(KEY_LIMIT)) } }.getOrNull()
            }
            if (read != null) identities = read
            changed(failed = read == null)
        }
    }

    fun clearFile() {
        loading?.cancel()
        file = null
        detected = null
        detectedMethod = null
        type(text)
    }

    fun run() {
        if (!ready) return
        changed()
        val mode = mode
        val method = method
        val phrase = passphrase.takeIf { method == AgeMethod.Passphrase }
        val keys = keys.keys
        val source = file
        val typed = text
        val armour = armour && source == null
        val name = source?.name ?: if (encrypting) TEXT_NAME else "$TEXT_NAME.age"
        job.start(FileEncrypterEngine.outputName(name, mode)) { output, progress ->
            val active = currentCoroutineContext()
            val run = AgeFormat.Run({ scryptMemory(application, it) }, active::ensureActive, progress)
            try {
                val bytes = if (source == null) typed.toByteArray() else null
                val input = bytes?.let(::ByteArrayInputStream) ?: application.contentResolver.openInputStream(source!!.uri) ?: throw IOException("no stream")
                val size = bytes?.size?.toLong() ?: source!!.size
                input.use { from ->
                    output.outputStream().buffered().use { to ->
                        if (mode == AgeMode.Encrypt) AgeFormat.encrypt(from, size, to, phrase, keys, armour, run) else AgeFormat.decrypt(from, size, to, phrase, keys, run)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failure = message(if (e is AgeFailure) FileEncrypterEngine.problem(e, method) else AgeProblem.Read)
                throw e
            }
            val shown = if (mode == AgeMode.Decrypt || armour) readText(output) else null
            val start = if (mode == AgeMode.Encrypt) output.inputStream().use { it.readAtMost(HEAD_LIMIT.toLong()) } else null
            withContext(Dispatchers.Main) {
                outputText = shown
                written = start?.let(FileEncrypterEngine::binaryHead)
            }
        }
    }

    private fun readText(output: File): String? {
        if (output.length() > TEXT_LIMIT) return null
        return try {
            Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(output.readBytes())).toString()
        } catch (_: CharacterCodingException) {
            null
        }
    }

    fun saveKey() {
        val key = newKey ?: return
        viewModelScope.launch { FileExport.share(application, key.toByteArray(), "key.txt", "text/plain") }
    }
}

@Composable
fun FileEncrypter(model: FileEncrypterModel = viewModel()) {
    val context = LocalContext.current
    val job = model.job
    val size = if (model.isEmpty) null else {
        val shown = Formatter.formatShortFileSize(context, job.output?.length() ?: model.plan.bytes)
        shown.split(' ', '\u00A0', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
    }
    val banner = CanonSection.canvas(CanonCanvasSize.Fitting) {
        FileEncrypterPicture(model.plan, if (job.output != null) 1f else if (job.busy) job.progress else 0f, size)
    }

    val input = CanonSection.of {
        CanonRows {
            CanonHeading("Input")
            val file = model.file
            if (file != null) {
                AVEditFileRow(file.name, if (file.size > 0) Formatter.formatShortFileSize(context, file.size) else "", null, model::clearFile)
            } else {
                CanonTextArea(model.text, model::type, placeholder = "Type or paste", height = 180.dp, label = "Input")
                CanonDropZone(
                    "Drop a file",
                    icon = pencil(R.drawable.pencil_upload),
                    mimeTypes = arrayOf("*/*"),
                    photos = PickVisualMedia.ImageAndVideo,
                    paste = false,
                    onFiles = { it.firstOrNull()?.let(model::load) },
                )
            }
            if (model.readFailed) CanonStatusRow(message(AgeProblem.Read), CanonTone.Warn)
        }
    }

    val settings = CanonSection.of {
        CanonRows {
            CanonHeading("Mode")
            CanonSegmented(listOf("Encrypt", "Decrypt"), model.mode.ordinal) { model.chooseMode(AgeMode.entries[it]) }
            CanonSegmented(listOf("Passphrase", "Key"), model.method.ordinal) { model.chooseMethod(AgeMethod.entries[it]) }
            if (!model.keying) Passphrase(model) else if (model.encrypting) Recipients(model) else Identities(model)
            val invalid = if (model.keying) model.keys.invalid else emptyList()
            if (invalid.isNotEmpty()) CanonStatusRow("Invalid ${if (invalid.size > 1) "lines" else "line"} ${invalid.joinToString(", ")}", CanonTone.Warn)
            if (model.encrypting && model.file == null) ArmourRow(model)
            AVEditJobPanel(
                job,
                if (model.encrypting) "Encrypt" else "Decrypt",
                pencil(if (model.encrypting) R.drawable.pencil_lock else R.drawable.pencil_lock_open),
                model.failure,
                enabled = model.ready,
                onStart = model::run,
            )
        }
    }

    val output = model.outputText?.let { text ->
        CanonSection.of {
            CanonRows {
                CanonHeading("Output")
                CanonCodeBlock(if (text.length > SHOWN_TEXT) text.take(SHOWN_TEXT) + "…" else text, maxHeight = 320.dp, copyText = text)
            }
        }
    }

    CanonSplit(sidebar = listOf(input, settings), main = listOfNotNull(output, about), banner = banner)
}

@Composable
private fun ColumnScope.Passphrase(model: FileEncrypterModel) {
    val view = LocalView.current
    CanonRow("Passphrase", flush = true) {
        CanonTextCell(
            model.passphrase,
            model::changePassphrase,
            Modifier.fillMaxWidth().semantics { contentDescription = "Passphrase" },
            width = 220.dp,
            textStyle = fieldMono,
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            visualTransformation = if (model.reveal) VisualTransformation.None else PasswordVisualTransformation(),
        )
    }
    CanonGrid {
        val cell = Modifier.weight(1f).fillMaxHeight()
        RevealButton(model.reveal, cell) { model.reveal = !model.reveal }
        if (model.encrypting) {
            CanonButton("Generate", cell, icon = pencil(R.drawable.pencil_refresh_cw), onClick = model::generate)
            CanonButton("Copy", cell, enabled = model.passphrase.isNotEmpty(), icon = pencil(R.drawable.pencil_copy)) {
                CanonCopyFeedback.copy(view, model.passphrase)
            }
        }
    }
    if (model.encrypting && model.passphrase.isNotEmpty()) {
        val bits = FileEncrypterEngine.passphraseBits(model.passphrase)
        CanonRow("Strength", detail = "${PasswordEngine.strengthBand(bits)} · ${bits.roundToInt()} bits")
    }
}

@Composable
private fun RevealButton(revealed: Boolean, modifier: Modifier, onClick: () -> Unit) {
    CanonButton(
        if (revealed) "Hide" else "Show",
        modifier,
        icon = pencil(if (revealed) R.drawable.pencil_eye_off else R.drawable.pencil_eye),
        onClick = onClick,
    )
}

@Composable
private fun ColumnScope.Recipients(model: FileEncrypterModel) {
    val key = model.newKey
    CanonHeading("Recipients")
    CanonTextArea(model.recipients, model::changeRecipients, placeholder = "age1…", height = 96.dp, label = "Recipients")
    CanonGrid {
        val cell = Modifier.weight(1f).fillMaxHeight()
        CanonButton("New key", cell, icon = pencil(R.drawable.pencil_key_round), onClick = model::makeKey)
        if (key != null) CanonButton("Save key", cell, icon = pencil(R.drawable.pencil_download), onClick = model::saveKey)
    }
    if (key != null) CanonCodeBlock(key)
}

@Composable
private fun ColumnScope.Identities(model: FileEncrypterModel) {
    val c = LocalDelphiColours.current
    val keyFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(model::loadKey) }
    CanonHeading("Secret keys")
    if (model.revealKeys) {
        CanonTextArea(model.identities, model::changeIdentities, placeholder = "AGE-SECRET-KEY-1…", height = 96.dp, label = "Secret keys")
    } else {
        val masked = if (model.identities.isEmpty()) "AGE-SECRET-KEY-1…" else model.identities.lines().joinToString("\n") { "•".repeat(minOf(it.trim().length, BULLETS)) }
        Box(
            Modifier.fillMaxWidth().height(96.dp).canonClickable { model.revealKeys = true }
                .background(c.muted).semantics { contentDescription = "Secret keys" }.padding(12.dp),
        ) { Text(masked, style = TextStyle(fontFamily = DelphiMono, fontSize = 13.sp), color = c.mutedForeground, overflow = TextOverflow.Clip) }
    }
    CanonGrid {
        val cell = Modifier.weight(1f).fillMaxHeight()
        RevealButton(model.revealKeys, cell) { model.revealKeys = !model.revealKeys }
        CanonButton("Key file", cell, icon = pencil(R.drawable.pencil_key_round)) { keyFile.launch(arrayOf("*/*")) }
    }
}

@Composable
private fun ArmourRow(model: FileEncrypterModel) {
    val c = LocalDelphiColours.current
    var tip by remember { mutableStateOf(false) }
    CanonRow("ASCII armour", flush = true) {
        Row(Modifier.height(CanonMetrics.rowHeight).background(c.card), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.padding(horizontal = 16.dp)) { CanonSwitch(model.armour, onCheckedChange = model::changeArmour) }
            CanonRule(vertical = true)
            Box {
                CanonButton("", Modifier.width(52.dp).fillMaxHeight(), icon = pencil(R.drawable.pencil_info), contentDescription = "ASCII armour") { tip = true }
                MenuCellPopup(tip, { tip = false }) {
                    Column(Modifier.widthIn(max = 280.dp).padding(horizontal = CanonMetrics.panelPadding, vertical = 10.dp)) {
                        Text("ASCII armour", style = CanonText.bodySemibold, color = c.foreground)
                        Text(
                            "Armour writes the encrypted file as plain text to copy into an email or chat. This makes the file about 33% larger.",
                            style = CanonText.subheadline,
                            color = c.mutedForeground,
                        )
                    }
                }
            }
        }
    }
}

private val aboutGroups = listOf(
    "This tool uses Age V1: Scrypt is used with passphrases, X25519 for encryption keys, ChaCha20-Poly1305 are being used for the content of files." to null,
    "To decrypt elsewhere, run \"age\" on Linux, macOS or any POSIX system" to "# passphrase\nage -d -o out file.age\n# key\nage -d -i key.txt -o out file.age",
    "age can be found in most package managers;" to
        "# macOS\nbrew install age\n# Debian, Ubuntu\nsudo apt install age\n# Fedora\nsudo dnf install age\n# Arch\nsudo pacman -S age",
    "If you prefer Rust, you're wrong, but the rage utility reads the same files and responds to the same commands:" to
        "cargo install rage\nrage -d -i key.txt -o out file.age",
)

private val about = CanonSection.of {
    val c = LocalDelphiColours.current
    CanonRows {
        CanonHeading("About")
        for ((text, code) in aboutGroups) {
            Column(Modifier.fillMaxWidth().background(c.card).padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(text, style = CanonText.subheadline, color = c.foreground)
                if (code != null) Box(Modifier.background(c.border).padding(CanonMetrics.hairline)) { CanonCodeBlock(code) }
            }
        }
    }
}
