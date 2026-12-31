@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.directgames.ui

import android.text.InputType
import android.view.InputDevice
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.ImeOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What the XMB keyboard types into. */
internal interface XmbKeyboardInput {
    /** The text and cursor its top line shows. */
    val value: TextFieldValue
    /** The box's kind, whether it has one line, and its action: they decide the keys and the action key's word. */
    val imeOptions: ImeOptions
    fun commit(text: String)
    fun backspace()
    fun moveCursor(delta: Int)
    fun performAction()
    fun paste(text: String)
}

/** A text box, reached the way Android's keyboard reaches it. */
private class TextBox(private val to: InputConnection, info: EditorInfo) : XmbKeyboardInput {
    override var value by mutableStateOf(TextFieldValue())
    override val imeOptions: ImeOptions

    init {
        val kind = info.inputType and InputType.TYPE_MASK_CLASS
        val variation = info.inputType and InputType.TYPE_MASK_VARIATION
        val type = when (kind) {
            InputType.TYPE_CLASS_NUMBER -> if (variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD) KeyboardType.NumberPassword
                else if (info.inputType and InputType.TYPE_NUMBER_FLAG_DECIMAL != 0) KeyboardType.Decimal else KeyboardType.Number
            InputType.TYPE_CLASS_PHONE -> KeyboardType.Phone
            else -> if (variation == InputType.TYPE_TEXT_VARIATION_PASSWORD || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD) KeyboardType.Password else KeyboardType.Text
        }
        val action = when (info.imeOptions and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_SEARCH -> ImeAction.Search; EditorInfo.IME_ACTION_GO -> ImeAction.Go; EditorInfo.IME_ACTION_SEND -> ImeAction.Send
            EditorInfo.IME_ACTION_NEXT -> ImeAction.Next; EditorInfo.IME_ACTION_PREVIOUS -> ImeAction.Previous; EditorInfo.IME_ACTION_DONE -> ImeAction.Done
            else -> ImeAction.Default
        }
        val one = info.inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE == 0
        imeOptions = ImeOptions(singleLine = one, keyboardType = type, imeAction = action)
        read()
        // A box that opens with something in it puts the cursor before it; typing goes on at the end.
        if (value.text.isNotEmpty() && value.selection == TextRange(0)) { to.setSelection(value.text.length, value.text.length); read() }
    }

    /** The box may have changed: by a key, or by the program itself. */
    fun read() {
        val before = to.getTextBeforeCursor(2000, 0)?.toString() ?: return
        val chosen = to.getSelectedText(0)?.toString().orEmpty()
        val after = to.getTextAfterCursor(2000, 0)?.toString().orEmpty()
        value = TextFieldValue(before + chosen + after, TextRange(before.length, before.length + chosen.length))
    }

    override fun commit(text: String) { to.commitText(text, 1) }
    override fun backspace() { if (value.selection.collapsed) to.deleteSurroundingText(1, 0) else to.commitText("", 1) }
    override fun moveCursor(delta: Int) { val at = (value.selection.end + delta).coerceIn(0, value.text.length); to.setSelection(at, at) }
    override fun performAction() {
        val action = when (imeOptions.imeAction) {
            ImeAction.Search -> EditorInfo.IME_ACTION_SEARCH; ImeAction.Go -> EditorInfo.IME_ACTION_GO; ImeAction.Send -> EditorInfo.IME_ACTION_SEND
            ImeAction.Next -> EditorInfo.IME_ACTION_NEXT; ImeAction.Previous -> EditorInfo.IME_ACTION_PREVIOUS; else -> EditorInfo.IME_ACTION_DONE
        }
        to.performEditorAction(action)
    }
    override fun paste(text: String) = commit(if (imeOptions.singleLine) text.replace("\r", "").replace('\n', ' ') else text)
}

/** An alphabetic keyboard is attached; the box takes its keys itself. A controller that calls itself a keyboard does not count. */
private fun hasKeyboard() = InputDevice.getDeviceIds().any { id ->
    val d = InputDevice.getDevice(id)
    d != null && !d.isVirtual && d.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC && d.sources and InputDevice.SOURCE_GAMEPAD != InputDevice.SOURCE_GAMEPAD
}

/** The XMB keyboard of the screen around, null in the other look. */
private class Keyboard(val controller: SoftwareKeyboardController, /** A box is being typed into and the keyboard was closed. */ val closed: () -> Boolean)

private val LocalXmbKeyboard = staticCompositionLocalOf<Keyboard?> { null }

/** A window of its own forgets whom a box asks for its keyboard; this tells it again. A on a box brings the keyboard back. */
@Composable
internal fun XmbKeyboardWindow(content: @Composable () -> Unit) {
    val keyboard = LocalXmbKeyboard.current
    // Laid out alike in both looks: another shape around [content] would throw away all it remembers.
    val controller = keyboard?.controller ?: LocalSoftwareKeyboardController.current
    CompositionLocalProvider(LocalSoftwareKeyboardController provides controller) {
        Box(Modifier.onPreviewKeyEvent { e ->
            val press = e.key == Key.ButtonA || e.key == Key.DirectionCenter
            if (press && e.type == KeyEventType.KeyDown && keyboard?.closed() == true) { keyboard.controller.show(); true } else false
        }, propagateMinConstraints = true) { content() }
    }
}

/**
 * While [enabled], every text box below types through the XMB keyboard instead of Android's. Closed, it comes back when
 * the box is tapped again. Its Android key hands the box to Android's keyboard until the box is left.
 *
 * [enabled] goes off and on again every time the app is left and come back to (MainActivity.onStop). [content] must stay
 * in the same place through that, or open panels and all else it remembers are gone.
 */
@Composable
internal fun XmbKeyboardHost(enabled: Boolean, content: @Composable () -> Unit) {
    // The box being typed into, and whether the keyboard is up for it.
    var box by remember { mutableStateOf<TextBox?>(null) }
    var up by remember { mutableStateOf(false) }
    var androids by remember { mutableStateOf<(() -> Unit)?>(null) }
    val system = LocalSoftwareKeyboardController.current
    // A box asks for its keyboard through this: tapped again, or done with.
    val keyboard = remember(system) {
        object : SoftwareKeyboardController {
            override fun show() { if (box != null) up = true else system?.show() }
            override fun hide() { up = false; if (box == null) system?.hide() }
        }
    }

    val hooked = remember(keyboard) { Keyboard(keyboard) { box != null && !up } }

    InterceptPlatformTextInput({ request, next ->
        if (!enabled || hasKeyboard()) next.startInputMethod(request)
        val info = EditorInfo()
        val mine = TextBox(request.createInputConnection(info), info)
        box = mine
        up = true
        try {
            kotlinx.coroutines.coroutineScope {
                androids = { box = null; launch { next.startInputMethod(request) } }
                awaitCancellation()
            }
        } finally {
            // The box was left, or its window is gone.
            androids = null
            if (box === mine) box = null
        }
    }) { CompositionLocalProvider(LocalXmbKeyboard provides hooked.takeIf { enabled }) { XmbKeyboardWindow(content) } }

    val typing = box?.takeIf { enabled && up } ?: return
    // What the box holds is read again and again: it tells nobody of its changes.
    LaunchedEffect(typing) { while (true) { typing.read(); delay(40) } }
    key(typing) { XmbKeyboardPanel(typing, onClose = { up = false }, onSystemKeyboard = { androids?.invoke() }) }
}
