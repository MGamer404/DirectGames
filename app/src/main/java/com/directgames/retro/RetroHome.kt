package com.directgames.retro

import com.directgames.core.Artwork
import com.directgames.core.GameEntry
import com.directgames.core.Library
import com.directgames.core.Slot

/**
 * Old consoles' games on the XMB Home: one stands there from the first time it was played. Each has an entry of its own beside
 * the library (never among its games), which holds its pictures and whether it was taken off Home again.
 */
object RetroHome {
    fun id(g: RetroGame) = "retro-${g.id}"
    fun game(entry: GameEntry) = RetroGames.games.firstOrNull { it.id == entry.retro }

    /** The box art the console's page already shows is the Home's cover too; no other picture takes its place. */
    private fun boxArt(g: RetroGame, e: GameEntry) {
        if (!g.cover.isFile || e.cover.isFile || Slot.COVER in e.ownArt) return
        e.cover.parentFile?.mkdirs()
        g.cover.copyTo(e.cover, overwrite = true)
        Library.change(e.id) { it.copy(ownArt = it.ownArt + Slot.COVER) }
    }

    /** The game's entry, made at its first use. Off the main thread. */
    @Synchronized fun entry(g: RetroGame): GameEntry {
        val e = Library.retro().firstOrNull { it.id == id(g) } ?: GameEntry(id(g), g.name, "", retro = g.id).also { Library.put(it) }
        boxArt(g, e)
        return Library.retro().first { it.id == e.id }
    }

    /**
     * What stands on Home: every game that has been played, unless it was taken off since. [GameEntry.added] of such an entry
     * is when that was. Off the main thread.
     */
    @Synchronized fun shown(): List<GameEntry> {
        for (g in RetroGames.games.filter { it.played > 0 }) runCatching {
            val e = entry(g)
            if (g.played > e.added && g.played != e.lastPlayed) Library.change(e.id) { it.copy(lastPlayed = g.played) }
        }
        val there = RetroGames.games.map { it.id }.toSet()
        return Library.retro().filter { it.lastPlayed > 0 && it.retro in there }
    }

    /** Off Home until it is played again; its pictures stay. */
    fun hide(id: String, now: Long = System.currentTimeMillis()) { Library.change(id) { it.copy(lastPlayed = 0, added = now) } }

    /** The cover was chosen anew: the console's page shows the same one. */
    fun coverChanged(e: GameEntry) {
        val g = game(e) ?: return
        if (e.cover.isFile) { g.cover.parentFile?.mkdirs(); e.cover.copyTo(g.cover, overwrite = true) } else g.cover.delete()
        RetroGames.art++
    }

    /** "Automatic" for the cover: the box art from the collection again. Off the main thread. */
    fun boxArtAgain(e: GameEntry): GameEntry? {
        val g = game(e) ?: return null
        e.cover.delete(); g.cover.delete()
        RetroArt.find(g)
        val back = Library.change(e.id) { it.copy(ownArt = it.ownArt - Slot.COVER, artDate = 0) } ?: return null
        boxArt(g, back)
        RetroGames.art++
        return Library.retro().first { it.id == e.id }
    }

    /** A game whose pictures were never looked for gets them, so that there is something to choose from. */
    suspend fun found(e: GameEntry): GameEntry = if (e.steam == null && e.grid == null) runCatching { Artwork.find(e) }.getOrDefault(e) else e
}
