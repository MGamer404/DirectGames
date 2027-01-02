package com.directgames

import com.directgames.core.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** The driver and the anti-cheat package we recommend, from the list online. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class RecommendedTest {
    private val ours = "https://github.com/The412Banner/Banners-Turnip/releases/download/"
    private val snapdragon = Phone("Adreno (TM) 830")

    @Before fun clean() {
        Paths.init(RuntimeEnvironment.getApplication().apply { applicationInfo.nativeLibraryDir = "/tmp" })
        Wipe.folder(Paths.components)
        part("Banners A", """{"name":"Banners A","ours":true}""")
    }

    private fun elf(mark: Int) = ByteArray(64).also { it[0] = 0x7f; it[1] = 'E'.code.toByte(); it[4] = 2; it[18] = 183.toByte(); it[40] = mark.toByte() }
    private fun part(name: String, info: String) = File(Paths.components, "driver/" + name.replace(' ', '-')).apply { mkdirs(); File(this, "part.json").writeText(info); File(this, "libvulkan_freedreno.so").writeBytes(elf(0)) }
    private fun zip(mark: Int) = ByteArrayOutputStream().also { o -> ZipOutputStream(o).use { z -> z.putNextEntry(ZipEntry("libvulkan_freedreno.so")); z.write(elf(mark)); z.closeEntry(); z.putNextEntry(ZipEntry("meta.json")); z.write("""{"name":"x","libraryName":"libvulkan_freedreno.so"}""".toByteArray()); z.closeEntry() } }.toByteArray()
    private fun sum(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private fun entry(name: String, file: ByteArray, app: Int = 45, url: String = ours + "x/$name.zip") = JSONObject().put("name", name).put("app", app).put("url", url).put("bytes", file.size).put("sha256", sum(file))
    private fun take(o: JSONObject, file: ByteArray?, app: Int = 45) = Recommended.take(o.toString(), app) { (file ?: throw IOException("nothing is to be fetched")).inputStream() }
    private fun used() = Components.recommended(PartType.DRIVER, snapdragon)?.name

    @Test fun `a new driver comes by itself and goes again`() {
        assertEquals("Banners A", used())
        val b = zip(1); take(JSONObject().put("driver", entry("Banners B", b)), b)
        assertEquals("Banners B", used())
        // Known already: nothing is fetched.
        take(JSONObject().put("driver", entry("Banners B", b)), null); assertEquals("Banners B", used())
        // A later one; the one before stays as the way back, an older one does not.
        val c = zip(2); take(JSONObject().put("driver", entry("Banners C", c)), c); assertEquals("Banners C", used())
        val d = zip(3); take(JSONObject().put("driver", entry("Banners D", d)), d); assertEquals("Banners D", used())
        assertEquals(setOf("Banners A", "Banners C", "Banners D"), Components.list(PartType.DRIVER).map { it.name }.toSet())
        take(JSONObject().put("driver", entry("Banners C", c)), null); assertEquals("Banners C", used())
        // The list names the app's own again, or nothing.
        take(JSONObject().put("driver", entry("Banners A", c)), null); assertEquals("Banners A", used())
        take(JSONObject(), null); assertEquals("Banners A", used())
        // Another choice of the user counts more.
        take(JSONObject().put("driver", entry("Banners D", d)), d)
        assertEquals("Banners A", Components.chosen(PartType.DRIVER, "Banners A", phoneDriver = false)?.name)
    }

    @Test fun `only a driver that has just come and is used is news`() {
        val b = zip(1); val c = zip(2)
        fun said() = Recommended.news.also { Recommended.news = null }
        try {
            said(); take(JSONObject().put("driver", entry("Banners B", b)), b); assertEquals("Banners B", said())
            take(JSONObject().put("driver", entry("Banners B", b)), null); assertNull(said())
            assertThrows(IOException::class.java) { take(JSONObject().put("driver", entry("Banners C", c)), b) }; assertNull(said())
            // The user's own choice stays, so nothing changes for the games.
            Settings.setPart(PartType.DRIVER, "Banners A"); take(JSONObject().put("driver", entry("Banners C", c)), c); assertNull(said())
            // Chosen once and gone: games use ours.
            Settings.setPart(PartType.DRIVER, "Banners 0"); take(JSONObject().put("driver", entry("Banners D", b)), b); assertEquals("Banners D", said())
        } finally { Settings.setPart(PartType.DRIVER, null); said() }
    }

    @Test fun `a choice that is gone is not named any more`() {
        assertEquals("Banners A", Components.there(PartType.DRIVER, "Banners A"))
        assertNull(Components.there(PartType.DRIVER, "Banners 0")); assertNull(Components.there(PartType.DRIVER, null))
        assertEquals(Components.PHONE_DRIVER, Components.there(PartType.DRIVER, Components.PHONE_DRIVER)); assertEquals(Components.NONE, Components.there(PartType.VKD3D, Components.NONE))
    }

    @Test fun `only whole files of ours for this version of the app are taken`() {
        val b = zip(1)
        fun refused(o: JSONObject) { take(JSONObject().put("driver", o), null); assertEquals("Banners A", used()) }
        refused(entry("Banners B", b, app = 46)); refused(entry("Banners B", b, url = "https://example.com/b.zip")); refused(entry("Banners B", b, url = "http://github.com/The412Banner/b.zip"))
        refused(entry("Banners B", b, url = "https://github.com/The412Banner/../other/b.zip")); refused(entry("Banners B", b).put("sha256", "12")); refused(entry(" ", b))
        // Damaged on the way: the driver that was there stays.
        for (bad in listOf(b.copyOf(b.size - 1), b.copyOf().also { it[50] = 9 }, b + b)) {
            assertThrows(IOException::class.java) { take(JSONObject().put("driver", entry("Banners B", b)), bad) }
            assertEquals("Banners A", used())
        }
        assertFalse(File(Paths.files, "recommended.part").exists())
        // The files are gone although the list says otherwise.
        take(JSONObject().put("driver", entry("Banners B", b)), b); File(Paths.components, "driver/Banners-B/libvulkan_freedreno.so").delete(); assertEquals("Banners A", used())
        // A new version of the app begins with its own.
        Recommended.forget(); assertNull(Recommended.driver)
    }

    @Test fun `the Linux driver alone`() {
        val b = zip(1); val c = zip(2)
        fun list(name: String, file: ByteArray, app: Int = 45) = JSONObject().put("linuxDriver", entry(name, file, app))
        val own = EasyAntiCheat.driver; assertNull(Recommended.linuxFile())
        // The list alone fetches nothing; that happens before a game that needs it.
        take(list("L1", b), null); assertEquals("L1", Recommended.linuxDriver?.name); assertNull(Recommended.linuxFile()); assertEquals(own, EasyAntiCheat.driver)
        assertThrows(IOException::class.java) { Recommended.bringLinuxDriver { b.copyOf(b.size - 1).inputStream() } }; assertNull(Recommended.linuxFile())
        Recommended.bringLinuxDriver { b.inputStream() }
        assertArrayEquals(elf(1), Recommended.linuxFile()!!.readBytes()); assertEquals("L1", EasyAntiCheat.driver); assertFalse(File(Paths.components, "linux-driver/new").exists())
        Recommended.bringLinuxDriver { throw IOException("it is here") }
        // The next one, and back without fetching again.
        take(list("L2", c), null); Recommended.bringLinuxDriver { c.inputStream() }; assertArrayEquals(elf(2), Recommended.linuxFile()!!.readBytes())
        take(list("L1", b), null); Recommended.bringLinuxDriver { throw IOException("it is here") }; assertArrayEquals(elf(1), Recommended.linuxFile()!!.readBytes())
        // Not for this version, or none any more: that of the package.
        take(list("L3", c, 46), null); assertNull(Recommended.linuxDriver); assertEquals(own, EasyAntiCheat.driver)
        take(list("L1", b), null); take(JSONObject(), null); assertNull(Recommended.linuxFile())
        // The phone's own drivers are not touched by it.
        assertEquals("Banners A", used())
    }

    @Test fun `another anti-cheat package`() {
        val own = EasyAntiCheat.VERSION; val b = zip(1)
        assertEquals(own, EasyAntiCheat.version)
        fun list(v: String, app: Int = 45) = JSONObject().put("linux", entry(v, b, app))
        take(list("${own}9"), null); assertEquals("${own}9", EasyAntiCheat.version); assertEquals(sum(b), Recommended.linux?.sum)
        take(list("${own}9", 46), null); assertEquals(own, EasyAntiCheat.version)
        take(list(own), null); assertEquals(own, EasyAntiCheat.version); assertNull(Recommended.linux)
    }

    @Test fun `films of old games get another DirectDraw`() {
        val d = com.directgames.core.DirectX.DDRAW; val dir = java.nio.file.Files.createTempDirectory("ddraw").toFile()
        fun game(exe: String, own: Map<com.directgames.core.DirectX, String> = emptyMap()) = com.directgames.core.GameEntry(id = "films-" + exe.hashCode(), name = "x", exe = File(dir, exe).path, directX = own)
        for (n in listOf("swkotor.exe", "SWKOTOR2.EXE")) { assertEquals("cnc-ddraw", d.of(game(n))); assertEquals("cnc-ddraw", d.given(game(n))) }
        // The user's own word counts more, also when it is "none".
        assertEquals("none", d.of(game("swkotor.exe", mapOf(d to "none")))); assertEquals("d7vk", d.of(game("swkotor.exe", mapOf(d to "d7vk"))))
        assertEquals("none", d.of(game("other.exe"))); assertEquals("none", d.of(null)); assertEquals(com.directgames.core.DirectX.CAP.usual, com.directgames.core.DirectX.CAP.of(game("swkotor.exe")))
        assertEquals("\r\n[swkotor]\r\nfake_mode=640x480x16\r\n", com.directgames.core.DirectX.told(game("swkotor.exe"))); assertNull(com.directgames.core.DirectX.told(game("other.exe")))
        // One that was seen hiding its window.
        val seen = game("other.exe"); File(seen.folder, "cache/ddraw.txt").apply { parentFile!!.mkdirs() }.writeText("cnc-ddraw")
        try { assertEquals("cnc-ddraw", d.of(seen)); assertEquals("none", d.of(seen.copy(directX = mapOf(d to "none")))) } finally { File(seen.folder, "cache/ddraw.txt").delete() }
    }

    @Test fun `a game that knows no controllers is asked about once`() {
        fun game(exe: String, controls: Map<String, Any> = emptyMap()) = GameEntry(id = "keys-" + exe.hashCode(), name = "x", exe = "/g/$exe", controls = controls)
        val kotor = com.directgames.play.PadMap.made("/g/SWKOTOR.exe")!!
        assertEquals(kotor, com.directgames.play.PadMap.of(kotor.toString())); assertEquals(24, kotor.acts.size); assertNull(com.directgames.play.PadMap.made("/g/other.exe"))
        // Ours is offered without asking a store; for others the store has to know the game and say nothing about controllers.
        assertEquals(kotor, PadAsk.offer(game("swkotor.exe"), null)); assertNull(PadAsk.offer(game("other.exe"), null))
        val store = game("other.exe").copy(steam = 730, title = "x")
        assertEquals(com.directgames.play.PadMap.KEYS, PadAsk.offer(store, Details.Info(genre = "RPG")))
        assertNull(PadAsk.offer(store.copy(title = "y"), Details.Info(genre = "RPG")))
        // A page found by the name alone may be another game's, and Microsoft's pages say nothing about controllers.
        assertNull(PadAsk.offer(game("other.exe"), Details.Info(genre = "RPG")))
        for ((s, asks) in mapOf("XBOX" to false, "EPIC" to false, "GOG" to true, "STEAM" to true)) assertEquals(asks, PadAsk.offer(game("other.exe").copy(origin = com.directgames.stores.Origin(com.directgames.stores.StoreId.valueOf(s), "1")), Details.Info(genre = "RPG")) != null)
        for (c in listOf("yes", "partly")) assertNull(PadAsk.offer(store, Details.Info(genre = "RPG", controller = c)))
        // Counter-Strike: Global Offensive: its page is silent, but it brings its own list of what controllers do and gets them through Steam.
        val cs = File.createTempFile("csgo", "").apply { delete(); mkdirs() }
        try {
            fun steam(input: String) = game("csgo.exe").copy(origin = com.directgames.stores.Origin(com.directgames.stores.StoreId.STEAM, "4465480", options = mapOf("place" to cs.path, "input" to input)))
            assertEquals(com.directgames.play.PadMap.KEYS, PadAsk.offer(steam(""), Details.Info(genre = "Action")))
            File(cs, "csgo/cfg/controller_config").mkdirs(); File(cs, "csgo/cfg/controller_config/steam_input_manifest.vdf").writeText("x")
            assertNull(PadAsk.offer(steam(""), Details.Info(genre = "Action")))
            assertEquals("without Steam Input it knows none", com.directgames.play.PadMap.KEYS, PadAsk.offer(steam("off"), Details.Info(genre = "Action")))
        } finally { cs.deleteRecursively() }
        // Switched off for all games, also for those with a layout of their own.
        com.directgames.core.Settings.askKeys = false
        try { assertNull(PadAsk.offer(store, Details.Info(genre = "RPG"))); assertNull(PadAsk.offer(game("swkotor.exe"), null)) } finally { com.directgames.core.Settings.askKeys = true }
        // Answered, or set by hand: never again.
        val g = game("swkotor.exe"); val yes = PadAsk.answer(g, kotor); assertEquals(kotor.toString(), yes.controls["padKeys"]); assertNull(PadAsk.offer(yes, null))
        val no = PadAsk.answer(g, null); assertFalse("padKeys" in no.controls); assertNull(PadAsk.offer(no, null)); assertNull(PadAsk.offer(game("swkotor.exe", mapOf("padKeys" to "")), null))
    }

    @Test fun `an option of the game that does not work here is set once`() {
        val dir = java.nio.file.Files.createTempDirectory("own").toFile(); val folder = File(dir, "kept"); val exe = File(dir, "SwKotor.exe").apply { writeText("x") }
        fun set() = com.directgames.core.OwnOptions.set(exe, folder).map { it.what }
        // Before the game has written its file nothing counts as done.
        assertEquals(emptyList<String>(), set())
        val ini = File(dir, "swkotor.ini").apply { writeText("[Game]\r\nFrame Buffer=1\r\n[Graphics Options]\r\nGrass=1\r\nFrame Buffer=1\r\n\r\n[Keys]\r\na=1\r\n") }
        assertEquals(listOf("swkotor.ini: Frame Buffer=0"), set())
        assertEquals("[Game]\r\nFrame Buffer=1\r\n[Graphics Options]\r\nGrass=1\r\nFrame Buffer=0\r\n\r\n[Keys]\r\na=1\r\n", ini.readText())
        // The player's own change stays.
        ini.writeText("[Graphics Options]\r\nFrame Buffer=1\r\n"); assertEquals(emptyList<String>(), set()); assertTrue("Buffer=1" in ini.readText())
        val with = com.directgames.core.OwnOptions::with
        assertNull(with("[A]\nb=0\n", "A", "b", "0")); assertEquals("[A]\nb=0\nc=1\n[B]\nb=1", with("[A]\nc=1\n[B]\nb=1", "A", "b", "0")); assertEquals("x=1\n\n[A]\nb=0\n", with("x=1\n", "A", "b", "0"))
        assertEquals(emptyList<Any>(), com.directgames.core.OwnOptions.set(File(dir, "other.exe"), File(dir, "else")))
    }
}
