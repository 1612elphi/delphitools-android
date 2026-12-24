package com.delphi.delphitools.widgets

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.delphi.delphitools.R
import com.delphi.delphitools.canon.CanonHeading
import com.delphi.delphitools.canon.CanonMetrics
import com.delphi.delphitools.canon.canonClickable
import com.delphi.delphitools.canon.pencil
import com.delphi.delphitools.shell.PaneBar
import com.delphi.delphitools.shell.SearchRow
import com.delphi.delphitools.shell.ShellStores
import com.delphi.delphitools.shell.shownCategories
import com.delphi.delphitools.ui.theme.CanonText
import com.delphi.delphitools.ui.theme.DelphitoolsTheme
import com.delphi.delphitools.ui.theme.LocalDelphiColours

/** dt-ios SingleToolIntent: picks the tool a Quick Launch stamp opens. */
class WidgetToolPicker : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configure { id ->
            PaneBar("Quick Launch", done = ::finish, doneLabel = "Cancel")
            LazyColumn {
                shownCategories(ShellStores.of(this@WidgetToolPicker).menuOrder).forEach { (category, members) ->
                    item(key = category) { CanonHeading(category.title) }
                    items(members, key = { it.id }) { tool ->
                        SearchRow(tool) {
                            QuickLaunchWidget.set(this@WidgetToolPicker, id, tool)
                            finish()
                        }
                    }
                }
            }
        }
    }
}

/** dt-ios ToolGridIntent: picks the tools a Tool Grid shows: a source, a category, or a list of tools. */
class WidgetGridPicker : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val categories = shownCategories(ShellStores.of(this).menuOrder)
        configure { id ->
            val current = remember { ToolGridWidget.source(this@WidgetGridPicker, id) }
            var picked by rememberSaveable { mutableStateOf((current as? GridSource.Custom)?.ids.orEmpty()) }
            var custom by rememberSaveable { mutableStateOf(false) }
            fun choose(source: GridSource) {
                ToolGridWidget.set(this@WidgetGridPicker, id, source)
                finish()
            }
            if (custom) {
                BackHandler { custom = false }
                PaneBar("Tools ${picked.size}", onBack = { custom = false }, done = { choose(if (picked.isEmpty()) GridSource.Unset else GridSource.Custom(picked)) })
                LazyColumn {
                    categories.forEach { (category, members) ->
                        item(key = category) { CanonHeading(category.title) }
                        items(members, key = { it.id }) { tool ->
                            val on = tool.id in picked
                            ChoiceRow(tool.icon, tool.name, on, Role.Checkbox) {
                                picked = if (on) picked - tool.id else (picked + tool.id).take(GridSource.MOST)
                            }
                        }
                    }
                }
            } else {
                PaneBar("Tool Grid", done = ::finish, doneLabel = "Cancel")
                LazyColumn {
                    item { CanonHeading("Show") }
                    item { ChoiceRow(R.drawable.pencil_star, "Favourites", current == GridSource.Favourites) { choose(GridSource.Favourites) } }
                    item { ChoiceRow(R.drawable.pencil_history, "Recents", current == GridSource.Recents) { choose(GridSource.Recents) } }
                    item { ChoiceRow(R.drawable.pencil_sparkles, "Greatest Hits", current == GridSource.GreatestHits) { choose(GridSource.GreatestHits) } }
                    item { ChoiceRow(R.drawable.pencil_list_checks, "Custom", current is GridSource.Custom) { custom = true } }
                    item { CanonHeading("Category") }
                    items(categories, key = { it.first }) { (category) ->
                        ChoiceRow(category.icon, category.title, current == GridSource.Category(category)) { choose(GridSource.Category(category)) }
                    }
                }
            }
        }
    }
}

/** A widget's configuration page; [content] gets the widget's id. */
private fun ComponentActivity.configure(content: @Composable ColumnScope.(id: Int) -> Unit) {
    val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
    // back keeps the default
    setResult(Activity.RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
    enableEdgeToEdge()
    setContent {
        DelphitoolsTheme {
            Column(Modifier.fillMaxSize().background(LocalDelphiColours.current.background).statusBarsPadding().navigationBarsPadding()) { content(id) }
        }
    }
}

@Composable
private fun ChoiceRow(@DrawableRes icon: Int, title: String, chosen: Boolean, role: Role = Role.RadioButton, onClick: () -> Unit) {
    val c = LocalDelphiColours.current
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = CanonMetrics.rowHeight)
            .semantics { selected = chosen }
            .canonClickable(role = role, onClick = onClick)
            .padding(horizontal = CanonMetrics.panelPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(pencil(icon), contentDescription = null, tint = c.primary, modifier = Modifier.size(24.dp))
        Text(title, Modifier.weight(1f), style = CanonText.bodyMedium, color = c.foreground)
        if (chosen) Icon(pencil(R.drawable.pencil_check), contentDescription = null, tint = c.primary, modifier = Modifier.size(20.dp))
    }
}
