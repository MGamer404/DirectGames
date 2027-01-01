package com.directgames.core

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * What a Windows crash dump says, in a few lines: which part of the game crashed, where, and what was on that thread's stack.
 * Unity and Unreal write such a file and mostly nothing else. The file itself stays where it is: it holds parts
 * of the game's memory, so nothing of it is sent but the names of the parts and places in them.
 */
object CrashDump {
    private const val MOST = 32L shl 20
    private const val CALLERS = 24

    private class Module(val base: Long, val size: Long, val name: String, val version: String)

    fun read(f: File): String? = if (f.length() !in 32..MOST) null else runCatching { read(f.readBytes()) }.getOrNull()

    /** Null when it is no dump, or one without a crash in it. */
    fun read(bytes: ByteArray): String? {
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        fun int(at: Int) = b.getInt(at).toLong() and 0xFFFFFFFFL
        if (int(0) != 0x504D444DL) return null
        val streams = HashMap<Int, Int>(); val table = b.getInt(12)
        for (i in 0 until b.getInt(8).coerceIn(0, 200)) streams.putIfAbsent(b.getInt(table + 12 * i), b.getInt(table + 12 * i + 8))
        val fault = streams[6] ?: return null
        val modules = streams[4]?.let { top ->
            (0 until b.getInt(top).coerceIn(0, 2000)).map { i ->
                val p = top + 4 + 108 * i; val n = b.getInt(p + 20); val path = String(bytes, n + 4, b.getInt(n), Charsets.UTF_16LE)
                // Not four numbers with points: "10.0.0.17" would be cleaned away as an address.
                val v = if (int(p + 24) == 0xFEEF04BDL) listOf(int(p + 32) shr 16, int(p + 32) and 0xFFFF, int(p + 36) shr 16).joinToString(".") + "-" + (int(p + 36) and 0xFFFF) else ""
                Module(b.getLong(p), int(p + 8), path.substringAfterLast('\\').substringAfterLast('/'), v)
            }
        } ?: emptyList()
        fun place(a: Long) = modules.firstOrNull { a - it.base in 0 until it.size }?.let { "${it.name}+0x${(a - it.base).toString(16)}" }
        fun hex(a: Long) = "0x" + java.lang.Long.toHexString(a)

        val narrow = streams[7]?.let { b.getShort(it).toInt() == 0 } == true
        val thread = b.getInt(fault); val code = int(fault + 8); val at = b.getLong(fault + 24).let { if (narrow) it and 0xFFFFFFFFL else it }
        val more = (0 until b.getInt(fault + 32).coerceIn(0, 15)).map { b.getLong(fault + 40 + 8 * it) }
        val what = when (code) {
            0xC0000005L -> "access violation" + if (more.size < 2) "" else when (more[0]) { 0L -> ", reading "; 1L -> ", writing "; else -> ", running " } + hex(more[1])
            0xC000001DL -> "unknown processor command"
            0xC00000FDL -> "stack overflow"
            0xC0000409L -> "stopped itself (fail fast)"
            0x80000003L -> "breakpoint"
            0xE06D7363L -> "C++ exception"
            0xE0434352L -> ".NET exception"
            else -> "exception"
        }
        // Everything on the stack that points into a part: the callers, and some that only look like one.
        val callers = streams[3]?.let { top ->
            (0 until b.getInt(top).coerceIn(0, 5000)).map { top + 4 + 48 * it }.firstOrNull { b.getInt(it) == thread }?.let { p ->
                val start = b.getLong(p + 24); val size = b.getInt(p + 32); val data = b.getInt(p + 36); val context = b.getInt(fault + 164)
                val stack = if (narrow) int(context + 0xC4) else b.getLong(context + 0x98); val step = if (narrow) 4 else 8
                val from = (stack - start).let { if (it in 0 until size.toLong()) it.toInt() else 0 }
                generateSequence(from) { it + step }.takeWhile { it + step <= size && data + it + step <= bytes.size }
                    .mapNotNull { place(if (narrow) int(data + it) else b.getLong(data + it)) }.take(CALLERS).toList()
            }
        } ?: emptyList()
        return buildString {
            appendLine("Crash: $what (${java.lang.Long.toHexString(code)})")
            appendLine("At: ${place(at) ?: hex(at)}")
            appendLine("On the stack, newest first: ${callers.joinToString(", ").ifEmpty { "nothing known" }}")
            appendLine("Parts: ${modules.joinToString(", ") { (it.name + " " + it.version).trim() }.ifEmpty { "not told" }}")
        }
    }
}
