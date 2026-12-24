package com.delphi.delphitools.tools.turbonerd

import android.annotation.SuppressLint
import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.print.PrintAttributes
import android.print.PrintManager
import android.text.format.DateUtils
import android.view.HapticFeedbackConstants
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.delphi.delphitools.R
import com.delphi.delphitools.canon.CanonButton
import com.delphi.delphitools.canon.CanonButtonKind
import com.delphi.delphitools.canon.CanonCanvasSize
import com.delphi.delphitools.canon.CanonDecimalField
import com.delphi.delphitools.canon.CanonGrid
import com.delphi.delphitools.canon.CanonHeading
import com.delphi.delphitools.canon.CanonMetrics
import com.delphi.delphitools.canon.CanonRow
import com.delphi.delphitools.canon.CanonRows
import com.delphi.delphitools.canon.CanonSection
import com.delphi.delphitools.canon.CanonSegmented
import com.delphi.delphitools.canon.CanonSplit
import com.delphi.delphitools.canon.CanonStatusRow
import com.delphi.delphitools.canon.CanonToast
import com.delphi.delphitools.canon.CanonTone
import com.delphi.delphitools.canon.MenuCellItem
import com.delphi.delphitools.canon.MenuCellPopup
import com.delphi.delphitools.canon.canonClickable
import com.delphi.delphitools.canon.pencil
import com.delphi.delphitools.tools.FileExport
import com.delphi.delphitools.tools.TYPING_DELAY_MS
import com.delphi.delphitools.ui.theme.CanonText
import com.delphi.delphitools.ui.theme.DelphiMono
import com.delphi.delphitools.ui.theme.LocalDelphiColours
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import kotlin.math.roundToInt

private const val DRAFT_KEY = "recipeTableText"
private const val SAVED_KEY = "recipeTableSaved"
private const val FLASH_MILLIS = 1500L
private const val REFERENCE_PDF = "clarascript-reference.pdf"
private val COMPACT_WIDTH = 600.dp
private val COLLAPSED_HEIGHT = 150.dp
private val captionMono = TextStyle(fontFamily = DelphiMono, fontSize = 12.sp)
private val aboutText = CanonText.body.copy(lineHeight = 21.sp)

/** One column has a stage at a time: pick a recipe, edit it, see its table. */
enum class RecipeStage(val title: String) { Recipes("Recipes"), Edit("Edit"), Table("Table") }

/** A recipe in a list: [grid] is its table's shape. */
class RecipeEntry(val id: String, val name: String, val text: String, val grid: RecipeGrid, val category: String = "", val saved: Long = 0)

/** dt-ios RecipeTableViewController's state. */
class RecipeTableModel(application: Application) : AndroidViewModel(application) {
    private val prefs = application.getSharedPreferences("delphitools", Context.MODE_PRIVATE)
    private lateinit var shelf: RecipeShelf
    private var sample = ""
    private var rendering: Job? = null
    private var saving: Job? = null
    private var unsaved = false
    private var flashing: Job? = null

    /** The saved recipe the editor holds, if any. */
    private var currentId: String? = null

    /** Null follows the recipe's serves line. */
    private var amount by mutableStateOf<Double?>(null)

    var ready by mutableStateOf(false)
        private set
    var text by mutableStateOf("")
        private set
    var recipe by mutableStateOf(ParsedRecipe())
        private set
    var rendered by mutableStateOf(RecipeRendered())
        private set
    var display by mutableStateOf(RecipeDisplay.Written)
        private set
    var done by mutableStateOf(emptySet<String>())
        private set
    var examples by mutableStateOf(emptyList<RecipeEntry>())
        private set
    var saved by mutableStateOf(emptyList<RecipeEntry>())
        private set
    var stage by mutableStateOf(RecipeStage.Recipes)

    /** How the last save went, while the button shows it. */
    var saveFlash by mutableStateOf<Boolean?>(null)
        private set

    /** What a discarded recipe makes way for, while the user is asked. */
    var replacement by mutableStateOf<(() -> Unit)?>(null)

    val scale get() = amount ?: recipe.serves ?: 1.0

    init {
        viewModelScope.launch {
            val shown = withContext(Dispatchers.IO) {
                shelf = RecipeShelf(File(application.filesDir, "recipes.json"))
                val bundled = JSONObject(application.assets.open("recipe-examples.json").bufferedReader().use { it.readText() })
                sample = bundled.getString("sample")
                val list = bundled.getJSONArray("examples")
                List(list.length()) { index ->
                    list.getJSONObject(index).run {
                        val text = getString("text")
                        RecipeEntry(getString("id"), getString("name"), text, shape(RecipeEngine.parse(text)), category = getString("category"))
                    }
                }
            }
            examples = shown
            text = prefs.getString(DRAFT_KEY, null) ?: sample
            currentId = prefs.getString(SAVED_KEY, null)
            showSaved()
            refresh().join()
            ready = true
        }
    }

    private fun shape(recipe: ParsedRecipe) = RecipeEngine.layout(recipe.root, 1.0, RecipeDisplay.Written, recipe.banners)

    private suspend fun showSaved() {
        saved = withContext(Dispatchers.Default) {
            shelf.recipes.map { entry ->
                val recipe = RecipeEngine.parse(entry.text)
                RecipeEntry(entry.id, recipe.title.ifEmpty { "Untitled" }, entry.text, shape(recipe), saved = entry.saved)
            }
        }
    }

    private fun refresh(): Job {
        rendering?.cancel()
        val text = text
        val amount = amount
        val display = display
        return viewModelScope.launch {
            val (parsed, table) = withContext(Dispatchers.Default) {
                val parsed = RecipeEngine.parse(text)
                parsed to RecipeEngine.render(parsed, RecipeEngine.factor(parsed, amount), display)
            }
            recipe = parsed
            rendered = table
        }.also { rendering = it }
    }

    fun type(new: String) {
        text = new
        unsaved = true
        saving?.cancel()
        saving = viewModelScope.launch {
            delay(TYPING_DELAY_MS)
            flush()
        }
        refresh()
    }

    fun flush() {
        if (!unsaved) return
        unsaved = false
        prefs.edit { putString(DRAFT_KEY, text) }
    }

    fun scaleTo(value: Double) {
        amount = value
        refresh()
    }

    fun show(units: RecipeDisplay) {
        display = units
        refresh()
    }

    fun toggle(step: String) {
        done = if (step in done) done - step else done + step
    }

    private fun hold(id: String?) {
        currentId = id
        flush()
        prefs.edit { putString(SAVED_KEY, id) }
    }

    fun save() {
        val text = text
        viewModelScope.launch {
            val id = withContext(Dispatchers.IO) { shelf.save(text, currentId) }
            if (id != null) {
                hold(id)
                showSaved()
            }
            saveFlash = id != null
            flashing?.cancel()
            flashing = launch {
                delay(FLASH_MILLIS)
                saveFlash = null
            }
        }
    }

    fun delete(entry: RecipeEntry) {
        viewModelScope.launch {
            val deleted = withContext(Dispatchers.IO) { shelf.delete(entry.id) }
            if (deleted && currentId == entry.id) hold(null)
            showSaved()
        }
    }

    fun openNew() = replace("", null)

    fun open(entry: RecipeEntry) {
        val isSaved = entry.saved > 0
        if (isSaved && entry.id == currentId && entry.text == text) stage = RecipeStage.Edit
        else replace(entry.text, entry.id.takeIf { isSaved })
    }

    private fun replace(new: String, id: String?) {
        val load = {
            amount = null
            type(new)
            hold(id)
            done = emptySet()
            stage = RecipeStage.Edit
        }
        val current = text.trim()
        val kept = listOf(sample) + examples.map { it.text } + saved.map { it.text }
        if (current.isEmpty() || kept.any { it.trim() == current }) load() else replacement = load
    }
}

/** Opens the system's print dialog on [html], which saves a PDF or prints. The web view is alive until the dialog has it. */
@SuppressLint("StaticFieldLeak")
private object RecipePrint {
    private var loading: WebView? = null

    fun start(context: Context, html: String, name: String) {
        val web = WebView(context)
        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String?) {
                loading = null
                context.getSystemService(PrintManager::class.java)
                    ?.print(name, view.createPrintDocumentAdapter(name), PrintAttributes.Builder().build())
            }
        }
        loading = web
        web.loadDataWithBaseURL("file:///android_res/", html, "text/html", "UTF-8", null)
    }
}

@Composable
fun RecipeTable(model: RecipeTableModel = viewModel()) {
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { model.flush() }
    DisposableEffect(model) { onDispose(model::flush) }
    val c = LocalDelphiColours.current
    if (!model.ready) {
        Box(Modifier.fillMaxSize().background(c.background))
        return
    }
    val context = LocalContext.current
    val view = LocalView.current
    val rendered = model.rendered

    val table = CanonSection.canvas(CanonCanvasSize.Fitting) { RecipeTablePicture(rendered, model.done, model::toggle) }

    val editor = CanonSection.of {
        CanonRows {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(CanonMetrics.hairline)) {
                Box(Modifier.weight(1f).fillMaxHeight().background(c.muted), contentAlignment = Alignment.CenterStart) { CanonHeading("Recipe") }
                val flash = model.saveFlash
                CanonButton(
                    if (flash == null) "Save" else if (flash) "Saved" else "Save failed",
                    icon = pencil(if (flash == null) R.drawable.pencil_download else if (flash) R.drawable.pencil_check else R.drawable.pencil_triangle_alert),
                    onClick = model::save,
                )
                CanonButton("New", icon = pencil(R.drawable.pencil_file_plus), onClick = model::openNew)
            }
            RecipeEditor(
                model.text, model::type, "Write a recipe as a Cooking for Engineers table", remember(model.recipe) { model.recipe.problems.map { it.line }.toSet() },
            )
            for (problem in model.recipe.problems) CanonStatusRow("line ${problem.line}: ${problem.message}", CanonTone.Warn)
        }
    }

    val scale = CanonSection.of {
        CanonRows {
            val serves = model.recipe.serves != null
            CanonRow(if (serves) "Scale to" else "Multiply by", flush = true) {
                CanonDecimalField(model.scale, model::scaleTo, unit = "", step = 1.0, decimals = 2, range = (if (serves) 1.0 else 0.25)..10_000.0)
            }
            CanonHeading("Units")
            CanonSegmented(RecipeDisplay.entries.map { it.name }, model.display.ordinal) { model.show(RecipeDisplay.entries[it]) }
        }
    }

    val actions = CanonSection.of {
        CanonRows {
            CanonGrid(columns = 2) {
                CanonButton(
                    "Copy HTML", kind = CanonButtonKind.Secondary, enabled = !rendered.isBlank, icon = pencil(R.drawable.pencil_copy), flashesCopied = true,
                ) {
                    val clip = ClipData.newHtmlText(rendered.title, RecipeEngine.text(rendered), RecipeEngine.html(rendered))
                    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(clip)
                    view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                    // system confirms copies itself
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) CanonToast.show(view, rendered.title.ifEmpty { null })
                }
                CanonButton(
                    "Save as PDF", kind = CanonButtonKind.Primary, enabled = !rendered.isBlank, icon = pencil(R.drawable.pencil_printer), oversized = true,
                ) { RecipePrint.start(context, RecipeEngine.printable(rendered), rendered.title.ifEmpty { "Recipe" }) }
            }
        }
    }

    val start = CanonSection.of {
        CanonRows {
            CanonHeading("Recipe")
            if (model.text.isNotBlank()) {
                RecipeRow(model.recipe.title.ifEmpty { "Untitled" }, "Current", rendered.grid, large = true) { model.stage = RecipeStage.Edit }
            }
            RecipeRow("New", "", null, onClick = model::openNew)
        }
    }

    val saved = CanonSection.of {
        CanonRows {
            CanonHeading("Saved")
            for (entry in model.saved) key(entry.id) {
                val now = System.currentTimeMillis()
                val age = if (now - entry.saved < DateUtils.MINUTE_IN_MILLIS) "Now"
                else DateUtils.getRelativeTimeSpanString(entry.saved, now, DateUtils.MINUTE_IN_MILLIS).toString()
                RecipeRow(entry.name, age, entry.grid, onDelete = { model.delete(entry) }) { model.open(entry) }
            }
        }
    }

    val examples = CanonSection.of {
        CanonRows {
            CanonHeading("Examples")
            for (entry in model.examples) RecipeRow(entry.name, entry.category, entry.grid) { model.open(entry) }
        }
    }
    val about = CanonSection.of { CanonRows { AboutRow() } }
    val shelf = if (model.saved.isEmpty()) emptyList() else listOf(saved)

    val density = LocalDensity.current
    val window = LocalWindowInfo.current.containerSize
    // shell dock sits below
    var below by remember { mutableIntStateOf(0) }
    val keyboard = WindowInsets.ime.getBottom(density)
    val padded = Modifier
        .onGloballyPositioned { below = (window.height - it.boundsInWindow().bottom).roundToInt() }
        .background(c.background)
        .padding(bottom = with(density) { (keyboard - below).coerceAtLeast(0).toDp() })
    if (with(density) { window.width.toDp() } >= COMPACT_WIDTH) {
        CanonSplit(
            listOf(table), listOf(editor, scale, actions) + shelf + listOf(examples, about), padded, halves = true, collapsesTo = COLLAPSED_HEIGHT,
        )
    } else {
        // stage starts at top
        key(model.stage) {
            CanonSplit(
                emptyList(),
                when (model.stage) {
                    RecipeStage.Recipes -> listOf(start) + shelf + listOf(examples, about)
                    RecipeStage.Edit -> listOf(editor, scale, actions)
                    RecipeStage.Table -> listOf(table)
                },
                padded,
                oneColumn = true,
                isFooterHidden = keyboard > 0,
            ) {
                CanonSegmented(RecipeStage.entries.map { it.title }, model.stage.ordinal) { model.stage = RecipeStage.entries[it] }
            }
        }
    }
    model.replacement?.let { load ->
        DiscardDialog({ model.replacement = null }) {
            model.replacement = null
            load()
        }
    }
}

/** dt-ios RecipeRow: a thumbnail of the recipe's table, its name, a caption. A null [grid] is a new recipe's empty sheet. */
@Composable
private fun RecipeRow(name: String, caption: String, grid: RecipeGrid?, large: Boolean = false, onDelete: (() -> Unit)? = null, onClick: () -> Unit) {
    val c = LocalDelphiColours.current
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).background(c.border), horizontalArrangement = Arrangement.spacedBy(CanonMetrics.hairline)) {
        Row(
            Modifier
                .weight(1f)
                .heightIn(min = CanonMetrics.rowHeight)
                .canonClickable(onClick = onClick)
                .semantics(mergeDescendants = true) {}
                .background(c.card)
                .padding(horizontal = CanonMetrics.panelPadding, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            RecipeThumb(grid, Modifier.size(if (large) 72.dp else 44.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(name, style = if (large) CanonText.body.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold) else CanonText.body, color = c.foreground)
                if (caption.isNotEmpty()) Text(caption, style = captionMono, color = c.mutedForeground)
            }
        }
        if (onDelete != null) {
            var menu by remember { mutableStateOf(false) }
            Box(Modifier.width(52.dp).fillMaxHeight()) {
                CanonButton("", Modifier.fillMaxSize(), icon = pencil(R.drawable.pencil_ellipsis), contentDescription = "More") { menu = true }
                MenuCellPopup(menu, { menu = false }) {
                    MenuCellItem("Delete", icon = pencil(R.drawable.pencil_trash_2)) {
                        menu = false
                        onDelete()
                    }
                }
            }
        }
    }
}

@Composable
private fun DiscardDialog(onDismiss: () -> Unit, onDiscard: () -> Unit) {
    val c = LocalDelphiColours.current
    Dialog(onDismissRequest = onDismiss) {
        CanonRows(Modifier.width(320.dp)) {
            Text(
                "Discard recipe?",
                style = CanonText.bodySemibold,
                color = c.foreground,
                modifier = Modifier.fillMaxWidth().background(c.card).padding(horizontal = CanonMetrics.panelPadding, vertical = 20.dp),
            )
            CanonGrid(columns = 2) {
                CanonButton("Cancel", onClick = onDismiss)
                CanonButton("Discard", kind = CanonButtonKind.Primary, onClick = onDiscard)
            }
        }
    }
}

@Composable
private fun AboutRow() {
    val c = LocalDelphiColours.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val link = TextLinkStyles(SpanStyle(c.primary, textDecoration = TextDecoration.Underline))
    val reference = LinkAnnotation.Clickable("reference", link) {
        scope.launch {
            val data = withContext(Dispatchers.IO) { context.assets.open(REFERENCE_PDF).use { it.readBytes() } }
            FileExport.share(context, data, REFERENCE_PDF, "application/pdf")
        }
    }
    Column(
        Modifier.fillMaxWidth().background(c.card).padding(horizontal = CanonMetrics.panelPadding, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            "The Recipe Table tool lets you write out recipes for cooking (or other things) and outputs them in a nice to read Cooking-For-Engineers style action table. The format is a plain text domain-specific-language called ClaraScript, named after my grandmother.",
            style = aboutText,
            color = c.foreground,
        )
        Text(
            buildAnnotatedString {
                append("You can download the ClaraScript reference as a PDF by ")
                withLink(reference) { append("clicking here") }
                append(". Thank you to Michael Chu for inventing Cooking For Engineers and based.cooking for some of the sample recipes.")
            },
            style = aboutText,
            color = c.foreground,
        )
    }
}
