package com.delphi.delphitools.shell

import android.content.pm.ApplicationInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import com.delphi.delphitools.R
import com.delphi.delphitools.canon.CanonButton
import com.delphi.delphitools.canon.CanonGrid
import com.delphi.delphitools.canon.CanonJumpGrid
import com.delphi.delphitools.canon.CanonJumpSection
import com.delphi.delphitools.canon.CanonMetrics
import com.delphi.delphitools.canon.MenuCellItem
import com.delphi.delphitools.canon.MenuCellPopup
import com.delphi.delphitools.canon.canonClickable
import com.delphi.delphitools.canon.pencil
import com.delphi.delphitools.settings.AppSettings
import com.delphi.delphitools.ui.theme.CanonText
import com.delphi.delphitools.ui.theme.DelphiMono
import com.delphi.delphitools.ui.theme.LocalDelphiColours
import kotlinx.coroutines.launch

// dt-ios Shell/HomeWeb.swift HomeMetrics, WebToolCell and HomeFavouriteCard
private val columnWidth = 195.dp
private val cellHeight = 116.dp

// ponytail: line height taken as 1.5 of the font size; measure the text if a font change clips the second line
private const val LINE_HEIGHT = 1.5f
private val headingPadding = 12.dp
private val cardHeight = 44.dp

// UIColor.systemYellow
internal val starYellow = Color(0xFFFFCC00)

/** The home's tiles, so a tool page can grow out of its tile and shrink back into it. */
internal class TileOrigins {
    private val tiles = HashMap<String, LayoutCoordinates>()
    private var opened: String? = null

    fun place(key: String, tile: LayoutCoordinates) {
        tiles[key] = tile
    }

    private fun bounds(key: String?): Rect? = tiles[key]?.takeIf { it.isAttached }?.let { Rect(it.positionInWindow(), it.size.toSize()) }

    /** The bounds of the tile a page opens from; null [key] when no tile opened it. */
    fun open(key: String?): Rect? {
        opened = key
        return bounds(key)
    }

    /** Where the tile the open page came from is now; null when it is not drawn. */
    fun current(): Rect? = bounds(opened)
}

private fun Modifier.tileOrigin(origins: TileOrigins, key: String) = onGloballyPositioned { origins.place(key, it) }

/** Tools as cards under a heading; [key] starts the tiles' keys. */
private class CardGroup(val key: String, val title: String, val tools: List<Tool>)

/** The web's column count for a grid [width] wide. */
internal fun homeColumns(width: Dp) = (width / columnWidth).toInt().coerceIn(2, 6)

/**
 * The home: hero, page links, favour banner, favourites and recents, then every tool in a lattice of cells, one section
 * per category. The settings hide the hero, the recents and the greatest hits, and move the favourites below the lattice.
 */
@Composable
internal fun ToolLattice(state: LazyGridState, onOpen: (Tool, String?) -> Unit, origins: TileOrigins, onFavour: () -> Unit, onChangelog: () -> Unit) {
    val stores = LocalShellStores.current
    val favourites = CardGroup("favourite", "Favourites", stores.favouriteTools)
    val recents = CardGroup("recent", "Recents", stores.recentTools.take(AppSettings.recentsCount.value))
    val favouritesLast = AppSettings.favouritesPosition.value == "bottom"
    val above = listOfNotNull(favourites.takeUnless { favouritesLast }, recents).filter { it.tools.isNotEmpty() }
    val below = listOfNotNull(favourites.takeIf { favouritesLast }).filter { it.tools.isNotEmpty() }
    val showsHero = !AppSettings.hidesHeroArt.value
    val showsFavour = stores.showsFavour
    val debuggable = LocalContext.current.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    val sections: List<Pair<String, List<Tool>>> = listOf(
        "Debug" to if (debuggable) listOf(canonGallery) else emptyList(),
        "Greatest Hits" to if (AppSettings.greatestHits.value) greatestHits else emptyList(),
    ).filter { it.second.isNotEmpty() } + shownCategories(stores.categoryOrder).map { (category, inCategory) -> category.title to inCategory }
    // hero, links, banner, cards; each section is a heading, its cells and an end spacer
    val cards = 1 + (if (showsHero) 1 else 0) + (if (showsFavour) 1 else 0)
    val headingIndices = sections.runningFold(cards + above.size) { at, (_, tools) -> at + tools.size + 2 }
    val jumps = above.mapIndexed { index, group -> Triple(group.title, group.tools.size, cards + index) } +
        sections.mapIndexed { index, (title, tools) -> Triple(title, tools.size, headingIndices[index]) } +
        below.mapIndexed { index, group -> Triple(group.title, group.tools.size, headingIndices.last() + index) }

    var jumpingFrom by remember { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()
    jumpingFrom?.let { lit ->
        CanonJumpGrid(
            jumps.map { (title, count) -> CanonJumpSection(title, "$count") },
            current = lit,
            onPick = { index -> scope.launch { state.animateScrollToItem(jumps[index].third) } },
            onDismiss = { jumpingFrom = null },
        )
    }
    val jump = { jumpingFrom = jumps.indexOfLast { it.third <= state.firstVisibleItemIndex }.coerceAtLeast(0) }

    BoxWithConstraints {
        val columns = homeColumns(maxWidth - 32.dp)
        LazyVerticalGrid(
            GridCells.Fixed(columns),
            state = state,
            contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 24.dp),
        ) {
            if (showsHero) {
                item(key = "hero", span = { GridItemSpan(maxLineSpan) }) {
                    HomeHero(onChangelog, Modifier.fillMaxWidth().padding(bottom = 40.dp - headingPadding))
                }
            }
            item(key = "links", span = { GridItemSpan(maxLineSpan) }) { HomeLinks { onOpen(it, null) } }
            if (showsFavour) {
                item(key = "favour", span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.padding(bottom = 40.dp - headingPadding), contentAlignment = Alignment.Center) {
                        FavourBanner(stores.favourDialogue?.banner.orEmpty(), Modifier.widthIn(max = heroMaxWidth).fillMaxWidth()) {
                            stores.favourAsked = true
                            onFavour()
                        }
                    }
                }
            }
            above.forEach { group ->
                item(key = "cards/${group.key}", span = { GridItemSpan(maxLineSpan) }) { Cards(group, onOpen, origins, jump) }
            }
            sections.forEach { (title, sectionTools) ->
                item(key = title, span = { GridItemSpan(maxLineSpan) }) { SectionHeading(title, sectionTools.size, onJump = jump) }
                itemsIndexed(sectionTools, key = { _, tool -> "$title/${tool.id}" }) { index, tool ->
                    ToolCell(tool, tool.id in stores.favourites, firstColumn = index % columns == 0, firstRow = index < columns, Modifier.tileOrigin(origins, "$title/${tool.id}")) {
                        onOpen(tool, "$title/${tool.id}")
                    }
                }
                item(key = "$title/end", span = { GridItemSpan(maxLineSpan) }) { Spacer(Modifier.height(48.dp - headingPadding)) }
            }
            below.forEach { group ->
                item(key = "cards/${group.key}", span = { GridItemSpan(maxLineSpan) }) { Cards(group, onOpen, origins, jump) }
            }
            item(key = "stickers", span = { GridItemSpan(maxLineSpan) }) { HomeStickerWall(Modifier.fillMaxWidth()) }
        }
    }
}

@Composable
private fun SectionHeading(title: String, count: Int, onJump: () -> Unit) {
    val c = LocalDelphiColours.current
    Row(
        Modifier
            .semantics(mergeDescendants = true) { heading() }
            .canonClickable(onClick = onJump)
            .padding(vertical = headingPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title.uppercase(), style = CanonText.captionSemibold.copy(letterSpacing = 1.4.sp), color = c.foreground)
        Text("$count", style = CanonText.caption.copy(fontFamily = DelphiMono), color = c.mutedForeground)
        Icon(pencil(R.drawable.pencil_chevron_right), contentDescription = null, tint = c.mutedForeground, modifier = Modifier.size(10.dp))
    }
}

/** dt-ios HomeLinksCell: the web's row of links to the pages that are not tools. */
@Composable
private fun HomeLinks(onOpen: (Tool) -> Unit) {
    val pages = listOfNotNull(workflowsTool, experimentsTool.takeIf { AppSettings.showsExperiments.value })
    Box(Modifier.fillMaxWidth().padding(bottom = 40.dp - headingPadding), contentAlignment = Alignment.Center) {
        CanonGrid(columns = pages.size, Modifier.widthIn(max = heroMaxWidth), boxed = true) {
            pages.forEach { page -> CanonButton(page.name, icon = pencil(page.icon)) { onOpen(page) } }
        }
    }
}

/** dt-ios HomeFavouritesCell: tools as cards in wrapping rows centred in the hero's column. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Cards(group: CardGroup, onOpen: (Tool, String?) -> Unit, origins: TileOrigins, onJump: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(bottom = 48.dp - headingPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SectionHeading(group.title, group.tools.size, onJump)
        FlowRow(
            Modifier.widthIn(max = heroMaxWidth).padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            group.tools.forEach { tool ->
                val key = "${group.key}/${tool.id}"
                ToolCard(tool, clearsRecents = group.key == "recent", Modifier.tileOrigin(origins, key)) { onOpen(tool, key) }
            }
        }
    }
}

@Composable
private fun ToolCard(tool: Tool, clearsRecents: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = LocalDelphiColours.current
    val stores = LocalShellStores.current
    val toggle = if (tool.id in stores.favourites) "Remove from favourites" else "Add to favourites"
    var menu by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            Modifier
                .height(cardHeight)
                .canonClickable(onClick = onClick)
                .longPress(toggle) { menu = true }
                .background(c.card)
                .border(CanonMetrics.hairline, c.border)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(pencil(tool.icon), contentDescription = null, tint = c.primary, modifier = Modifier.size(20.dp))
            Text(tool.name, style = CanonText.subheadline.copy(fontWeight = FontWeight.SemiBold), color = c.foreground, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        MenuCellPopup(menu, { menu = false }) {
            MenuCellItem(toggle, icon = pencil(R.drawable.pencil_star)) {
                menu = false
                stores.toggleFavourite(tool.id)
            }
            if (clearsRecents) {
                MenuCellItem("Clear recents", icon = pencil(R.drawable.pencil_trash_2)) {
                    menu = false
                    stores.clearRecents()
                }
            }
        }
    }
}

/** How much taller the name and two description lines are than at font scale 1; each size converts alone, as sp to dp is not linear from API 34. */
@Composable
private fun textGrowth() = with(LocalDensity.current) {
    val name = CanonText.subheadline.fontSize
    val line = CanonText.caption.fontSize
    (name.toDp() + line.toDp() * 2 - (name.value + line.value * 2).dp).coerceAtLeast(0.dp) * LINE_HEIGHT
}

@Composable
internal fun ToolCell(tool: Tool, isFavourite: Boolean, firstColumn: Boolean, firstRow: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = LocalDelphiColours.current
    val stores = LocalShellStores.current
    val toggle = if (isFavourite) "Remove from favourites" else "Add to favourites"
    var menu by remember { mutableStateOf(false) }
    Box(modifier) {
        Column(
            Modifier
                .fillMaxWidth()
                .height(cellHeight + textGrowth())
                .canonClickable(onClick = onClick)
                .longPress(toggle) { menu = true }
                .background(c.card)
                .drawBehind {
                    val line = CanonMetrics.hairline.toPx()
                    drawRect(c.border, Offset(size.width - line, 0f), Size(line, size.height))
                    drawRect(c.border, Offset(0f, size.height - line), Size(size.width, line))
                    if (firstColumn) drawRect(c.border, Offset.Zero, Size(line, size.height))
                    if (firstRow) drawRect(c.border, Offset.Zero, Size(size.width, line))
                }
                .padding(16.dp),
        ) {
            Icon(pencil(tool.icon), contentDescription = null, tint = c.primary, modifier = Modifier.size(24.dp))
            Spacer(Modifier.height(12.dp))
            Text(
                tool.name,
                style = CanonText.subheadline.copy(fontWeight = FontWeight.Bold),
                color = c.foreground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(tool.description, style = CanonText.caption, color = c.mutedForeground, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Row(
            Modifier.align(Alignment.TopEnd).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (isFavourite) Icon(pencil(R.drawable.pencil_star), contentDescription = null, tint = starYellow, modifier = Modifier.size(12.dp))
            if (tool.isBeta) {
                Text(
                    "BETA",
                    style = CanonText.captionSemibold.copy(fontSize = 9.sp, letterSpacing = 0.8.sp),
                    color = c.primary,
                    modifier = Modifier.border(CanonMetrics.hairline, c.primary).padding(horizontal = 4.dp, vertical = 1.dp),
                )
            }
        }
        MenuCellPopup(menu, { menu = false }) {
            MenuCellItem(toggle, icon = pencil(R.drawable.pencil_star)) {
                menu = false
                stores.toggleFavourite(tool.id)
            }
        }
    }
}

/**
 * A long press runs [action] and swallows the rest of the gesture, so the click under it does not fire.
 * Place it after the click modifier: it sees each event before the click does.
 */
internal fun Modifier.longPress(label: String, action: () -> Unit): Modifier = this
    .semantics {
        onLongClick(label) {
            action()
            true
        }
    }
    .pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            var released = false
            withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                waitForUpOrCancellation()
                released = true
            }
            if (released) return@awaitEachGesture
            action()
            do {
                val event = awaitPointerEvent()
                event.changes.forEach { it.consume() }
            } while (event.changes.any { it.pressed })
        }
    }
