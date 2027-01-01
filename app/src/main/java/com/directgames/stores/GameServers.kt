package com.directgames.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.directgames.core.GameEntry
import com.directgames.core.Settings
import com.directgames.play.Inputs
import com.directgames.play.Screen
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** A server that players run. [join]: where the game connects to, [at]: where it answers questions. */
data class GameServer(val at: String, val join: String, val name: String, val map: String, val players: Int, val bots: Int, val max: Int, /** Its time in milliseconds, 0 = not known. */ val ms: Int, val secure: Boolean) {
    /** Without bots, as the server says. What it says may be made up; that is the user's to judge, nothing is hidden for it. */
    val people get() = (players - bots).coerceAtLeast(0)
    val full get() = max in 1..players

    companion object {
        /** More than any of these games lets in. */
        const val MOST = 128

        fun of(o: JSONObject) = GameServer(o.getString("at"), o.optString("join").ifEmpty { o.getString("at") }, clean(o.optString("name")), o.optString("map"), o.optInt("players"), o.optInt("bots"), o.optInt("max"), o.optInt("ms"), o.optBoolean("secure"))

        /** Without the flames, skulls and boxes that are to draw the eye. */
        internal fun clean(name: String): String {
            val s = StringBuilder()
            var i = 0
            while (i < name.length) {
                val c = name.codePointAt(i); i += Character.charCount(c)
                when (Character.getType(c).toByte()) {
                    Character.OTHER_SYMBOL, Character.SURROGATE, Character.PRIVATE_USE, Character.UNASSIGNED, Character.FORMAT, Character.CONTROL, Character.MODIFIER_SYMBOL, Character.ENCLOSING_MARK, Character.NON_SPACING_MARK -> s.append(' ')
                    else -> s.appendCodePoint(c)
                }
            }
            return s.replace(Regex("\\s+"), " ").trim().trim('|', '-', ' ').ifEmpty { name.trim() }
        }
    }
}

enum class ServerFilter(val title: String) { ALL("All"), NEAR("Near me"), STARRED("Favorites"), HISTORY("History") }

/** Servers to come back to: they are there even when Steam's list does not have them at the moment. */
object KeptServers {
    private const val MOST = 40

    /** A game's kept servers, and when each was played on last (0 = only starred). */
    fun of(game: String): List<Pair<GameServer, Long>> = Settings.keptServers.objects().filter { it.optString("game") == game }.map { GameServer.of(it) to it.optLong("played") }
    fun played(game: String): Map<String, Long> = of(game).filter { it.second > 0 }.associate { it.first.join to it.second }

    /** Remembers it, as played on [now] or only for its star. */
    fun keep(game: String, s: GameServer, now: Long = 0) {
        val (same, others) = Settings.keptServers.objects().partition { it.optString("game") == game && it.optString("join") == s.join }
        val o = JSONObject().put("game", game).put("at", s.at).put("join", s.join).put("name", s.name).put("map", s.map).put("max", s.max).put("secure", s.secure).put("played", maxOf(now, same.firstOrNull()?.optLong("played") ?: 0))
        // The oldest go first; starred ones stay.
        val (own, rest) = (others + o).partition { it.optString("game") == game }
        val stars = Settings.servers
        val (starred, plain) = own.partition { "$game|${it.optString("join")}" in stars }
        Settings.keptServers = JSONArray(rest + starred + plain.filter { it.optLong("played") > 0 }.sortedByDescending { it.optLong("played") }.take(MOST))
    }
}

/** What is known of a game's servers while its page is open. */
class ServerList(val game: GameEntry, private val ask: (String, JSONObject) -> Any? = { w, a -> Shelf.store(StoreId.STEAM).ask(w, a, "") }) {
    var all by mutableStateOf<List<GameServer>?>(null); private set
    var wrong by mutableStateOf<String?>(null); private set
    var loading by mutableStateOf(false); private set

    /** Takes some seconds: the list first, then the times, a few servers after the other. Never on the main thread. */
    fun load(goOn: () -> Boolean = { true }) {
        if (loading) return
        loading = true; wrong = null
        try {
            val answer = ask("game_servers", JSONObject().put("app", game.origin!!.app).put("folder", Launch.place(game).path)) as JSONObject
            val list = answer.optJSONArray("servers").objects()
            android.util.Log.w("DirectGames", "servers of ${game.name}: ${answer.optJSONArray("asked")}, the first: ${list.firstOrNull()}")
            // Nobody can type a password here.
            val open = list.filter { !it.optBoolean("locked") }.map(GameServer::of).distinctBy { it.at }
            val there = open.map { it.at }.toSet()
            val kept = KeptServers.of(game.id).map { it.first }.filter { it.at !in there }
            var now = open.filter { it.max <= GameServer.MOST } + kept
            all = now
            for (part in (kept + order(now - kept.toSet())).take(360).chunked(60)) {
                if (!goOn()) return
                val said = ask("servers_now", JSONObject().put("at", JSONArray(part.map { it.at }))) as JSONObject
                android.util.Log.w("DirectGames", "servers: ${said.length()} of ${part.size} answer")
                // Who does not answer stays as Steam has it: the question may have got lost.
                now = now.mapNotNull { s -> val o = said.optJSONObject(s.at); if (o == null) s else if (o.optBoolean("locked")) null else s.copy(map = o.optString("map").ifEmpty { s.map }, players = o.optInt("players"), bots = o.optInt("bots"), max = o.optInt("max"), ms = o.optInt("ms").coerceAtLeast(1), secure = o.optBoolean("secure")) }
                all = now
            }
        } catch (e: StoreProblem) { wrong = e.message } catch (e: Exception) { android.util.Log.w("DirectGames", "servers", e); wrong = "No connection" } finally { loading = false }
    }

    companion object {
        /** Whether players of this game meet on servers of their own; then its page has a button for them. */
        fun has(g: GameEntry) = g.origin?.store == StoreId.STEAM && g.exe.isNotEmpty() && !g.mac && runCatching { Shelf.store(StoreId.STEAM).ask("has_servers", JSONObject().put("app", g.origin.app)) as? Boolean }.getOrNull() == true

        /** The best ones first: many people, and not far away. [room]: none that is full; [people]: none without people. Favorites and the history are shown whatever they are. */
        fun order(all: List<GameServer>, filter: ServerFilter = ServerFilter.ALL, starred: Set<String> = emptySet(), map: String? = null, room: Boolean = false, people: Boolean = false, /** When each was played on. */ played: Map<String, Long> = emptyMap()): List<GameServer> = all.filter { s ->
            (map == null || s.map == map) && when (filter) {
                ServerFilter.STARRED -> s.join in starred
                ServerFilter.HISTORY -> s.join in played
                else -> (filter != ServerFilter.NEAR || s.ms in 1..90) && !(room && s.full) && !(people && s.people == 0)
            }
        }.sortedWith(when (filter) {
            ServerFilter.HISTORY -> compareByDescending { played[it.join] }
            ServerFilter.NEAR -> compareBy<GameServer> { it.ms }.thenByDescending { it.people }
            else -> compareByDescending<GameServer> { it.people > 0 }.thenByDescending { it.people - (if (it.ms > 0) it.ms else 150) / 5 }.thenBy { it.name }
        })

        /** "workshop/125438255/de_dust2_xmas" -> "de_dust2_xmas", and the maps everyone knows by their names. */
        fun mapName(map: String): String = map.substringAfterLast('/').substringAfterLast('\\').let { known[it] ?: it }
        private val known = mapOf("de_dust2" to "Dust II", "de_mirage" to "Mirage", "de_inferno" to "Inferno", "de_nuke" to "Nuke", "de_train" to "Train", "de_cache" to "Cache", "de_overpass" to "Overpass", "de_vertigo" to "Vertigo", "de_ancient" to "Ancient", "de_anubis" to "Anubis", "de_cbble" to "Cobblestone", "de_tuscan" to "Tuscan", "cs_office" to "Office", "cs_italy" to "Italy", "cs_assault" to "Assault", "cs_militia" to "Militia", "cs_agency" to "Agency")

        /** The game's own picture of a map, or of the one it is a version of. */
        fun picture(folder: File, map: String): File? {
            val dir = folder.listFiles()?.map { File(it, "maps") }?.firstOrNull { it.isDirectory } ?: return null
            var n = map.substringAfterLast('/').lowercase()
            while (n.length > 3) { File(dir, "$n.jpg").takeIf { it.isFile }?.let { return it }; if ('_' !in n.substring(3)) return null; n = n.substringBeforeLast('_') }
            return null
        }
    }
}

/**
 * Starts a game on a server. Most take "+connect". The separate Counter-Strike: Global Offensive throws that away
 * ("Deferring connect command!"), and its menu hears no key but the one of its console: there the words lie ready in a
 * file of ours, and we open the console and say them in short, until the game notes that it has heard.
 */
object ServerJoin {
    private const val FILE = "directgames_join"
    private val address = Regex("\\d{1,3}(\\.\\d{1,3}){3}:\\d{1,5}")
    private fun shy(g: GameEntry) = g.origin?.app == "4465480"
    private fun home(g: GameEntry) = File(Launch.place(g), "csgo")

    /** [g] as it is started this time. */
    fun with(g: GameEntry, server: String): GameEntry {
        if (!address.matches(server)) return g
        tidy(g)
        // Without protection these servers would refuse.
        val own = g.arguments.replace(Regex("(^|\\s)-insecure(?=\\s|$)"), "").trim()
        if (!shy(g)) return g.copy(arguments = "$own +connect $server".trim())
        File(home(g), "cfg/$FILE.cfg").writeText("con_enable 1\nbind \"`\" \"toggleconsole\"\nalias dg \"echo DGJOINED; con_logfile \\\"\\\"; toggleconsole; connect $server\"\ncon_logfile \"$FILE.log\"\n")
        return g.copy(arguments = "$own +exec $FILE".trim())
    }

    /** Says it until the game has heard. [wait]: not now, the user is in our menu. */
    fun knock(g: GameEntry, goOn: () -> Boolean, wait: () -> Boolean, seconds: Int = 240) {
        if (!shy(g)) return
        val log = File(home(g), "$FILE.log")
        val end = System.currentTimeMillis() + seconds * 1000L
        while (goOn() && System.currentTimeMillis() < end) {
            Thread.sleep(700)
            if (wait() || Screen.stats().firstMs == 0L || !log.isFile) continue
            for (k in listOf(CONSOLE, D, G, ENTER)) { Inputs.press(k, true); Thread.sleep(40); Inputs.press(k, false); Thread.sleep(if (k == CONSOLE) 350 else 40) }
            repeat(6) { Thread.sleep(250); if (heard(log)) { tidy(g); return } }
        }
        tidy(g)
    }
    internal fun heard(log: File) = runCatching { "DGJOINED" in log.readText() }.getOrDefault(false)

    private fun tidy(g: GameEntry) { if (shy(g)) { File(home(g), "cfg/$FILE.cfg").delete(); File(home(g), "$FILE.log").delete() } }

    private val CONSOLE = 0x29
    private val D = 0x20
    private val G = 0x22
    private val ENTER = 0x1c
}
