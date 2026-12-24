package com.delphi.delphitools.tools

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.delphi.delphitools.settings.AppSettings
import com.delphi.delphitools.shell.WorkflowRun
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** dt-ios FileExportService: cache files offered through the share sheet, saved to storage, or handed to the next workflow leg. */
object FileExport {
    /** Writes [data] to the cache off the main thread, then exports it as [open] does. */
    suspend fun share(context: Context, data: ByteArray, filename: String, mimeType: String) {
        if (WorkflowRun.capture(data, safeFilename(filename), mimeType)) return
        val file = withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "exports")
            // clears the previous export
            dir.deleteRecursively()
            val file = File(dir, safeFilename(filename))
            try {
                dir.mkdirs()
                file.writeBytes(data)
                file
            } catch (_: IOException) {
                null
            }
        } ?: return
        open(context, listOf(file), mimeType)
    }

    /** Exports [files], each under a cache path in `res/xml/file_paths.xml`. */
    fun send(context: Context, files: List<File>, mimeType: String) {
        if (!WorkflowRun.capture(files, mimeType)) open(context, files, mimeType)
    }

    /** The share sheet, or the system's save screen when the output setting saves. */
    fun open(context: Context, files: List<File>, mimeType: String) {
        val saves = AppSettings.saveOrShare.value != "share"
        context.startActivity(if (saves) save(context, sending(context, files, mimeType)) else chooser(context, files, mimeType))
    }

    /** A share-sheet intent for [file], which must be under a cache path in `res/xml/file_paths.xml`. */
    fun chooser(context: Context, file: File, mimeType: String): Intent = chooser(context, listOf(file), mimeType)

    /** A share-sheet intent for several [files], each under a cache path in `res/xml/file_paths.xml`. */
    fun chooser(context: Context, files: List<File>, mimeType: String): Intent {
        val send = sending(context, files, mimeType)
        return Intent.createChooser(send, null).putExtra(Intent.EXTRA_INITIAL_INTENTS, arrayOf(save(context, send)))
    }

    private fun sending(context: Context, files: List<File>, mimeType: String): Intent {
        val uris = files.map { FileProvider.getUriForFile(context, "${context.packageName}.files", it) }
        val send = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        }
        send.setType(mimeType).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(files[0].name, uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        return send
    }

    private fun save(context: Context, send: Intent) = Intent(send).setClass(context, SaveToFiles::class.java)

    /** dt-ios FileExportService.share(text:): the share sheet on plain text. */
    fun shareText(context: Context, text: String) {
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
    }

    fun safeFilename(name: String): String {
        val cleaned = name.map { if (it in "/\\:" || it.isISOControl()) '-' else it }.joinToString("")
        return cleaned.ifBlank { "export" }
    }
}
