package com.delphi.delphitools.tools.calculators

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.delphi.delphitools.canon.CanonCanvasSize
import com.delphi.delphitools.canon.CanonHeading
import com.delphi.delphitools.canon.CanonMetrics
import com.delphi.delphitools.canon.CanonNumberField
import com.delphi.delphitools.canon.CanonRow
import com.delphi.delphitools.canon.CanonRows
import com.delphi.delphitools.canon.CanonSection
import com.delphi.delphitools.canon.CanonSegmented
import com.delphi.delphitools.canon.CanonSlider
import com.delphi.delphitools.canon.CanonSplit
import com.delphi.delphitools.canon.canonClickable
import com.delphi.delphitools.ui.theme.CanonText
import com.delphi.delphitools.ui.theme.DelphiMono
import com.delphi.delphitools.ui.theme.LocalDelphiColours
import kotlin.math.min

/** dt-ios CropFactorViewController's state; the slider keeps its place between two focal lengths. */
class CropFactorModel : ViewModel() {
    var state by mutableStateOf(CropFactorState())
        private set
    var zoom by mutableFloatStateOf(LensGeometry.zoomPosition(state.focal).toFloat())
        private set

    fun change(next: CropFactorState) {
        state = next
        if (LensGeometry.zoomFocal(zoom.toDouble()) != next.focal) zoom = LensGeometry.zoomPosition(next.focal).toFloat()
    }

    fun slide(position: Float) {
        zoom = position
        state = state.copy(focal = LensGeometry.zoomFocal(position.toDouble()))
    }

    fun press(target: LensTarget) = when (target) {
        is LensTarget.Focal -> change(state.copy(focal = target.value))
        is LensTarget.Tc -> change(state.copy(tc = target.value))
    }
}

/** dt-ios CropFactorViewController: what a focal length and an aperture give on each sensor. */
@Composable
fun CropFactor(model: CropFactorModel = viewModel()) {
    val state = model.state
    val finder = CanonSection.canvas(CanonCanvasSize.Aspect(1f)) {
        CropFactorFinder(state.sensor, state.usedFocal, state.stop)
    }
    val lens = CanonSection.of {
        CanonRows {
            CanonHeading("Lens")
            CanonSegmented(
                LensGeometry.lenses.map { it.second?.toString() ?: "Zoom" },
                LensGeometry.lenses.indexOfFirst { it.first == state.lens },
                columns = 3,
            ) { model.change(state.copy(lens = LensGeometry.lenses[it].first)) }
            CropFactorLens(state, onStop = { model.change(model.state.copy(stop = it)) }, onPress = model::press)
            if (state.isZoom) {
                CanonRow("Focal length", flush = true) {
                    CanonNumberField(state.focal, { model.change(model.state.copy(focal = it)) }, range = LensGeometry.zoomRange, unit = "mm")
                }
                CanonRow("Zoom", flush = true) {
                    CanonSlider(model.zoom, model::slide, readout = "${state.focal} mm")
                }
                CanonRow("Teleconverter", flush = true) {
                    CanonSegmented(LensGeometry.teleconverters.map(LensGeometry::tcText), LensGeometry.teleconverters.indexOf(state.tc)) {
                        model.change(state.copy(tc = LensGeometry.teleconverters[it]))
                    }
                }
            }
        }
    }
    val sensors = CanonSection.of {
        CanonRows {
            CanonHeading("Sensor")
            for (sensor in CameraSensor.all) {
                SensorCell(sensor, sensor === state.sensor) { model.change(model.state.copy(sensor = sensor)) }
            }
        }
    }
    CanonSplit(sidebar = listOf(finder), main = listOf(lens, sensors), halves = true, collapsesTo = 260.dp)
}

/** A sensor: its crop factor and name over the logos of the systems that use it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SensorCell(sensor: CameraSensor, chosen: Boolean, onPick: () -> Unit) {
    val c = LocalDelphiColours.current
    val ink = if (chosen) c.primaryForeground else c.foreground
    Column(
        Modifier
            .fillMaxWidth()
            .canonClickable(role = Role.RadioButton, onClick = onPick)
            .background(if (chosen) c.primary else c.card)
            .clearAndSetSemantics {
                contentDescription = "${sensor.cropText} ${sensor.name}: ${sensor.systems.joinToString { it.name }}"
                selected = chosen
                role = Role.RadioButton
                onClick { onPick(); true }
            }
            .padding(horizontal = CanonMetrics.panelPadding, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(fontFamily = DelphiMono, fontSize = 17.sp)) { append(sensor.cropText + " ") }
                append(sensor.name)
            },
            style = CanonText.body.copy(fontWeight = FontWeight.Bold),
            color = ink,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (system in sensor.systems) {
                Row(
                    Modifier.heightIn(min = 24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    BrandLogo(system.brand, ink)
                    Text(system.code, style = CanonText.subheadline, color = ink, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun BrandLogo(brand: CameraBrand, ink: Color) {
    val path = remember(brand) { OutlinePath.parse(brand.path).toPath() }
    Canvas(Modifier.size(brand.width.dp, brand.height.dp)) {
        val box = brand.viewBox
        val scale = min(size.width / box.width.toFloat(), size.height / box.height.toFloat())
        withTransform({
            translate(size.width / 2, size.height / 2)
            scale(scale, scale, pivot = Offset.Zero)
            translate(-box.midX.toFloat(), -box.midY.toFloat())
        }) { drawPath(path, ink) }
    }
}

/** The outline, [share] of the way to [other], which has the same points. */
internal fun OutlinePath.toPath(other: OutlinePath = this, share: Float = 0f): Path {
    val path = Path()
    val p = FloatArray(points.size) { (points[it] + (other.points[it] - points[it]) * share).toFloat() }
    var at = 0
    for (command in commands) {
        when (command) {
            'M' -> path.moveTo(p[at], p[at + 1])
            'L' -> path.lineTo(p[at], p[at + 1])
            'C' -> path.cubicTo(p[at], p[at + 1], p[at + 2], p[at + 3], p[at + 4], p[at + 5])
            else -> path.close()
        }
        at += OutlinePath.count(command) * 2
    }
    return path
}
