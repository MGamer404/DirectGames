package com.directgames.beam

import android.content.Context
import android.view.Surface
import com.directgames.beam.Wire.text
import com.directgames.play.Pads
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import kotlin.concurrent.thread

/** Joins what goes on at a television: with this device's controller, and with its picture where it shows another device's game. */
class Guest(private val context: Context, host: String, private val id: String, private val name: String, @Volatile var wants: Int, private val told: Told) : Pads.Way {
    interface Told {
        /** [player]: 0 = none; [picture]: there is one to watch. */
        fun joined(player: Int, picture: Boolean, game: String)
        fun size(width: Int, height: Int)
        fun shows(on: Boolean)
        fun rumble(strong: Int, weak: Int, ms: Int)
        fun asks()
        fun players(all: List<Seat>)
        fun over()
    }

    /** Made on its own thread: Android lets nobody near the network on the main one. */
    @Volatile private var socket: DatagramSocket? = null
    @Volatile private var open = true
    @Volatile private var heardAt = System.currentTimeMillis()
    private var receiver: Receiver? = null
    private var surface: Surface? = null
    private var count = 0

    init {
        thread(name = "guest-hears", priority = Thread.MAX_PRIORITY) {
            val s = runCatching { DatagramSocket().apply { runCatching { receiveBufferSize = 4 shl 20; trafficClass = 0xb8 }; connect(InetSocketAddress(host, Wire.PORT)) } }.getOrNull()
            if (s == null) told.over() else { socket = s; thread(name = "guest-asks") { ask() }; hear(s) }
        }
    }

    private fun send(b: ByteArray, n: Int = b.size) { runCatching { socket?.send(DatagramPacket(b, n)) } }

    private fun ask() {
        while (open) {
            val b = Wire.packet(Wire.JOIN, 420).putInt(Wire.VERSION).text(id).text(name).put(wants.toByte()); send(b.array(), b.position())
            if (System.currentTimeMillis() - heardAt > 6000) { told.over(); return }
            Thread.sleep(1000)
        }
    }

    private fun hear(socket: DatagramSocket) {
        val a = ByteArray(2048); val p = DatagramPacket(a, a.size)
        while (open) {
            p.length = a.size
            try { socket.receive(p) } catch (e: Exception) { if (open) Thread.sleep(20); continue }
            heardAt = System.currentTimeMillis()
            val kind = a[0].toInt(); val b = ByteBuffer.wrap(a, 1, p.length - 1)
            runCatching {
                when (kind) {
                    Wire.JOINED -> told.joined(b.get().toInt(), b.get().toInt() == 1, b.text())
                    Wire.ASKS -> told.asks()
                    Wire.HELLO -> greet(b)
                    Wire.PLAYERS -> told.players(Seat.read(b))
                    Wire.RUMBLE -> { b.get(); told.rumble(b.short.toInt() and 0xffff, b.short.toInt() and 0xffff, b.short.toInt() and 0xffff) }
                    else -> synchronized(this) { receiver }?.take(kind, b)
                }
            }.onFailure { android.util.Log.w("DirectGames", "guest", it) }
        }
    }

    private fun greet(b: ByteBuffer) {
        val h = Hello.read(b) ?: return
        val r = synchronized(this) {
            if (receiver != null) return
            Receiver(context, { x, n -> if (x[0].toInt() != Wire.BYE && x[0].toInt() != Wire.REPORT) send(x, n) }, object : Receiver.Told {
                override fun shows() = told.shows(true)
                override fun rumble(n: Int, strong: Int, weak: Int, ms: Int) {}
                override fun times(t: Times) { android.util.Log.i("DirectGames", "watches: $t") }
                override fun over(why: String?) { synchronized(this@Guest) { receiver = null }; told.shows(false) }
            }).also { receiver = it }
        }
        told.size(h.width, h.height)
        r.hello(h); surface?.let { r.surface(it) }
    }

    fun assign(key: String, player: Int) { runCatching { outbox.execute { val b = Wire.packet(Wire.ASSIGN, 230).text(key).put(player.toByte()); send(b.array(), b.position()) } } }

    fun surface(s: Surface?) { surface = s; synchronized(this) { receiver }?.surface(s) }

    override fun open(n: Int) {}
    override fun close(n: Int, opened: Boolean) {}
    override fun tell(n: Int, buttons: Int, lx: Float, ly: Float, rx: Float, ry: Float, l2: Float, r2: Float, directions: Int) {
        if (n != 0 || !open) return
        val b = Wire.packet(Wire.PAD, 27).put(0).putInt(count++).putInt(buttons).put(directions.toByte())
        for (v in floatArrayOf(lx, ly, rx, ry, l2, r2)) b.putShort((v.coerceIn(-1f, 1f) * 32767).toInt().toShort())
        outbox.execute { send(b.array(), b.position()) }
    }
    /** Android lets nobody send on the main thread. */
    private val outbox = java.util.concurrent.Executors.newSingleThreadExecutor()

    fun close() {
        if (!open) return
        open = false
        thread { repeat(3) { send(byteArrayOf(Wire.BYE.toByte())) }; synchronized(this) { receiver }?.close(); outbox.shutdown(); socket?.close() }
    }
}
