package com.delphi.delphitools.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.delphi.delphitools.canon.sensitiveClip

/** dt-ios OutputPrefs: the defaults a tool starts with, from the output settings. */
object OutputPrefs {
    /** The first of [formats] whose MIME type is the chosen image format, else the tool's own. */
    fun <F> imageFormat(fallback: F, formats: List<F>, mimeType: (F) -> String): F {
        val chosen = when (val id = AppSettings.imageFormat.value) {
            "auto" -> return fallback
            else -> "image/$id"
        }
        return formats.firstOrNull { mimeType(it) == chosen } ?: fallback
    }

    /** 0.01 to 1. */
    fun imageQuality(fallback: Double): Double = AppSettings.imageQuality.value?.let { it / 100.0 } ?: fallback

    /** `stem-suffix.ext`, or `stem.ext` when file names keep the original. */
    fun filename(stem: String, suffix: String, ext: String): String =
        if (AppSettings.fileNames.value == "original" || suffix.isEmpty()) "$stem.$ext" else "$stem-$suffix.$ext"
}

/** dt-ios AutoCopy: copies a tool's main result as it changes, while the setting is on. */
object AutoCopy {
    private var last: Pair<Int, Int>? = null

    /** Copies nothing for an empty result or one already copied. */
    fun result(context: Context, text: String, sensitive: Boolean = false) {
        if (!AppSettings.autoCopy.value || text.isEmpty()) return
        val print = text.length to text.hashCode()
        if (print == last) return
        last = print
        runCatching {
            val clip = if (sensitive) sensitiveClip("", text) else ClipData.newPlainText("", text)
            context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(clip)
        }
    }
}

/** dt-ios RememberedInput: a tool's last input, kept between visits while the setting is on. */
object RememberedInput {
    private const val PREFIX = "dt.input."

    /** UTF-16 units; a longer input is not kept. */
    const val CAP = 100_000

    private fun prefs(context: Context): SharedPreferences = context.getSharedPreferences("delphitools", Context.MODE_PRIVATE)

    fun recall(context: Context, toolId: String): String? =
        if (AppSettings.rememberInputs.value) prefs(context).getString(PREFIX + toolId, null) else null

    fun store(context: Context, toolId: String, text: String) {
        if (!AppSettings.rememberInputs.value) return
        prefs(context).edit { if (text.isEmpty() || text.length > CAP) remove(PREFIX + toolId) else putString(PREFIX + toolId, text) }
    }

    fun forgetAll(context: Context) {
        val prefs = prefs(context)
        prefs.edit { prefs.all.keys.filter { it.startsWith(PREFIX) }.forEach(::remove) }
    }
}
