package com.delphi.delphitools.tools.turbonerd

import android.app.Application
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.delphi.delphitools.canon.CanonBar
import com.delphi.delphitools.canon.CanonBigNumberField
import com.delphi.delphitools.canon.CanonHeading
import com.delphi.delphitools.canon.CanonMetrics
import com.delphi.delphitools.canon.CanonRows
import com.delphi.delphitools.canon.CanonSection
import com.delphi.delphitools.canon.CanonSegmented
import com.delphi.delphitools.canon.CanonSplit
import com.delphi.delphitools.canon.canonClickable
import com.delphi.delphitools.ui.theme.CanonText
import com.delphi.delphitools.ui.theme.DelphiMono
import com.delphi.delphitools.ui.theme.LocalDelphiColours
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val OPENING_UNIT = "banana"
private val wideRow = 520.dp
private val baseMono = TextStyle(fontFamily = DelphiMono, fontSize = 12.sp)
private val amountMono = TextStyle(fontFamily = DelphiMono, fontSize = 15.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.End)

/** dt-ios StupidUnitsViewController's state: the value, its unit and the category. */
class StupidUnitsModel(application: Application) : AndroidViewModel(application) {
    var categories by mutableStateOf<List<StupidCategory>>(emptyList())
        private set
    var index by mutableIntStateOf(0)
        private set
    var from by mutableIntStateOf(0)
        private set
    var text by mutableStateOf("1")

    val category get() = categories.getOrNull(index)
    val amount get() = StupidUnits.read(text)

    init {
        viewModelScope.launch {
            val assets = getApplication<Application>().assets
            categories = withContext(Dispatchers.IO) {
                StupidUnits.parse(assets.open("stupid-units.json").bufferedReader().use { it.readText() })
            }
            from = categories[0].units.indexOfFirst { it.key == OPENING_UNIT }.takeIf { it >= 0 } ?: categories[0].middle
        }
    }

    fun choose(next: Int) {
        if (next == index) return
        index = next
        from = categories[next].middle
    }

    /** The tapped unit becomes the entered one; the quantity stays the same. */
    fun pick(next: Int) {
        val units = category?.units ?: return
        if (next == from) return
        amount?.let { text = StupidUnits.fieldText(it, units[from], units[next]) }
        from = next
    }

    fun step(direction: Int) {
        text = StupidUnits.step(amount ?: 0.0, direction)
    }
}

@Composable
fun StupidUnitsPage(model: StupidUnitsModel = viewModel()) {
    val category = model.category
    val amount = model.amount
    val from = category?.units?.get(model.from)

    val entry = CanonSection.of {
        CanonRows {
            CanonBigNumberField(model.text, { model.text = it }, model::step, placeholder = "0", unit = from?.name ?: "", label = "Value", selectsAll = true)
        }
    }
    val picker = CanonSection.of {
        CanonRows {
            CanonHeading("Category")
            CanonSegmented(model.categories.map { it.name }, model.index, columns = 2, onSelect = model::choose)
        }
    }
    val table = CanonSection.of {
        if (category == null || from == null) return@of
        CanonRows {
            CanonHeading(category.name)
            category.units.forEachIndexed { index, unit ->
                UnitRow(
                    name = unit.name,
                    base = (StupidUnits.format(unit.factor) + " " + category.symbol).trim(),
                    share = category.share(unit).toFloat(),
                    amount = amount?.let { StupidUnits.format(StupidUnits.convert(it, from, unit)) } ?: "—",
                    lit = index == model.from,
                ) { model.pick(index) }
            }
        }
    }
    CanonSplit(sidebar = listOf(entry, picker), main = listOf(table))
}

/** A unit: its name over its base size, its size on the category's log scale as a bar, the amount. A narrow row has the bar under the text. */
@Composable
private fun UnitRow(name: String, base: String, share: Float, amount: String, lit: Boolean, onPick: () -> Unit) {
    val c = LocalDelphiColours.current
    val background by animateColorAsState(if (lit) c.accentBg else c.card, tween(200))
    val ink by animateColorAsState(if (lit) c.primary else c.foreground, tween(200))
    val names: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier) {
            Text(
                name,
                style = if (lit) CanonText.bodySemibold else CanonText.body,
                color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(base, style = baseMono, color = c.mutedForeground)
        }
    }
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .heightIn(min = CanonMetrics.rowHeight)
            .canonClickable(onClick = onPick)
            .background(background)
            .clearAndSetSemantics {
                contentDescription = name
                stateDescription = amount
                selected = lit
                role = Role.Button
                onClick { onPick(); true }
            }
            .padding(horizontal = CanonMetrics.panelPadding, vertical = 8.dp),
    ) {
        if (maxWidth + CanonMetrics.panelPadding * 2 >= wideRow) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                names(Modifier.width(208.dp))
                CanonBar(share, Modifier.weight(1f).height(8.dp))
                Text(amount, Modifier.widthIn(min = 152.dp), style = amountMono, color = c.foreground, maxLines = 1)
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    names(Modifier.weight(1f))
                    Text(amount, style = amountMono, color = c.foreground, maxLines = 1)
                }
                CanonBar(share, Modifier.fillMaxWidth())
            }
        }
    }
}
