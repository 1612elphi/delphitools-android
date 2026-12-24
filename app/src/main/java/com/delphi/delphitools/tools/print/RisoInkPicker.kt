package com.delphi.delphitools.tools.print

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.delphi.delphitools.R
import com.delphi.delphitools.canon.CanonButton
import com.delphi.delphitools.canon.CanonButtonKind
import com.delphi.delphitools.canon.CanonColourWell
import com.delphi.delphitools.canon.CanonGrid
import com.delphi.delphitools.canon.CanonHeading
import com.delphi.delphitools.canon.CanonMetrics
import com.delphi.delphitools.canon.CanonRows
import com.delphi.delphitools.canon.canonClickable
import com.delphi.delphitools.canon.pencil
import com.delphi.delphitools.canon.toCanonColor
import com.delphi.delphitools.colour.Rgb
import com.delphi.delphitools.colour.hex
import com.delphi.delphitools.tools.images.HairlineRow
import com.delphi.delphitools.ui.theme.CanonText
import com.delphi.delphitools.ui.theme.LocalDelphiColours

private val swatchWidth = 88.dp

/** dt-ios RisoInkPickerViewController: the Riso inks by hue as swatches, and a custom colour under them. */
@Composable
internal fun RisoInkPicker(custom: Rgb, onCustom: (Rgb) -> Unit, onDismiss: () -> Unit, onPick: (RisoInk) -> Unit) {
    val c = LocalDelphiColours.current
    val choose = { ink: RisoInk ->
        onPick(ink)
        onDismiss()
    }
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(
            Modifier.fillMaxSize().background(c.background).systemBarsPadding().padding(CanonMetrics.panelPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            val hairline = CanonMetrics.hairline
            val width = minOf(maxWidth, 720.dp) - CanonMetrics.frame * 2
            val columns = maxOf(1, ((width + hairline) / (swatchWidth + hairline)).toInt())
            val rows = remember(columns) { RisoEngine.inksByHue.chunked(columns) }
            Column(Modifier.widthIn(max = 720.dp), verticalArrangement = Arrangement.spacedBy(CanonMetrics.panelPadding)) {
                CanonRows(Modifier.weight(1f, fill = false)) {
                    CanonHeading("Add ink")
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(hairline)) {
                        itemsIndexed(rows) { _, row ->
                            HairlineRow(row.size, columns) { index, modifier -> Swatch(row[index], modifier) { choose(row[index]) } }
                        }
                    }
                }
                CanonRows {
                    CanonHeading("Custom")
                    CanonColourWell(custom, onCustom, label = "Custom ink")
                    CanonGrid {
                        CanonButton("Cancel", Modifier.weight(1f).fillMaxHeight(), kind = CanonButtonKind.Secondary, onClick = onDismiss)
                        CanonButton("Add", Modifier.weight(1f).fillMaxHeight(), kind = CanonButtonKind.Primary, icon = pencil(R.drawable.pencil_plus)) {
                            choose(RisoInk(custom.hex, custom.hex))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Swatch(ink: RisoInk, modifier: Modifier, onClick: () -> Unit) {
    val c = LocalDelphiColours.current
    Column(modifier.canonClickable(onClick = onClick).background(c.card)) {
        Box(Modifier.fillMaxWidth().height(48.dp).background(ink.colour.toCanonColor()))
        Box(Modifier.fillMaxWidth().height(CanonMetrics.hairline).background(c.border))
        Box(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp).height(with(LocalDensity.current) { 30.sp.toDp() }),
            contentAlignment = Alignment.Center,
        ) {
            Text(ink.name, style = CanonText.caption, color = c.foreground, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
