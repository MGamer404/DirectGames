package com.directgames.play

/**
 * What a real controller's buttons do instead of their own work, for games that only know a keyboard and a
 * mouse. Both sides are numbers of [Act]: a button, a trigger, or one direction of a stick or the D-pad on the
 * left; up to four keys, mouse buttons or other buttons of the controller on the right. What is not named
 * stays the controller's.
 */
class PadMap(val acts: Map<Int, List<Int>>) {
    val empty get() = acts.isEmpty()

    /** [to] empty: [from] is the controller's again. */
    fun with(from: Int, to: List<Int>) = PadMap(if (to.isEmpty() || to == listOf(from)) acts - from else acts + (from to to))

    /** As it is kept in the settings, with the names layouts use: "GAMEPAD_BUTTON_A=KEY_CTRL_L+KEY_C;…". */
    override fun toString() = sources.filter { it in acts }.joinToString(";") { from -> Names.file(from) + "=" + acts.getValue(from).joinToString("+") { Names.file(it) } }
    override fun equals(other: Any?) = other is PadMap && other.acts == acts
    override fun hashCode() = acts.hashCode()

    companion object {
        /** Everything that can be given other work, in the order it is shown. */
        val sources: List<Int> = Names.pad.map { it.act }
        val NONE = PadMap(emptyMap())

        /** What we do not know is left out. */
        fun of(text: String): PadMap = if (text.isEmpty()) NONE else PadMap(text.split(';').mapNotNull { line ->
            val from = Names.act(line.substringBefore('=')).takeIf { it in sources } ?: return@mapNotNull null
            val to = line.substringAfter('=', "").split('+').map { Names.act(it) }.filter { it != 0 }.distinct().take(4)
            if (to.isEmpty()) null else from to to
        }.toMap())

        private fun four(from: Int, to: List<Int>) = to.mapIndexed { i, a -> from + i to listOf(a) }
        private fun of(vararg buttons: Pair<Int, Int>) = buttons.map { (b, k) -> (Act.PAD or b) to listOf(k) }

        /** Walking with W A S D, the mouse on the right stick: as the on-screen keys (keyControls). */
        val KEYS = PadMap((four(Act.STICK_L, Act.WASD) + four(Act.STICK_R, Act.four(Act.MOVE)) + four(Act.CROSS, Act.ARROWS) +
            // Space, E, R, F; Q, G; Tab, Esc; Shift, Ctrl; the triggers are the mouse's buttons.
            of(0 to 0x39, 1 to 0x12, 2 to 0x13, 3 to 0x21, 4 to 0x10, 5 to 0x22, 6 to 0x0f, 7 to 0x01, 8 to 0x2a, 9 to 0x1d, 0x10 to Act.RIGHT, 0x11 to Act.LEFT)).toMap())
        /** Older games: the arrows on D-pad and left stick, and the keys such games use beside them. */
        val ARROWS = PadMap((four(Act.STICK_L, Act.ARROWS) + four(Act.CROSS, Act.ARROWS) + four(Act.STICK_R, Act.four(Act.MOVE)) +
            // Enter, Esc, Ctrl, Space; Shift, Alt; Tab, Enter; the triggers are the mouse's buttons.
            of(0 to 0x1c, 1 to 0x01, 2 to 0x1d, 3 to 0x39, 4 to 0x2a, 5 to 0x38, 6 to 0x0f, 7 to 0x1c, 0x10 to Act.RIGHT, 0x11 to Act.LEFT)).toMap())

        /**
         * Star Wars: Knights of the Old Republic 1 and 2, after the list of keys in the game (keymap.2da). Left stick: W, S, and Z, C to the
         * sides; the arrows beside them steer in its races. Right stick: the pointer with the right mouse button,
         * which turns the camera; at the edge of the screen the pointer alone would turn it without end.
         */
        private val KOTOR = PadMap((listOf(0x11 to 0x148, 0x2e to 0x14d, 0x1f to 0x150, 0x2c to 0x14b).mapIndexed { i, (k, a) -> Act.STICK_L + i to listOf(k, a) } +
            Act.four(Act.MOVE).mapIndexed { i, a -> Act.STICK_R + i to listOf(Act.RIGHT, a) } +
            // Up and down move the choice in talks and menus. Left, X and right: the first, second and third action of the target.
            listOf(Act.CROSS to listOf(0x148), Act.CROSS + 1 to listOf(0x04, 0x14d), Act.CROSS + 2 to listOf(0x150), Act.CROSS + 3 to listOf(0x02, 0x14b)) +
            // A uses or attacks (R) and says yes (Enter); Esc, 2, Space pauses; Q, E the target before and after; Tab the next of the party, M the map; Caps Lock looks around, 5 heals; L2, R2 the mouse.
            (Act.PAD to listOf(0x13, 0x1c)) + of(1 to 0x01, 2 to 0x03, 3 to 0x39, 4 to 0x10, 5 to 0x12, 6 to 0x0f, 7 to 0x32, 8 to 0x3a, 9 to 0x06, 0x10 to Act.RIGHT, 0x11 to Act.LEFT)).toMap())
        private val games = mapOf("swkotor" to KOTOR, "swkotor2" to KOTOR)

        /** Made for the one game whose program this is; null = there is none. */
        fun made(exe: String?): PadMap? = exe?.let { games[it.substringAfterLast('/').substringBeforeLast('.').lowercase()] }
    }
}
