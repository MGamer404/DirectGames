package com.directgames.core

import java.io.File
import java.nio.file.Files

/** Where the files of a packed save belong for a Mac game. People pack a Mac's folders, a Windows version's, or only the save itself. */
class MacSaves(private val home: File, private val game: String = "") {
    private companion object {
        val junk = setOf("__macosx", ".ds_store")
        val roots = setOf("application support", "preferences")
        val windows = setOf("drive_c", "users", "programdata", "appdata", "local", "locallow", "roaming", "documents", "my documents", "saved games", "my games", "windows", "game", "library", "application support")
        /** What games call the folder of their saves. */
        val inner = Regex("saves?|save ?games?|saved ?games?|save ?data", RegexOption.IGNORE_CASE)
        val own = setOf("library", "documents", "desktop", "movies", "music", "pictures", "public")
        val number = Regex("\\d+")
        /** Steam's own rules (its public list of cloud folders) for games whose Mac version has them elsewhere. */
        val rules = listOf(
            listOf("CD Projekt Red", "Cyberpunk 2077") to "Library/Application Support/CD Projekt Red/Cyberpunk 2077/saves",
            listOf("Cyberpunk 2077") to "Library/Application Support/CD Projekt Red/Cyberpunk 2077/saves",
            listOf("Saved Games", "Hades") to "Library/Application Support/Supergiant Games/Hades",
        )
        val cyberpunk = Regex("(auto|manual|quick|end ?game)save-\\d+|pointofnoreturn-\\d+", RegexOption.IGNORE_CASE)
        fun at(p: List<String>, part: List<String>) = (0..p.size - part.size).firstOrNull { i -> part.indices.all { p[i + it].equals(part[it], true) } } ?: -1
    }

    private class Known(val path: String, val folder: Boolean) { val name = path.substringAfterLast('/'); val parent = path.substringBeforeLast('/', "") }

    /** What the game has made so far. */
    private val known: List<Known> by lazy {
        val out = ArrayList<Known>()
        fun walk(d: File, deep: Int) {
            for (f in d.listFiles().orEmpty()) {
                val name = f.relativeTo(home).path
                if (Files.isSymbolicLink(f.toPath()) || !Mac.saved(name)) continue
                out += Known(name, f.isDirectory)
                if (f.isDirectory && deep < 9) walk(f, deep + 1)
            }
        }
        walk(home, 0); out
    }

    /** null = nowhere. The answer begins with "mac/", as in our own backups. */
    fun place(name: String): String? {
        val p = name.replace('\\', '/').split('/').filter { it.isNotEmpty() && it != "." }
        if (p.isEmpty() || ".." in p || p.any { it.lowercase() in junk } || p.last().startsWith("._")) return null
        if (p.last().substringAfterLast('.').lowercase() in setOf("lnk", "desktop", "url")) return null
        // Machlator's export: "home/" with the whole of it, and a list of what is in it.
        if (p.size == 1 && p[0].equals("manifest.json", true)) return null
        if (p[0] == "home" && p.size > 2 && (p[1].lowercase() in own || p[1].startsWith("."))) return mac(p.drop(1))
        // A Mac's own folders; those of the App Store's games lie in a container with a Library of its own.
        val library = p.indices.lastOrNull { i -> p[i].equals("Library", true) && p.getOrNull(i + 1)?.lowercase() in roots } ?: -1
        if (library >= 0 && p.size > library + 2) return mac(listOf("Library", if (p[library + 1].equals("Preferences", true)) "Preferences" else "Application Support") + p.drop(library + 2))
        val support = p.indexOfFirst { it.equals("Application Support", true) }
        if (support >= 0 && p.size > support + 1) return mac(listOf("Library", "Application Support") + p.drop(support + 1))
        for ((from, to) in rules) at(p, from).let { i -> if (i >= 0 && p.size > i + from.size) return mac(to.split('/') + p.drop(i + from.size).let { r -> if (to.endsWith("/saves") && r.size > 1 && r[0].equals("saves", true)) r.drop(1) else r }) }
        if ("cyberpunk" in game.lowercase()) p.indexOfFirst(cyberpunk::matches).let { if (it >= 0 && p.size > it + 1) return mac(rules[0].second.split('/') + p.drop(it)) }
        return like(p) ?: if (p.size > 1 && p[0].equals("Documents", true)) mac(listOf("Documents") + p.drop(1)) else null
    }

    private fun mac(p: List<String>) = p.joinToString("/").takeIf(Mac::saved)?.let { "mac/$it" }

    /** By what is there already: a folder of the same name, or a save beside others that are called alike. */
    private fun like(p: List<String>): String? {
        for (i in 0 until p.size - 1) {
            if (p[i].lowercase() in windows) continue
            val dir = known.filter { it.folder && it.name.equals(p[i], true) }.minByOrNull { d -> d.path.count { it == '/' } } ?: continue
            var at = dir.path; var rest = p.drop(i + 1)
            while (rest.size > 1) { val next = known.firstOrNull { it.folder && it.parent == at && it.name.equals(rest[0], true) } ?: break; at = next.path; rest = rest.drop(1) }
            val saves = known.filter { it.folder && it.parent == at && inner.matches(it.name) }.singleOrNull()
            if (saves != null && known.none { it.parent == at && it.name.equals(rest[0], true) }) at = saves.path
            return mac(at.split('/') + rest)
        }
        for (i in p.indices) {
            val shape = p[i].lowercase().replace(number, "#"); val folder = i < p.size - 1
            // A file out of a folder nobody knows would end up in another save.
            if (!folder && p.size > 1) break
            val places = known.filter { it.folder == folder && it.name.lowercase().replace(number, "#") == shape && it.parent.isNotEmpty() && !it.parent.startsWith("Library/Preferences") }.map { it.parent }.distinct()
            if (places.size == 1) return mac(places[0].split('/') + p.drop(i))
        }
        return null
    }

    /** Whether the game has made anything yet by which a save could be placed. */
    val fresh get() = known.none { !it.folder }
}
