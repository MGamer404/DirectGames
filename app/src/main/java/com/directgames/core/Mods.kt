package com.directgames.core

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.charset.Charset
import java.nio.file.Files
import java.util.zip.ZipException
import java.util.zip.ZipFile

/**
 * What mods put beside a game: libraries that are loaded in place of Windows' own (ASI loaders, ReShade, wrappers) and
 * .asi files. They are used by themselves; switched off, a file only gets another name, so this holds for every Wine and
 * loader, and nothing of it is kept anywhere else. Mods brought in with "Add" can be taken out again with all they replaced.
 */
object Mods {
    /** In the game's folder: what was added, and the game's own files it took the place of. */
    const val FOLDER = ".directgames-mods"
    private const val OFF = ".off"
    /** Switched off together with the others; these come back together, too. */
    private const val ALL = ".off-all"

    /** Libraries of Windows that Wine must be told to take from the game's folder. */
    private val libraries = listOf("version", "winmm", "dinput", "dinput8", "dsound", "xinput1_3", "msacm32", "dbghelp", "winhttp")
    /** DirectX: there the game's folder comes first anyway. */
    private val drawing = listOf("d3d8", "d3d9", "d3d11", "dxgi")

    private fun File.at(name: String): File? = File(this, name).takeIf { it.exists() } ?: listFiles()?.firstOrNull { it.name.equals(name, true) }

    /** Games made with Unreal start through a small program; the real one and its mods lie deeper. */
    private fun unreal(dir: File): List<File> = dir.listFiles().orEmpty().filter { it.isDirectory && !it.name.startsWith(".") && !it.name.equals("Engine", true) }
        .mapNotNull { it.at("Binaries") }.flatMap { b -> listOf("Win64", "Win32", "WinGDK").mapNotNull { b.at(it) } }.filter { d -> d.list().orEmpty().any { it.endsWith(".exe", true) } }

    /** The libraries Wine has to take from the game in [dir]. */
    fun overrides(dir: File?): List<String> {
        if (dir == null) return emptyList()
        fun here(d: File, names: List<String>) = d.list().orEmpty().map { it.lowercase() }.toSet().let { all -> names.filter { "$it.dll" in all && !(it == "xinput1_3" && Runner.microsofts(File(d, "$it.dll"))) } }
        // Games bring dbghelp themselves; deeper inside it is no sign of a mod.
        return (here(dir, libraries) + unreal(dir).flatMap { here(it, libraries - "dbghelp") }).distinct()
    }

    /** One file with a switch. [file]: where it lies when it is on. */
    class Switch(val file: File, val on: Boolean) { val name: String get() = file.name }

    private fun plain(name: String) = name.removeSuffix(ALL).removeSuffix(OFF)

    /** All of them. Microsoft's own libraries, which many games bring, are no mods. Reads files: not for the main thread. */
    fun switches(exe: File): List<Switch> {
        val dir = exe.parentFile ?: return emptyList()
        val homes = listOf(dir) + unreal(dir)
        val names = (libraries + drawing).map { "$it.dll" }.toSet()
        val dlls = homes.flatMap { d -> d.listFiles().orEmpty().filter { plain(it.name).lowercase() in names && it.isFile && !microsofts(it) } }
        val plugins = homes.flatMap { d -> listOf(d) + listOf("scripts", "plugins", "update").mapNotNull { d.at(it)?.takeIf(File::isDirectory) } }.flatMap { d -> d.listFiles().orEmpty().filter { plain(it.name).endsWith(".asi", true) && it.isFile } }
        return (dlls + plugins).groupBy { File(it.parentFile, plain(it.name)) }.map { (f, all) -> Switch(f, all.any { it.name == f.name }) }.sortedWith(compareBy({ !it.name.endsWith(".dll", true) }, { it.name.lowercase() }))
    }

    private fun microsofts(f: File) = f.length() in 1..6_000_000 && runCatching { "Microsoft Corporation".toList().joinToString("\u0000") in String(f.readBytes(), Charsets.ISO_8859_1) }.getOrDefault(false)

    private fun rename(from: File, to: File) { if (to.exists() || !from.renameTo(to)) throw IOException("That did not work") }

    fun turn(s: Switch, on: Boolean) {
        if (s.on == on) return
        if (on) rename(listOf(OFF, ALL).map { File(s.file.path + it) }.first { it.isFile }, s.file)
        else { val to = File(s.file.path + OFF); if (to.isFile) to.delete(); rename(s.file, to) }
    }

    /** All at once. Those that were off before stay off when the others come back. */
    fun turnAll(exe: File, on: Boolean) {
        val all = switches(exe)
        if (!on) { for (s in all.filter { it.on }) { val to = File(s.file.path + ALL); if (to.isFile) to.delete(); rename(s.file, to) }; return }
        val back = all.filter { !it.on && File(it.file.path + ALL).isFile }
        for (s in back.ifEmpty { all.filter { !it.on } }) turn(s, true)
    }

    /** For the log. */
    fun says(exe: File): String? = runCatching {
        switches(exe).takeIf { it.isNotEmpty() }?.let { l -> listOfNotNull(l.filter { it.on }.joinToString { it.name }.ifEmpty { null }, l.filter { !it.on }.joinToString { it.name }.ifEmpty { null }?.let { "off: $it" }).joinToString("; ") }
    }.getOrNull()

    // ---- brought in

    /** Something that was added. [files] lie under [base], [had] are those the game had before; [dirs] are folders it made. */
    class Added(val name: String, internal val home: File, internal val up: Int, internal val base: File, val files: List<String>, val had: Set<String>, internal val dirs: List<String>, internal val done: Boolean) {
        internal val kept get() = File(home, "kept")
        internal fun file(path: String) = File(base, path)
        internal fun write(had: Set<String> = this.had, dirs: List<String> = this.dirs, done: Boolean = this.done) {
            val to = File(home, "mod.json"); val new = File(home, "mod.json.new")
            new.writeText(JSONObject().put("name", name).put("up", up).put("files", JSONArray(files)).put("had", JSONArray(had)).put("dirs", JSONArray(dirs)).put("done", done).toString())
            if (!new.renameTo(to)) throw IOException("That did not work")
        }
    }

    private fun above(exe: File, up: Int): File { var d = exe.parentFile!!; repeat(up) { d = d.parentFile!! }; return d }

    private fun read(home: File, exe: File): Added? = runCatching {
        val o = JSONObject(File(home, "mod.json").readText())
        fun list(k: String) = o.getJSONArray(k).let { a -> (0 until a.length()).map { a.getString(it) } }
        val up = o.getInt("up"); val base = above(exe, up)
        Added(o.getString("name"), home, up, base, list("files").onEach { Archive.place(base, it) }, list("had").toSet(), list("dirs").onEach { Archive.place(base, it) }, o.getBoolean("done"))
    }.getOrNull()

    private fun all(exe: File): List<Added> = File(exe.parentFile, FOLDER).listFiles().orEmpty().filter { it.isDirectory && it.name.toIntOrNull() != null }.sortedBy { it.name.toInt() }.mapNotNull { read(it, exe) }

    /** What was added, the last one first. One that was interrupted is taken back. */
    @Synchronized fun added(exe: File): List<Added> {
        for (a in all(exe).filter { !it.done }) runCatching { remove(exe, a) }
        val store = File(exe.parentFile, FOLDER)
        for (d in store.listFiles().orEmpty()) if (!File(d, "mod.json").isFile && !File(d, "kept").exists()) runCatching { Wipe.folder(d, store) }
        return all(exe).filter { it.done }.reversed()
    }

    val kinds = setOf("zip", "dll", "asi")

    /** Brings in [from], a .zip or a single file. The files it takes the place of are kept. */
    @Synchronized fun add(exe: File, from: File) {
        val top = exe.parentFile ?: throw IOException("That did not work")
        added(exe)
        val store = File(top, FOLDER)
        val home = File(store, "${(store.listFiles().orEmpty().mapNotNull { it.name.toIntOrNull() }.maxOrNull() ?: 0) + 1}")
        val new = File(home, "new")
        try {
            if (!new.mkdirs()) throw IOException("That did not work")
            if (top.usableSpace < from.length() + 50_000_000) throw IOException("Not enough space")
            val (up, paths) = if (from.extension.equals("zip", true)) unpack(from, new, exe) else {
                val dir = if (from.extension.equals("asi", true)) top.at("scripts") ?: top.at("plugins") else unreal(top).singleOrNull()
                val path = (dir?.let { it.relativeTo(top).path + "/" } ?: "") + from.name
                if (File(top, path).canonicalPath == from.canonicalPath) throw IOException("It is there already")
                File(new, path).apply { parentFile!!.mkdirs() }.let { from.copyTo(it) }
                0 to listOf(path)
            }
            val base = above(exe, up)
            // Names as they are written in the game's folder, whatever the mod writes.
            val to = paths.associateWith { proper(base, it) }
            val dirs = to.values.flatMap { p -> generateSequence(File(p).parentFile) { it.parentFile }.map { it.path } }.distinct().filter { !File(base, it).exists() }
            val name = if (from.extension.equals("zip", true)) from.nameWithoutExtension else from.name
            // Written down before anything in the game is touched.
            Added(name, home, up, base, to.values.distinct(), to.values.filter { File(base, it).exists() }.toSet(), dirs, false).write()
            val a = read(home, exe) ?: throw IOException("That did not work")
            for ((p, t) in to) {
                val at = a.file(t)
                outside(base, at)
                if (at.isDirectory) throw IOException("That did not work")
                at.parentFile!!.mkdirs()
                if (at.exists()) { val k = File(a.kept, t); k.parentFile!!.mkdirs(); rename(at, k) }
                rename(File(new, p), at)
            }
            a.write(done = true)
            Wipe.folder(new, home)
        } catch (e: Exception) {
            read(home, exe)?.let { runCatching { remove(exe, it) } } ?: runCatching { Wipe.folder(home, store) }
            runCatching { if (store.list()?.isEmpty() == true) store.delete() }
            throw if (e is IOException && e.message in setOf("Not enough space", "It is there already", NO_ZIP)) e else IOException(if (e.message.orEmpty().contains("ENOSPC")) "Not enough space" else "That did not work", e)
        }
    }

    private const val NO_ZIP = "This ZIP file cannot be read"

    /** No link on the way may lead out of the game. */
    private fun outside(base: File, at: File) {
        var d: File? = at.parentFile
        while (d != null && d != base) { if (Files.isSymbolicLink(d.toPath())) throw IOException("That did not work"); d = d.parentFile }
        if (Files.isSymbolicLink(at.toPath())) throw IOException("That did not work")
    }

    private fun proper(base: File, path: String): String {
        var d = base
        return path.split('/').joinToString("/") { n -> (d.takeIf { it.isDirectory }?.at(n)?.name ?: n).also { d = File(d, it) } }
    }

    /** Folder names that belong to mods and are no mere wrapping. */
    private val meant = setOf("scripts", "plugins", "update", "mods", "mod", "bepinex", "melonloader", "ue4ss", "reshade-shaders", "global", "data", "content", "binaries", "bin", "x64", "x86", "win64", "win32")

    private val notes = listOf("readme", "read me", "read_me", "read-me", "changelog", "license", "licence", "credits", "install", "instruction", "manual", "preview", "screenshot")
    /** What lies beside the files to tell people something is not for the game. Any other .txt may be a mod's settings. */
    internal fun isNote(name: String) = name.lowercase().let { n -> n.substringAfterLast('.') in setOf("md", "url", "pdf", "htm", "html", "rtf", "doc", "docx", "nfo") || n.substringAfterLast('.') in setOf("txt", "png", "jpg", "jpeg") && notes.any { it in n } }

    /** Unpacks it, and says how many folders above the program its files belong and which they are. */
    private fun unpack(zip: File, to: File, exe: File): Pair<Int, List<String>> {
        // Older programs write names the way DOS did.
        val z = try { ZipFile(zip) } catch (e: ZipException) { try { ZipFile(zip, Charset.forName("ISO-8859-1")) } catch (_: Exception) { throw IOException(NO_ZIP, e) } }
        z.use {
            val all = z.entries().asSequence().filter { !it.isDirectory }.map { it to it.name.replace('\\', '/').trimStart('/') }.filter { (_, n) -> !n.startsWith("__MACOSX/") && !n.endsWith("/.DS_Store") && n.isNotEmpty() }.toList().let { l -> l.filter { '/' in it.second || !isNote(it.second) }.ifEmpty { l } }
            if (all.isEmpty()) throw IOException(NO_ZIP)
            val space = to.usableSpace
            if (space < all.sumOf { maxOf(0L, it.first.size) } + 50_000_000) throw IOException("Not enough space")
            val top = exe.parentFile!!
            // The folders from the program upwards: a mod for bin/game.exe may begin with "bin".
            val above = generateSequence(top) { it.parentFile }.take(4).toList()
            var cut = ""
            var up = 0
            while (true) {
                val names = all.map { it.second.removePrefix(cut) }
                val firsts = names.map { it.substringBefore('/') to ('/' in it) }.distinct()
                up = above.indexOfFirst { d -> firsts.any { (n, folder) -> folder && n.equals(d.name, true) } } + 1
                if (up > 0) break
                val only = firsts.singleOrNull()?.takeIf { it.second }?.first ?: break
                if (only.lowercase() in meant || top.at(only) != null) break
                cut += "$only/"
            }
            val out = ArrayList<String>()
            for ((e, n) in all) {
                val p = n.removePrefix(cut)
                val f = Archive.place(to, p) ?: continue
                f.parentFile!!.mkdirs()
                try { z.getInputStream(e).use { i -> f.outputStream().use { o -> i.copyTo(o, 1 shl 16) } } } catch (x: ZipException) { throw IOException(NO_ZIP, x) }
                out += f.relativeTo(to).path
            }
            return up to out.distinctBy { it.lowercase() }
        }
    }

    /** Takes [a] out again and puts back what it had replaced. An interrupted one can be done again. */
    @Synchronized fun remove(exe: File, a: Added) {
        val later = all(exe).filter { it.home.name.toInt() > a.home.name.toInt() && it.base == a.base }.toMutableList()
        for (p in a.files) {
            val at = a.file(p); val kept = File(a.kept, p)
            outside(a.base, at)
            val n = later.indexOfFirst { it.done && p in it.files }
            if (n >= 0) {
                // A later one lies over it: what that one puts back is now what was there before this one.
                val its = File(later[n].kept, p)
                if (kept.isFile) { its.parentFile!!.mkdirs(); its.delete(); rename(kept, its) }
                else if (p !in a.had && p in later[n].had) { later[n].write(had = later[n].had - p); its.delete(); later[n] = read(later[n].home, exe) ?: throw IOException("That did not work") }
                continue
            }
            // Of a file the game had, nothing was replaced yet, or it is back already.
            if (p in a.had && !kept.isFile) continue
            for (f in listOf(at, File(at.path + OFF), File(at.path + ALL))) if (f.isFile) f.delete()
            if (kept.isFile) rename(kept, at)
        }
        for (d in a.dirs.sortedByDescending { it.length }) {
            val f = File(a.base, d)
            if (f.isDirectory && !Files.isSymbolicLink(f.toPath()) && f.list()?.isEmpty() == true) { f.delete(); continue }
            // Another mod still uses this folder; it goes with that one.
            val n = later.indexOfFirst { l -> d !in l.dirs && l.files.any { it.startsWith("$d/") } }
            if (n >= 0) { later[n].write(dirs = later[n].dirs + d); later[n] = read(later[n].home, exe) ?: continue }
        }
        val store = a.home.parentFile!!
        Wipe.folder(a.home, store)
        if (store.list()?.isEmpty() == true) store.delete()
    }
}
