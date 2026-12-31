package com.directgames.stores

import java.io.File

/**
 * Another app may leave its offline copy of Steam's library in a game's folder, with the game's own beside it as
 * NAME.bak. SteamLite then has a game that never asks it, and some close at once. Before SteamLite or Goldberg the
 * game's own is put back; the copy stays as NAME.emulator.
 */
internal object SteamLeftovers {
    private val NAMES = listOf("steam_api.dll", "steam_api64.dll")
    /** What the offline copies say and Steam's library does not: where their settings and saves lie. */
    private val MARKS = listOf("steam_settings", "GSE Saves", "Goldberg SteamEmu")

    fun putBack(folder: File) {
        for (dll in folder.walkTopDown().maxDepth(10).filter { it.name.lowercase() in NAMES && it.isFile }.toList()) {
            val kept = File(dll.path + ".bak")
            if (!kept.isFile || !says(dll, MARKS) || says(kept, MARKS) || !says(kept, listOf("SteamAPI_"))) continue
            val aside = File(dll.path + ".emulator")
            if (!dll.renameTo(aside)) continue
            if (!kept.renameTo(dll)) aside.renameTo(dll)
        }
    }

    /** Whether one of [words] stands in [f], as plain or as wide letters. */
    private fun says(f: File, words: List<String>): Boolean = f.length() in 1..64_000_000 && runCatching {
        val all = String(f.readBytes(), Charsets.ISO_8859_1)
        words.any { w -> w in all || w.toList().joinToString("\u0000") in all }
    }.getOrDefault(false)
}
