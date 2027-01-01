package com.directgames.beam

import android.os.Process
import java.io.File
import kotlin.concurrent.thread

/** What hands the sound of the running game to the television. */
interface Hearing {
    fun close()
    /** This device stays silent; false: it cannot do that itself. */
    fun quiet(on: Boolean): Boolean
}

/** Takes the sound where the game gives it to Android (native/extra/ears.c). Nobody has to be asked for that. */
class Tap(at: File, to: Sender) : Hearing {
    companion object {
        /** One for all games, as one is played at a time. */
        val place get() = File(com.directgames.core.Paths.run, "ears")
        private val native by lazy { System.loadLibrary("dgears") }
        /** For a player inside this process: its sound can be taken from [place]. Before it opens its sound. */
        fun offer() { native; place.parentFile?.mkdirs(); here(place.path) }
        /** The same for the library [name], which is loaded and knows nothing of it. */
        fun offer(name: String) { offer(); into(name) }

        /** A program of Windows gives its sound to our library first. */
        fun preload(env: Map<String, String>, libraries: () -> File = { com.directgames.core.Paths.libraries }): Map<String, String> =
            // A program told to load what is not there does not start at all.
            File(libraries(), "libdgears.so").takeIf { it.isFile }?.let { mapOf("LD_PRELOAD" to listOfNotNull(env["LD_PRELOAD"], it.path).joinToString(":")) } ?: emptyMap()

        @JvmStatic private external fun here(path: String)
        @JvmStatic private external fun into(name: String): Boolean
        @JvmStatic external fun put(bytes: ByteArray, samples: Int, rate: Int, channels: Int)
        @JvmStatic private external fun open(path: String): Long
        @JvmStatic private external fun read(h: Long, to: ShortArray, pairs: Int): Int
        @JvmStatic private external fun quiet(h: Long, on: Boolean)
        @JvmStatic private external fun close(h: Long)
    }

    private val lock = Any()
    private var h = native.let { at.parentFile?.mkdirs(); open(at.path) }.also { check(it != 0L) { "no room for the sound" } }

    init {
        thread(name = "tap", priority = Thread.MAX_PRIORITY) {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            val s = ShortArray(240 * 2); var loud = 0; var packets = 0
            while (true) {
                val n = synchronized(lock) { if (h == 0L) return@thread; read(h, s, s.size / 2) * 2 }
                if (n <= 0) continue
                to.sound(s, n)
                for (i in 0 until n step 16) loud = maxOf(loud, kotlin.math.abs(s[i].toInt()))
                if (++packets % 2000 == 200) { android.util.Log.i("DirectGames", "sound to the TV, by our own way: loudest $loud of 32767"); loud = 0 }
            }
        }
    }
    override fun quiet(on: Boolean): Boolean { synchronized(lock) { if (h != 0L) quiet(h, on) }; return true }
    override fun close() { synchronized(lock) { if (h != 0L) close(h); h = 0L } }
}
