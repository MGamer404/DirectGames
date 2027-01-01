package com.directgames.beam

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.Looper
import android.os.Process
import kotlin.concurrent.thread

/** Takes what this app plays from Android, after its question, for games whose sound we cannot take ourselves ([Tap]). */
class Ears(to: Sender) : Hearing {
    companion object {
        private var right: MediaProjection? = null
        val allowed get() = right != null
        /** To show all of this device; each yes of the user is good for one time. */
        var screen: MediaProjection? = null; private set
        fun used() { screen = null }
        /** The user has said yes to Android's question. It is kept, as Android asks anew for each other one. */
        fun allow(c: Context, result: Int, data: Intent) {
            right = c.applicationContext.getSystemService(MediaProjectionManager::class.java).getMediaProjection(result, data)?.also { r -> r.registerCallback(object : MediaProjection.Callback() { override fun onStop() { right = null } }, Handler(Looper.getMainLooper())) }
            screen = right
        }
    }
    @Volatile private var open = true
    private val record: AudioRecord

    init {
        val f = AudioFormat.Builder().setSampleRate(48_000).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_IN_STEREO).build()
        record = AudioRecord.Builder().setAudioFormat(f).setBufferSizeInBytes(maxOf(AudioRecord.getMinBufferSize(48_000, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT), 48 * 4 * 20))
            .setAudioPlaybackCaptureConfig(AudioPlaybackCaptureConfiguration.Builder(right!!).addMatchingUsage(AudioAttributes.USAGE_GAME).addMatchingUsage(AudioAttributes.USAGE_MEDIA).addMatchingUsage(AudioAttributes.USAGE_UNKNOWN).addMatchingUid(Process.myUid()).build()).build()
        record.startRecording()
        thread(name = "ears", priority = Thread.MAX_PRIORITY) {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            val s = ShortArray(240 * 2); var loud = 0; var packets = 0
            while (open) {
                val n = record.read(s, 0, s.size)
                if (n <= 0) { Thread.sleep(2); continue }
                to.sound(s, n)
                for (i in 0 until n step 16) loud = maxOf(loud, kotlin.math.abs(s[i].toInt()))
                if (++packets % 2000 == 200) { android.util.Log.i("DirectGames", "sound to the TV: loudest $loud of 32767"); loud = 0 }
            }
            runCatching { record.stop() }; record.release()
        }
    }
    override fun quiet(on: Boolean) = false
    override fun close() { open = false }
}
