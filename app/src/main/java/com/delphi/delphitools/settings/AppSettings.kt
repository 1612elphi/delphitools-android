package com.delphi.delphitools.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject

/** A valid decoded value; the wrapper keeps a null `automatic` value apart from an invalid one. */
class Decoded<T>(val value: T)

/** A setting under the web's id and value shape (web `app/lib/settings/schema.ts`), so exports move between the apps. */
class Setting<T>(
    val id: String,
    val fallback: T,
    /** Null when the JSON value is not valid. */
    val decode: (Any) -> Decoded<T>?,
    val encode: (T) -> Any,
) {
    private var state by mutableStateOf(fallback)

    /** Compose state: a composable that reads it follows changes. */
    var value: T
        get() = state
        set(next) {
            if (next == state) return
            state = next
            AppSettings.write(id, if (next == fallback) null else encode(next))
        }

    /** The value in the web's JSON shape; null while it is the default. */
    val exported: Any? get() = if (state == fallback) null else encode(state)

    /** Stores a value in the web's JSON shape; false when it is not valid. */
    fun accept(raw: Any): Boolean {
        value = (decode(raw) ?: return false).value
        return true
    }

    fun reset() {
        value = fallback
    }

    internal fun load(raw: Any?) {
        state = raw?.let(decode)?.value ?: fallback
    }
}

/** dt-ios AppSettings: every typed setting, stored in SharedPreferences `delphitools` under `dt.<id>`. */
object AppSettings {
    private const val PREFIX = "dt."
    private var prefs: SharedPreferences? = null

    /** The web's hero ids (`app/lib/hero-art.ts`), in dt-ios HeroArt.all order. */
    val heroArtIds = listOf(
        "delphi", "Valkyrie", "rowan-oats-1", "rowan-oats-2", "olive", "osukguri", "katrina", "gooblin", "ash", "missmaple", "artandmagic", "beatrice-lebrun", "beau",
    )

    val mode = choice("appearance.mode", listOf("system", "light", "dark"), "system")

    /** A hero's id, or `random`. */
    val heroArt = choice("appearance.heroArt", listOf("random") + heroArtIds, "random")
    val hidesHeroArt = bool("appearance.hideHeroArt", false)
    val favouritesPosition = choice("drawer.favouritesPosition", listOf("top", "bottom"), "top")
    val recentsCount = int("drawer.recentsCount", 0, 0..10)

    /** `home`, `last` or a tool's web id. */
    val startPage = slug("drawer.startPage", "home")
    val showsExperiments = bool("drawer.showExperiments", true)
    val favouriteShortcuts = bool("drawer.favouriteShortcuts", false)
    val searchShortcut = choice("drawer.searchShortcut", listOf("mod+k", "/", "off"), "mod+k")
    val greatestHits = bool("home.greatestHits", true)
    val whatsNew = bool("home.whatsNewPill", true)

    val colourNames = bool("colour.names", true)
    val hexCase = choice("colour.hexCase", listOf("auto", "lower", "upper"), "auto")
    val hexHash = bool("colour.hexHash", true)

    /** Null keeps each notation's own decimals. */
    val colourPrecision = automatic("colour.precision", 0..6)
    val contrastMethod = choice("colour.contrastMethod", listOf("wcag2", "apca"), "wcag2")

    /** Contrast reads as APCA Lc instead of a WCAG 2 ratio. */
    val usesApca get() = contrastMethod.value == "apca"

    /** `auto` keeps each tool's own format; `heic` is not in the web's list, and the web drops it. */
    val imageFormat = choice("output.imageFormat", listOf("auto", "png", "jpeg", "webp", "avif", "jxl", "heic"), "auto")

    /** Percent; null keeps each tool's own quality. */
    val imageQuality = automatic("output.imageQuality", 1..100)
    val fileNames = choice("output.fileNames", listOf("suffix", "original"), "suffix")
    val saveOrShare = choice("output.saveOrShare", listOf("save", "share", "ask"), "share")
    val copyFeedback = bool("output.copyFeedback", true)
    val autoCopy = bool("output.autoCopy", false)
    val paperSize = choice("output.paperSize", listOf("a4", "letter"), "a4")
    val paperUnits = choice("output.units", listOf("mm", "in", "eighths", "pt", "px"), "mm")

    /** A language code; empty detects it. */
    val whisperLanguage = Setting(
        "tools.whisperLanguage", "",
        { raw -> (raw as? String)?.takeIf { text -> text.length <= 12 && text.all { it.isLetter() || it == '-' } }?.let(::Decoded) },
        { it },
    )
    val subtitleFormat = choice("tools.subtitleFormat", listOf("srt", "vtt"), "srt")
    val qrStyle = Setting("tools.qrStyle", QrStyle(), { raw -> QrStyle.fromJson(raw)?.let(::Decoded) }, QrStyle::toJson)
    val largeTypeTheme = int("tools.largeTypeTheme", 0, 0..99)

    /** `auto`: degrees in the scientific calculator, radians in the graph calculator. */
    val angleUnit = choice("tools.angleUnit", listOf("auto", "deg", "rad"), "auto")

    /** Significant digits; null keeps each calculator's own. */
    val calculatorPrecision = automatic("tools.calculatorPrecision", 1..17)
    val timecodeRate = choice(
        "tools.timecodeFps",
        listOf("23.976", "24", "25", "29.97ndf", "29.97df", "30", "50", "59.94ndf", "59.94df", "60"), "29.97df",
    )
    val password = Setting("tools.passwordDefaults", PasswordDefaults(), { raw -> PasswordDefaults.fromJson(raw)?.let(::Decoded) }, PasswordDefaults::toJson)
    val jsonIndent = choice("tools.jsonIndent", listOf("2", "4", "tab", "minify"), "2")

    /** Pinned conversions, `category:from>to` by unit symbol; kept for exports, no tool shows them. */
    val unitFavourites = Setting<List<String>>(
        "tools.unitFavourites", emptyList(),
        { raw -> strings(raw)?.takeIf { list -> list.size <= 500 && list.all { it.length <= 200 } }?.let(::Decoded) },
        { JSONArray(it) },
    )

    val rememberInputs = bool("privacy.rememberInputs", true)
    val sounds = bool("a11y.sounds", false)
    val jobNotifications = bool("system.jobNotifications", false)
    val keepAwake = bool("system.keepAwake", false)

    val all: List<Setting<*>> = listOf(
        mode, heroArt, hidesHeroArt, favouritesPosition, recentsCount, showsExperiments, startPage, favouriteShortcuts, searchShortcut, greatestHits, whatsNew,
        colourNames, hexCase, hexHash, colourPrecision, contrastMethod,
        imageFormat, imageQuality, fileNames, saveOrShare, copyFeedback, autoCopy, paperSize, paperUnits,
        whisperLanguage, subtitleFormat, qrStyle, largeTypeTheme, angleUnit, calculatorPrecision, timecodeRate, password, jsonIndent, unitFavourites,
        rememberInputs, sounds, jobNotifications, keepAwake,
    )

    /** Reads the stored settings; called once, before any activity. */
    fun attach(context: Context) {
        val stored = context.getSharedPreferences("delphitools", Context.MODE_PRIVATE)
        prefs = stored
        all.forEach { it.load(stored.getString(PREFIX + it.id, null)?.let(::unwrap)) }
    }

    internal fun write(id: String, json: Any?) {
        prefs?.edit { if (json == null) remove(PREFIX + id) else putString(PREFIX + id, JSONArray().put(json).toString()) }
    }

    // stored inside a one-element array, so a bare number or string stays valid JSON
    private fun unwrap(text: String): Any? = runCatching { JSONArray(text).get(0) }.getOrNull()

    private fun integer(raw: Any, range: IntRange): Int? {
        val number = (raw as? Number)?.toDouble() ?: return null
        return number.toInt().takeIf { it.toDouble() == number && it in range }
    }

    private fun bool(id: String, fallback: Boolean) = Setting(id, fallback, { raw -> (raw as? Boolean)?.let(::Decoded) }, { it })

    private fun int(id: String, fallback: Int, range: IntRange) = Setting(id, fallback, { raw -> integer(raw, range)?.let(::Decoded) }, { it })

    private fun automatic(id: String, range: IntRange) = Setting<Int?>(
        id, null,
        { raw -> if (raw == "auto") Decoded(null) else integer(raw, range)?.let { Decoded(it) } },
        { it ?: "auto" },
    )

    private fun choice(id: String, options: List<String>, fallback: String) =
        Setting(id, fallback, { raw -> (raw as? String)?.takeIf { it in options }?.let(::Decoded) }, { it })

    private val slugPattern = Regex("[A-Za-z0-9][A-Za-z0-9_.-]{0,63}")

    private fun slug(id: String, fallback: String) =
        Setting(id, fallback, { raw -> (raw as? String)?.takeIf(slugPattern::matches)?.let(::Decoded) }, { it })

    /** The strings of a JSON array; null when it is anything else. */
    internal fun strings(raw: Any?): List<String>? {
        val array = raw as? JSONArray ?: return null
        return List(array.length()) { array.get(it) as? String ?: return null }
    }
}

/** QR shapes under the web's names (`qr-genny/qr.ts`). */
data class QrStyle(val dot: String = "square", val eye: String = "square", val pupil: String = "square") {
    fun toJson(): Any = JSONObject().put("dotType", dot).put("cornerSquareType", eye).put("cornerDotType", pupil)

    companion object {
        val dots = listOf("square", "rounded", "dots", "classy", "classy-rounded", "extra-rounded", "diamond", "cushion")
        val eyes = listOf("square", "dot", "extra-rounded", "leaf", "shield", "diamond")
        val pupils = listOf("square", "dot", "rounded", "diamond", "leaf", "cushion")

        fun fromJson(raw: Any): QrStyle? {
            val fields = raw as? JSONObject ?: return null
            if (fields.length() != 3) return null
            val dot = (fields.opt("dotType") as? String)?.takeIf { it in dots } ?: return null
            val eye = (fields.opt("cornerSquareType") as? String)?.takeIf { it in eyes } ?: return null
            val pupil = (fields.opt("cornerDotType") as? String)?.takeIf { it in pupils } ?: return null
            return QrStyle(dot, eye, pupil)
        }
    }
}

data class PasswordDefaults(
    val phrase: Boolean = false,
    val length: Int = 16,
    val lowercase: Boolean = true,
    val uppercase: Boolean = true,
    val digits: Boolean = true,
    val symbols: Boolean = true,
    val excludeAmbiguous: Boolean = true,
    val words: Int = 5,
    val separator: String = "-",
    val capitaliseFirst: Boolean = true,
    val trailingDigit: Boolean = true,
) {
    fun toJson(): Any = JSONObject()
        .put("phrase", phrase).put("length", length).put("lowercase", lowercase).put("uppercase", uppercase)
        .put("digits", digits).put("symbols", symbols).put("excludeAmbiguous", excludeAmbiguous).put("words", words)
        .put("separator", separator).put("capitaliseFirst", capitaliseFirst).put("trailingDigit", trailingDigit)

    companion object {
        fun fromJson(raw: Any): PasswordDefaults? {
            val fields = raw as? JSONObject ?: return null
            if (fields.length() != 11) return null
            fun flag(name: String) = fields.opt(name) as? Boolean
            fun count(name: String) = (fields.opt(name) as? Number)?.toDouble()?.let { n -> n.toInt().takeIf { it.toDouble() == n } }
            return PasswordDefaults(
                flag("phrase") ?: return null, count("length") ?: return null, flag("lowercase") ?: return null, flag("uppercase") ?: return null,
                flag("digits") ?: return null, flag("symbols") ?: return null, flag("excludeAmbiguous") ?: return null, count("words") ?: return null,
                fields.opt("separator") as? String ?: return null, flag("capitaliseFirst") ?: return null, flag("trailingDigit") ?: return null,
            )
        }
    }
}
