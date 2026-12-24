package com.delphi.delphitools.tools.calculators

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.delphi.delphitools.R
import com.delphi.delphitools.canon.CanonCanvasSize
import com.delphi.delphitools.canon.CanonCodeBlock
import com.delphi.delphitools.canon.CanonHeading
import com.delphi.delphitools.canon.CanonMetrics
import com.delphi.delphitools.canon.CanonRow
import com.delphi.delphitools.canon.CanonRows
import com.delphi.delphitools.canon.CanonSection
import com.delphi.delphitools.canon.CanonSegmented
import com.delphi.delphitools.canon.CanonSplit
import com.delphi.delphitools.canon.CanonTextCell
import com.delphi.delphitools.canon.KeyFace
import com.delphi.delphitools.canon.LABEL_SHARE
import com.delphi.delphitools.canon.LocalCanonCanvas
import com.delphi.delphitools.canon.MathEditing
import com.delphi.delphitools.canon.MathEditor
import com.delphi.delphitools.canon.MathFamily
import com.delphi.delphitools.canon.MathKeyCell
import com.delphi.delphitools.canon.MathKeyGrid
import com.delphi.delphitools.canon.MathRail
import com.delphi.delphitools.canon.MathTabs
import com.delphi.delphitools.canon.NAME_SCALE
import com.delphi.delphitools.canon.TAB_HEIGHT
import com.delphi.delphitools.canon.canonMathInks
import com.delphi.delphitools.canon.colours
import com.delphi.delphitools.canon.commit
import com.delphi.delphitools.canon.keyLabel
import com.delphi.delphitools.canon.math.CanonMathExpression
import com.delphi.delphitools.canon.math.CanonMathFence
import com.delphi.delphitools.canon.math.CanonMathKey
import com.delphi.delphitools.canon.mathRailHeight
import com.delphi.delphitools.canon.mix
import com.delphi.delphitools.canon.pencil
import com.delphi.delphitools.ui.theme.DelphiMono
import com.delphi.delphitools.ui.theme.LocalDelphiColours
import kotlin.math.roundToInt

private val BAND_HEIGHT = 160.dp
private val COLLAPSED_HEIGHT = 116.dp
private val TRANSPORT_WIDTH = 56.dp
private val PICKER_CELL_HEIGHT = 44.dp
private const val EDITOR_SIZE = 34f
private const val KEY_HEIGHT = 48f
private const val LETTERS_PAGE = 4
private const val MATRIX_ROWS = 4
private const val MATRIX_COLUMNS = 6
private val variableMono = TextStyle(fontFamily = DelphiMono, fontSize = 17.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)

private class ExpressionEditing(onChange: (String) -> Unit) : MathEditing(CanonMathExpression(""), onChange) {
    override val text get() = expression.plainText
    override fun type(key: CanonMathKey) = expression.type(key)
    override fun layout(size: Float) =
        ExpressionTypesetter(size).layout(expression.root, caret = expression.caret.row, variable = expression.variable)
}

/** dt-ios ExpressionBuilderViewController's state. */
class ExpressionBuilderModel : ViewModel() {
    internal val editing: MathEditing = ExpressionEditing { refresh() }
    internal var format by mutableStateOf(ExpressionFormat.Latex)
        private set
    var code by mutableStateOf("")
        private set
    var page by mutableIntStateOf(0)
    var alphabet by mutableIntStateOf(0)
    var variable by mutableStateOf("x")
        private set
    var variableText by mutableStateOf("x")
        private set

    internal fun type(key: CanonMathKey) = editing.apply(key)

    internal fun choose(format: ExpressionFormat) {
        this.format = format
        refresh()
    }

    fun typeVariable(text: String) {
        val name = text.scalars().filter(ExpressionSigns::isLetter).take(2).joinToString("")
        variableText = name
        variable = name.ifEmpty { "x" }
        editing.setVariable(variable)
    }

    fun endVariable() {
        variableText = variable
    }

    private fun refresh() {
        code = format.write(editing.expression)
    }
}

/** The key a hardware key event stands for. */
private fun hardwareKey(event: KeyEvent): CanonMathKey? {
    if (event.type != KeyEventType.KeyDown || event.isCtrlPressed || event.isAltPressed || event.isMetaPressed) return null
    return when (event.key) {
        Key.DirectionLeft -> CanonMathKey.Left
        Key.DirectionRight -> CanonMathKey.Right
        Key.DirectionUp -> CanonMathKey.Up
        Key.DirectionDown -> CanonMathKey.Down
        Key.Backspace -> CanonMathKey.Delete
        else -> when (val typed = event.utf16CodePoint.toChar()) {
            '-' -> CanonMathKey.Symbol("−")
            '*' -> CanonMathKey.Symbol("×")
            '/' -> CanonMathKey.Divide
            '^' -> CanonMathKey.Power
            '_' -> ExpressionStructure.Lowered.key
            '"' -> ExpressionStructure.Text.key
            '(' -> CanonMathKey.Open
            ')' -> CanonMathKey.Close
            '|' -> CanonMathKey.Fence(CanonMathFence.Abs)
            in 'a'..'z', in 'A'..'Z', in '0'..'9', '+', '=', ',', '!', '.', '<', '>', ' ' -> CanonMathKey.Symbol(typed.toString())
            else -> null
        }
    }
}

@Composable
fun ExpressionBuilder(model: ExpressionBuilderModel = viewModel()) {
    val focus = remember { FocusRequester() }
    var variableFocused by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { focus.requestFocus() }

    val band = CanonSection.canvas(CanonCanvasSize.Fixed(BAND_HEIGHT)) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(top = LocalCanonCanvas.current.top)) {
            MathEditor(model.editing, maxHeight, EDITOR_SIZE, scrollsVertically = true)
        }
    }

    val output = CanonSection.of {
        CanonRows {
            Transport(model)
            CanonSegmented(ExpressionFormat.entries.map { it.title }, model.format.ordinal) { model.choose(ExpressionFormat.entries[it]) }
            CanonCodeBlock(model.code)
        }
    }

    val keys = CanonSection.of {
        CanonRows {
            ExpressionTabs(model.page) { model.page = it }
            val variable = model.variable
            // letters precede last page
            if (model.page == LETTERS_PAGE) {
                CanonSegmented(ExpressionAlphabet.all.map { it.name }, model.alphabet, columns = 5) { model.alphabet = it }
                KeyGrid(remember(model.alphabet) { ExpressionKeys.letters(model.alphabet) }, variable, model::type)
            } else {
                ExpressionKeys.pages[if (model.page < LETTERS_PAGE) model.page else model.page - 1].forEach { module ->
                    CanonHeading(module.title)
                    KeyGrid(module, variable, model::type)
                    if (module.id == ExpressionKeys.CALCULUS) {
                        CanonRow("Variable", flush = true) {
                            CanonTextCell(
                                model.variableText,
                                model::typeVariable,
                                Modifier.onFocusChanged { variableFocused = it.isFocused },
                                width = 72.dp,
                                textStyle = variableMono,
                                keyboardOptions = KeyboardOptions(
                                    capitalization = KeyboardCapitalization.None,
                                    autoCorrectEnabled = false,
                                    imeAction = ImeAction.Done,
                                ),
                                onEndEditing = model::endVariable,
                            )
                        }
                    }
                }
            }
            if (model.page > LETTERS_PAGE) {
                MatrixPicker { rows, columns -> model.type(ExpressionStructure.Matrix(rows, columns).key) }
                CanonHeading(ExpressionKeys.cases.title)
                KeyGrid(ExpressionKeys.cases, variable, model::type)
            }
        }
    }

    LaunchedEffect(variableFocused) { if (!variableFocused) focus.requestFocus() }
    CanonSplit(
        sidebar = listOf(band),
        main = listOf(output, keys),
        modifier = Modifier
            .focusRequester(focus)
            .onKeyEvent { event ->
                val key = if (variableFocused) null else hardwareKey(event)
                if (key != null) model.type(key)
                key != null
            }
            .focusable(),
        halves = true,
        collapsesTo = COLLAPSED_HEIGHT,
    )
}

/** The caret's rail, delete and clear. */
@Composable
private fun Transport(model: ExpressionBuilderModel) {
    val c = LocalDelphiColours.current
    val clear = remember { keyLabel(CanonMathKey.Clear, "x", 18f) }
    Row(
        Modifier
            .fillMaxWidth()
            .height(mathRailHeight(false).dp)
            .background(c.border),
        horizontalArrangement = Arrangement.spacedBy(CanonMetrics.hairline),
    ) {
        Box(Modifier.weight(1f)) { MathRail(false, model::type) }
        val cell = Modifier.width(TRANSPORT_WIDTH).fillMaxHeight()
        MathKeyCell(KeyFace.Symbol(pencil(R.drawable.pencil_delete)), MathFamily.Operation, "Delete", cell, repeats = true) {
            model.type(CanonMathKey.Delete)
        }
        MathKeyCell(KeyFace.Math(clear), MathFamily.Clear, "Clear", cell) { model.type(CanonMathKey.Clear) }
    }
}

@Composable
private fun ExpressionTabs(page: Int, onSelect: (Int) -> Unit) {
    val c = LocalDelphiColours.current
    val inks = canonMathInks()
    val faces = remember {
        val setter = ExpressionTypesetter(18f)
        listOf(
            setter.text("123"),
            setter.text("f", italic = true).append(setter.parens(setter.text("x", italic = true), 0), 1f),
            setter.text("∫").append(setter.text("Σ"), 3f),
            setter.text("≤").append(setter.text("∈"), 4f),
            setter.text("αβ", italic = true),
            ExpressionKeys.label(ExpressionStructure.Matrix(2, 2).key, "x", 12f),
        )
    }
    val progress by animateFloatAsState(page.toFloat(), spring(dampingRatio = 0.85f, stiffness = 322f))
    MathTabs(
        TAB_HEIGHT.dp, faces,
        listOf(c.foreground, inks.green, inks.blue, c.foreground, inks.clay, inks.green),
        listOf("Numbers", "Functions", "Calculus", "Symbols", "Letters", "Matrices"),
        page, { progress }, onSelect,
    )
}

/** A module's keys, flush with hairline seams. */
@Composable
private fun KeyGrid(module: ExpressionKeys.Module, variable: String, onKey: (CanonMathKey) -> Unit) {
    val faces = remember(module, variable) {
        module.cells.map { cell ->
            val key = cell.key ?: return@map null
            val scale = cell.scale * if (key is CanonMathKey.Function || key == CanonMathKey.LogBase) NAME_SCALE else 1f
            if (key == CanonMathKey.Symbol(" ")) KeyFace.Word("Space")
            else KeyFace.Math(ExpressionKeys.label(key, variable, (KEY_HEIGHT * LABEL_SHARE * scale).roundToInt().toFloat()))
        }
    }
    val height = KEY_HEIGHT.dp * module.rows + CanonMetrics.hairline * (module.rows - 1)
    MathKeyGrid(module.cells, module.columns, module.rows, Modifier.fillMaxWidth().height(height)) { index ->
        val key = module.cells[index].key
        val face = faces[index]
        if (key == null || face == null) {
            BlankPlate()
        } else {
            MathKeyCell(face, module.family ?: ExpressionKeys.family(key), ExpressionKeys.spoken(key, variable), Modifier.fillMaxSize()) { onKey(key) }
        }
    }
}

/** A hatched plate where a grid has no key. */
@Composable
private fun BlankPlate() {
    val c = LocalDelphiColours.current
    Canvas(Modifier.fillMaxSize().background(c.card)) {
        var x = -size.height
        while (x < size.width) {
            val start = maxOf(x, 0f)
            val end = minOf(x + size.height, size.width)
            drawLine(c.border, Offset(start, size.height - (start - x)), Offset(end, size.height - (end - x)), CanonMetrics.hairline.toPx())
            x += 8.dp.toPx()
        }
    }
}

/** A grid of cells that picks a matrix's size: a tap, or a press dragged out to the last cell. */
@Composable
private fun MatrixPicker(onInsert: (rows: Int, columns: Int) -> Unit) {
    val c = LocalDelphiColours.current
    val view = LocalView.current
    val insert by rememberUpdatedState(onInsert)
    // rows, columns; null when up or outside
    var picked by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    val structure = MathFamily.Structure.colours()
    val lit = mix(structure.fill, structure.ink, 0.2f)
    CanonHeading(picked?.let { ExpressionKeys.matrixTitle(it.first, it.second) } ?: "Matrices")
    Column(
        Modifier
            .fillMaxWidth()
            .background(c.border)
            .pointerInput(Unit) {
                fun pick(point: Offset) {
                    val inside = point.x >= 0 && point.y >= 0 && point.x < size.width && point.y < size.height
                    val next = if (!inside) null
                    else (point.y / size.height * MATRIX_ROWS).toInt() + 1 to (point.x / size.width * MATRIX_COLUMNS).toInt() + 1
                    if (next != null && next != picked) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    picked = next
                }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    pick(down.position)
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        change.consume()
                        if (!change.pressed) {
                            picked?.let { (rows, columns) ->
                                view.commit(MathFamily.Structure)
                                insert(rows, columns)
                            }
                            break
                        }
                        pick(change.position)
                    }
                    picked = null
                }
            },
        verticalArrangement = Arrangement.spacedBy(CanonMetrics.hairline),
    ) {
        for (row in 1..MATRIX_ROWS) {
            Row(Modifier.fillMaxWidth().height(PICKER_CELL_HEIGHT), horizontalArrangement = Arrangement.spacedBy(CanonMetrics.hairline)) {
                for (column in 1..MATRIX_COLUMNS) {
                    val isLit = picked?.let { row <= it.first && column <= it.second } == true
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .background(if (isLit) lit else c.card)
                            .semantics {
                                contentDescription = ExpressionKeys.matrixTitle(row, column)
                                role = Role.Button
                                onClick {
                                    insert(row, column)
                                    true
                                }
                            },
                    )
                }
            }
        }
    }
}
