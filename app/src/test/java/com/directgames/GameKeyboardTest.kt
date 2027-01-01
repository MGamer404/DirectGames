package com.directgames

import android.content.ComponentName
import android.view.KeyEvent
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.KeyEvent as ComposeKey
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyPress
import androidx.test.core.app.ApplicationProvider
import com.directgames.play.GameTyping
import com.directgames.play.Inputs
import com.directgames.play.Screen
import com.directgames.ui.XmbKeyboardPanel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The XMB keyboard over a game, worked with a controller. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w800dp-h450dp-land-xhdpi", application = android.app.Application::class)
class GameKeyboardTest {
    private val rule = createAndroidComposeRule<ComponentActivity>()
    private val known = object : ExternalResource() {
        override fun before() {
            val app = ApplicationProvider.getApplicationContext<android.app.Application>()
            shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
        }
    }
    @get:Rule val rules: RuleChain = RuleChain.outerRule(known).around(rule)

    /** What the game gets: keys that go down, by scan code, and characters. */
    private val got = mutableListOf<String>()

    @After fun leave() { Inputs.taker = null }

    private fun send(code: Int, down: Boolean = true, repeat: Int = 0) {
        rule.onNodeWithText("g").performKeyPress(ComposeKey(KeyEvent(0, 0, if (down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, code, repeat)))
        rule.waitForIdle()
    }

    private fun press(code: Int) { send(code); send(code, false) }

    @Test fun `it types into the game and Select + X puts it away`() {
        Inputs.taker = object : Inputs.Taker {
            override fun pointer(flags: Int, x: Float, y: Float, wheel: Int) {}
            override fun key(scan: Int, flags: Int) { if (flags and Screen.KEY_UP == 0) got += "$scan" }
            override fun text(unit: Int) { got += unit.toChar().toString() }
        }
        var closed = 0
        val typing = GameTyping { View(rule.activity) }
        rule.setContent { XmbKeyboardPanel(typing, onClose = { closed++ }, onSystemKeyboard = {}, combo = true) }
        rule.waitForIdle()

        // An X still held from calling the keyboard rubs nothing out.
        send(KeyEvent.KEYCODE_BUTTON_X, repeat = 3); send(KeyEvent.KEYCODE_BUTTON_X, false)
        assertEquals(emptyList<String>(), got)

        press(KeyEvent.KEYCODE_BUTTON_Y); press(KeyEvent.KEYCODE_BUTTON_L1); press(KeyEvent.KEYCODE_BUTTON_X); press(KeyEvent.KEYCODE_BUTTON_R2)
        assertEquals(listOf("57", "75", "14", "28"), got)

        send(KeyEvent.KEYCODE_BUTTON_SELECT); press(KeyEvent.KEYCODE_BUTTON_START)
        press(KeyEvent.KEYCODE_BUTTON_X); send(KeyEvent.KEYCODE_BUTTON_SELECT, false)
        assertEquals(1, closed)
        assertEquals(listOf("57", "75", "14", "28"), got)
    }
}
