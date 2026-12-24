package com.delphi.delphitools.shell

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShellKeyboardTest {
    private fun press(key: Int, character: Char = '\u0000', ctrl: Boolean = false, alt: Boolean = false, search: String = "mod+k", favourites: Boolean = true) =
        ShellKeyboard.command(key, character, ctrl, alt, search, favourites)

    @Test
    fun searchFollowsItsSetting() {
        assertEquals(ShellCommand.Search, press(KeyEvent.KEYCODE_K, ctrl = true))
        assertNull(press(KeyEvent.KEYCODE_K, 'k'))
        assertNull(press(KeyEvent.KEYCODE_K, ctrl = true, search = "off"))
        assertNull(press(KeyEvent.KEYCODE_SLASH, '/'))
        assertEquals(ShellCommand.Search, press(KeyEvent.KEYCODE_7, '/', search = "/"))
        assertEquals(ShellCommand.Settings, press(KeyEvent.KEYCODE_COMMA, ctrl = true, search = "off"))
    }

    @Test
    fun altDigitsOpenFavourites() {
        assertEquals(ShellCommand.Favourite(0), press(KeyEvent.KEYCODE_1, alt = true))
        assertEquals(ShellCommand.Favourite(8), press(KeyEvent.KEYCODE_9, alt = true))
        assertNull(press(KeyEvent.KEYCODE_0, alt = true))
        assertNull(press(KeyEvent.KEYCODE_1, alt = true, favourites = false))
    }

    @Test
    fun startPageNamesATool() {
        assertNull(startToolId("home", listOf("qr-genny")))
        assertEquals("qr-genny", startToolId("last", listOf("qr-genny", "encoder")))
        assertNull(startToolId("last", emptyList()))
        // the web's id
        assertEquals("matte-generator", startToolId("matte-genny", emptyList()))
        assertNull(startToolId("no-such-tool", emptyList()))
    }
}
