package com.directgames.core

import org.json.JSONArray
import org.json.JSONObject

/** The televisions with DirectGames-TV this device has met, and what the user wants of each. */
object Tvs {
    /** [id]: what the television calls itself by, whatever its name is. [most]: megabits a second, 0 = as it goes. */
    data class Tv(
        val id: String, val name: String, val host: String, val own: String = "", val seen: Long = 0, val size: Int = 1080, val most: Int = 0,
        /** "tv", "here" or "both". */ val sound: String = "tv", /** The controllers there are players of their own; else the first one plays together with this device. */ val apart: Boolean = false,
        /** What this device shows meanwhile: "pad", "numbers" or "menu". */ val panel: String = "pad", val numbers: Boolean = false, /** It stays connected when the app is closed. */ val auto: Boolean = true,
        /** All that this device shows, its menus too, and not only the game. */ val same: Boolean = false,
        /** The TV page shows small and live what runs there. */ val live: Boolean = true,
    ) {
        val title get() = own.ifEmpty { name }
        fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("host", host).put("own", own).put("seen", seen).put("size", size).put("most", most).put("sound", sound).put("apart", apart).put("panel", panel).put("numbers", numbers).put("auto", auto).put("same", same).put("live", live)
        companion object {
            fun from(o: JSONObject) = Tv(o.getString("id"), o.optString("name"), o.optString("host"), o.optString("own"), o.optLong("seen"), o.optInt("size", 1080), o.optInt("most"), o.optString("sound", "tv"), o.optBoolean("apart"), o.optString("panel", "pad"), o.optBoolean("numbers"), o.optBoolean("auto", true), o.optBoolean("same"), o.optBoolean("live", true))
        }
    }

    fun read(text: String): List<Tv> = runCatching { JSONArray(text).let { a -> (0 until a.length()).map { Tv.from(a.getJSONObject(it)) } } }.getOrDefault(emptyList())
    val all: List<Tv> get() = read(Settings.tvs)
    fun of(id: String?): Tv? = all.firstOrNull { it.id == id }
    private fun keep(l: List<Tv>) { Settings.tvs = JSONArray(l.map { it.toJson() }).toString() }
    @Synchronized fun change(id: String, how: (Tv) -> Tv) = keep(all.map { if (it.id == id) how(it) else it })
    @Synchronized fun forget(id: String) { keep(all.filter { it.id != id }); if (chosen == id) chosen = null }
    /** It is there now. Written down only when something is new, or an hour has gone. */
    @Synchronized fun meet(id: String, name: String, host: String, now: Long = System.currentTimeMillis()) {
        val was = of(id)
        if (was == null) keep(all + Tv(id, name, host, seen = now)) else if (was.name != name || was.host != host || now - was.seen > 3_600_000) change(id) { it.copy(name = name, host = host, seen = now) }
    }

    /** The one games are shown on. */
    var chosen: String?
        get() = Settings.tv
        set(v) { Settings.tv = v }
    /** The app is opened anew. */
    fun fresh() { if (of(chosen)?.auto == false) chosen = null }
}
