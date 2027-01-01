package com.directgames.beam

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.directgames.beam.Wire.text
import com.directgames.core.Settings
import com.directgames.core.Tvs
import com.directgames.play.PadState
import com.directgames.play.PlayScreen
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.nio.ByteBuffer
import kotlin.concurrent.thread

/**
 * Televisions with DirectGames-TV in the home network, and the running game on one of them. The television becomes
 * one more display; play/SecondScreen.kt moves the game there, and the menu stays here. Each process with a game
 * has one of these of its own.
 */
object ToTv {
    /** One that answers now. [state] as in [Wire.HERE]. */
    data class Found(val id: String, val name: String, val host: String, val state: Int, val game: String)
    var found by mutableStateOf<List<Found>>(emptyList()); private set
    /** The number of the one that shows our game, or will in a moment. */
    var now by mutableStateOf<String?>(null); private set
    /** What the user should know; one of our texts. */
    var said by mutableStateOf<String?>(null); private set
    /** Frames and delay, as the television measures them. */
    var times by mutableStateOf(""); private set
    fun here(id: String) = found.firstOrNull { it.id == id }
    /** What the televisions show, small, by their numbers. */
    var looks by mutableStateOf<Map<String, Bitmap>>(emptyMap()); private set

    private val ui = Handler(Looper.getMainLooper())
    @Volatile private var search: DatagramSocket? = null
    private var users = 0
    /** Those of them who want all televisions, and not only the known ones. */
    @Volatile private var curious = 0
    private var sender: Sender? = null
    private var ears: Hearing? = null
    /** The game on the screen. */
    private var screen: PlayScreen? = null
    private var restUntil = 0L

    /** Looks for televisions, as long as somebody wants to know: each call needs its [rest]. [all]: also for new ones. */
    fun look(all: Boolean = true) {
        users++; if (all) curious++
        if (search != null) return
        val socket = runCatching {
            DatagramSocket().apply {
                broadcast = true; soTimeout = 300
                // Questions to addresses nobody has wait in here for seconds; with the usual size the last ones are thrown away.
                sendBufferSize = 1 shl 20
            }
        }.getOrNull() ?: return
        search = socket
        thread(name = "tv-search") {
            val question = Wire.packet(Wire.WHO, 5).putInt(Wire.VERSION).array()
            fun ask(a: InetAddress) { runCatching { socket.send(DatagramPacket(question, question.size, a, Wire.PORT)) } }
            val seen = HashMap<String, Pair<Found, Long>>()
            val p = DatagramPacket(ByteArray(1400), 1400)
            val pieces = HashMap<String, Pair<Int, Array<ByteArray?>>>()
            var round = 0
            while (search === socket) {
                // Those we know first; all the others less often.
                for (t in Tvs.all) runCatching { ask(InetAddress.getByName(t.host)) }
                if (curious > 0 && round++ % 3 == 0) neighbours().forEach(::ask)
                // The television says that we are connected, and asks its user the first time.
                if (now == null) Tvs.of(Tvs.chosen)?.let { t -> runCatching { val b = Wire.packet(Wire.LINK, 420).text(Settings.device).text(android.os.Build.MODEL); socket.send(DatagramPacket(b.array(), b.position(), InetAddress.getByName(t.host), Wire.PORT)) } }
                var asks = false
                val live = Tvs.all.filter { it.live }.map { it.id }.toSet()
                val busy = seen.values.filter { it.first.state != Wire.READY_FOR_MORE && it.first.id in live }.map { it.first }
                if (curious > 0 && now == null) for (f in busy) runCatching { val b = Wire.packet(Wire.LOOK, 220).text(Settings.device); socket.send(DatagramPacket(b.array(), b.position(), InetAddress.getByName(f.host), Wire.PORT)) }
                if (looks.keys.any { k -> busy.none { it.id == k } }) ui.post { looks = looks.filterKeys { k -> busy.any { it.id == k } } }
                val end = System.currentTimeMillis() + 1500
                while (search === socket && System.currentTimeMillis() < end) {
                    p.length = 1400
                    runCatching { socket.receive(p) }.onSuccess {
                        runCatching {
                            val b = ByteBuffer.wrap(p.data, 0, p.length); val kind = b.get().toInt()
                            if (kind == Wire.ASKS) asks = true
                            if (kind == Wire.LOOKS) {
                                val n = b.get().toInt(); val part = b.get().toInt(); val parts = b.get().toInt(); val host = p.address.hostAddress!!
                                val l = pieces.getOrPut(host) { n to arrayOfNulls(parts) }.let { if (it.first == n && it.second.size == parts) it else (n to arrayOfNulls<ByteArray>(parts)).also { x -> pieces[host] = x } }
                                l.second[part] = ByteArray(b.remaining()).also { b.get(it) }
                                if (l.second.all { it != null }) { pieces -= host; val all = l.second.fold(ByteArray(0)) { a, x -> a + x!! }; val id = seen.values.firstOrNull { it.first.host == host }?.first?.id; val picture = BitmapFactory.decodeByteArray(all, 0, all.size); if (id != null && picture != null) ui.post { looks = looks + (id to picture) } }
                            }
                            if (kind == Wire.HERE) { val state = b.get().toInt(); val name = b.text(); val id = b.text(); val f = Found(id, name, p.address.hostAddress!!, state, b.text()); seen[id] = f to System.currentTimeMillis(); Tvs.meet(id, name, f.host) }
                        }
                    }
                    val all = seen.values.filter { System.currentTimeMillis() - it.second < 6000 }.map { it.first }.sortedBy { it.name }
                    ui.post { if (search === socket) { if (all != found) found = all; attend() } }
                }
                val a = asks; ui.post { if (now == null) { if (a) said = ALLOW else if (said == ALLOW) said = null } }
            }
            socket.close()
        }
    }
    fun rest(all: Boolean = true) { if (all) curious--; if (--users <= 0) { users = 0; curious = 0; search = null } }
    const val ALLOW = "Allow it on the TV"

    /** Every address in the home networks this device is in; of a large one only those near its own. */
    private fun neighbours(): List<InetAddress> = NetworkInterface.getNetworkInterfaces().toList().filter { runCatching { it.isUp && !it.isLoopback && !it.isPointToPoint }.getOrDefault(false) }.flatMap { it.interfaceAddresses }
        .filter { it.address is Inet4Address && it.address.isSiteLocalAddress }.flatMap { i -> val own = i.address.address; (1..254).filter { it != own[3].toInt() and 0xff }.map { InetAddress.getByAddress(byteArrayOf(own[0], own[1], own[2], it.toByte())) } + listOfNotNull(i.broadcast) }

    // ---- the running game

    /** A game is in front: it goes to the chosen television as soon as that is there. */
    fun begin(a: PlayScreen) { screen = a; restUntil = 0; look() }
    fun end(a: PlayScreen) { if (screen !== a) return; stop(); screen = null; rest() }

    private fun attend() {
        val a = screen ?: return
        if (sender != null || now != null || System.currentTimeMillis() < restUntil) return
        val f = here(Tvs.chosen ?: return) ?: return
        if (f.state != Wire.READY_FOR_MORE) return
        // All of the screen needs Android's yes before anything is shown.
        if (Tvs.of(f.id)?.same == true && Ears.screen == null) { restUntil = System.currentTimeMillis() + 60_000; a.askToHear() } else show(a, f)
    }

    fun connect(id: String) { if (now == id) return; stop(); Tvs.chosen = id; said = null; restUntil = 0; attend(); if (screen != null && now == null) said = if (here(id)?.state == Wire.PLAYS) "The TV is playing something else" else "The TV is not ready" }
    fun disconnect() { Tvs.chosen = null; said = null; stop() }
    /** A choice that needs a new start of the picture. */
    fun again() { val id = now ?: return; stop(); ui.postDelayed({ if (Tvs.chosen == id) restUntil = 0 }, 3200); restUntil = Long.MAX_VALUE }

    private fun show(a: PlayScreen, f: Found) {
        val t = Tvs.of(f.id) ?: return
        now = f.id; said = null
        val (w, h) = if (t.size == 720) 1280 to 720 else 1920 to 1080
        val mirror = Ears.screen.takeIf { t.same }; if (mirror != null) Ears.used()
        var mine: Sender? = null
        val told = object : Sender.Told {
            override fun ready() { ui.post { said = null; mine?.numbers(t.numbers); if (t.sound != "here" && sender === mine) hear(a) } }
            override fun asks() { ui.post { said = ALLOW } }
            override fun pad(n: Int, buttons: Int, axes: FloatArray, directions: Int) { val p = PadState().also { it.buttons = buttons; it.cross = directions; axes.copyInto(it.axes) }; ui.post { if (sender === mine) if (mirror != null && a.menu) walk(a, n, p) else there.firstOrNull { it.number == n }?.let { s -> a.pads()?.far(s.key, s.name, s.where, p, together(s)) { strong, weak, ms -> mine?.rumble(n, strong, weak, ms) } } } }
            override fun seats(all: List<Seat>) { ui.post { if (sender === mine) { for (s in there) if (all.none { it.key == s.key }) a.pads()?.far(s.key, s.name, s.where, null); for (s in all) if (s.key != Seat.REMOTE && there.none { it.key == s.key }) a.pads()?.far(s.key, s.name, s.where, PadState(), together(s, all)) { strong, weak, ms -> mine?.rumble(s.number, strong, weak, ms) }; there = all; a.pads()?.let { mine?.players(it.seats()) } } } }
            override fun menu() { ui.post { if (sender === mine) { if (mirror == null) mine?.noMenu() else for (k in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) a.dispatchKeyEvent(KeyEvent(k, KeyEvent.KEYCODE_BUTTON_MODE)) } } }
            override fun assign(key: String, player: Int) { ui.post { if (sender === mine) { a.pads()?.assign(key, player); a.pads()?.let { mine?.players(it.seats()) } } } }
            override fun times(t: String) { android.util.Log.i("DirectGames", "to the TV: $t"); ui.post { times = t.substringBefore(" (") } }
            override fun over(why: String?) { ui.post {
                empty(a)
                if (sender === mine) { sender = null; now = null; times = ""; deaf(a); if (why != null) { android.util.Log.w("DirectGames", "to the TV: $why"); said = "The connection to the TV broke off"; restUntil = System.currentTimeMillis() + 8000 } else Tvs.chosen = null }
            } }
        }
        val s = Sender(a, InetSocketAddress(f.host, Wire.PORT), w, h, 60, told, a.gameName, Settings.device, mirror, t.most * 1_000_000)
        mine = s; sender = s
        thread(name = "to-tv") { try { s.start() } catch (e: Exception) { android.util.Log.w("DirectGames", "to the TV", e); s.close("$e") } }
    }

    private fun stop() { val s = sender ?: return; sender = null; now = null; times = ""; val a = screen; if (a != null) { empty(a); deaf(a) }; thread { s.close() } }

    /** In a menu that is seen at the television its controllers do what this device's do. */
    private val walked = HashMap<Int, Int>()
    private val WAYS = listOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1, 0, 0, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)
    private fun walk(a: PlayScreen, n: Int, p: PadState) {
        val x = p.axes[0]; val y = p.axes[1]
        val now = (p.buttons and 0xff) or ((p.cross or (if (y < -0.6f) 1 else 0) or (if (x > 0.6f) 2 else 0) or (if (y > 0.6f) 4 else 0) or (if (x < -0.6f) 8 else 0)) shl 8)
        val was = walked.put(n, now) ?: now
        for (i in WAYS.indices) { val bit = 1 shl i; if (WAYS[i] != 0 && (now xor was) and bit != 0) a.dispatchKeyEvent(KeyEvent(if (now and bit != 0) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, WAYS[i])) }
    }

    /** The controllers at the television. The first plays together with this device, unless the user wants it otherwise; its remote always. */
    private var there = emptyList<Seat>()
    private fun together(s: Seat, all: List<Seat> = there) = s.key == Seat.REMOTE || Tvs.of(now)?.apart != true && all.filter { it.key != Seat.REMOTE }.minByOrNull { it.number }?.key == s.key
    private fun empty(a: PlayScreen) { for (s in there) a.pads()?.far(s.key, s.name, s.where, null); there = emptyList() }

    fun numbers(on: Boolean) { val s = sender ?: return; thread { s.numbers(on) } }

    // ---- its sound

    /** The user has agreed that the app's sound is taken. */
    fun hear(a: PlayScreen, result: Int, data: Intent) { runCatching { Ears.allow(a, result, data) }; if (!Ears.allowed) return; if (sender != null) hear(a) else { restUntil = 0; attend() } }
    /** Where we cannot take it ourselves, Android asks once; what was agreed holds until the app is closed. */
    private fun hear(a: PlayScreen) {
        val s = sender ?: return
        if (ears != null) return
        val at = a.sounds
        if (at == null && !Ears.allowed) { a.askToHear(); return }
        ears = runCatching { if (at != null) Tap(at, s) else Ears(s) }.onFailure { android.util.Log.w("DirectGames", "the sound stays here", it) }.getOrNull() ?: return
        quiet(a, Tvs.of(now)?.sound == "tv")
    }
    private var muted = false
    private fun quiet(a: PlayScreen, on: Boolean) { if (a.silences && ears?.quiet(on) == true || on == muted) return; muted = on; runCatching { a.getSystemService(AudioManager::class.java).adjustStreamVolume(AudioManager.STREAM_MUSIC, if (on) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE, 0) } }
    private fun deaf(a: PlayScreen) { ears?.close(); ears = null; quiet(a, false) }
    fun sound(a: PlayScreen, how: String) { when { how == "here" -> deaf(a); ears == null -> if (sender != null) hear(a); else -> quiet(a, how == "tv") } }
}
