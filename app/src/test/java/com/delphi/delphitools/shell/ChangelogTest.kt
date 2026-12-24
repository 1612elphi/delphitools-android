package com.delphi.delphitools.shell

import com.delphi.delphitools.settings.WebNames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ChangelogTest {
    private val releases = Changelog.parse(File("src/main/assets/changelog.json").readText())

    @Test
    fun everyReleaseHasEntries() {
        assertTrue(releases.isNotEmpty())
        assertEquals(releases.size, releases.map { it.version }.toSet().size)
        assertTrue(releases.all { release -> release.tabs.size == 3 && release.tabs.any { it.isNotEmpty() } })
    }

    @Test
    fun leadsNameTools() {
        val named = releases.flatMap { it.tabs[0] }.mapNotNull { it.tool }.map(WebNames::localTool)
        assertTrue("qr-genny" in named)
        assertTrue(named.any { toolWithId(it) != null })
    }

    @Test
    fun tabsShareTheRoomUnlessATitleNeedsMore() {
        assertEquals(listOf(25, 25, 25, 25), tabWidths(listOf(10, 20, 25, 5), 100))
        assertEquals(listOf(45, 25, 15, 15), tabWidths(listOf(40, 20, 10, 10), 100))
        assertEquals(listOf(50, 50), tabWidths(listOf(200, 200), 100))
        assertEquals(emptyList<Int>(), tabWidths(emptyList(), 100))
    }
}
