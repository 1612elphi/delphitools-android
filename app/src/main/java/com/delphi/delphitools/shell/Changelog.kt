package com.delphi.delphitools.shell

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.delphi.delphitools.canon.CanonMenuCell
import com.delphi.delphitools.canon.CanonMetrics
import com.delphi.delphitools.canon.CanonRow
import com.delphi.delphitools.canon.CanonRows
import com.delphi.delphitools.canon.CanonSegmented
import com.delphi.delphitools.canon.canonClickable
import com.delphi.delphitools.settings.WebNames
import com.delphi.delphitools.ui.theme.CanonText
import com.delphi.delphitools.ui.theme.LocalDelphiColours
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** The web's changelog (`app/lib/changelog.ts`), as `assets/changelog.json`. In English, as on the web. */
internal object Changelog {
    /** [tool]: the web id of the tool the lead names. */
    data class Entry(val lead: String?, val text: String, val tool: String?)

    class Release(val version: String, val tabs: List<List<Entry>>)

    @Volatile
    private var read: List<Release>? = null

    fun load(context: Context): List<Release> =
        read ?: parse(context.assets.open("changelog.json").bufferedReader().use { it.readText() }).also { read = it }

    fun parse(json: String): List<Release> {
        val releases = JSONArray(json)
        return List(releases.length()) { index ->
            val release = releases.getJSONObject(index)
            Release(release.getString("version"), listOf("features", "fixes", "technical").map { entries(release.getJSONArray(it)) })
        }
    }

    private fun entries(list: JSONArray) = List(list.length()) { index ->
        val entry = list.getJSONObject(index)
        Entry(entry.text("lead"), entry.getString("text"), entry.text("tool"))
    }

    private fun JSONObject.text(key: String) = if (isNull(key)) null else getString(key)
}

/** dt-ios ChangelogViewController: a release's features, fixes and technical changes. */
@Composable
fun ChangelogSheet(onDismiss: () -> Unit) = ChangelogSheet(onDismiss, onOpenTool = {})

/** [onOpenTool] runs after [onDismiss] when a line opens its tool. */
@Composable
internal fun ChangelogSheet(onDismiss: () -> Unit, onOpenTool: () -> Unit) = PageSheet("What’s New", onDismiss) {
    val context = LocalContext.current
    val releases by produceState(emptyList<Changelog.Release>()) {
        value = withContext(Dispatchers.IO) { Changelog.load(context) }
    }
    var version by rememberSaveable { mutableIntStateOf(0) }
    val release = releases.getOrNull(version) ?: return@PageSheet
    var tab by remember(release) { mutableIntStateOf(release.tabs.indexOfFirst { it.isNotEmpty() }.coerceAtLeast(0)) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(CanonMetrics.panelPadding),
        verticalArrangement = Arrangement.spacedBy(CanonMetrics.panelSpacing),
    ) {
        CanonRows {
            CanonRow("Version", flush = true) { CanonMenuCell(releases.map { it.version }, version, { version = it }) }
            CanonSegmented(
                listOf("Features", "Fixes", "Technical"),
                tab,
                disabledIndices = release.tabs.indices.filter { release.tabs[it].isEmpty() }.toSet(),
            ) { tab = it }
        }
        CanonRows {
            for (entry in release.tabs[tab]) {
                ChangelogLine(entry) { tool ->
                    onDismiss()
                    onOpenTool()
                    ShareInbox.read(context, Intent(Intent.ACTION_VIEW, "delphitools://open?tool=${tool.id}".toUri()))
                }
            }
        }
    }
}

@Composable
private fun ChangelogLine(entry: Changelog.Entry, onOpen: (Tool) -> Unit) {
    val c = LocalDelphiColours.current
    val tool = remember(entry) { entry.tool?.let { toolWithId(WebNames.localTool(it)) } }
    Text(
        buildAnnotatedString {
            if (entry.lead != null) {
                withStyle(SpanStyle(if (tool == null) c.foreground else c.primary, fontWeight = FontWeight.Bold)) { append("${entry.lead}: ") }
            }
            append(entry.text)
        },
        style = CanonText.subheadline.copy(fontWeight = FontWeight.Normal),
        color = c.foreground,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (tool == null) Modifier else Modifier.canonClickable { onOpen(tool) })
            .background(c.card)
            .padding(horizontal = CanonMetrics.panelPadding, vertical = 12.dp),
    )
}
