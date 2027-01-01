package com.directgames.core

import android.view.InputDevice
import com.directgames.play.Layout
import com.directgames.play.PadMap
import com.directgames.play.Pads
import com.directgames.stores.StoreId

/** Games that know no controllers: once, before such a game starts, the app offers the buttons as keys. */
object PadAsk {
    private const val ASKED = "keysAsked"

    /** What would be set for [g]; null: nothing to ask. */
    fun offer(g: GameEntry, info: Details.Info? = runCatching { Details.known(g, null)?.info }.getOrNull()): PadMap? =
        if (g.exe.isEmpty() || g.mac || g.app != null || "padKeys" in g.controls || g.controls[ASKED] == true || Settings.padKeys.isNotEmpty() || !Settings.askKeys || keyboard() || speaks(g)) null
        // A store that says nothing about controllers, although it knows the game.
        else PadMap.made(g.exe) ?: PadMap.KEYS.takeIf { certain(g) && info != null && info.controller == null && info.genre != null }

    /** Steam's page does not say it, but the game brings its own list of what controllers do, and gets them through Steam (Counter-Strike: Global Offensive; steam_start.rs). */
    private fun speaks(g: GameEntry) = g.origin?.store == StoreId.STEAM && g.origin.options["input"] != "off" &&
        com.directgames.stores.Launch.place(g).listFiles().orEmpty().any { java.io.File(it, "cfg/controller_config/steam_input_manifest.vdf").isFile }

    /** Its page is really its own, and Steam's or GOG's: only they tell about controllers. A number found by the name counts only where the names are the same. */
    private fun certain(g: GameEntry) = g.origin?.store == StoreId.STEAM || g.origin?.store == StoreId.GOG ||
        g.origin?.store != StoreId.XBOX && g.steam != null && GameNames.key(g.title ?: "") == GameNames.key(g.name)

    /** [map] null: the game starts as it is. Either way it is not asked again. */
    fun answer(g: GameEntry, map: PadMap?): GameEntry {
        val controls = g.controls + (ASKED to true) + if (map != null) mapOf("padKeys" to map.toString()) else emptyMap()
        // By touch the same keys, with their names on the buttons.
        val next = g.copy(controls = controls, layout = if (map != null && g.layout == null && !here()) Layout.KEYS else g.layout)
        Library.change(g.id) { it.copy(controls = next.controls, layout = next.layout) }
        return next
    }

    /** For the next start: what the store says about the game, if nobody has looked yet. */
    fun look(g: GameEntry) {
        if (g.exe.isEmpty() || g.mac || g.app != null || PadMap.made(g.exe) != null || !certain(g) || "padKeys" in g.controls || g.controls[ASKED] == true || Details.known(g, null) != null) return
        runCatching { Details.load(g, null) }
    }

    /** Who has a real keyboard there plays with that. */
    private fun keyboard() = InputDevice.getDeviceIds().any { InputDevice.getDevice(it)?.let { d -> !d.isVirtual && d.isExternal && d.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC && !Pads.isPad(d) } == true }

    private fun here() = InputDevice.getDeviceIds().any { Pads.isPad(InputDevice.getDevice(it)) }
}
