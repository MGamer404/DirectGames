package com.directgames.stores

import com.directgames.core.GameEntry
import com.directgames.core.GameFinder
import com.directgames.core.Library
import com.directgames.core.Paths
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Folders of the user's laid out as Steam lays out a library: steamapps/common/<game>, with an appmanifest beside it. Games
 * DirectGames installs there can be used by other Steam clients, and games they have installed are found and listed.
 */
object SteamLibraries {
    /** What another program wrote about one game. */
    class Manifest(val file: File, val app: String, val name: String, val dir: String, val installed: Boolean, val build: String, val ours: Boolean)

    private const val MARK = "DirectGames"
    private val kept get() = File(Paths.files, "stores/steam-libraries.json")
    private fun read() = runCatching { JSONObject(kept.readText()) }.getOrDefault(JSONObject())
    private fun write(how: JSONObject.() -> Unit) { kept.apply { parentFile!!.mkdirs() }.writeText(read().apply(how).toString()) }

    fun folders(): List<File> = read().optJSONArray("folders")?.let { a -> (0 until a.length()).map { File(a.getString(it)) } }.orEmpty()

    /** Where the installer points first; null: the phone's own storage, as ever. */
    var usual: File?
        get() = read().optString("usual").takeIf { it.isNotEmpty() }?.let { File(it) }?.takeIf { it in folders() }
        set(v) = write { put("usual", v?.path.orEmpty()) }

    fun common(root: File) = File(root, "steamapps/common")

    /** The library of the user's whose common folder holds [dir] directly. */
    fun of(dir: File): File? = if (dir.name.isEmpty() || dir.name == "." || dir.name == "..") null else folders().firstOrNull { dir.parentFile?.path == common(it).path }

    /** A folder somebody picked inside a library means that library. */
    fun root(picked: File): File = when {
        picked.name.equals("common", true) && picked.parentFile?.name.equals("steamapps", true) -> picked.parentFile!!.parentFile!!
        picked.name.equals("steamapps", true) -> picked.parentFile!!
        else -> picked
    }

    /** Null, or why the folder cannot be one. */
    @Synchronized fun add(picked: File): String? {
        val root = root(picked)
        if (!root.isDirectory) return "That folder does not exist"
        if (root in folders()) return "This folder is there already"
        val can = runCatching { common(root).mkdirs(); File(common(root), ".directgames-test").run { writeText("x"); delete() } }.getOrDefault(false)
        if (!can) return "This folder cannot be written"
        write { put("folders", JSONArray((folders() + root).map { it.path })) }
        return null
    }

    @Synchronized fun remove(root: File) = write { put("folders", JSONArray((folders() - root).map { it.path })) }

    private fun value(text: String, key: String) = Regex("\"$key\"\\s+\"((?:[^\"\\\\]|\\\\.)*)\"", RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)?.replace("\\\"", "\"")?.replace("\\\\", "\\").orEmpty()

    fun manifests(root: File): List<Manifest> = File(root, "steamapps").listFiles().orEmpty().filter { it.name.startsWith("appmanifest_") && it.name.endsWith(".acf") && it.length() < 1_000_000 }.mapNotNull { f ->
        val text = runCatching { f.readText() }.getOrNull() ?: return@mapNotNull null
        val app = value(text, "appid")
        val dir = value(text, "installdir")
        // A name from a file never leads out of the library.
        if (app.toIntOrNull() == null || dir.isEmpty() || dir == "." || dir == ".." || '/' in dir || '\\' in dir) return@mapNotNull null
        Manifest(f, app, value(text, "name").ifEmpty { dir }, dir, (value(text, "StateFlags").toIntOrNull() ?: 0) and 4 != 0, value(text, "buildid"), value(text, MARK) == "1")
    }

    /** Whether any program's note says the folder is its game's. */
    fun claimed(dir: File) = of(dir)?.let { root -> manifests(root).any { it.dir.equals(dir.name, true) } } == true

    /** Whether the notes give the folder to another game than [app] as well. */
    fun shared(dir: File, app: String) = of(dir)?.let { root -> manifests(root).any { it.dir.equals(dir.name, true) && it.app != app } } == true

    /** The folder has been deleted: its note goes with it. */
    fun wiped(dir: File) { of(dir)?.let { root -> manifests(root).filter { it.dir.equals(dir.name, true) }.forEach { it.file.delete() } } }

    /** Not games: what Steam installs for the games' sake. */
    private fun tool(m: Manifest) = m.app == "228980" || Regex("(?i)^(proton\\b|steam linux runtime|steamworks common|steamvr|fex\\b)").containsMatchIn(m.name)

    private fun quoted(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    /** The note Steam would have written for a game DirectGames installed. */
    private fun note(root: File, game: GameEntry, dir: File) {
        val origin = game.origin ?: return
        val record = runCatching { JSONObject(File(dir, ".directgames.json").readText()) }.getOrNull() ?: return
        if (!record.optBoolean("done")) return
        val have = record.optJSONObject("have") ?: JSONObject()
        val lines = mutableListOf("appid" to origin.app, "Universe" to "1", "name" to record.optString("title").ifEmpty { game.name }, "StateFlags" to "4", "installdir" to dir.name,
            "buildid" to origin.version, MARK to "1")
        val depots = have.keys().asSequence().joinToString("") { d -> "\t\t${quoted(d)}\n\t\t{\n\t\t\t\"manifest\"\t\t${quoted(have.getString(d))}\n\t\t}\n" }
        File(root, "steamapps/appmanifest_${origin.app}.acf").writeText(
            "\"AppState\"\n{\n" + lines.joinToString("") { (k, v) -> "\t${quoted(k)}\t\t${quoted(v)}\n" } + "\t\"InstalledDepots\"\n\t{\n$depots\t}\n}\n",
        )
    }

    /**
     * Brings the list of games and the libraries' notes in step: notes for what was installed here, entries for what others
     * installed, and no entry for what has gone. Off the main thread; true when the list of games changed.
     */
    @Synchronized fun sync(): Boolean {
        var changed = false
        val games = Library.load()
        val there = folders().filter { it.isDirectory }
        for (root in there) runCatching {
            val notes = manifests(root)
            for (g in games) {
                if (g.origin?.store != StoreId.STEAM) continue
                val dir = g.origin.options["place"]?.let { File(it) } ?: continue
                if (of(dir) == root && dir.isDirectory && notes.none { it.app == g.origin.app }) note(root, g, dir)
            }
            for (m in notes) if (m.ours && !File(common(root), m.dir).isDirectory) m.file.delete()
            for (m in manifests(root)) {
                val dir = File(common(root), m.dir)
                if (!m.installed || tool(m) || !dir.isDirectory) continue
                if (Library.load().any { it.origin?.store == StoreId.STEAM && it.origin.app == m.app || it.exe.startsWith(dir.path + "/") }) continue
                // Nothing for Windows in it: a game for another system.
                val exe = GameFinder.main(dir) ?: continue
                val origin = Origin(StoreId.STEAM, m.app, m.build, mapOf("place" to dir.path, "found" to "on"))
                Library.put(GameEntry("own-steam-${m.app}", m.name, exe.path, steam = m.app.toInt(), origin = origin, added = System.currentTimeMillis()))
                changed = true
            }
        }.onFailure { android.util.Log.w("DirectGames", "library folder", it) }
        for (g in Library.load()) {
            if (g.origin?.options?.get("found") != "on") continue
            val dir = g.origin.options["place"]?.let { File(it) } ?: continue
            val root = of(dir)
            // A card that is out for a while takes nothing with it.
            if (root != null && (!root.isDirectory || dir.isDirectory)) continue
            runCatching { Library.remove(g, deleteSaves = false); changed = true }.onFailure { android.util.Log.w("DirectGames", "library folder", it) }
        }
        return changed
    }
}
