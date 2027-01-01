package com.directgames.core

import java.io.File

/** Options in a game's own settings file that do not work here. Each is set once: what the player changes later stays. */
object OwnOptions {
    private class Option(val file: String, val section: String, val key: String, val value: String)

    // "Frame Buffer Effects" of the two Knights of the Old Republic: with them only menus and texts are seen, the world stays black.
    private val options = listOf("swkotor", "swkotor2").associateWith { Option("$it.ini", "Graphics Options", "Frame Buffer", "0") }

    /** Sets what [exe] needs; [folder] keeps in mind that it was done. The result is what was done, for the log. */
    fun set(exe: File, folder: File): List<FileFix> {
        val o = options[exe.nameWithoutExtension.lowercase()] ?: return emptyList()
        val mark = File(folder, "own-options.txt")
        if (mark.exists()) return emptyList()
        val f = exe.parentFile?.listFiles()?.firstOrNull { it.name.equals(o.file, true) } ?: return emptyList()
        return runCatching {
            val new = with(f.readText(Charsets.ISO_8859_1), o.section, o.key, o.value)
            if (new != null) f.writeText(new, Charsets.ISO_8859_1)
            folder.mkdirs(); mark.writeText("${o.key}=${o.value}\n")
            if (new != null) listOf(FileFix("${o.file}: ${o.key}=${o.value}")) else emptyList()
        }.getOrDefault(emptyList())
    }

    /** [text] with [key] set in [section]; null = it already is. */
    internal fun with(text: String, section: String, key: String, value: String): String? {
        val end = if ("\r\n" in text) "\r\n" else "\n"
        val lines = text.split(end).toMutableList()
        val at = lines.indexOfFirst { it.trim().equals("[$section]", true) }
        if (at < 0) return text.trimEnd() + "$end$end[$section]$end$key=$value$end"
        val next = (at + 1 until lines.size).firstOrNull { lines[it].trimStart().startsWith("[") } ?: lines.size
        val own = (at + 1 until next).firstOrNull { lines[it].substringBefore('=').trim().equals(key, true) }
        if (own == null) lines.add(at + 1, "$key=$value")
        else if (lines[own].substringAfter('=', "").trim() == value) return null
        else lines[own] = "$key=$value"
        return lines.joinToString(end)
    }
}
