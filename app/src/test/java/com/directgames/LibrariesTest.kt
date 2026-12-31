package com.directgames

import androidx.test.core.app.ApplicationProvider
import com.directgames.core.Library
import com.directgames.core.Paths
import com.directgames.stores.Downloads
import com.directgames.stores.SteamLibraries
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Steam library folders: what is found in them, what is written into them and, above all, what may be deleted there. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class LibrariesTest {
    @get:Rule val temp = TemporaryFolder()

    @Before fun start() {
        Paths.init(ApplicationProvider.getApplicationContext<android.app.Application>().apply { applicationInfo.nativeLibraryDir = "/tmp" })
        for (f in SteamLibraries.folders()) SteamLibraries.remove(f)
        for (g in Library.load()) Library.remove(g, deleteSaves = false)
    }

    private fun put(dir: File, path: String, text: String = path) = File(dir, path).apply { parentFile!!.mkdirs(); writeText(text) }

    /** As Steam writes it. */
    private fun note(root: File, app: Int, dir: String, name: String = dir, flags: Int = 4) =
        put(root, "steamapps/appmanifest_$app.acf", "\"AppState\"\n{\n\t\"appid\"\t\t\"$app\"\n\t\"name\"\t\t\"$name\"\n\t\"StateFlags\"\t\t\"$flags\"\n\t\"installdir\"\t\t\"$dir\"\n\t\"buildid\"\t\t\"7\"\n}\n")

    @Test fun `Steam's ratings are asked once, grouped by its words, and search finds by words`() {
        val get = com.directgames.stores.SteamRatings.get
        File(Paths.files, "stores/steam-ratings.json").delete(); com.directgames.stores.SteamRatings.forget()
        var asked = 0
        com.directgames.stores.SteamRatings.get = { asked++
            """{"response":{"store_items":[
              {"appid":1,"success":1,"reviews":{"summary_filtered":{"review_count":900,"percent_positive":97,"review_score_label":"Overwhelmingly Positive"}}},
              {"appid":2,"success":1,"reviews":{"summary_filtered":{"review_count":40,"percent_positive":100,"review_score_label":"Positive"}}},
              {"appid":3,"success":15}]}}""" }
        try {
            val r = com.directgames.stores.SteamRatings
            assertEquals(listOf("1", "2", "3"), r.missing(listOf("1", "2", "3", "x")))
            r.fetch(listOf("1", "2", "3"))
            assertEquals("Overwhelmingly Positive", r.group(r.of("1")))
            // Too few reviews to be ranked, though the score is known.
            assertNull(r.group(r.of("2"))); assertEquals(100, r.of("2")!!.percent)
            assertEquals(-1, r.of("3")!!.percent)
            assertTrue(r.missing(listOf("1", "2", "3")).isEmpty())
            assertEquals(listOf("1"), r.missing(listOf("1"), System.currentTimeMillis() + 31L * 24 * 3600_000))
            assertEquals(1, asked)
            assertTrue(r.matches("The Witcher® 3: Wild Hunt", "wild witcher 3"))
            assertTrue(r.matches("Pokémon", "pokemon"))
            assertFalse(r.matches("Portal 2", "portal 3"))
        } finally { com.directgames.stores.SteamRatings.get = get }
    }

    @Test fun `a shortcut opens only its own app, and stands beside it`() {
        val safe = { uri: String -> com.directgames.core.AndroidShortcuts.safe(uri, "a.b", "com.directgames.xmb") }
        assertEquals("a.b", safe("intent:#Intent;action=x.y;end")!!.`package`)
        assertNotNull(safe("intent:#Intent;component=a.b/.Game;S.rom=%2Fsdcard%2Fz.iso;end"))
        // Another app, another app behind a selector, and this app's own files.
        assertNull(safe("intent:#Intent;component=c.d/.Game;end"))
        assertNull(safe("intent:#Intent;action=x.y;SEL;component=c.d/.Game;end"))
        assertNull(safe("content://com.directgames.xmb.files/x#Intent;end"))
        // No right to any file is lent with it.
        assertEquals(0, safe("intent:#Intent;action=x.y;launchFlags=0x3;end")!!.flags and 3)

        val app = Library.add(com.directgames.core.AndroidGames.App("a.b", "Emulator", true))
        val one = Library.shortcut("a.b", "Zelda", "intent:#Intent;S.rom=zelda;end")
        assertEquals(one.id, Library.shortcut("a.b", "Zelda", "intent:#Intent;S.rom=zelda;end").id)
        assertNotEquals(app.id, one.id)
        assertEquals(app.id, Library.add(com.directgames.core.AndroidGames.App("a.b", "Emulator", true)).id)
        assertEquals("intent:#Intent;S.rom=zelda;end", Library.load().first { it.id == one.id }.shortcut)
    }

    @Test fun `a retro game's entry stays out of the library's games`() {
        Library.put(com.directgames.core.GameEntry("retro-x", "Zelda", "", retro = "x", lastPlayed = 5))
        assertTrue(Library.load().none { it.retro != null })
        assertEquals("x", Library.retro().single().retro)
        assertFalse(Library.retro().single().streamed)
        com.directgames.retro.RetroHome.hide("retro-x", 10)
        assertEquals(0L, Library.retro().single().lastPlayed); assertEquals(10L, Library.retro().single().added)
        // Adding and removing other games keeps it.
        val g = Library.add(com.directgames.core.AndroidGames.App("a.b", "Emulator", true))
        Library.remove(g, deleteSaves = false)
        assertEquals("retro-x", Library.retro().single().id)
    }

    @Test fun `another app's offline copy of Steam's library gives way to the game's own`() {
        val d = temp.newFolder("left")
        fun put(path: String, text: String) = File(d, path).apply { parentFile!!.mkdirs(); writeText(text) }
        val game = "MZ SteamAPI_Init"
        val copy = "MZ SteamAPI_Init steam_settings GSE Saves"
        put("steam_api64.dll", copy); put("steam_api64.dll.bak", game)
        // Left alone: no original beside it, a mod's file, and a .bak that is itself a copy.
        put("alone/steam_api.dll", copy)
        put("mod/steam_api.dll", "MZ SteamAPI_Init something else"); put("mod/steam_api.dll.bak", game)
        put("twice/steam_api.dll", copy); put("twice/steam_api.dll.bak", copy)
        com.directgames.stores.SteamLeftovers.putBack(d)
        com.directgames.stores.SteamLeftovers.putBack(d)
        fun read(path: String) = File(d, path).takeIf { it.isFile }?.readText()
        assertEquals(game, read("steam_api64.dll")); assertEquals(copy, read("steam_api64.dll.emulator")); assertNull(read("steam_api64.dll.bak"))
        assertEquals(copy, read("alone/steam_api.dll"))
        assertEquals("MZ SteamAPI_Init something else", read("mod/steam_api.dll")); assertEquals(game, read("mod/steam_api.dll.bak"))
        assertEquals(copy, read("twice/steam_api.dll")); assertEquals(copy, read("twice/steam_api.dll.bak"))
    }

    @Test fun `a folder inside a library means the library`() {
        val root = temp.newFolder("lib")
        File(root, "steamapps/common").mkdirs()
        assertNull(SteamLibraries.add(File(root, "steamapps/common")))
        assertEquals(listOf(root), SteamLibraries.folders())
        assertEquals("This folder is there already", SteamLibraries.add(File(root, "steamapps")))
        assertEquals("That folder does not exist", SteamLibraries.add(File(root, "nothing")))
    }

    @Test fun `what another client installed is listed, and goes when it goes`() {
        val root = temp.newFolder("lib")
        put(root, "steamapps/common/Portal/portal.exe")
        note(root, 400, "Portal")
        put(root, "steamapps/common/Half/half.exe")
        note(root, 70, "Half", flags = 1026)
        put(root, "steamapps/common/Proton 9/proton.exe")
        note(root, 2805730, "Proton 9", "Proton 9.0")
        // A name that leads out of the library is not believed.
        note(root, 5, "..")
        assertNull(SteamLibraries.add(root))
        assertTrue(SteamLibraries.sync())
        val g = Library.load().single()
        assertEquals("own-steam-400", g.id); assertEquals("Portal", g.name); assertEquals("on", g.origin!!.options["found"])
        assertEquals(File(root, "steamapps/common/Portal/portal.exe").path, g.exe)
        assertFalse(SteamLibraries.sync())
        File(root, "steamapps/common/Portal").deleteRecursively()
        assertTrue(SteamLibraries.sync())
        assertTrue(Library.load().isEmpty())
    }

    @Test fun `only a folder that is one game's alone is deleted, with its note`() {
        val root = temp.newFolder("lib")
        val game = File(root, "steamapps/common/Portal")
        put(game, "portal.exe")
        val mine = put(root, "steamapps/common/Other/other.exe")
        val kept = note(root, 400, "Portal")
        assertNull(SteamLibraries.add(root))
        SteamLibraries.sync()
        val g = Library.load().single()
        assertEquals(game, Downloads.ours(g))
        // Another game's note names the same folder: it stays.
        val second = note(root, 401, "Portal")
        assertNull(Downloads.ours(g))
        second.delete()
        Downloads.wipe(game)
        assertFalse(game.exists()); assertFalse(kept.exists()); assertTrue(mine.exists())
    }

    @Test fun `a game installed here gets Steam's note, which goes with the folder`() {
        val root = temp.newFolder("lib")
        assertNull(SteamLibraries.add(root))
        val game = File(root, "steamapps/common/Portal")
        put(game, "portal.exe")
        put(game, ".directgames.json", """{"done":true,"title":"Portal","have":{"401":"123"}}""")
        Library.put(com.directgames.core.GameEntry("own-steam-400", "Portal", File(game, "portal.exe").path,
            origin = com.directgames.stores.Origin(com.directgames.stores.StoreId.STEAM, "400", "7", mapOf("place" to game.path))))
        SteamLibraries.sync()
        val m = SteamLibraries.manifests(root).single()
        assertEquals("400", m.app); assertEquals("Portal", m.dir); assertTrue(m.installed); assertTrue(m.ours); assertEquals("7", m.build)
        game.deleteRecursively()
        SteamLibraries.sync()
        assertTrue(SteamLibraries.manifests(root).isEmpty())
    }
}
