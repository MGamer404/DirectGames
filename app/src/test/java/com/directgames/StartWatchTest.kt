package com.directgames

import com.directgames.core.StartWatch
import org.junit.Assert.*
import org.junit.Test

/** When a start counts as failed. One look is one second. */
class StartWatchTest {
    /** The look at which it gives up, or null. Windows is up at [up], the game is there from [from] until before [to]; the time before [early] does not count. */
    private fun ends(up: Int, from: Int = Int.MAX_VALUE, to: Int = Int.MAX_VALUE, early: Int = 5, looks: Int = 300): Int? {
        val w = StartWatch()
        return (1..looks).firstOrNull { w.over(running = it in from until to, starting = it < up, early = it < early) }
    }

    @Test fun `a slow phone gets the time Windows needs there`() {
        // Rocket League on a Snapdragon 7+ Gen 3: Windows after 7 to 9 seconds, Steam some seconds later.
        assertNull(ends(up = 8, from = 13))
        assertNull(ends(up = 9, from = 16))
        assertNull(ends(up = 25, from = 70))
    }

    @Test fun `a game that never comes is noticed soon`() {
        assertEquals(14, ends(up = 2))
        assertEquals(26, ends(up = 9))
    }

    @Test fun `a game that was there and is gone ends after five seconds`() {
        assertEquals(44, ends(up = 9, from = 12, to = 40))
        assertEquals(44, ends(up = 2, from = 3, to = 40))
    }

    @Test fun `a short gap between a starter and the game is fine`() {
        val w = StartWatch()
        for (i in 1..100) assertFalse(w.over(running = i in 10..20 || i >= 25, starting = i < 8, early = i < 5))
    }

    @Test fun `it does not wait for ever for Windows`() {
        assertEquals(StartWatch.MOST + 9, ends(up = Int.MAX_VALUE))
    }
}
