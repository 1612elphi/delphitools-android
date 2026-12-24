package com.delphi.delphitools.settings

import android.content.Context
import com.delphi.delphitools.colour.ColourFormat
import com.delphi.delphitools.colour.ColourFormatSettings
import com.delphi.delphitools.colour.UserPalettes
import com.delphi.delphitools.colour.parseHex
import com.delphi.delphitools.shell.ShellStores
import com.delphi.delphitools.shell.ToolCategory
import com.delphi.delphitools.shell.backdropStyles
import com.delphi.delphitools.shell.tools
import com.delphi.delphitools.ui.theme.DelphiStandard
import com.delphi.delphitools.ui.theme.ThemeStore
import com.delphi.delphitools.ui.theme.delphiThemes
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater
import java.util.zip.Inflater

private const val BASE45 = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ $%*+-./:"

// a settings export is a few kB; the cap stops a crafted code from filling memory
private const val MAX_EXPORT_BYTES = 4_000_000

/** dt-ios SettingsTransfer: settings as the web's export (`{ "v": 1, "values": { id: value } }`), as a file or a settings QR code. */
class SettingsTransfer(context: Context) {
    /** [dropped]: ids this app has no setting for, or whose value is not valid. */
    data class Outcome(val ok: Boolean, val dropped: List<String>)

    /** A setting kept by an older store. [read] is null while it is the default. */
    private class Store(val id: String, val read: () -> Any?, val write: (Any) -> Boolean, val reset: () -> Unit)

    private val app = context.applicationContext
    private val shell = ShellStores.of(context)
    private val theme = ThemeStore.of(context)
    private val formats = ColourFormatSettings.of(context)
    private val palettes = UserPalettes.of(context)

    private val stores = listOf(
        Store(
            "appearance.theme",
            { theme.id.takeIf { it != DelphiStandard.id } },
            { raw -> (raw == "you" || delphiThemes.any { it.id == raw }).also { if (it) theme.id = raw as String } },
            { theme.id = DelphiStandard.id },
        ),
        // `tape` applies after `backdrop`
        Store(
            "appearance.backdrop",
            { if (shell.backdrop.id == "paper") null else if (shell.backdrop.tape == null) shell.backdrop.id else "tape" },
            { raw ->
                val style = when (raw) {
                    "none" -> backdropStyles.first()
                    "sage" -> backdropStyles.first { it.id == "sage" }
                    "tape" -> backdropStyles.filter { it.tape != null }.random()
                    else -> null
                }
                style?.let { shell.backdrop = it } != null
            },
            { shell.backdrop = backdropStyles.first() },
        ),
        Store(
            "appearance.tape",
            { shell.backdrop.takeIf { it.tape != null }?.id },
            { raw -> raw == "shuffle" || backdropStyles.firstOrNull { it.id == raw && it.tape != null }?.let { shell.backdrop = it } != null },
            {},
        ),
        Store(
            "drawer.favourites",
            { shell.favouriteTools.takeIf { it.isNotEmpty() }?.let { list -> JSONArray(list.map { WebNames.tool(it.id) }) } },
            { raw -> toolIds(raw)?.let(shell::replaceFavourites) != null },
            { shell.clearFavourites() },
        ),
        Store(
            "drawer.recents",
            { shell.recents.takeIf { it.isNotEmpty() }?.let { list -> JSONArray(list.take(10).map(WebNames::tool)) } },
            { raw -> toolIds(raw)?.let(shell::replaceRecents) != null },
            { shell.clearRecents() },
        ),
        Store(
            "drawer.categoryOrder",
            { if (shell.isDefaultOrder) null else JSONArray(shell.categoryOrder.map { WebNames.category(it.id) }) },
            { raw ->
                AppSettings.strings(raw)?.let { ids ->
                    shell.replaceOrder(ids.map(WebNames::localCategory).mapNotNull { id -> ToolCategory.entries.firstOrNull { it.id == id } })
                } != null
            },
            { shell.resetOrder() },
        ),
        Store(
            "colour.notation",
            { formats.primary.takeIf { it != ColourFormat.HEX }?.name?.lowercase() },
            { raw -> format(raw)?.let { formats.primary = it } != null },
            { formats.primary = ColourFormat.HEX },
        ),
        Store(
            "colour.secondaryNotation",
            { formats.secondary.name.lowercase() },
            { raw -> format(raw)?.let { formats.secondary = it } != null },
            { formats.secondary = ColourFormat.RGB },
        ),
        Store(
            "colour.savedPalettes",
            { palettes.palettes.takeIf { it.isNotEmpty() }?.let { list -> JSONArray(list.map { JSONObject().put("name", it.name).put("colours", JSONArray(it.colours)) }) } },
            { raw -> readPalettes(raw)?.let(palettes::merge) != null },
            // palettes are documents
            {},
        ),
    )

    fun exportJson(pretty: Boolean = true): String {
        val values = JSONObject()
        AppSettings.all.forEach { setting -> setting.exported?.let { values.put(setting.id, it) } }
        stores.forEach { store -> store.read()?.let { values.put(store.id, it) } }
        val root = JSONObject().put("v", VERSION).put("values", values)
        return if (pretty) root.toString(2) else root.toString()
    }

    /** The settings in a file; null when it is some other JSON, which must not reset anything. */
    fun values(json: String): JSONObject? {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val inner = root.opt("values") as? JSONObject
        if (root.opt("v") is Int && inner != null) return inner
        val bare = inner ?: root
        val known = AppSettings.all.map { it.id } + stores.map { it.id }
        return bare.takeIf { known.any(bare::has) }
    }

    /** Takes the export shape or a bare values object. Settings the file leaves out go back to their defaults, as on the web. */
    fun importJson(json: String): Outcome {
        val values = values(json) ?: return Outcome(false, emptyList())
        if (values.opt("appearance.backdrop") != "tape") values.remove("appearance.tape")
        val taken = mutableSetOf<String>()
        val dropped = mutableListOf<String>()
        for (id in values.keys().asSequence().sorted()) {
            val raw = values.get(id)
            val accepted = AppSettings.all.firstOrNull { it.id == id }?.accept(raw) ?: stores.firstOrNull { it.id == id }?.write?.invoke(raw) ?: false
            if (accepted) taken += id else dropped += id
        }
        AppSettings.all.filter { it.id !in taken }.forEach { it.reset() }
        stores.filter { it.id !in taken }.forEach { it.reset() }
        if (!AppSettings.rememberInputs.value) RememberedInput.forgetAll(app)
        return Outcome(true, dropped)
    }

    /** Every setting to its default. Saved palettes and favourites are kept: each has its own Clear. */
    fun reset() {
        AppSettings.all.forEach { it.reset() }
        stores.filter { it.id != "drawer.favourites" }.forEach { it.reset() }
    }

    private fun format(raw: Any) = ColourFormat.entries.firstOrNull { it.name.lowercase() == raw }

    private fun toolIds(raw: Any): List<String>? =
        AppSettings.strings(raw)?.map(WebNames::localTool)?.filter { id -> tools.any { it.id == id } }

    private fun readPalettes(raw: Any): List<Pair<String, List<com.delphi.delphitools.colour.Rgb>>>? {
        val list = raw as? JSONArray ?: return null
        if (list.length() > 500) return null
        return List(list.length()) { index ->
            val entry = list.opt(index) as? JSONObject ?: return null
            val name = entry.opt("name") as? String ?: return null
            name to (AppSettings.strings(entry.opt("colours")) ?: return null).map { parseHex(it) ?: return null }
        }.filter { it.second.isNotEmpty() }
    }

    companion object {
        const val VERSION = 1
        const val FILENAME = "delphitools-settings.json"
    }
}

/** Ids that differ between this app and the web. */
object WebNames {
    private val tools = mapOf("matte-generator" to "matte-genny", "scroll-generator" to "scroll-genny")
    private val categories = mapOf("images" to "img-assets", "typography" to "typo-text")

    fun tool(local: String) = tools[local] ?: local
    fun category(local: String) = categories[local] ?: local
    fun localTool(web: String) = tools.entries.firstOrNull { it.value == web }?.key ?: web
    fun localCategory(web: String) = categories.entries.firstOrNull { it.value == web }?.key ?: web
}

/** `DTS1:` and the export, minified, raw deflate, base45 (RFC 9285): all of it in the QR alphanumeric alphabet. */
object SettingsQrPayload {
    private const val PREFIX = "DTS1:"

    fun encode(json: String): String {
        val deflater = Deflater(Deflater.BEST_COMPRESSION, true)
        deflater.setInput(json.toByteArray())
        deflater.finish()
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        while (!deflater.finished()) out.write(buffer, 0, deflater.deflate(buffer))
        deflater.end()
        return PREFIX + base45(out.toByteArray())
    }

    /** The export JSON, or null when the text is not a settings code. */
    fun decode(text: String): String? {
        val scanned = text.trim()
        if (!scanned.startsWith(PREFIX)) return null
        val packed = bytes(scanned.drop(PREFIX.length)) ?: return null
        val inflater = Inflater(true)
        return runCatching {
            // raw deflate needs a trailing byte in java.util.zip
            inflater.setInput(packed + 0)
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(4096)
            while (!inflater.finished()) {
                val count = inflater.inflate(buffer)
                if (count == 0 && !inflater.finished() || out.size() > MAX_EXPORT_BYTES) return null
                out.write(buffer, 0, count)
            }
            out.toString(Charsets.UTF_8.name())
        }.getOrNull().also { inflater.end() }
    }

    fun base45(data: ByteArray): String = buildString {
        for (start in data.indices step 2) {
            val pair = start + 1 < data.size
            var value = data[start].toInt() and 0xFF
            if (pair) value = value shl 8 or (data[start + 1].toInt() and 0xFF)
            repeat(if (pair) 3 else 2) {
                append(BASE45[value % 45])
                value /= 45
            }
        }
    }

    fun bytes(base45: String): ByteArray? {
        val out = ByteArrayOutputStream()
        for (chunk in base45.chunked(3)) {
            val digits = chunk.map { BASE45.indexOf(it) }
            if (-1 in digits) return null
            val value = digits.foldRight(0) { digit, sum -> sum * 45 + digit }
            when {
                digits.size == 3 && value <= 0xFFFF -> {
                    out.write(value shr 8)
                    out.write(value and 0xFF)
                }
                digits.size == 2 && value <= 0xFF -> out.write(value)
                else -> return null
            }
        }
        return out.toByteArray()
    }
}
