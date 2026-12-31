package com.directgames.stores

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
    internal var swap: (JSONObject) -> Unit = { Shelf.store(StoreId.STEAM).ask("switch", JSONObject().put("to", it)) }
    internal var saved = Vault("steam-accounts")

    private fun id(of: JSONObject) = if (of.optString("token").isEmpty()) "" else of.optString("id")
    private fun name(of: JSONObject) = listOf(of.optString("persona"), of.optString("name")).firstOrNull { it.isNotEmpty() } ?: "Steam"
    private fun games(id: String) = File(Paths.files, "stores/steam-games-$id.json")
    private val inUse get() = File(Paths.files, "stores/steam-games.json")

    /** The account in use; empty when nobody is signed in. */
    fun current(): String = runCatching { id(kept()) }.getOrDefault("")

    fun list(): List<Account> {
        remember()
        val all = saved.read()
        return all.keys().asSequence().map { Account(it, name(all.getJSONObject(it))) }.sortedBy { it.name.lowercase() }.toList()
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
        if (was.isNotEmpty() && inUse.isFile) inUse.copyTo(games(was), overwrite = true)
        val to = id?.let { saved.read().optJSONObject(it) }?.let { JSONObject(it.toString()) } ?: JSONObject()
        // Which of Steam's servers to use is the phone's choice, not the account's.
        if (now.has("place") && !to.has("place")) to.put("place", now.get("place"))
        swap(to)
        inUse.delete()
        if (id != null && games(id).isFile) games(id).copyTo(inUse, overwrite = true)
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

    /** Whose game this is, when it is not the account in use but another kept one. */
    fun otherOwner(app: String): Account? {
        if (Shelf.owned[StoreId.STEAM]?.any { it.app == app } == true) return null
        val mine = current()
        return list().firstOrNull { it.id != mine && has(games(it.id), app) }
    }
}
