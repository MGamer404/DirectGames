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

    private val found = java.util.concurrent.ConcurrentHashMap<String, File>()
    /**
     * The game's own program. Some copies start through a small one that lies alone above the game, and mods belong beside the
     * large one further inside. Looks through folders: not for the main thread.
     */
    fun program(exe: File): File = found.getOrPut("${exe.path} ${exe.length()}") {
        val top = exe.parentFile ?: return exe
        fun File.hasDlls() = list().orEmpty().any { it.endsWith(".dll", true) }
        if (top.hasDlls() || unreal(top).isNotEmpty()) return@getOrPut exe
        GameFinder.programs(top, 5).filter { it.parentFile != top && it.length() > 4 * exe.length() && it.parentFile!!.hasDlls() }.maxByOrNull { it.length() } ?: exe
    }

    /** The libraries Wine has to take from the game in [dir]. */
    fun overrides(dir: File?): List<String> {
        if (dir == null) return emptyList()
        fun here(d: File, names: List<String>) = d.list().orEmpty().map { it.lowercase() }.toSet().let { all -> names.filter { "$it.dll" in all && !(it == "xinput1_3" && Runner.microsofts(File(d, "$it.dll"))) } }
        // Games bring dbghelp themselves; deeper inside it is no sign of a mod.
        return (here(dir, libraries) + unreal(dir).flatMap { here(it, libraries - "dbghelp") }).distinct()
    }

    /** The .asi files in use in [dir] and where their loaders look for them. */
    fun plugins(dir: File): List<File> = (listOf(dir) + listOf("scripts", "plugins", "update").mapNotNull { dir.at(it)?.takeIf(File::isDirectory) }).flatMap { d -> d.listFiles().orEmpty().filter { it.isFile && it.extension.equals("asi", true) } }

    private val helpers = Regex("(?i)d3d(?:x9|x10|x11|compiler)_\\d\\d\\.dll")
    private val asked = java.util.concurrent.ConcurrentHashMap<String, Set<String>>()
    /** Microsoft's DirectX helpers a mod loads by name while it runs; its header does not tell of them. */
    fun asks(f: File): Set<String> = asked.getOrPut("${f.path} ${f.length()} ${f.lastModified()}") {
        if (f.length() > 64_000_000) return@getOrPut emptySet()
        // Names with two bytes for each letter become plain ones without the zeros.
        runCatching { val t = String(f.readBytes(), Charsets.ISO_8859_1); (helpers.findAll(t) + helpers.findAll(t.replace("\u0000", ""))).map { it.value.lowercase() }.toSet() }.getOrDefault(emptySet())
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
        // As it is now: the page may not have caught up yet.
        if (s.file.isFile == on) return
        if (on) rename(listOf(OFF, ALL).map { File(s.file.path + it) }.first { it.isFile }, s.file)
        else { val to = File(s.file.path + OFF); if (to.isFile) to.delete(); rename(s.file, to) }
    }

    /** Whether any mod is used. */
    fun used(exe: File): Boolean = switches(exe).any { it.on } || all(exe).any { it.on }

    /** Those that came without us; what belongs to a mod that was added is switched with it. */
    fun loose(exe: File): List<Switch> { val ours = all(exe).filter { it.on }.flatMap { a -> a.files.map { a.file(it).path.lowercase() } }.toSet(); return switches(exe).filter { it.file.path.lowercase() !in ours } }

    fun count(exe: File) = loose(exe).size + all(exe).size

    /** All at once. Those that were off before stay off when the others come back. */
    @Synchronized fun turnAll(exe: File, on: Boolean) {
        if (!on) {
            for (a in added(exe).filter { it.on }) turn(exe, a, false, together = true)
            for (s in switches(exe).filter { it.on }) { val to = File(s.file.path + ALL); if (to.isFile) to.delete(); rename(s.file, to) }
            return
        }
        val mods = added(exe).filter { !it.on }.reversed(); val files = switches(exe).filter { !it.on }
        val some = mods.any { it.together } || files.any { File(it.file.path + ALL).isFile }
        for (s in files.filter { !some || File(it.file.path + ALL).isFile }) turn(s, true)
        for (a in mods.filter { !some || it.together }) turn(exe, a, true)
    }

    /** For the log. */
    fun says(exe: File): String? = runCatching {
        switches(exe).takeIf { it.isNotEmpty() }?.let { l -> listOfNotNull(l.filter { it.on }.joinToString { it.name }.ifEmpty { null }, l.filter { !it.on }.joinToString { it.name }.ifEmpty { null }?.let { "off: $it" }).joinToString("; ") }
    }.getOrNull()

    // ---- brought in

    /**
     * Something that was added. [files] lie under [base], [had] are those the game had before; [dirs] are folders it made.
     * In [home]: "kept" has the game's own files it took the place of, "files" its own while it is off or on its way.
     */
    class Added internal constructor(val name: String, internal val home: File, internal val up: Int, internal val base: File, val files: List<String>, val had: Set<String>, internal val dirs: List<String>, internal val state: String,
                /** Switched off together with the others. */ internal val together: Boolean, /** Where at Nexus Mods it comes from: game, mod, file, version, date. */ val nexus: JSONObject?) {
        val on get() = state == ON
        internal val kept get() = File(home, "kept")
        internal val own get() = File(home, "files")
        internal val number get() = home.name.toInt()
        internal fun file(path: String) = File(base, path)
        internal fun write(had: Set<String> = this.had, dirs: List<String> = this.dirs, state: String = this.state, together: Boolean = this.together) {
            val to = File(home, NOTE); val new = File(home, "$NOTE.new")
            new.writeText(JSONObject().put("name", name).put("up", up).put("files", JSONArray(files)).put("had", JSONArray(had)).put("dirs", JSONArray(dirs)).put("state", state).apply { if (together) put("together", true); nexus?.let { put("nexus", it) } }.toString())
            if (!new.renameTo(to)) throw IOException("That did not work")
        }
    }
    private const val NOTE = "mod.json"
    private const val ON = "on"
    private const val SWITCHED_OFF = "off"
    /** On its way into the game for the first time; and between on and off. */
    private const val NEW = "new"
    private const val GOING = "going"

    private fun above(exe: File, up: Int): File { var d = exe.parentFile!!; repeat(up) { d = d.parentFile!! }; return d }

    private fun read(home: File, exe: File): Added? = runCatching {
        val o = JSONObject(File(home, NOTE).readText())
        fun list(k: String) = o.getJSONArray(k).let { a -> (0 until a.length()).map { a.getString(it) } }
        val up = o.getInt("up"); val base = above(exe, up)
        Added(o.getString("name"), home, up, base, list("files").onEach { Archive.place(base, it) }, list("had").toSet(), list("dirs").onEach { Archive.place(base, it) },
            o.optString("state").ifEmpty { if (o.optBoolean("done")) ON else NEW }, o.optBoolean("together"), o.optJSONObject("nexus"))
    }.getOrNull()

    private fun all(exe: File): List<Added> = File(exe.parentFile, FOLDER).listFiles().orEmpty().filter { it.isDirectory && it.name.toIntOrNull() != null }.sortedBy { it.name.toInt() }.mapNotNull { read(it, exe) }

    /** What was added, the last one first. What was interrupted is taken back. */
    @Synchronized fun added(exe: File): List<Added> {
        for (a in all(exe)) if (a.state == NEW) runCatching { remove(exe, a) } else if (a.state == GOING) runCatching { take(exe, a, keep = true); a.write(state = SWITCHED_OFF) }
        val store = File(exe.parentFile, FOLDER)
        for (d in store.listFiles().orEmpty()) if (!File(d, NOTE).isFile && !File(d, "kept").exists()) runCatching { Wipe.folder(d, store) }
        return all(exe).filter { it.state == ON || it.state == SWITCHED_OFF }.reversed()
    }

    private val packs = setOf("zip", "7z", "rar")
    private val single = setOf("dll", "asi")

    /** How Nexus Mods names its files: name, number of the mod, version, time; the browser adds "(1)". The ending may be missing. */
    private val loaded = Regex("""^(.+?)-\d{1,7}-(?:(.+)-)?\d{10}(?: ?\(\d+\))?(?:\.(?:zip|7z|rar))?$""", RegexOption.IGNORE_CASE)

    /** Whether [f] can be added, as far as its name tells. */
    fun fits(f: File) = f.extension.lowercase().let { it in packs || it in single } || loaded.matches(f.name)

    /** What a file is called in the list. */
    internal fun title(f: File): String = loaded.find(f.name)?.let { m -> (m.groupValues[1].trim() + " " + m.groupValues[2].replace('-', '.')).trim() } ?: if (f.extension.lowercase() in packs) f.nameWithoutExtension else f.name

    private fun next(store: File) = File(store, "${(store.listFiles().orEmpty().mapNotNull { it.name.toIntOrNull() }.maxOrNull() ?: 0) + 1}")

    /** What may be said to the user as it is. */
    private class Plainly(message: String, cause: Throwable? = null) : IOException(message, cause)

    /** Brings in [from], an archive or a single file. The files it takes the place of are kept. */
    @Synchronized fun add(exe: File, from: File, name: String? = null, nexus: JSONObject? = null) {
        val top = exe.parentFile ?: throw IOException("That did not work")
        added(exe)
        val store = File(top, FOLDER)
        val home = next(store)
        try {
            if (!home.mkdirs()) throw IOException("That did not work")
            val raw = File(home, "raw").apply { mkdirs() }; val own = File(home, "files")
            // The file itself is asked, because its name may end in something else or in nothing.
            val kind = if (from.extension.lowercase() in single) null else Nexus.kind(from) ?: throw Plainly(NOT_READ)
            val packed = kind != null
            if (top.usableSpace < from.length() * (if (packed) 2 else 1) + SPARE) throw Plainly("Not enough space")
            if (kind != null) unpack(from, raw, kind) else from.copyTo(File(raw, from.name))
            val there = raw.walkTopDown().filter { it.isFile }.map { it.relativeTo(raw).path }.toList()
            if (there.any { it.lowercase().endsWith("fomod/moduleconfig.xml") }) throw Plainly("This mod comes with an installer of its own, which cannot run here yet")
            val (up, to) = places(there, exe) ?: throw Plainly(NOT_READ)
            val base = above(exe, up)
            val files = LinkedHashMap<String, File>()
            for ((r, t) in to) {
                // Names as they are written in the game's folder, whatever the mod writes.
                val p = proper(base, t)
                if (File(base, p).canonicalPath == from.canonicalPath) throw Plainly("It is there already")
                if (files.keys.none { it.equals(p, true) }) files[p] = File(raw, r)
            }
            for ((p, f) in files) File(own, p).let { it.parentFile!!.mkdirs(); rename(f, it) }
            Wipe.folder(raw, home)
            val a = Added(name ?: title(from), home, up, base, files.keys.toList(), emptySet(), emptyList(), NEW, false, nexus)
            put(a, NEW)
            read(home, exe)!!.write(state = ON)
        } catch (e: Exception) {
            read(home, exe)?.let { runCatching { remove(exe, it) } } ?: runCatching { Wipe.folder(home, store) }
            runCatching { if (store.list()?.isEmpty() == true) store.delete() }
            throw if (e is Plainly) e else IOException(if (e.message.orEmpty().let { "ENOSPC" in it || "No space" in it }) "Not enough space" else "That did not work", e)
        }
    }

    /** Puts its files into the game. Written down before anything there is touched. */
    private fun put(a: Added, state: String) {
        val files = a.files.filter { File(a.own, it).isFile }
        for (p in files) { outside(a.base, a.file(p)); if (a.file(p).isDirectory) throw IOException("That did not work") }
        a.write(had = files.filter { a.file(it).exists() }.toSet(), state = state,
            dirs = files.flatMap { p -> generateSequence(File(p).parentFile) { it.parentFile }.map { it.path } }.distinct().filter { !File(a.base, it).exists() })
        for (p in files) {
            val at = a.file(p)
            at.parentFile!!.mkdirs()
            if (at.exists()) File(a.kept, p).let { it.parentFile!!.mkdirs(); rename(at, it) }
            rename(File(a.own, p), at)
        }
    }

    /** [a] as it is now; switched on, its folder has another number. */
    private fun now(exe: File, a: Added): Added? = all(exe).let { l -> l.firstOrNull { it.home == a.home && it.files == a.files } ?: l.firstOrNull { it.name == a.name && it.files == a.files } }

    /** Uses an added mod or not. Switched on again it lies over all others. */
    @Synchronized fun turn(exe: File, mod: Added, on: Boolean, together: Boolean = false) {
        val a = now(exe, mod) ?: return
        if (a.on == on) return
        if (!on) { a.write(state = GOING); take(exe, a, keep = true); read(a.home, exe)!!.write(state = SWITCHED_OFF, together = together); return }
        val home = next(a.home.parentFile!!)
        if (!a.home.renameTo(home)) throw IOException("That did not work")
        val b = read(home, exe) ?: throw IOException("That did not work")
        try { put(b, GOING); read(home, exe)!!.write(state = ON, together = false) }
        catch (e: Exception) { runCatching { val c = read(home, exe)!!; if (c.state == GOING) { take(exe, c, keep = true); c.write(state = SWITCHED_OFF) } }; throw IOException("That did not work", e) }
    }

    /** Takes [a] out for good. An interrupted one can be done again. */
    @Synchronized fun remove(exe: File, mod: Added) {
        val a = now(exe, mod) ?: return
        if (a.state != SWITCHED_OFF) take(exe, a, keep = false)
        val store = a.home.parentFile!!
        Wipe.folder(a.home, store)
        if (store.list()?.isEmpty() == true) store.delete()
    }

    /** Its files leave the game, and what they had replaced comes back. [keep]: they stay in our folder. */
    private fun take(exe: File, a: Added, keep: Boolean) {
        val later = all(exe).filter { it.on && it.number > a.number && it.base == a.base }.toMutableList()
        fun away(f: File, p: String) { if (!f.isFile) return; val to = File(a.own, p); if (keep && !to.exists()) { to.parentFile!!.mkdirs(); rename(f, to) } else f.delete() }
        for (p in a.files) {
            val at = a.file(p); val kept = File(a.kept, p)
            outside(a.base, at)
            val n = later.indexOfFirst { p in it.files }
            if (n >= 0) {
                // A later one lies over it: what that one puts back is now what was there before this one.
                val its = File(later[n].kept, p)
                if (kept.isFile) { its.parentFile!!.mkdirs(); away(its, p); rename(kept, its) }
                else if (p !in a.had && p in later[n].had) { later[n].write(had = later[n].had - p); away(its, p); later[n] = read(later[n].home, exe) ?: throw IOException("That did not work") }
                continue
            }
            // Of a file the game had, nothing was replaced yet, or it is back already.
            if (p in a.had && !kept.isFile) continue
            // It has not left our folder: what lies in the game is not ours.
            if (a.on || a.state == NEW && !File(a.own, p).isFile || a.state == GOING && !File(a.own, p).isFile) for (f in listOf(at, File(at.path + OFF), File(at.path + ALL))) away(f, p)
            if (kept.isFile) rename(kept, at)
        }
        for (d in a.dirs.sortedByDescending { it.length }) {
            val f = File(a.base, d)
            if (f.isDirectory && !Files.isSymbolicLink(f.toPath()) && f.list()?.isEmpty() == true) { f.delete(); continue }
            // Another mod still uses this folder; it goes with that one.
            val n = later.indexOfFirst { l -> d !in l.dirs && l.files.any { it.startsWith("$d/") } }
            if (n >= 0) { later[n].write(dirs = later[n].dirs + d); later[n] = read(later[n].home, exe) ?: continue }
        }
    }

    private const val NOT_READ = "This archive cannot be read"
    private const val SPARE = 50_000_000L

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

    private fun unpack(from: File, to: File, kind: String) {
        if (kind != "zip") {
            try { Seven.all(from.path, to.path) } catch (e: IOException) { throw if (e.message == LOCKED) Plainly(LOCKED) else if ("os error 28" in e.message.orEmpty()) Plainly("Not enough space") else Plainly(NOT_READ, e) }
            return
        }
        // Older programs write names the way DOS did.
        val z = try { ZipFile(from) } catch (e: ZipException) { try { ZipFile(from, Charset.forName("ISO-8859-1")) } catch (_: Exception) { throw Plainly(NOT_READ, e) } }
        z.use {
            val all = z.entries().asSequence().filter { !it.isDirectory }.toList()
            val space = to.usableSpace
            if (space < all.sumOf { maxOf(0L, it.size) } + SPARE) throw Plainly("Not enough space")
            for (e in all) {
                val f = Archive.place(to, e.name.replace('\\', '/')) ?: continue
                f.parentFile!!.mkdirs()
                try { z.getInputStream(e).use { i -> f.outputStream().use { o -> i.copyTo(o, 1 shl 16) } } } catch (x: ZipException) { throw Plainly(NOT_READ, x) }
            }
        }
    }
    private const val LOCKED = "This archive has a password"

    private val notes = listOf("readme", "read me", "read_me", "read-me", "changelog", "license", "licence", "credits", "install", "instruction", "manual", "preview", "screenshot")
    /** What lies beside the files to tell people something is not for the game. Any other .txt may be a mod's settings. */
    internal fun isNote(name: String) = name.lowercase().let { n -> n.substringAfterLast('.') in setOf("md", "url", "pdf", "htm", "html", "rtf", "doc", "docx", "nfo") || n.substringAfterLast('.') in setOf("txt", "png", "jpg", "jpeg") && notes.any { it in n } }

    /** Folder names that belong to mods and are no mere wrapping. */
    private val meant = setOf("scripts", "plugins", "update", "mods", "mod", "~mods", "bepinex", "melonloader", "ue4ss", "reshade-shaders", "global", "data", "content", "paks", "archive", "r6", "red4ext", "engine", "textures", "meshes", "dlc", "lua", "natives", "reframework")
    /** Folders programs lie in, below the game's own. */
    private val programs = setOf("bin", "binaries", "x64", "x86", "win64", "win32", "win_x64", "wingdk", "retail", "release", "system", "exe")
    private val paks = setOf("pak", "ucas", "utoc", "sig")
    private val bethesda = setOf("textures", "meshes", "interface", "sound", "music", "strings", "seq", "video", "lodsettings", "materials", "skse", "f4se", "nvse", "obse", "sfse", "scripts", "source", "menus", "shaders", "shadersfx", "trees", "facegen", "mcm")

    /**
     * Where the unpacked [files] go: so many folders above the program, and for each file its place from there. Null: nothing
     * for a game in it. Mods are packed in many ways; most begin at the game's folder, some at the program's, and many have
     * a folder of their own around everything.
     */
    internal fun places(files: List<String>, exe: File): Pair<Int, Map<String, String>>? {
        val all = files.filter { !it.startsWith("__MACOSX/") && !it.endsWith(".DS_Store") && !it.equals("desktop.ini", true) }
        val top = exe.parentFile!!
        // The program's folder and those above it, up to the game's own.
        val roots = ArrayList<File>().apply { add(top) }
        while (roots.last().name.lowercase() in programs && roots.size < 5) { val d = roots.last(); roots += d.parentFile ?: break; if (d.name.equals("Binaries", true)) d.parentFile?.parentFile?.takeIf { it.at("Engine") != null }?.let { roots += it } }
        var cut = ""
        while (true) {
            val names = all.map { it to it.removePrefix(cut) }.let { l -> l.filter { '/' in it.second || !isNote(it.second) }.ifEmpty { l } }
            if (names.isEmpty()) return null
            fun begin(up: Int, into: String = "", flat: Boolean = false) = up to names.associate { (f, n) -> f to into + if (flat) n.substringAfterLast('/') else n }
            val folders = names.filter { '/' in it.second }.map { it.second.substringBefore('/') }.distinctBy { it.lowercase() }
            val single = names.filter { '/' !in it.second }.map { it.second }
            fun kind(n: String) = n.substringAfterLast('.', "").lowercase()
            // Unreal's packages.
            if (names.all { kind(it.second) in paks } && folders.none { it.equals("Content", true) }) (listOf(top) + unreal(top)).firstNotNullOfOrNull { d -> d.takeIf { it.parentFile?.name.equals("Binaries", true) }?.parentFile?.parentFile }?.let { game ->
                val p = game.at("Content")?.at("Paks")
                if (p != null) { val up = generateSequence(top) { it.parentFile }.take(5).indexOfFirst { p.path.startsWith(it.path + "/") }; return begin(up, p.relativeTo(above(exe, up)).path + "/~mods/", flat = true) }
            }
            // Skyrim, Fallout and their kind: everything belongs into Data.
            val data = top.at("Data")?.takeIf { d -> d.list().orEmpty().any { it.endsWith(".esm", true) } }
            if (data != null && folders.none { it.equals("Data", true) } && (single.any { kind(it) in setOf("esp", "esm", "esl", "bsa", "ba2") } || folders.any { it.lowercase() in bethesda })) return begin(0, data.name + "/")
            // It names a folder on the way to the program, or one the game has.
            for (i in 1 until roots.size) if (folders.any { it.equals(roots[i - 1].name, true) }) return begin(i)
            for ((i, d) in roots.withIndex()) if (folders.any { d.at(it)?.isDirectory == true }) return begin(i)
            if (exe.name.equals("witcher3.exe", true) && folders.any { it.startsWith("mod", true) } && single.isEmpty() && folders.none { it.equals("mods", true) }) return begin(roots.size - 1, "mods/")
            val bep = roots.withIndex().firstOrNull { it.value.at("BepInEx") != null }
            if (bep != null && folders.none { it.equals("BepInEx", true) }) {
                if (folders.any { it.lowercase() in setOf("plugins", "patchers", "config") }) return begin(bep.index, "BepInEx/")
                if (single.any { kind(it) == "dll" && it.lowercase().removeSuffix(".dll") !in libraries + drawing }) return begin(bep.index, "BepInEx/plugins/")
            }
            // Only wrapped.
            if (folders.size == 1 && single.isEmpty() && folders[0].lowercase() !in meant) { val more = cut + folders[0] + "/"; if (all.none { it.startsWith(more) }) return null; cut = more; continue }
            if (folders.isEmpty() && single.size == 1 && kind(single[0]) == "asi") (top.at("scripts") ?: top.at("plugins"))?.let { return begin(0, it.name + "/") }
            if (folders.isEmpty() && single.all { kind(it) == "dll" }) unreal(top).singleOrNull()?.let { return begin(0, it.relativeTo(top).path + "/") }
            // Folders alone begin at the game's own folder, single files belong beside the program.
            return begin(if (single.isEmpty()) roots.size - 1 else 0)
        }
    }
}
