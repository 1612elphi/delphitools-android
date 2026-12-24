package com.delphi.delphitools.shell

import android.view.KeyEvent
import android.view.KeyboardShortcutInfo
import com.delphi.delphitools.settings.AppSettings

private const val FAVOURITE_KEYS = 9

/** dt-ios ShellNavigationController.keyCommands: what a hardware keyboard shortcut does. */
internal sealed interface ShellCommand {
    data object Settings : ShellCommand
    data object Search : ShellCommand

    /** The favourite at [index]. */
    data class Favourite(val index: Int) : ShellCommand
}

/** The shell's shortcuts; the activity passes it the keys no field or button took. */
internal object ShellKeyboard {
    /** Set by the shell; false when a sheet covers it. */
    var run: ((ShellCommand) -> Boolean)? = null

    /** [character]: what the key types, 0 for none. */
    fun command(key: Int, character: Char, ctrl: Boolean, alt: Boolean, search: String, favourites: Boolean): ShellCommand? = when {
        ctrl && !alt && key == KeyEvent.KEYCODE_COMMA -> ShellCommand.Settings
        ctrl && !alt && key == KeyEvent.KEYCODE_K && search == "mod+k" -> ShellCommand.Search
        !ctrl && !alt && character == '/' && search == "/" -> ShellCommand.Search
        alt && !ctrl && favourites && key in KeyEvent.KEYCODE_1 until KeyEvent.KEYCODE_1 + FAVOURITE_KEYS -> ShellCommand.Favourite(key - KeyEvent.KEYCODE_1)
        else -> null
    }

    fun press(event: KeyEvent): Boolean {
        if (event.repeatCount > 0 || event.isMetaPressed) return false
        val command = command(
            event.keyCode, event.unicodeChar.toChar(), event.isCtrlPressed, event.isAltPressed,
            AppSettings.searchShortcut.value, AppSettings.favouriteShortcuts.value,
        )
        return command != null && run?.invoke(command) == true
    }

    /** The shortcuts the system's keyboard shortcut list shows. */
    fun listed(favourites: List<Tool>): List<KeyboardShortcutInfo> = buildList {
        add(KeyboardShortcutInfo("Settings", KeyEvent.KEYCODE_COMMA, KeyEvent.META_CTRL_ON))
        when (AppSettings.searchShortcut.value) {
            "mod+k" -> add(KeyboardShortcutInfo("Search", KeyEvent.KEYCODE_K, KeyEvent.META_CTRL_ON))
            "/" -> add(KeyboardShortcutInfo("Search", KeyEvent.KEYCODE_SLASH, 0))
        }
        if (!AppSettings.favouriteShortcuts.value) return@buildList
        favourites.take(FAVOURITE_KEYS).forEachIndexed { index, tool ->
            add(KeyboardShortcutInfo(tool.name, KeyEvent.KEYCODE_1 + index, KeyEvent.META_ALT_ON))
        }
    }
}
