package com.directgames.play

import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.ImeOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import com.directgames.ui.XmbKeyboardInput

/**
 * The XMB keyboard over a game: every key goes to the game as Android's keyboard's would. The game tells nothing of
 * its text boxes, so the top line shows what was typed here.
 */
internal class GameTyping(private val view: () -> View) : XmbKeyboardInput {
    override var value by mutableStateOf(TextFieldValue())
        private set
    // The action key is Enter, and the keyboard stays.
    override val imeOptions = ImeOptions(singleLine = false, keyboardType = KeyboardType.Text, imeAction = ImeAction.Default)

    private fun keys() = view().let { Typing(it, EditorInfo()) }

    override fun commit(text: String) { keys().commitText(text, 1); echo(text) }

    override fun backspace() {
        keys().deleteSurroundingText(1, 0)
        val at = value.selection.end
        if (at > 0) value = TextFieldValue(value.text.removeRange(at - 1, at), TextRange(at - 1))
    }

    override fun moveCursor(delta: Int) {
        val code = if (delta < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
        keys().sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        view().postDelayed({ Keys.send(KeyEvent(KeyEvent.ACTION_UP, code)) }, 30)
        value = value.copy(selection = TextRange((value.selection.end + delta).coerceIn(0, value.text.length)))
    }

    override fun performAction() { keys().performEditorAction(EditorInfo.IME_ACTION_DONE) }

    // As characters: keys pressed all at once would fall into one of the game's frames.
    override fun paste(text: String) {
        val line = text.replace("\r", "").replace('\n', ' ')
        for (c in line) Inputs.text(c.code)
        echo(line)
    }

    private fun echo(text: String) {
        val at = value.selection.end
        val all = value.text.substring(0, at) + text + value.text.substring(at)
        val cut = (all.length - 400).coerceAtLeast(0)
        value = TextFieldValue(all.substring(cut), TextRange((at + text.length - cut).coerceAtLeast(0)))
    }
}
