package com.directgames.ui

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Window
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.directgames.R
import com.directgames.play.whole
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.max

// Bannerlator's XMB keyboard (its keys, their order and what the controller does; GPL-3.0), drawn to the measure of its screenshot.

private enum class Role { CHAR, TAB, BACKSPACE, CAPS, ACTION, SHIFT, SPACE, LEFT, RIGHT, PASTE, SYSTEM, CLOSE, BLANK }

private class Cap(val role: Role, val wide: Float = 1f, val base: String = "", val shifted: String = base, val letter: Boolean = false, val first: Boolean = false)

private fun sym(base: String, shifted: String, wide: Float = 1f) = Cap(Role.CHAR, wide, base, shifted)
private fun letters(chars: String) = chars.map { Cap(Role.CHAR, 1f, "$it", "$it".uppercase(), letter = true, first = it == 'g') }

private val QWERTY = listOf(
    listOf(sym("`", "~"), sym("1", "!"), sym("2", "@"), sym("3", "#"), sym("4", "$"), sym("5", "%"), sym("6", "^"), sym("7", "&"), sym("8", "*"), sym("9", "("), sym("0", ")"), sym("-", "_"), sym("=", "+"), Cap(Role.BACKSPACE, 2f)),
    listOf(Cap(Role.TAB, 1.5f)) + letters("qwertyuiop") + listOf(sym("[", "{"), sym("]", "}"), sym("\\", "|", 1.5f)),
    listOf(Cap(Role.CAPS, 1.75f)) + letters("asdfghjkl") + listOf(sym(";", ":"), sym("'", "\""), Cap(Role.ACTION, 2.25f)),
    listOf(Cap(Role.SHIFT, 2.5f)) + letters("zxcvbnm") + listOf(sym(",", "<"), sym(".", ">"), sym("/", "?"), Cap(Role.SHIFT, 2.5f)),
    listOf(Cap(Role.SYSTEM, 1.6f), Cap(Role.CLOSE, 1.4f), Cap(Role.LEFT, 1.3f), Cap(Role.SPACE, 7f), Cap(Role.RIGHT, 1.3f), Cap(Role.PASTE, 2.4f)),
)

private fun numbers(extra: String?) = listOf(
    listOf(sym("1", "1"), sym("2", "2"), sym("3", "3"), Cap(Role.BACKSPACE)),
    listOf(sym("4", "4"), Cap(Role.CHAR, 1f, "5", first = true), sym("6", "6"), Cap(Role.LEFT)),
    listOf(sym("7", "7"), sym("8", "8"), sym("9", "9"), Cap(Role.RIGHT)),
    listOf(if (extra != null) sym(extra, extra) else Cap(Role.BLANK), sym("0", "0"), Cap(Role.SYSTEM), Cap(Role.ACTION)),
)

private val BODY = Color(0xFF343A47)
private val FIELD = Color(0xFF252525)
private val KEY = Color(0xFF272727)
private val SPECIAL = Color(0xFF303030)
private val EDGE = Color(0xFF3A3A3A)
// Named, not the look in front: over a running game that is DirectGames'.
private val ACCENT = CHARCOAL.accent

/** Shift held or pressed once, Caps, and whether R2 is down. */
private class Keys {
    var held by mutableStateOf(false)
    var axis by mutableStateOf(false)
    var once by mutableStateOf(false)
    var caps by mutableStateOf(false)
    var trigger = false
    var select = false
    var x = false
    val shift get() = held || axis || once
}

/** The keyboard in a window of its own along the bottom; a tap beside it closes it, a swipe does not. [combo]: Select + X closes it, too. */
@Composable
internal fun XmbKeyboardPanel(input: XmbKeyboardInput, onClose: () -> Unit, onSystemKeyboard: () -> Unit, combo: Boolean = false) {
    val keys = remember { Keys() }
    var motion by remember { mutableStateOf<((MotionEvent) -> Unit)?>(null) }
    val heard by rememberUpdatedState(motion)
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) { SameSize {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        // Triggers of most controllers only move, they are no buttons.
        DisposableEffect(window) {
            val w = window
            val was = w?.callback
            if (w == null || was == null) return@DisposableEffect onDispose {}
            w.whole()
            w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            w.callback = object : Window.Callback by was {
                override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean { heard?.invoke(event); return was.dispatchGenericMotionEvent(event) }
            }
            onDispose { w.callback = was }
        }
        CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides LayoutDirection.Ltr) {
            Board(input, keys, onClose, onSystemKeyboard, combo) { motion = it }
        }
    } }
}

/** A finger that goes down and comes up again about where it was. One that travels, as to pull the notifications down, is none. */
private suspend fun PointerInputScope.tapInPlace(tap: () -> Unit) = awaitEachGesture {
    val down = awaitFirstDown()
    while (true) {
        val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
        if (c.isConsumed || (c.position - down.position).getDistance() > viewConfiguration.touchSlop) break
        if (!c.pressed) { tap(); break }
    }
}

@Composable
private fun Board(input: XmbKeyboardInput, keys: Keys, onClose: () -> Unit, onSystemKeyboard: () -> Unit, combo: Boolean, listen: (((MotionEvent) -> Unit)?) -> Unit) {
    val m = measure()
    val type = input.imeOptions.keyboardType
    val numeric = type == KeyboardType.Number || type == KeyboardType.Phone || type == KeyboardType.Decimal || type == KeyboardType.NumberPassword
    val action = input.imeOptions.imeAction
    val newline = !input.imeOptions.singleLine && (action == ImeAction.Default || action == ImeAction.None)
    val clipboard = LocalClipboardManager.current
    val close by rememberUpdatedState(onClose)

    fun press(cap: Cap) {
        when (cap.role) {
            Role.CHAR -> { input.commit(if (if (cap.letter) keys.shift != keys.caps else keys.shift) cap.shifted else cap.base); keys.once = false }
            Role.SPACE -> { input.commit(" "); keys.once = false }
            Role.TAB -> if (!input.imeOptions.singleLine) input.commit("\t")
            Role.BACKSPACE -> input.backspace()
            Role.CAPS -> keys.caps = !keys.caps
            Role.SHIFT -> keys.once = !keys.once
            Role.LEFT -> input.moveCursor(-1)
            Role.RIGHT -> input.moveCursor(1)
            Role.ACTION -> if (newline) input.commit("\n") else { input.performAction(); if (action != ImeAction.Next && action != ImeAction.Previous) close() }
            Role.PASTE -> clipboard.getText()?.text?.let { input.paste(it) }
            Role.SYSTEM -> onSystemKeyboard()
            Role.CLOSE -> close()
            Role.BLANK -> {}
        }
    }
    val pressNow by rememberUpdatedState(::press)
    fun button(e: KeyEvent): Boolean {
        val down = e.action == KeyEvent.ACTION_DOWN
        val first = down && e.repeatCount == 0
        return when (e.keyCode) {
            KeyEvent.KEYCODE_BUTTON_L2 -> { keys.held = down; true }
            KeyEvent.KEYCODE_BUTTON_THUMBL -> { if (first) keys.caps = !keys.caps; true }
            KeyEvent.KEYCODE_BUTTON_THUMBR -> true
            KeyEvent.KEYCODE_BUTTON_SELECT -> { keys.select = down; combo }
            // Held, it goes on deleting. An X still held from opening the keyboard has no first press here and does nothing.
            KeyEvent.KEYCODE_BUTTON_X -> {
                if (first) keys.x = !(combo && keys.select)
                if (first && !keys.x) close() else if (down && keys.x) press(Cap(Role.BACKSPACE))
                if (!down) keys.x = false
                true
            }
            KeyEvent.KEYCODE_BUTTON_Y -> { if (first) press(Cap(Role.SPACE)); true }
            KeyEvent.KEYCODE_BUTTON_L1 -> { if (down) press(Cap(Role.LEFT)); true }
            KeyEvent.KEYCODE_BUTTON_R1 -> { if (down) press(Cap(Role.RIGHT)); true }
            KeyEvent.KEYCODE_BUTTON_R2, KeyEvent.KEYCODE_BUTTON_START -> { if (first && !(combo && keys.select)) press(Cap(Role.ACTION)); true }
            KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_ESCAPE -> { if (e.action == KeyEvent.ACTION_UP) close(); true }
            else -> false
        }
    }
    DisposableEffect(Unit) {
        listen { e ->
            if (e.action == MotionEvent.ACTION_MOVE && e.source and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK) {
                keys.axis = max(e.getAxisValue(MotionEvent.AXIS_LTRIGGER), e.getAxisValue(MotionEvent.AXIS_BRAKE)) > if (keys.axis) 0.3f else 0.6f
                val right = max(e.getAxisValue(MotionEvent.AXIS_RTRIGGER), e.getAxisValue(MotionEvent.AXIS_GAS)) > if (keys.trigger) 0.3f else 0.6f
                if (right && !keys.trigger) pressNow(Cap(Role.ACTION))
                keys.trigger = right
            }
        }
        onDispose { listen(null) }
    }
    val start = remember { FocusRequester() }
    LaunchedEffect(Unit) { withFrameNanos { }; runCatching { start.requestFocus() } }

    Box(Modifier.fillMaxSize().onPreviewKeyEvent { button(it.nativeKeyEvent) }.pointerInput(Unit) { tapInPlace { close() } }, contentAlignment = Alignment.BottomCenter) {
        Column(Modifier.width(m.dp(1566)).height(m.dp(407)).background(BODY).pointerInput(Unit) { detectTapGestures { } }.padding(m.dp(10)), Arrangement.spacedBy(m.dp(11)), Alignment.CenterHorizontally) {
            // What has been typed, with the cursor.
            val value = input.value
            val at = value.selection.end.coerceIn(0, value.text.length)
            Box(Modifier.fillMaxWidth().height(m.dp(54)).background(FIELD).padding(horizontal = m.dp(22)), contentAlignment = Alignment.CenterStart) {
                val hidden = type == KeyboardType.Password || type == KeyboardType.NumberPassword
                val shown = if (hidden) "•".repeat(value.text.length) else value.text
                val from = (at - 60).coerceAtLeast(0)
                Text(
                    buildAnnotatedString { append(shown.substring(from, at)); withStyle(SpanStyle(color = ACCENT, fontWeight = FontWeight.ExtraBold)) { append("|") }; append(shown.substring(at)) },
                    color = Color.White, maxLines = 1, overflow = TextOverflow.Clip, fontSize = m.sp(30), style = XmbType.bodyLarge,
                )
            }
            val rows = if (numeric) numbers(when (type) { KeyboardType.Decimal -> "."; KeyboardType.Phone -> "+"; else -> null }) else QWERTY
            Column(Modifier.then(if (numeric) Modifier.width(m.dp(620)) else Modifier.fillMaxWidth()).weight(1f).background(EDGE), Arrangement.spacedBy(m.dp(1.5))) {
                for (row in rows) Row(Modifier.fillMaxWidth().weight(1f), Arrangement.spacedBy(m.dp(1.5))) {
                    for (cap in row) Key(cap, keys, newline, action, start.takeIf { cap.first }) { pressNow(cap) }
                }
            }
        }
    }
}

@Composable
private fun RowScope.Key(cap: Cap, keys: Keys, newline: Boolean, action: ImeAction, focus: FocusRequester?, onPress: () -> Unit) {
    val m = measure()
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val scope = rememberCoroutineScope()
    val press by rememberUpdatedState(onPress)
    val on = cap.role == Role.CAPS && keys.caps || cap.role == Role.SHIFT && keys.shift
    val fill = when {
        cap.role == Role.ACTION -> ACCENT
        on -> ACCENT.copy(alpha = 0.35f)
        cap.role == Role.CHAR -> KEY
        else -> SPECIAL
    }
    val ink = if (cap.role == Role.ACTION) CHARCOAL.onAccent else Color.White
    Box(
        Modifier.weight(cap.wide).fillMaxHeight().then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
            .onKeyEvent { e -> if (e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.ButtonA || e.key == Key.NumPadEnter) { if (e.type == KeyEventType.KeyDown) press(); true } else false }
            .focusable(cap.role != Role.BLANK, source)
            .pointerInput(cap) {
                detectTapGestures(onPress = {
                    press()
                    // Backspace goes on while the finger stays.
                    if (cap.role == Role.BACKSPACE) { val again = scope.launch { delay(380); while (true) { press(); delay(55) } }; tryAwaitRelease(); again.cancel() }
                })
            }
            .background(fill).then(if (focused) Modifier.background(ACCENT.copy(alpha = 0.12f)).border(m.dp(5), if (cap.role == Role.ACTION) Color.White else ACCENT) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        val style: TextStyle = XmbType.bodyLarge
        @Composable fun word(text: String, size: Int = 22, bold: Boolean = true, faint: Boolean = false) =
            Text(text, color = ink.copy(alpha = if (faint) 0.4f else 1f), maxLines = 1, fontSize = m.sp(size), lineHeight = m.sp(size + 4), fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, style = style)
        @Composable fun sign(name: String, round: Boolean = false) =
            Box(Modifier.size(m.dp(if (round) 34 else 44), m.dp(34)).border(m.dp(2.5), ink.copy(alpha = 0.55f), if (round) androidx.compose.foundation.shape.CircleShape else androidx.compose.foundation.shape.RoundedCornerShape(m.dp(3))), contentAlignment = Alignment.Center) { word(name, 19) }
        @Composable fun icon(id: Int, label: String, size: Int = 36) = Icon(painterResource(id), label, Modifier.size(m.dp(size)), tint = ink)
        Row(Modifier, Arrangement.spacedBy(m.dp(12)), Alignment.CenterVertically) {
            when (cap.role) {
                Role.CHAR -> if (cap.letter) word(if (keys.shift != keys.caps) cap.shifted else cap.base, 36, bold = false) else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (cap.shifted != cap.base) Text(cap.shifted, color = ink.copy(alpha = if (keys.shift) 1f else 0.4f), fontSize = m.sp(19), lineHeight = m.sp(21), style = style)
                    word(cap.base, 30, bold = false)
                }
                Role.TAB -> word("Tab", faint = true)
                Role.BACKSPACE -> { icon(R.drawable.xmb_key_backspace, "Backspace"); sign("X", round = true) }
                Role.CAPS -> { word("Caps"); sign("L3") }
                Role.ACTION -> { word(when { newline -> "Enter"; action == ImeAction.Search -> "Search"; action == ImeAction.Go -> "Go"; action == ImeAction.Send -> "Send"; action == ImeAction.Next -> "Next"; action == ImeAction.Previous -> "Prev"; else -> "Done" }); sign("R2") }
                Role.SHIFT -> { icon(R.drawable.xmb_key_shift, "", 30); word("Shift"); sign("L2") }
                Role.SPACE -> { icon(R.drawable.xmb_key_space, "Space"); sign("Y", round = true) }
                Role.LEFT -> { icon(R.drawable.xmb_key_left, "Cursor left"); sign("L1") }
                Role.RIGHT -> { icon(R.drawable.xmb_key_right, "Cursor right"); sign("R1") }
                Role.PASTE -> { icon(R.drawable.xmb_key_paste, "", 32); word("Paste") }
                Role.SYSTEM -> icon(R.drawable.xmb_key_android, "Android keyboard", 40)
                Role.CLOSE -> icon(R.drawable.xmb_key_hide, "Hide keyboard", 40)
                Role.BLANK -> {}
            }
        }
    }
}
