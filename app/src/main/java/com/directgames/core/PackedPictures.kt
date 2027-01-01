package com.directgames.core

import android.os.Build

/**
 * How an Adreno 740 (Snapdragon 8 Gen 2) lays out compressed pictures depends on the phone's own driver: newer ones
 * do it another way than Turnip does by itself. Where the two do not agree, a picture that one hands to the other
 * flickers in blocks. Turnip is told here, for the games and, in the app's own process, for upscaling, effects and
 * frame generation, which read the games' pictures.
 *
 * Which phones need it was found out for DroidDeck (gpu/TpUbwcHint.kt, GPL-3.0).
 */
object PackedPictures {
    const val NAME = "FD_DEV_FEATURES"
    const val NEW = "enable_tp_ubwc_flag_hint=1"

    /** [vulkan]: "512.676.76"; [gl]: "OpenGL ES 3.2 V@0676.76.1 (...)". Null: Turnip's own way is right, or nothing is known. */
    internal fun of(model: Int, vulkan: String?, gl: String, samsung: Boolean): String? {
        if (model != 740) return null
        if (samsung) return NEW
        val v = vulkan?.split('.')?.let { p -> (p.getOrNull(1)?.toIntOrNull() ?: return null) to (p.getOrNull(2)?.toIntOrNull() ?: 0) } ?: return null
        val g = Regex("""V@0*(\d+)\.(\d+)""").find(gl)?.let { it.groupValues[1].toInt() to it.groupValues[2].toInt() }
        // Xiaomi's says 512.676.1 for 676.76; OpenGL's word counts where both are of one branch.
        val (branch, patch) = if (g != null && g.first == v.first) g else v
        return NEW.takeIf { branch >= 700 || branch == 676 && patch >= 76 }
    }

    private val own: String? by lazy {
        val p = Phone.current
        if (p.model != 740 || p.family != Phone.Family.ADRENO) null
        else of(p.model, DeviceInfo.driverVersion, p.gl, Build.MANUFACTURER.equals("samsung", true)).also { android.util.Log.i("DirectGames", "packed pictures: ${it ?: "as usual"} (${DeviceInfo.driverVersion}, ${p.gl})") }
    }

    /** For the environment of a game. */
    fun environment(): Map<String, String> = own?.let { mapOf(NAME to it) } ?: emptyMap()

    /** For this process, before it opens a driver. What the user has written for [game] or for all games counts more. */
    fun here(game: GameEntry? = null) {
        val v = Runner.variables(Settings.variables, game?.variables.orEmpty())[NAME] ?: own ?: return
        runCatching { android.system.Os.setenv(NAME, v, true) }
    }
}
