package com.directgames.stores

import com.directgames.core.BattlEye
import com.directgames.core.GameEntry
import com.directgames.core.Paths
import com.directgames.play.PlayService
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * The Steam accounts the phone keeps a sign-in for. The engine holds one at a time; switching hands it another and puts the
 * one that goes here, encrypted like every sign-in. Each account keeps its own list of games.
 */
object SteamAccounts {
    class Account(val id: String, val name: String)

    /** The engine's sign-in as it lies on the phone, and its part in a switch. Tests put their own here. */
    internal var kept: () -> JSONObject = { Vault("steam").read() }
    internal var swap: (JSONObject) -> JSONObject? = { Shelf.store(StoreId.STEAM).ask("switch", JSONObject().put("to", it)) as? JSONObject }
    internal var saved = Vault("steam-accounts")
    /** Game by game, whom Goldberg named at its first start. */
    internal var named = Vault("steam-goldberg")

    /** Goes up whenever the account in use changes; a game list on its way from another one can tell it is stale. */
    var generation = 0L; private set

    private fun id(of: JSONObject) = if (of.optString("token").isEmpty()) "" else of.optString("id")
    private fun name(of: JSONObject) = listOf(of.optString("persona"), of.optString("name")).firstOrNull { it.isNotEmpty() } ?: "Steam"
    private fun games(id: String) = File(Paths.files, "stores/steam-games-$id.json")
    private val inUse get() = File(Paths.files, "stores/steam-games.json")

    /** Tells that another sign-in, sign-out or switch has taken effect. */
    @Synchronized internal fun changed() { generation++ }

    /** Writes the games of [id], the account in use; call under the lock after checking it still is. */
    internal fun writeGames(id: String, text: String) {
        games(id).apply { parentFile!!.mkdirs() }.writeText(text)
        inUse.apply { parentFile!!.mkdirs() }.writeText(text)
    }

    /** The account in use; empty when nobody is signed in. */
    fun current(): String = runCatching { id(kept()) }.getOrDefault("")

    fun list(): List<Account> {
        remember()
        val all = saved.read()
        // In the order they were added: "the first account that has a game" goes by it.
        return all.keys().asSequence().map { Account(it, name(all.getJSONObject(it))) }.toList()
    }

    /** Keeps the account in use: after a sign-in, and before it goes, as Steam may have given it a new token. */
    @Synchronized fun remember() {
        val now = runCatching { kept() }.getOrNull() ?: return
        val id = id(now)
        if (id.isNotEmpty()) saved.write(JSONObject(saved.read().toString()).put(id, JSONObject(now.toString())))
    }

    /** A download or a running game holds on to its account. */
    fun busy() = PlayService.on || Shelf.steam == "game" ||
        Downloads.items.any { it.game.store == StoreId.STEAM && (it.state == Downloads.State.LOADING || it.state == Downloads.State.WAITING) }

    /** Puts [id] in use, or nobody so that another can sign in. Off the main thread. */
    @Synchronized fun use(id: String?) {
        remember()
        val now = kept()
        val was = id(now)
        val to = id?.let { saved.read().optJSONObject(it) }?.let { JSONObject(it.toString()) } ?: JSONObject()
        // Which of Steam's servers to use is the phone's choice, not the account's.
        if (now.has("place") && !to.has("place")) to.put("place", now.get("place"))
        // The engine gives back the one that goes as it had it last: a renewed token is not missed.
        val left = swap(to)
        if (left != null && id(left).isNotEmpty()) saved.write(JSONObject(saved.read().toString()).put(id(left), JSONObject(left.toString())))
        if (was.isNotEmpty() && inUse.isFile) inUse.copyTo(games(was), overwrite = true)
        inUse.delete()
        if (id != null && games(id).isFile) games(id).copyTo(inUse, overwrite = true)
        generation++
        Shelf.switched(StoreId.STEAM)
    }

    /** Forgets one account; the one in use is signed out. */
    @Synchronized fun remove(id: String) {
        if (id == current()) Shelf.signOut(StoreId.STEAM) else forget(id)
    }

    @Synchronized internal fun forget(id: String) {
        val all = JSONObject(saved.read().toString())
        all.remove(id)
        saved.write(all)
        games(id).delete()
    }

    private fun has(list: File, app: String) = runCatching { JSONArray(list.readText()).let { all -> (0 until all.length()).any { all.getJSONObject(it).optString("app") == app } } }.getOrDefault(false)

    /**
     * The number and name Goldberg writes for a game: the first added account that has it, else the one in use; both empty
     * for Goldberg's own. Settled at the game's first start and kept, as saves may be named after it.
     */
    @Synchronized fun goldberg(app: String): Pair<String, String> {
        named.read().optJSONObject(app)?.let { return it.optString("id") to it.optString("name") }
        remember()
        val mine = current()
        val all = saved.read()
        val id = all.keys().asSequence().firstOrNull { if (it == mine) Shelf.owned[StoreId.STEAM].orEmpty().any { o -> o.app == app } else has(games(it), app) } ?: mine
        val name = all.optJSONObject(id)?.optString("name").orEmpty()
        named.write(JSONObject(named.read().toString()).put(app, JSONObject().put("id", id).put("name", name)))
        return id to name
    }

    /** Only SteamLite signs in to Steam and so needs the account that has the game; Goldberg and the game's own program need none. */
    fun lite(game: GameEntry, /** What was just chosen; null: what the game keeps. */ how: String? = null, battleye: Boolean? = null): Boolean {
        if (game.origin?.store != StoreId.STEAM) return false
        if (battleye == true && BattlEye.splits(game)) return true
        return (how ?: BattlEye.with(game).origin?.options?.get("start")) == "lite"
    }

    /** What is to be said before SteamLite starts a game: [owner] is another kept account that has it, null when none does. */
    class Borrow(val owner: Account?)

    /** Null when nothing is to be said. */
    fun whose(app: String): Borrow? {
        val have = Shelf.owned[StoreId.STEAM].orEmpty()
        if (have.any { it.app == app }) return null
        val mine = current()
        val others = list().filter { it.id != mine }
        others.firstOrNull { has(games(it.id), app) }?.let { return Borrow(it) }
        // "Nobody has it" only when the list in use is known, or nobody is signed in though accounts are kept.
        return if (if (mine.isEmpty()) others.isNotEmpty() else have.isNotEmpty()) Borrow(null) else null
    }
}
