package com.directgames

import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import com.directgames.core.HomeScreen
import com.directgames.core.Settings
import com.directgames.core.Words
import com.directgames.play.whole
import com.directgames.ui.AppTheme
import com.directgames.ui.Home
import com.directgames.ui.PAGES
import com.directgames.ui.Xmb
import com.directgames.ui.XMB_BAR
import com.directgames.ui.XMB_PULL

class MainActivity : ComponentActivity() {
    /** The chosen page: games, stores, ports, saves, settings. */
    val page = mutableIntStateOf(0)
    /** Goes up every time the app comes back, so that lists are read again. */
    val visits = mutableIntStateOf(0)

    /** The open tab inside a page, moved with L2 and R2. */
    val turn = mutableIntStateOf(0)

    /** Goes up with Y: the next filter of the library. */
    val cycle = mutableIntStateOf(0)

    /** A store's grid lies over the pages, which then stay where they are. */
    var covered = false

    /** The game (and its name) whose sign on the home screen was tapped, until it is started. */
    val asked = mutableStateOf<Pair<String, String>?>(null)

    /** Opened again from the recent apps, the same wish comes along once more; it was for then. */
    private fun wish(i: Intent) { if (i.action == HomeScreen.PLAY && i.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) i.getStringExtra("game")?.let { asked.value = it to i.getStringExtra("name").orEmpty() } }

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); wish(i) }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        // A game is open: it comes back as it was, rather than being ended for another one.
        if (!isTaskRoot && intent.action == HomeScreen.PLAY) { finish(); return }
        if (state == null) wish(intent)
        // Opened once by an installer and now by its icon: Android would lay a second one over the open game.
        if (!isTaskRoot && intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_LAUNCHER)) { finish(); return }
        if (state == null) com.directgames.core.Tvs.fresh()
        enableEdgeToEdge()
        turn()
        setContent { AppTheme { Home(this) } }
    }

    /** Turns the pages the way the user wants them; the XMB look is made for sideways only. */
    fun turn() {
        requestedOrientation = when (if (Settings.xmb) "landscape" else Settings.orientation) { "landscape" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE; "portrait" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT; else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }

    /** The chosen look, with its language; only while this screen is in front, so that games keep theirs. */
    fun look() {
        Xmb.on = Settings.xmb
        Words.load(this)
        turn()
    }

    override fun onStart() {
        super.onStart()
        look()
    }

    override fun onStop() {
        super.onStop()
        Xmb.on = false
    }

    override fun onResume() {
        super.onResume()
        com.directgames.core.Settings.reload()
        look()
        visits.intValue++
    }

    override fun onWindowFocusChanged(focus: Boolean) {
        super.onWindowFocusChanged(focus)
        if (focus) window.whole()
    }

    /** L1 and R1. The XMB's pages below Home count as Home. */
    private fun turnPage(step: Int) {
        page.intValue = if (!Xmb.on) Math.floorMod(page.intValue + step, PAGES)
        else XMB_BAR[Math.floorMod(XMB_BAR.indexOf(page.intValue.takeUnless { it in XMB_PULL } ?: 0) + step, XMB_BAR.size)]
    }

    /** L2 and R2: the tab inside a page; on the XMB's pages below Home, the next of those. */
    private fun turnTab(step: Int) {
        if (Xmb.on && page.intValue in XMB_PULL) page.intValue = XMB_PULL[Math.floorMod(XMB_PULL.indexOf(page.intValue) + step, XMB_PULL.size)]
        else turn.intValue += step
    }

    override fun onKeyDown(code: Int, e: KeyEvent): Boolean {
        // Up that nothing on a page below Home has taken: there is nothing above, so Home comes back. Not while the key is held.
        if (code == KeyEvent.KEYCODE_DPAD_UP && Xmb.on && page.intValue in XMB_PULL && !covered) {
            if (e.repeatCount == 0) page.intValue = 0
            return true
        }
        when (code) {
            KeyEvent.KEYCODE_BUTTON_L1 -> turnPage(-1)
            KeyEvent.KEYCODE_BUTTON_R1 -> turnPage(1)
            KeyEvent.KEYCODE_BUTTON_Y -> cycle.intValue++
            KeyEvent.KEYCODE_BUTTON_L2 -> turnTab(-1)
            KeyEvent.KEYCODE_BUTTON_R2 -> turnTab(1)
            else -> return super.onKeyDown(code, e)
        }
        return true
    }
}
