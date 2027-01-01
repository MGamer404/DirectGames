package com.directgames.play

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.directgames.beam.Guest
import com.directgames.beam.Seat
import com.directgames.beam.ToTv
import com.directgames.beam.Wire
import com.directgames.core.Settings
import com.directgames.core.Words
import com.directgames.ui.AppTheme
import com.directgames.ui.Name
import com.directgames.ui.Option
import com.directgames.ui.Pick
import com.directgames.ui.Sheet
import com.directgames.ui.PadPage
import com.directgames.ui.PortChip
import kotlin.math.roundToInt

/** Plays along at a television with this device's buttons or its touch screen, and sees the game here where the television shows another device's. */
class GuestActivity : ComponentActivity(), Guest.Told {
    companion object {
        fun open(c: Context, t: ToTv.Found, name: String, watch: Boolean) = c.startActivity(Intent(c, GuestActivity::class.java).putExtra("host", t.host).putExtra("name", name).putExtra("watch", watch))
    }

    private var guest: Guest? = null
    private var pads: Pads? = null
    private lateinit var view: SurfaceView
    private var player by mutableIntStateOf(0)
    private var game by mutableStateOf("")
    private var picture by mutableStateOf(false)
    private var shown by mutableStateOf(false)
    private var watch by mutableStateOf(false)
    private var said by mutableStateOf<String?>("Connecting…")
    private var touch by mutableStateOf(false)
    private var seats by mutableStateOf<List<Seat>>(emptyList())
    private var choosing by mutableStateOf(false)
    private var size = 16 to 9

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.setDecorFitsSystemWindows(false); window.whole()
        watch = intent.getBooleanExtra("watch", false)
        view = SurfaceView(this).apply {
            holder.addCallback(object : SurfaceHolder.Callback {
                override fun surfaceCreated(h: SurfaceHolder) {}
                override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, hi: Int) { guest?.surface(h.surface) }
                override fun surfaceDestroyed(h: SurfaceHolder) { guest?.surface(null) }
            })
        }
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            addView(view, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT, Gravity.CENTER))
            addView(ComposeView(context).apply { setContent { AppTheme { Over() } } }, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> post { fit() } }
        })
    }

    private fun wants() = Wire.PLAY or if (watch) Wire.WATCH else 0

    override fun onStart() {
        super.onStart()
        val g = Guest(this, intent.getStringExtra("host")!!, Settings.device, Build.MODEL, wants(), this)
        guest = g
        pads = Pads(this, g).apply { connect() }
        touch = InputDevice.getDeviceIds().none { Pads.isPad(InputDevice.getDevice(it)) }
        if (view.holder.surface?.isValid == true) g.surface(view.holder.surface)
    }
    override fun onStop() { super.onStop(); pads?.close(); pads = null; guest?.close(); guest = null; shown = false }

    @androidx.compose.runtime.Composable
    private fun Over() = Box(Modifier.fillMaxSize().then(if (shown) Modifier else Modifier.background(com.directgames.ui.Night))) {
        if (choosing) Players()
        if (touch) PadPage({ s -> pads?.screen(s) }) { finish() }
        Column(Modifier.align(Alignment.TopCenter).safeDrawingPadding().padding(top = if (touch) 46.dp else 10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!shown || touch) Name(listOfNotNull(if (player > 0) Words.of("Player {#}", "$player") else null, intent.getStringExtra("name"), game.ifEmpty { null }).joinToString("  ·  "), color = Color.White.copy(alpha = 0.8f), maxLines = 1, style = MaterialTheme.typography.bodyMedium)
            }
            if (!shown || touch) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (picture) PortChip("Watch", null, watch) { watch = !watch; guest?.let { it.wants = wants() }; if (!watch) again() }
                if (seats.isNotEmpty()) PortChip("Players", null, false) { pads?.release(); choosing = true }
                PortChip("Touch controller", null, touch) { touch = !touch; if (!touch) pads?.screen(null) }
                PortChip("Leave", null, false) { finish() }
            }
            said?.let { Text(it, Modifier.background(Color(0xCC101A2C), RoundedCornerShape(50)).padding(horizontal = 18.dp, vertical = 8.dp), color = Color(0xFFF7B955), textAlign = TextAlign.Center) }
        }
    }
    /** Who is which player at the television, this device among them. */
    @androidx.compose.runtime.Composable
    private fun Players() = Sheet("Players", { choosing = false }) {
        for (s in seats) Pick(s.name, (0..3).map { Option(Words.of("Player {#}", "${it + 1}"), it) } + Option(Words.of("Off"), -1), s.player, note = s.where.takeIf { it.isNotEmpty() && it != s.name }) { n -> seats = seats.map { if (it.key == s.key) it.copy(player = n) else it }; guest?.assign(s.key, n) }
    }
    /** Without the picture: joined anew, so that nothing of it comes any more. */
    private fun again() { onStopGuest(); onStartGuest() }
    private fun onStopGuest() { pads?.close(); guest?.close(); shown = false }
    private fun onStartGuest() { val g = Guest(this, intent.getStringExtra("host")!!, Settings.device, Build.MODEL, wants(), this); guest = g; pads = Pads(this, g).apply { connect() } }

    private fun fit() {
        val box = view.parent as? android.view.View ?: return
        val w = box.width; val h = box.height; if (w <= 0 || h <= 0) return
        val a = size.first.toFloat() / size.second
        val (x, y) = if (w > h * a) (h * a).roundToInt() to h else w to (w / a).roundToInt()
        val p = view.layoutParams as FrameLayout.LayoutParams
        val at = if (h > w) Gravity.TOP or Gravity.CENTER_HORIZONTAL else Gravity.CENTER
        if (p.width != x || p.height != y || p.gravity != at) view.layoutParams = p.apply { width = x; height = y; gravity = at; topMargin = if (h > w) h / 12 else 0 }
    }

    // ---- from the television, on any thread
    override fun joined(player: Int, picture: Boolean, game: String) = runOnUiThread { this.player = player; this.picture = picture; this.game = game; said = null }
    override fun size(width: Int, height: Int) = runOnUiThread { size = width to height; fit() }
    override fun shows(on: Boolean) = runOnUiThread { shown = on && watch }
    override fun rumble(strong: Int, weak: Int, ms: Int) { pads?.vibrate(0, strong, weak, ms) }
    override fun players(all: List<Seat>) = runOnUiThread { seats = all }
    override fun asks() = runOnUiThread { said = "Allow it on the TV" }
    override fun over() = runOnUiThread { said = "The connection to the TV broke off" }

    // ---- the controller

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (!choosing && Pads.isPad(e.device) && e.keyCode != KeyEvent.KEYCODE_BUTTON_MODE && pads?.key(e) == true) return true
        return super.dispatchKeyEvent(e)
    }
    override fun dispatchGenericMotionEvent(e: MotionEvent): Boolean = if (e.source and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK && e.action == MotionEvent.ACTION_MOVE) pads?.motion(e) ?: true else super.dispatchGenericMotionEvent(e)
    override fun onWindowFocusChanged(focus: Boolean) { super.onWindowFocusChanged(focus); if (focus) window.whole() else pads?.release() }
}
