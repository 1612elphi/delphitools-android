package com.delphi.delphitools.tools.turbonerd

import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.delphi.delphitools.R
import com.delphi.delphitools.canon.CanonButton
import com.delphi.delphitools.canon.CanonGrid
import com.delphi.delphitools.canon.CanonMetrics
import com.delphi.delphitools.canon.MathOverlay
import com.delphi.delphitools.canon.canonPress
import com.delphi.delphitools.canon.pencil
import com.delphi.delphitools.canon.rememberCanonPress
import com.delphi.delphitools.tools.TYPING_DELAY_MS
import com.delphi.delphitools.ui.theme.CanonText
import com.delphi.delphitools.ui.theme.DelphiMono
import com.delphi.delphitools.ui.theme.LocalDelphiColours
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.BreakIterator

/** The keypad's edits, on the field's text and selection. */
internal object ShavianTyping {
    // ruby's theotech ude layout
    val rows = listOf(
        "𐑑𐑓𐑫𐑳𐑤𐑮𐑴𐑵𐑝𐑛",
        "𐑬𐑣𐑔𐑖𐑱𐑲𐑠𐑞𐑙𐑶",
        "𐑒𐑧𐑩𐑗𐑦𐑰𐑡𐑪𐑨𐑜",
        "·𐑐𐑕𐑢𐑥𐑯𐑘𐑟𐑚,",
        "𐑸𐑺𐑼𐑭𐑾𐑿𐑷𐑽𐑻𐑹",
        ".;:'\"!?()&",
    ).map(BrailleEngine::codePoints)

    fun insert(value: TextFieldValue, text: String): TextFieldValue {
        val at = value.selection
        return TextFieldValue(value.text.replaceRange(at.min, at.max, text), TextRange(at.min + text.length))
    }

    fun deleteBackward(value: TextFieldValue): TextFieldValue {
        val at = value.selection
        if (!at.collapsed) return insert(value, "")
        if (at.start == 0) return value
        val characters = BreakIterator.getCharacterInstance().apply { setText(value.text) }
        return insert(value.copy(selection = TextRange(characters.preceding(at.start), at.start)), "")
    }
}

/** Which keyboard the Shavian field has up, and where the field is. */
@Stable
class ShavianKeypadState {
    var focused by mutableStateOf(false)
        internal set

    /** The system keyboard stands in until the field loses focus. */
    var system by mutableStateOf(false)
        internal set
    internal var field by mutableStateOf(Rect.Zero)
    val isUp get() = focused && !system
}

private val areaText = TextStyle(fontFamily = DelphiMono, fontSize = 16.sp, lineHeight = 22.sp)

@OptIn(ExperimentalComposeUiApi::class)
private val noKeyboard = PlatformTextInputInterceptor { _, _ -> awaitCancellation() }

@OptIn(ExperimentalComposeUiApi::class)
private val systemKeyboard = PlatformTextInputInterceptor { request, next -> next.startInputMethod(request) }

/** CanonTextInput for Shavian: the field takes its keys from the [ShavianKeypad]. [onChange] gets typing once it pauses, Paste and Clear at once. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun ShavianInput(value: TextFieldValue, keypad: ShavianKeypadState, onValueChange: (TextFieldValue) -> Unit, onChange: (String) -> Unit) {
    val c = LocalDelphiColours.current
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    val settled by rememberUpdatedState(onChange)
    LaunchedEffect(value.text) {
        delay(TYPING_DELAY_MS)
        settled(value.text)
    }
    LaunchedEffect(keypad.system) {
        if (!keypad.system) return@LaunchedEffect
        // the new input session starts first
        withFrameNanos {}
        keyboard?.show()
    }
    fun set(text: String) {
        onValueChange(TextFieldValue(text, TextRange(text.length)))
        onChange(text)
    }
    Column(Modifier.fillMaxWidth().background(c.border), verticalArrangement = Arrangement.spacedBy(CanonMetrics.hairline)) {
        InterceptPlatformTextInput(if (keypad.system) systemKeyboard else noKeyboard) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                textStyle = areaText.copy(color = c.foreground),
                cursorBrush = SolidColor(c.primary),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(128.dp)
                    .background(c.muted)
                    .onGloballyPositioned { keypad.field = it.boundsInWindow() }
                    .onFocusChanged {
                        keypad.focused = it.isFocused
                        if (!it.isFocused) keypad.system = false
                    }
                    .semantics { contentDescription = "Shavian" },
                decorationBox = { field ->
                    Box(Modifier.padding(12.dp)) {
                        if (value.text.isEmpty()) Text("Type or paste", style = areaText, color = c.mutedForeground)
                        field()
                    }
                },
            )
        }
        CanonGrid {
            CanonButton("Paste", Modifier.weight(1f).fillMaxHeight(), icon = pencil(R.drawable.pencil_clipboard)) {
                scope.launch {
                    val clip = clipboard.getClipEntry()?.clipData ?: return@launch
                    if (clip.itemCount > 0) set(clip.getItemAt(0).coerceToText(context).toString())
                }
            }
            CanonButton("Clear", Modifier.weight(1f).fillMaxHeight(), enabled = value.text.isNotEmpty(), icon = pencil(R.drawable.pencil_trash_2)) {
                set("")
            }
        }
    }
}

private val maxKeysWidth = 560.dp
private val wideScreen = 600.dp
private val shortScreen = 480.dp

private fun keyHeight(short: Boolean) = if (short) 32.dp else 40.dp

private fun controlHeight(short: Boolean) = if (short) 36.dp else CanonMetrics.controlHeight

/** Height of the keypad without the bottom inset: six rows of keys, the control row, a seam above each. */
@Composable
internal fun shavianKeypadHeight(): Dp {
    val short = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } < shortScreen
    return keyHeight(short) * ShavianTyping.rows.size + controlHeight(short) + CanonMetrics.hairline * (ShavianTyping.rows.size + 1)
}

/**
 * dt-ios ShavianKeypad: the keyboard for Shavian text over the foot of the window, the web's letter layout with its held
 * punctuation as a row of its own, then the system keyboard, space, return and delete. On a wide window it docks under
 * the field. The back gesture puts it away.
 */
@Composable
internal fun ShavianKeypad(state: ShavianKeypadState, value: TextFieldValue, onValueChange: (TextFieldValue) -> Unit) {
    val focus = LocalFocusManager.current
    val density = LocalDensity.current
    val window = LocalWindowInfo.current.containerSize
    val windowWidth = with(density) { window.width.toDp() }
    val short = with(density) { window.height.toDp() } < shortScreen
    val current by rememberUpdatedState(value)
    val change by rememberUpdatedState(onValueChange)
    val type = remember { { text: String -> change(ShavianTyping.insert(current, text)) } }
    BackHandler { focus.clearFocus() }
    val field = state.field
    val wide = windowWidth >= wideScreen && field.width > 0f
    val width = if (wide) minOf(maxKeysWidth, with(density) { field.width.toDp() } + CanonMetrics.panelPadding * 2) else windowWidth
    val left = if (wide) (with(density) { field.center.x.toDp() } - width / 2).coerceIn(0.dp, windowWidth - width) else 0.dp
    MathOverlay {
        val c = LocalDelphiColours.current
        val line = CanonMetrics.hairline
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .offset(x = left)
                .width(width)
                .background(c.background)
                .padding(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())
                .background(c.border)
                .padding(top = line)
                .semantics { contentDescription = "Shavian keys" },
            verticalArrangement = Arrangement.spacedBy(line),
        ) {
            ShavianTyping.rows.forEach { row ->
                Row(Modifier.fillMaxWidth().height(keyHeight(short)), horizontalArrangement = Arrangement.spacedBy(line)) {
                    row.forEach { key ->
                        Key(ShavianPhonemeMap.letter(key)?.name ?: key, Modifier.weight(1f), onTap = { type(key) }) {
                            Text(key, style = TextStyle(fontSize = if (short) 20.sp else 24.sp), color = c.foreground)
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().height(controlHeight(short)), horizontalArrangement = Arrangement.spacedBy(line)) {
                val cell = Modifier.weight(1f)
                Key("Keyboard", cell, onTap = { state.system = true }) {
                    Icon(pencil(R.drawable.pencil_keyboard), contentDescription = null, tint = c.foreground)
                }
                Key("Space", cell, onTap = { type(" ") }) { Text("Space", style = CanonText.bodyMedium, color = c.foreground) }
                Key("Return", cell, onTap = { type("\n") }) { Text("Return", style = CanonText.bodyMedium, color = c.foreground) }
                Key("Delete", cell, repeats = true, onTap = { change(ShavianTyping.deleteBackward(current)) }) {
                    Icon(pencil(R.drawable.pencil_delete), contentDescription = null, tint = c.foreground)
                }
            }
        }
    }
}

@Composable
private fun Key(spoken: String, modifier: Modifier, repeats: Boolean = false, onTap: () -> Unit, face: @Composable () -> Unit) {
    val c = LocalDelphiColours.current
    val view = LocalView.current
    val press = rememberCanonPress()
    Box(
        modifier
            .fillMaxHeight()
            .canonPress(press, enabled = true, role = Role.Button, repeats = repeats) {
                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                onTap()
            }
            .background(if (press.pressed) c.muted else c.card)
            .semantics { contentDescription = spoken },
        contentAlignment = Alignment.Center,
    ) { Box(Modifier.clearAndSetSemantics {}) { face() } }
}
