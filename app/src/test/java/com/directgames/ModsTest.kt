package com.directgames

import com.directgames.core.Mods
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Mods beside a game: found, switched, brought in and taken out again. */
class ModsTest {
    @get:Rule val temp = TemporaryFolder()
    private lateinit var dir: File
    private lateinit var exe: File

    @Before fun game() { dir = temp.newFolder("Games", "Carbon"); exe = put("nfsc.exe", "game") }

    private fun put(path: String, text: String) = File(dir, path).apply { parentFile!!.mkdirs(); writeText(text) }
    private fun zip(name: String, vararg files: Pair<String, String>) = temp.root.resolve("$name.zip").also { f -> ZipOutputStream(f.outputStream()).use { z -> for ((n, t) in files) { z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() } } }
    private fun seen() = Mods.switches(exe).map { "${it.name} ${if (it.on) "on" else "off"}" }
    /** Everything in the game's folder with what is in it. */
    private fun all(at: File = dir) = at.walkTopDown().filter { it.isFile }.associate { it.relativeTo(at).path to it.readText() }.toSortedMap()
    private fun dirs() = dir.walkTopDown().filter { it.isDirectory }.map { it.relativeTo(dir).path }.toSortedSet()

    @Test fun `mod files have a switch each and one for all`() {
        put("DINPUT8.dll", "loader"); put("dxgi.dll", "reshade"); put("version.dll", "Microsoft Corporation".toList().joinToString("\u0000")); put("bink.dll", "x"); put("scripts/Wide.asi", "w"); put("notes.txt", "x")
        assertEquals(listOf("DINPUT8.dll on", "dxgi.dll on", "Wide.asi on"), seen())
        fun of(n: String) = Mods.switches(exe).first { it.name == n }
        Mods.turn(of("dxgi.dll"), false)
        assertEquals(listOf("DINPUT8.dll on", "dxgi.dll off", "Wide.asi on"), seen()); assertFalse(File(dir, "dxgi.dll").exists())
        assertEquals(listOf("version", "dinput8"), Mods.overrides(dir)); assertEquals("DINPUT8.dll, Wide.asi; off: dxgi.dll", Mods.says(exe))
        // What was off before stays off when the others come back.
        Mods.turnAll(exe, false); assertTrue(seen().all { it.endsWith("off") }); assertEquals(listOf("version"), Mods.overrides(dir))
        Mods.turnAll(exe, true); assertEquals(listOf("DINPUT8.dll on", "dxgi.dll off", "Wide.asi on"), seen())
        Mods.turn(of("DINPUT8.dll"), false); Mods.turn(of("Wide.asi"), false)
        Mods.turnAll(exe, true); assertTrue(seen().all { it.endsWith("on") }); assertEquals("reshade", File(dir, "dxgi.dll").readText())
    }

    @Test fun `a store that loads the file anew does no harm`() {
        put("dinput8.dll", "old"); Mods.turn(Mods.switches(exe)[0], false); put("dinput8.dll", "new")
        assertEquals(listOf("dinput8.dll on"), seen())
        Mods.turn(Mods.switches(exe)[0], false); assertEquals(listOf("dinput8.dll off"), seen())
        Mods.turn(Mods.switches(exe)[0], true); assertEquals("new", File(dir, "dinput8.dll").readText())
    }

    @Test fun `mods of Unreal games lie deeper`() {
        put("Deep/Binaries/Win64/Deep-Win64-Shipping.exe", "x"); put("Deep/Binaries/Win64/winmm.dll", "ue4ss"); put("Deep/Binaries/Win64/dbghelp.dll", "x"); put("Engine/Binaries/Win64/version.dll", "x"); put("Engine/Binaries/Win64/CrashReport.exe", "x")
        assertEquals(listOf("winmm"), Mods.overrides(dir)); assertEquals(listOf("dbghelp.dll on", "winmm.dll on"), seen())
        Mods.add(exe, temp.newFile("xinput1_3.dll").apply { writeText("new") }); assertEquals("new", File(dir, "Deep/Binaries/Win64/xinput1_3.dll").readText())
    }

    @Test fun `a mod comes in and goes again with all it replaced`() {
        put("dinput8.dll", "own"); put("TRACKS/road.bun", "own road"); put("data/a.txt", "a")
        val before = all(); val folders = dirs()
        Mods.add(exe, zip("Redux", "Carbon Redux/dinput8.dll" to "mod", "Carbon Redux/scripts/x.asi" to "asi", "Carbon Redux/tracks/ROAD.bun" to "mod road", "Carbon Redux/new/deep/b.bin" to "b", "ReadMe first.txt" to "hello"))
        assertEquals("mod", File(dir, "dinput8.dll").readText()); assertEquals("mod road", File(dir, "TRACKS/road.bun").readText()); assertFalse(File(dir, "readme.txt").exists()); assertFalse(File(dir, "Carbon Redux").exists())
        assertEquals(listOf("dinput8.dll on", "x.asi on"), seen())
        val a = Mods.added(exe).single(); assertEquals("Redux", a.name); assertEquals(setOf("dinput8.dll", "TRACKS/road.bun"), a.had)
        // Also when one of its files is switched off at that moment.
        Mods.turn(Mods.switches(exe)[1], false)
        Mods.remove(exe, a); assertEquals(before, all()); assertEquals(folders, dirs()); assertEquals(emptyList<Mods.Added>(), Mods.added(exe))
    }

    @Test fun `of two mods over the same file either can go first`() {
        put("a.txt", "own"); val before = all(); val folders = dirs()
        fun both() { Mods.add(exe, zip("one", "a.txt" to "1", "n.txt" to "1", "scripts/one.asi" to "1")); Mods.add(exe, zip("two", "a.txt" to "2", "n.txt" to "2", "scripts/two.asi" to "2")) }
        both(); Mods.remove(exe, Mods.added(exe).first { it.name == "one" })
        assertEquals("2", File(dir, "a.txt").readText()); assertEquals("2", File(dir, "n.txt").readText()); assertFalse(File(dir, "scripts/one.asi").exists())
        Mods.remove(exe, Mods.added(exe).single()); assertEquals(before, all()); assertEquals(folders, dirs())
        both(); Mods.remove(exe, Mods.added(exe).first { it.name == "two" })
        assertEquals("1", File(dir, "a.txt").readText()); assertEquals("1", File(dir, "n.txt").readText())
        Mods.remove(exe, Mods.added(exe).single()); assertEquals(before, all())
    }

    @Test fun `files go where the mod means them to`() {
        // The program lies in a folder of its own, and the mod is made for the one above.
        val deep = put("bin/x64/game.exe", "x"); val before = all(dir)
        Mods.add(deep, zip("deep", "bin/x64/winmm.dll" to "m", "data/c.txt" to "c"))
        assertEquals("m", File(dir, "bin/x64/winmm.dll").readText()); assertEquals("c", File(dir, "data/c.txt").readText())
        Mods.remove(deep, Mods.added(deep).single()); assertEquals(before, all(dir))
        // A folder of mods is no wrapping, the game's own name is.
        Mods.add(exe, zip("s", "scripts/a.asi" to "a")); assertTrue(File(dir, "scripts/a.asi").isFile)
        Mods.add(exe, zip("c", "Carbon/winmm.dll" to "w")); assertEquals("w", File(dir, "winmm.dll").readText())
        Mods.add(exe, temp.newFile("b.asi").apply { writeText("b") }); assertTrue(File(dir, "scripts/b.asi").isFile)
        for (a in Mods.added(exe)) Mods.remove(exe, a); assertEquals(before, all(dir))
    }

    @Test fun `notes are left out, settings are not`() {
        for (n in listOf("readme.txt", "How to install.txt", "Website.url", "preview.jpg", "LICENSE.md")) assertTrue(n, Mods.isNote(n))
        for (n in listOf("settings.txt", "loader.ini", "logo.png", "dinput8.dll")) assertFalse(n, Mods.isNote(n))
        Mods.add(exe, zip("n", "readme.txt" to "r", "settings.txt" to "s", "scripts/a.asi" to "a")); assertTrue(File(dir, "settings.txt").isFile); assertFalse(File(dir, "readme.txt").exists())
    }

    @Test fun `what was interrupted is taken back`() {
        put("a.txt", "own"); put("b.txt", "own"); val before = all()
        fun note(from: String, to: String) { val n = File(dir, Mods.FOLDER).listFiles()!!.single().let { File(it, "mod.json") }; n.writeText(n.readText().replace("\"state\":\"$from\"", "\"state\":\"$to\"")) }
        fun home() = File(dir, Mods.FOLDER).listFiles()!!.single()
        // One file is in its place, for the next the game's own has just been put aside, the third has not been touched.
        fun half() {
            File(dir, "b.txt").renameTo(File(home(), "files/b.txt").apply { parentFile!!.mkdirs() }); File(home(), "files/c").mkdirs(); File(dir, "c/n.txt").renameTo(File(home(), "files/c/n.txt"))
        }
        Mods.add(exe, zip("m", "a.txt" to "1", "b.txt" to "2", "c/n.txt" to "3")); half(); note("on", "new")
        assertEquals(emptyList<Mods.Added>(), Mods.added(exe)); assertEquals(before, all())
        // The same between off and on: then it is off.
        Mods.add(exe, zip("m2", "a.txt" to "1", "b.txt" to "2", "c/n.txt" to "3")); half(); note("on", "going")
        val a = Mods.added(exe).single(); assertFalse(a.on); assertEquals("own", File(dir, "a.txt").readText()); assertEquals("own", File(dir, "b.txt").readText()); assertFalse(File(dir, "c").exists())
        Mods.turn(exe, a, true); assertEquals("2", File(dir, "b.txt").readText()); assertEquals("3", File(dir, "c/n.txt").readText())
        // While being removed: the file that is back already stays.
        File(dir, "a.txt").delete(); File(home(), "kept/a.txt").renameTo(File(dir, "a.txt"))
        Mods.remove(exe, Mods.added(exe).single()); assertEquals(before, all())
    }

    @Test fun `an added mod can be switched off and on`() {
        put("a.txt", "own"); val before = all(); val folders = dirs()
        Mods.add(exe, zip("one", "a.txt" to "1", "scripts/one.asi" to "1")); Mods.add(exe, zip("two", "a.txt" to "2", "scripts/two.asi" to "2"))
        fun of(n: String) = Mods.added(exe).first { it.name == n }
        fun game() = all().filterKeys { !it.startsWith(Mods.FOLDER) }
        assertEquals(emptyList<String>(), Mods.loose(exe).map { it.name }); assertEquals(2, Mods.count(exe))
        Mods.turn(exe, of("one"), false); assertEquals("2", File(dir, "a.txt").readText()); assertFalse(File(dir, "scripts/one.asi").exists())
        Mods.turn(exe, of("two"), false); assertEquals(before, game()); assertFalse(File(dir, "scripts").exists()); assertFalse(Mods.used(exe))
        // The one that comes back last lies on top.
        Mods.turn(exe, of("two"), true); Mods.turn(exe, of("one"), true); assertEquals("1", File(dir, "a.txt").readText())
        Mods.turn(exe, of("one"), false); assertEquals("2", File(dir, "a.txt").readText())
        // All at once: what was off stays off.
        Mods.turnAll(exe, false); assertEquals(before, game()); Mods.turnAll(exe, true); assertEquals("2", File(dir, "a.txt").readText()); assertFalse(of("one").on)
        for (a in Mods.added(exe)) Mods.remove(exe, a); assertEquals(before, all()); assertEquals(folders, dirs())
    }

    @Test fun `two taps in a row do what is meant`() {
        put("a.txt", "own"); put("dinput8.dll", "x"); val before = all()
        Mods.add(exe, zip("one", "a.txt" to "1")); val a = Mods.added(exe).single(); val s = Mods.loose(exe).single()
        // The page still holds what it saw first.
        Mods.turn(s, false); Mods.turn(s, false); assertFalse(File(dir, "dinput8.dll").exists()); Mods.turn(s, true); Mods.turn(s, true); assertEquals("x", File(dir, "dinput8.dll").readText())
        Mods.turn(exe, a, false); Mods.turn(exe, a, true); Mods.turn(exe, a, true); assertEquals("1", File(dir, "a.txt").readText())
        Mods.remove(exe, a); Mods.remove(exe, a); assertEquals(before, all())
    }

    @Test fun `mods belong beside the real program`() {
        fun big(path: String, size: Int) = put(path, "x".repeat(size))
        // A small program alone above the game.
        val play = big("Play.exe", 100); val game = big("Game/Auto/GTAIV.exe", 5000); put("Game/Auto/binkw32.dll", "x"); big("Game/Auto/PlayGame.exe", 300); big("Tools/Huge.exe", 9000); big("Redist/vcredist_x86.exe", 99000)
        File(dir, "nfsc.exe").delete(); assertEquals(game, Mods.program(play))
        // The usual kind: what lies beside it is the game's.
        put("other/a.dll", "x"); val usual = big("other/o.exe", 50); big("other/bin/editor2.exe", 9000); put("other/bin/b.dll", "x"); assertEquals(usual, Mods.program(usual))
        val lone = big("lone/l.exe", 5000); big("lone/sub/s.exe", 6000); assertEquals(lone, Mods.program(lone))
    }

    @Test fun `each kind of mod finds its folder`() {
        fun where(exe: File, vararg files: String) = Mods.places(files.toList(), exe)?.let { (up, m) -> val b = generateSequence(exe.parentFile) { it.parentFile }.elementAt(up); m.values.map { File(b, it).relativeTo(dir).path } }
        // Cyberpunk: the program lies two folders deep.
        put("archive/pc/content/a.archive", "x"); val cyber = put("bin/x64/Cyberpunk2077.exe", "x")
        assertEquals(listOf("archive/pc/mod/x.archive"), where(cyber, "archive/pc/mod/x.archive"))
        assertEquals(listOf("bin/x64/version.dll", "bin/x64/plugins/cet.asi"), where(cyber, "bin/x64/version.dll", "bin/x64/plugins/cet.asi"))
        assertEquals(listOf("r6/scripts/a.reds"), where(cyber, "Some Mod 1.2/r6/scripts/a.reds", "Some Mod 1.2/README.md"))
        assertEquals(listOf("bin/x64/global.ini"), where(cyber, "global.ini"))
        // Unreal's packages, from the small program and from the real one.
        put("Deep/Content/Paks/Deep.pak", "x"); put("Engine/x", "x"); val real = put("Deep/Binaries/Win64/Deep-Win64-Shipping.exe", "x")
        assertEquals(listOf("Deep/Content/Paks/~mods/m_P.pak"), where(exe, "My Mod/m_P.pak")); assertEquals(listOf("Deep/Content/Paks/~mods/m_P.pak"), where(real, "m_P.pak"))
        // Skyrim: into Data, unless it says so itself.
        put("sky/Data/Skyrim.esm", "x"); val sky = put("sky/SkyrimSE.exe", "x")
        assertEquals(listOf("sky/Data/Nice.esp", "sky/Data/textures/a.dds"), where(sky, "Nice.esp", "textures/a.dds")); assertEquals(listOf("sky/Data/Nice.esp"), where(sky, "Data/Nice.esp"))
        // BepInEx.
        put("unity/BepInEx/core/c.dll", "x"); val unity = put("unity/u.exe", "x")
        assertEquals(listOf("unity/BepInEx/plugins/Fun.dll"), where(unity, "Fun.dll")); assertEquals(listOf("unity/BepInEx/plugins/Fun/Fun.dll"), where(unity, "plugins/Fun/Fun.dll")); assertEquals(listOf("unity/winhttp.dll", "unity/BepInEx/a.cfg"), where(unity, "winhttp.dll", "BepInEx/a.cfg"))
        assertNull(where(exe)); assertNull(where(exe, "__MACOSX/a"))
        // One with an installer of its own is refused.
        assertThrows(IOException::class.java) { Mods.add(exe, zip("f", "fomod/ModuleConfig.xml" to "<x/>", "a.txt" to "1")) }; assertEquals(emptyList<Mods.Added>(), Mods.added(exe))
    }

    @Test fun `files loaded from Nexus Mods by hand`() {
        for ((n, t) in listOf("Fusion Fix-172-4-0-1-1767200000.zip" to "Fusion Fix 4.0.1", "Fusion Fix-172-4-0-1-1767200000" to "Fusion Fix 4.0.1", "Carbon - Redux-12-v2-1700000000 (1).7z" to "Carbon - Redux v2", "HD-7-1700000000.rar" to "HD")) { assertTrue(n, Mods.fits(File(n))); assertEquals(t, Mods.title(File(n))) }
        for ((n, t) in listOf("My-Mod-2.zip" to "My-Mod-2", "x.asi" to "x.asi", "ReShade.v5.ZIP" to "ReShade.v5")) { assertTrue(n, Mods.fits(File(n))); assertEquals(t, Mods.title(File(n))) }
        for (n in listOf("setup.exe", "photo-2026-1767200000.jpg", "notes.txt", "movie")) assertFalse(n, Mods.fits(File(n)))
        // Without an ending, and with a wrong one.
        for (n in listOf("Redux-12-1-2-1700000000", "Redux-12-1-3-1700000000.rar")) {
            val before = all(); val f = temp.root.resolve(n); zip("plain", "Redux/scripts/x.asi" to "asi", "Redux/dinput8.dll" to "mod").copyTo(f)
            Mods.add(exe, f); val a = Mods.added(exe).single(); assertEquals("Redux " + n.substring(9, 12).replace('-', '.'), a.name); assertEquals("asi", File(dir, "scripts/x.asi").readText())
            Mods.remove(exe, a); assertEquals(before, all())
        }
    }

    @Test fun `bad files change nothing`() {
        put("a.txt", "own"); val before = all(temp.root.resolve("Games")); val folders = dirs()
        fun refused(f: File) { assertThrows(IOException::class.java) { Mods.add(exe, f) }; assertEquals(before, all(temp.root.resolve("Games"))); assertEquals(folders, dirs()) }
        refused(temp.newFile("x.zip").apply { writeText("no zip") }); refused(zip("empty")); refused(zip("out", "../../evil.txt" to "x", "a.txt" to "1"))
        // A folder where the mod has a file.
        File(dir, "data").mkdirs(); File(dir, "data/k").writeText("k"); val now = all()
        assertThrows(IOException::class.java) { Mods.add(exe, zip("clash", "a.txt" to "1", "data" to "x")) }; assertEquals(now, all())
        // A link may not lead out.
        val far = temp.newFolder("far"); java.nio.file.Files.createSymbolicLink(File(dir, "link").toPath(), far.toPath())
        assertThrows(IOException::class.java) { Mods.add(exe, zip("link", "a.txt" to "1", "link/x.txt" to "x")) }; assertEquals(emptyList<String>(), far.list()!!.toList()); assertEquals("own", File(dir, "a.txt").readText())
    }
}
