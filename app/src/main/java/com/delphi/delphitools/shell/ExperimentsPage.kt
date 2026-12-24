package com.delphi.delphitools.shell

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.delphi.delphitools.R
import com.delphi.delphitools.canon.CanonMetrics
import com.delphi.delphitools.ui.theme.CanonText
import com.delphi.delphitools.ui.theme.LocalDelphiColours

/** dt-ios ExperimentsViewController, the web's `experiments.gts`: the art, the disclaimer and the category's tools. */
@Composable
internal fun ExperimentsPage(onOpen: (Tool) -> Unit) {
    val stores = LocalShellStores.current
    val experiments = toolsIn(ToolCategory.Experiments)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val column = minOf(heroMaxWidth, maxWidth - CanonMetrics.panelPadding * 2)
        val margin = (maxWidth - column) / 2
        val columns = minOf(experiments.size, homeColumns(column)).coerceAtLeast(1)
        LazyVerticalGrid(
            GridCells.Fixed(columns),
            contentPadding = PaddingValues(start = margin, top = 12.dp, end = margin, bottom = 24.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Image(
                        painterResource(R.drawable.experiments_art),
                        contentDescription = experimentsTool.description,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth().aspectRatio(2000f / 920).semantics { heading() },
                    )
                    // existing ios string
                    Text(
                        "Experiments are even simpler, even smaller tools that don't fit anywhere else. They might get added or removed without warning. There's no guarantee that these do anything useful, or that they even work as intended.",
                        style = CanonText.body,
                        color = LocalDelphiColours.current.mutedForeground,
                    )
                }
            }
            itemsIndexed(experiments, key = { _, tool -> tool.id }) { index, tool ->
                ToolCell(tool, tool.id in stores.favourites, firstColumn = index % columns == 0, firstRow = index < columns, Modifier) { onOpen(tool) }
            }
        }
    }
}
