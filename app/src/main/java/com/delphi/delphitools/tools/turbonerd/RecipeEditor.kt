package com.delphi.delphitools.tools.turbonerd

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.delphi.delphitools.canon.CanonMathInks
import com.delphi.delphitools.canon.CanonMetrics
import com.delphi.delphitools.canon.canonMathInks
import com.delphi.delphitools.ui.theme.DelphiColours
import com.delphi.delphitools.ui.theme.DelphiMono
import com.delphi.delphitools.ui.theme.LocalDelphiColours

private val GUTTER_WIDTH = 40.dp
private val EDITOR_TOP = 8.dp
private val source = TextStyle(fontFamily = DelphiMono, fontSize = 15.sp, lineHeight = 20.sp)
private val lineNumber = TextStyle(fontFamily = DelphiMono, fontSize = 11.sp)

private class SyntaxColours(private val c: DelphiColours, private val inks: CanonMathInks) : VisualTransformation {
    private fun colour(kind: RecipeRun.Kind): Color? = when (kind) {
        RecipeRun.Kind.Step -> c.primary
        RecipeRun.Kind.Quantity -> inks.blue
        RecipeRun.Kind.Name -> inks.clay
        RecipeRun.Kind.Note -> inks.green
        RecipeRun.Kind.Meta, RecipeRun.Kind.Mark, RecipeRun.Kind.Detail, RecipeRun.Kind.Discard -> c.mutedForeground
        RecipeRun.Kind.Ingredient, RecipeRun.Kind.Value -> null
    }

    override fun filter(text: AnnotatedString) = TransformedText(
        buildAnnotatedString {
            append(text.text)
            var offset = 0
            for (runs in RecipeEngine.syntaxLines(text.text)) {
                for (run in runs) {
                    val end = offset + run.text.length
                    run.kind?.let(::colour)?.let { addStyle(SpanStyle(it), offset, end) }
                    offset = end
                }
                offset++
            }
        },
        OffsetMapping.Identity,
    )
}

/** dt-ios RecipeEditor: ClaraScript coloured by role, line numbers in a gutter, those of [flagged] lines in red. Grows with its text. */
@Composable
internal fun RecipeEditor(text: String, onChange: (String) -> Unit, placeholder: String, flagged: Set<Int>) {
    val c = LocalDelphiColours.current
    val inks = canonMathInks()
    val colours = remember(c, inks) { SyntaxColours(c, inks) }
    val measurer = rememberTextMeasurer(cacheSize = 256)
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    BasicTextField(
        text,
        onChange,
        Modifier
            .fillMaxWidth()
            .heightIn(min = 240.dp)
            .background(c.card)
            .drawBehind {
                drawRect(c.border, Offset((GUTTER_WIDTH - 5.dp).toPx(), 0f), Size(CanonMetrics.hairline.toPx(), size.height))
                val shown = layout ?: return@drawBehind
                val string = shown.layoutInput.text.text
                var start = 0
                var number = 1
                while (true) {
                    val lit = number in flagged
                    val label = measurer.measure(number.toString(), if (lit) lineNumber.copy(fontWeight = FontWeight.Bold) else lineNumber)
                    val baseline = EDITOR_TOP.toPx() + shown.getLineBaseline(shown.getLineForOffset(start))
                    drawText(
                        label,
                        if (lit) c.destructive else c.mutedForeground,
                        Offset((GUTTER_WIDTH - 12.dp).toPx() - label.size.width, baseline - label.firstBaseline),
                    )
                    val end = string.indexOf('\n', start)
                    if (end < 0) break
                    start = end + 1
                    number++
                }
            }
            .semantics { contentDescription = "Recipe" },
        textStyle = source.copy(color = c.foreground),
        cursorBrush = SolidColor(c.primary),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
        visualTransformation = colours,
        onTextLayout = { layout = it },
        decorationBox = { field ->
            Box(Modifier.padding(start = GUTTER_WIDTH + 10.dp, top = EDITOR_TOP, end = CanonMetrics.panelPadding, bottom = CanonMetrics.panelPadding)) {
                if (text.isEmpty()) Text(placeholder, style = source, color = c.mutedForeground)
                field()
            }
        },
    )
}
