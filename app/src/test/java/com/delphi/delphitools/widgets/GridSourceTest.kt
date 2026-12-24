package com.delphi.delphitools.widgets

import com.delphi.delphitools.shell.ToolCategory
import com.delphi.delphitools.shell.greatestHits
import com.delphi.delphitools.shell.tools
import com.delphi.delphitools.shell.toolsIn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GridSourceTest {
    private val favourites = tools.take(3)
    private val recents = tools.takeLast(2)

    private fun shown(written: String?) = GridSource.read(written).tools(favourites, recents)

    @Test
    fun everySourceSurvivesWriting() {
        val sources = listOf(GridSource.Favourites, GridSource.Recents, GridSource.GreatestHits, GridSource.Custom(listOf("qr-genny", "encoder"))) +
            ToolCategory.entries.map(GridSource::Category)
        sources.forEach { assertEquals(it, GridSource.read(it.written)) }
    }

    @Test
    fun sourcesResolve() {
        assertEquals(favourites, shown("favourites"))
        assertEquals(recents, shown("recents"))
        assertEquals(greatestHits, shown("greatestHits").take(greatestHits.size))
        assertTrue(shown("greatestHits").containsAll(tools))
        assertEquals(toolsIn(ToolCategory.Colour), shown("category:colour"))
        assertEquals(listOf("encoder", "qr-genny"), shown("custom:encoder,gone,qr-genny").map { it.id })
    }

    @Test
    fun unsetShowsFavouritesThenHits() {
        assertEquals(favourites, shown(null))
        assertEquals(greatestHits.first(), GridSource.read(null).tools(emptyList(), recents).first())
        assertEquals(GridSource.Unset, GridSource.read("category:gone"))
    }
}
