package com.directgames.core

/**
 * Decides when a start has failed or a game has ended, for Wine's desktop stays open without one. Asked once a second.
 *
 * Windows takes two seconds to come up on a fast phone and ten on a slow one, most of all the Wine for Linux that
 * Easy Anti-Cheat needs. So nothing is missed before it is up, and then the game gets twice as long as
 * Windows took. Better a little late with the bad news than a slow phone that never gets to play.
 */
class StartWatch {
    private var looks = 0
    private var up = 0
    private var seen = false
    private var quiet = 0

    /** [running]: the game or a window is there; [starting]: Windows itself is not up yet; [early]: too soon to tell. */
    fun over(running: Boolean, starting: Boolean, early: Boolean): Boolean {
        looks++
        if (running) seen = true
        if (up == 0 && (seen || !starting)) up = looks
        quiet = if (early || running || up == 0 && looks < MOST) 0 else quiet + 1
        return quiet >= if (seen) GONE else maxOf(LEAST, 2 * up)
    }

    /** For the log. */
    override fun toString() = "looks $looks, Windows up at $up, game seen $seen"

    companion object {
        /** A game that was there is gone after this many looks without it. */
        private const val GONE = 5
        /** One that has not come yet gets at least this many. */
        private const val LEAST = 10
        /** Windows is given up on after this many looks. */
        const val MOST = 120
    }
}
